"""Exercise the real OpenIDEA HTTP jobs against a temporary loopback-only server."""

import base64
import collections
import gzip
import http.server
import threading
import time


LIMIT = 4 * 1024 * 1024
LARGE = (b'0123456789abcdef' * 32768) + b'Final byte.'


def require(condition, detail):
    if not condition:
        raise AssertionError(detail)


def check_controller_http(host, method_id):
    received = collections.defaultdict(list)
    wire_mismatches = []
    delay_started = threading.Event()
    release_delay = threading.Event()

    class Handler(http.server.BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, *_):
            pass

        def handle_request(self):
            headers = {name.lower(): value for name, value in self.headers.items()}
            payload = self.rfile.read(int(headers.get("content-length", 0)))
            received[self.path].append((self.command, headers, payload))
            status, content_type, extra = 200, "text/plain; charset=utf-8", []
            if self.path == "/echo?type=fixture":
                status, content_type = 201, "application/json; charset=utf-8"
                data = '{"value":"凭证","id":9223372036854775807}'.encode()
                extra = [("Set-Cookie", "a=1"), ("Set-Cookie", "b=2")]
            elif self.path == "/upload":
                data = b"binary accepted"
            elif self.path == "/long":
                data = LARGE
            elif self.path == "/limit":
                data = b"x" * LIMIT
            elif self.path == "/over":
                data = b"x" * (LIMIT + 1)
            elif self.path == "/gzip-over":
                data = gzip.compress(b"x" * (LIMIT + 1))
                extra = [("Content-Encoding", "gzip")]
            elif self.path == "/slow":
                delay_started.set()
                release_delay.wait(12)
                data = b"released"
            else:
                data = b"ok"
            try:
                self.send_response(status)
                for key, value in extra:
                    self.send_header(key, value)
                self.send_header("Content-Type", content_type)
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                for start in range(0, len(data), 32768):
                    self.wfile.write(data[start:start+32768])
            except (BrokenPipeError, ConnectionResetError):
                pass  # Cancelling a deliberately stalled request disconnects its socket.

        do_GET = handle_request
        do_POST = handle_request

    with http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        base = "http://127.0.0.1:" + str(server.server_port)

        def start(path, method="GET", headers=(), **fields):
            result = host.workbench("startHttp", id=method_id, request={
                "method": method, "url": base + path, "headers": list(headers), **fields})
            return result["job"]

        def read(job):
            deadline = time.monotonic() + 40
            while time.monotonic() < deadline:
                data = host.workbench("readHttp", id=method_id, job=job)
                if data["done"]:
                    return data["response"]
                time.sleep(.02)
            raise AssertionError("OpenIDEA HTTP job did not finish")

        def expected_error(run, expected=()):
            try:
                run()
            except RuntimeError as exc:
                if expected:
                    require(any(word.lower() in str(exc).lower() for word in expected), str(exc))
                return
            raise AssertionError("Unexpected successful HTTP operation")

        def verify_wire(path, response, method, content):
            actual_method, wire_headers, wire_body = received[path][0]
            require(actual_method == method and wire_body == content and len(received[path]) == 1,
                    method + " contents or request count differed on the wire")
            reported = {k.lower(): v for k, v in response["requestHeaders"]}
            for key in ("host", "user-agent", "accept", "content-length", "content-type", "x-fixture"):
                if wire_headers.get(key) != reported.get(key):
                    wire_mismatches.append(f"{method} mismatch for {key}: wire={wire_headers.get(key)!r}, shown={reported.get(key)!r}")
            require(wire_headers["host"] == "127.0.0.1:" + str(server.server_port), "wrong Host on wire")
            if method == "POST":
                require(wire_headers["content-length"] == str(len(content)), "wrong Content-Length on wire")

        try:
            text = '{"sku":"测试","id":9223372036854775807}'
            post = read(start("/echo?type=fixture", "POST", [("X-Fixture", "yes"), ("Content-Type", "application/json")], body=text))
            verify_wire("/echo?type=fixture", post, "POST", text.encode())
            require(post["status"] == 201 and post["body"] == '{"value":"凭证","id":9223372036854775807}' and
                    post["sizeBytes"] == len(post["body"].encode()) and post["elapsedMs"] >= 0, "wrong POST response")
            require([v for k, v in post["headers"] if k.lower()=="set-cookie"] == ["a=1", "b=2"], "lost repeated response headers")
            binary = bytes(range(256)) * 128
            result = read(start("/upload", "POST", [("Content-Type", "application/octet-stream")], bodyBase64=base64.b64encode(binary).decode()))
            verify_wire("/upload", result, "POST", binary)
            result = read(start("/long"))
            verify_wire("/long", result, "GET", b"")
            require(result["sizeBytes"] == len(LARGE) and result["body"].encode() == LARGE, "multi-chunk GET response truncated")

            expected_error(lambda: read(start("/over")), ["4 MiB"])
            expected_error(lambda: read(start("/gzip-over")), ["4 MiB"])

            job = start("/slow")
            require(delay_started.wait(8), "delayed request never reached the fixture")
            require(not host.workbench("readHttp", id=method_id, job=job)["done"], "delayed request already finished")
            host.workbench("cancelHttp", id=method_id, job=job)
            expected_error(lambda: host.workbench("readHttp", id=method_id, job=job))
            release_delay.set()
            restarted = read(start("/after-cancel"))
            require(restarted["status"] == 200 and len(received["/slow"])==1 and len(received["/after-cancel"])==1,
                    "cancellation retained the job or retransmitted the request")
            exact_input = ("测" * (LIMIT // 3)) + ("x" * (LIMIT % 3))
            accepted = read(start("/large-upload", "POST", body=exact_input))
            verify_wire("/large-upload", accepted, "POST", exact_input.encode())
            expected_error(lambda: read(start("/oversized-request", "POST", body="a"*(LIMIT+1))), ["4 MiB"])
            require("/oversized-request" not in received, "oversized request reached the server")
            exact = read(start("/limit"))
            require(exact["sizeBytes"] == LIMIT and exact["body"] == "x"*LIMIT, "exact 4 MiB response was truncated")
        finally:
            release_delay.set()
            server.shutdown()
            thread.join(3)
    require(not wire_mismatches, "; ".join(wire_mismatches))
    print("PASS  real loopback HTTP wire headers, GET/POST, binary, multi-chunk response, request/response bounds and cancellation", flush=True)
