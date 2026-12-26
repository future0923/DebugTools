package cc.debugtools.openidea;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/** One user-submitted Controller request. The short-lived helper owns its connection. */
final class ControllerHttp {
    private static final int LIMIT = 4 * 1024 * 1024;
    private static final Set<String> METHODS = Set.of("GET","POST","PUT","PATCH","DELETE","HEAD","OPTIONS","TRACE");
    private static final Pattern CHARSET = Pattern.compile("(?i)(?:^|;)\\s*charset\\s*=\\s*[\"']?([\\w.:-]+)");

    static JsonObject send(JsonObject input) throws Exception {
        String method = input.get("method").getAsString().toUpperCase(Locale.ROOT);
        URI url = URI.create(input.get("url").getAsString());
        if (!METHODS.contains(method) || url.getHost() == null || url.getUserInfo() != null
                || url.getFragment() != null || !Set.of("http","https").contains(url.getScheme()))
            throw new IllegalArgumentException("请求需要有效的 HTTP 方法和 HTTP(S) 地址");
        if (input.has("body") && input.has("bodyBase64")) throw new IllegalArgumentException("请求只支持一个 Body");
        byte[] body = input.has("bodyBase64") ? Base64.getDecoder().decode(input.get("bodyBase64").getAsString())
                : input.has("body") ? input.get("body").getAsString().getBytes(StandardCharsets.UTF_8) : new byte[0];
        if (body.length > LIMIT) throw new IOException("请求体超过 4 MiB");
        if (Set.of("GET","HEAD","TRACE").contains(method)) body = new byte[0];
        var builder = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(60)).method(method,
                body.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
        for (var header : input.getAsJsonArray("headers")) {
            var pair = header.getAsJsonArray();
            builder.header(pair.get(0).getAsString(), pair.get(1).getAsString());
        }
        var explicit = builder.build().headers();
        if (explicit.firstValue("User-Agent").isEmpty()) builder.header("User-Agent","DebugTools");
        if (explicit.firstValue("Accept").isEmpty()) builder.header("Accept","*/*");
        var request = builder.build();
        var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(60)).followRedirects(HttpClient.Redirect.NEVER)
                .proxy(HttpClient.Builder.NO_PROXY).build();
        long start = System.nanoTime();
        var task = client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream()).thenApplyAsync(response -> {
            try (var stream = response.body()) {
                byte[] bytes = stream.readNBytes(LIMIT + 1);
                if (bytes.length > LIMIT) throw new IOException("响应体超过 4 MiB");
                int wireSize = bytes.length;
                if (response.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip") && bytes.length > 0) {
                    try (var gzip = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                        bytes = gzip.readNBytes(LIMIT + 1);
                        if (bytes.length > LIMIT) throw new IOException("解压后的响应体超过 4 MiB");
                    }
                }
                var encoding = CHARSET.matcher(response.headers().firstValue("Content-Type").orElse(""));
                Charset charset = StandardCharsets.UTF_8;
                if (encoding.find() && Charset.isSupported(encoding.group(1))) charset = Charset.forName(encoding.group(1));
                var result = new JsonObject();
                result.addProperty("status",response.statusCode());
                result.add("headers",pairs(response.headers()));
                var actual = pairs(request.headers());
                actual.add(pair("Host",url.getRawAuthority()));
                actual.add(pair("Content-Length",Long.toString(request.bodyPublisher().orElseThrow().contentLength())));
                result.add("requestHeaders",actual);
                result.addProperty("body",new String(bytes,charset));
                result.addProperty("sizeBytes",wireSize);
                result.addProperty("elapsedMs",(System.nanoTime()-start)/1_000_000);
                if (result.toString().getBytes(StandardCharsets.UTF_8).length > 7 * 1024 * 1024)
                    throw new IOException("响应编码超过 OpenIDEA 消息上限");
                return result;
            } catch (IOException e) { throw new CompletionException(e); }
        });
        try { return task.get(60, TimeUnit.SECONDS); }
        catch (TimeoutException e) { throw new IOException("HTTP 请求在 60 秒内未完成"); }
        catch (ExecutionException e) {
            Throwable cause = e.getCause();
            throw new IOException(Objects.toString(cause.getMessage(),cause.getClass().getSimpleName()),cause);
        }
    }

    private static JsonArray pair(String key, String value) {
        var pair = new JsonArray(); pair.add(key); pair.add(value); return pair;
    }

    private static JsonArray pairs(HttpHeaders headers) {
        var result = new JsonArray();
        headers.map().forEach((key,values) -> values.forEach(value -> result.add(pair(key,value))));
        return result;
    }
}
