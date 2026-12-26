package demo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.List;
import java.util.TreeSet;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;

public class StreamFixture {
    public static Flux<ServerSentEvent<Map<String, Object>>> events() {
        ServerSentEvent<Map<String, Object>> event = ServerSentEvent.<Map<String, Object>>builder()
                .event("delta").id("event-1").retry(Duration.ofMillis(275)).comment("synthetic sample")
                .data(Map.of("text", "hello", "large", Long.MAX_VALUE)).build();
        return Flux.just(event);
    }

    public static Flux<String> failure() {
        return Flux.just("first").concatWith(Flux.error(new IllegalStateException("test stream error")));
    }

    public static Flux<String> late() {
        return Flux.just("late first").delayElements(Duration.ofSeconds(21));
    }

    public static Flux<String> quiet() {
        return Flux.<String>never().doOnSubscribe(s -> mark("quiet-ready")).doOnCancel(() -> mark("quiet-cancelled"));
    }

    private static void mark(String name) {
        try {
            Files.writeString(Path.of(System.getProperty("test.cancellation")).resolveSibling(name), name);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void waitForDisconnect(String operation) throws Exception {
        mark(operation+"-entered");
        Path resume = Path.of(System.getProperty("test.cancellation")).resolveSibling(operation+"-resume");
        long deadline = System.nanoTime()+Duration.ofSeconds(12).toNanos();
        while (!Files.exists(resume)) {
            if (System.nanoTime() >= deadline) throw new IllegalStateException("fixture timed out");
            Thread.sleep(10);
        }
        mark(operation+"-returned");
    }

    public static Flux<String> afterReturn() throws Exception {
        waitForDisconnect("afterReturn");
        return Flux.<String>never().doOnSubscribe(s -> mark("late-subscribed")).doOnCancel(() -> mark("late-cancelled"));
    }

    public static List<String> lateObject() throws Exception {
        waitForDisconnect("lateObject");
        return List.of("late object");
    }

    public static void lateFailure() throws Exception {
        waitForDisconnect("lateFailure");
        throw new IllegalArgumentException("late exception");
    }

    public static List<String> retainedObject() { return List.of("delivered object"); }

    public static String cacheKeys() throws Exception {
        Class<?> store = Class.forName("io.github.future0923.debug.tools.server.utils.DebugToolsResultUtils");
        var cache = store.getDeclaredField("CACHE"); cache.setAccessible(true);
        synchronized (store) {
            var keys = new TreeSet<String>();
            for (Object key : ((Map<?,?>) cache.get(null)).keySet()) keys.add(key.toString());
            return String.join("\n", keys);
        }
    }

    public static Flux<String> endless() {
        return Flux.just("started").concatWith(Flux.<String>never()).doOnCancel(() -> {
            try {
                Files.writeString(Path.of(System.getProperty("test.cancellation")), "cancelled");
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    public static void main(String[] args) throws InterruptedException {
        Thread.currentThread().join();
    }
}
