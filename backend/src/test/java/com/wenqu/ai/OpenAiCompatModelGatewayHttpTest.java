package com.wenqu.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wenqu.core.ai.ModelGateway.Effort;
import com.wenqu.core.ai.ModelGateway.ModelRequest;
import com.wenqu.core.ai.ModelGateway.ModelResponse;
import com.wenqu.core.ai.ModelGateway.ModelUnavailableException;
import com.wenqu.core.ai.ModelGateway.ModelUnavailableException.Kind;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** AI-01、AI-03：用本机的假服务测网络往返、重试和超时，不访问外网。 */
class OpenAiCompatModelGatewayHttpTest {

    private static final String KEY = "test-key-0123456789";
    private static final String OK_BODY = """
            {"model":"fake-model","choices":[{"finish_reason":"stop","message":{"content":"{\\"ok\\":true}"}}],
             "usage":{"prompt_tokens":5,"completion_tokens":7}}
            """;

    private record Reply(int status, String body, long delayMillis) {
    }

    private record Received(String path, String authorization, String body) {
    }

    private final JsonMapper json = JsonMapper.builder().build();
    private final Deque<Reply> replies = new ArrayDeque<>();
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::handle);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta/openai/";
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        received.add(new Received(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization"), body));
        Reply reply;
        synchronized (replies) {
            reply = replies.isEmpty() ? new Reply(500, "没有准备回复", 0) : replies.poll();
        }
        try {
            Thread.sleep(reply.delayMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        try {
            exchange.sendResponseHeaders(reply.status(), bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        } catch (IOException e) {
            // 超时的用例里客户端已经断开，忽略
        }
    }

    private void reply(int status, String body) {
        replies.add(new Reply(status, body, 0));
    }

    private OpenAiCompatModelGateway gateway(Duration timeout) {
        return new OpenAiCompatModelGateway(KEY, baseUrl, "fake-model", timeout, 8000, Duration.ofMillis(10), json);
    }

    private static ModelRequest request() {
        return new ModelRequest("review", "v1", "系统", "用户", "{\"type\":\"object\"}", Effort.MEDIUM, 8000);
    }

    @Test
    void roundTrip() {
        reply(200, OK_BODY);

        ModelResponse response = gateway(Duration.ofSeconds(5)).complete(request());

        assertEquals("{\"ok\":true}", response.text());
        assertEquals("fake-model", response.model());
        assertEquals(5, response.inputTokens());
        assertEquals(7, response.outputTokens());
        assertEquals(1, received.size());
        Received sent = received.get(0);
        assertEquals("/v1beta/openai/chat/completions", sent.path());
        assertEquals("Bearer " + KEY, sent.authorization());
        @SuppressWarnings("unchecked")
        Map<String, Object> body = json.readValue(sent.body(), Map.class);
        assertEquals(16000, body.get("max_tokens"));
        assertEquals("medium", body.get("reasoning_effort"));
    }

    @Test
    void unauthorizedIsNotRetriedAndHidesKey() {
        reply(401, "{\"error\":{\"code\":401,\"message\":\"API key not valid: " + KEY + "\"}}");
        reply(200, OK_BODY);

        ModelUnavailableException e = assertThrows(ModelUnavailableException.class, () -> gateway(Duration.ofSeconds(5)).complete(request()));

        assertEquals(1, received.size());
        assertTrue(e.getMessage().startsWith("模型服务返回 HTTP 401："), e.getMessage());
        assertFalse(e.getMessage().contains(KEY), e.getMessage());
        assertEquals(Kind.AUTH, e.kind());
        assertTrue(e.fallbackAllowed());
    }

    @Test
    void serverErrorIsRetriedOnce() {
        reply(500, "{\"error\":\"temporary\"}");
        reply(200, OK_BODY);

        ModelResponse response = gateway(Duration.ofSeconds(5)).complete(request());

        assertEquals("{\"ok\":true}", response.text());
        assertEquals(2, received.size());
    }

    @Test
    void overloadedFailsAfterOneRetry() {
        reply(503, "{\"error\":\"busy\"}");
        reply(503, "{\"error\":\"busy\"}");
        reply(200, OK_BODY);

        ModelUnavailableException e = assertThrows(ModelUnavailableException.class, () -> gateway(Duration.ofSeconds(5)).complete(request()));

        assertEquals(2, received.size());
        assertTrue(e.getMessage().startsWith("模型服务返回 HTTP 503："), e.getMessage());
        assertEquals(Kind.OVERLOADED, e.kind());
        assertTrue(e.fallbackAllowed());
    }

    @Test
    void rateLimitIsNotRetried() {
        reply(429, "{\"error\":\"quota exceeded\"}");
        reply(200, OK_BODY);

        ModelUnavailableException e = assertThrows(ModelUnavailableException.class, () -> gateway(Duration.ofSeconds(5)).complete(request()));

        assertEquals(1, received.size());
        assertTrue(e.getMessage().startsWith("模型服务返回 HTTP 429："), e.getMessage());
        assertEquals(Kind.QUOTA, e.kind());
        assertTrue(e.fallbackAllowed());
    }

    @Test
    void badRequestIsNotRetriedAndBlocksFallback() {
        reply(400, "{\"error\":\"invalid schema\"}");
        reply(200, OK_BODY);

        ModelUnavailableException e = assertThrows(ModelUnavailableException.class, () -> gateway(Duration.ofSeconds(5)).complete(request()));

        assertEquals(1, received.size());
        assertEquals(Kind.BAD_REQUEST, e.kind());
        assertFalse(e.fallbackAllowed());
    }

    @Test
    void notFoundIsClassified() {
        reply(404, "{\"error\":\"no such model\"}");

        ModelUnavailableException e = assertThrows(ModelUnavailableException.class, () -> gateway(Duration.ofSeconds(5)).complete(request()));

        assertEquals(1, received.size());
        assertEquals(Kind.NOT_FOUND, e.kind());
    }

    @Test
    void truncatedAndFilteredRepliesAreClassified() {
        reply(200, "{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"{\"}}]}");
        reply(200, "{\"choices\":[{\"finish_reason\":\"content_filter\",\"message\":{\"content\":null}}]}");
        OpenAiCompatModelGateway gateway = gateway(Duration.ofSeconds(5));

        ModelUnavailableException truncated = assertThrows(ModelUnavailableException.class, () -> gateway.complete(request()));
        ModelUnavailableException refused = assertThrows(ModelUnavailableException.class, () -> gateway.complete(request()));

        assertEquals(Kind.TRUNCATED, truncated.kind());
        assertEquals(Kind.REFUSED, refused.kind());
        assertFalse(truncated.fallbackAllowed());
        assertFalse(refused.fallbackAllowed());
        assertEquals(2, received.size());
    }

    @Test
    void timeoutIsUnavailable() {
        replies.add(new Reply(200, OK_BODY, 3000));

        ModelUnavailableException e = assertThrows(ModelUnavailableException.class, () -> gateway(Duration.ofMillis(300)).complete(request()));

        assertEquals("调用模型超时", e.getMessage());
        assertEquals(Kind.TIMEOUT, e.kind());
        assertEquals(1, received.size());
    }

    @Test
    void requestAttemptTimeoutCapsTheConfiguredTimeout() {
        // 网关配置 5 秒，请求要求每次尝试不超过 300 毫秒（访谈追问）：服务端 3 秒才回复，应按 300 毫秒超时。
        replies.add(new Reply(200, OK_BODY, 3000));
        ModelRequest quick = new ModelRequest("interview", "v1", "系统", "用户", null, Effort.LOW, 1000, Duration.ofMillis(300));

        long started = System.nanoTime();
        ModelUnavailableException e = assertThrows(ModelUnavailableException.class, () -> gateway(Duration.ofSeconds(5)).complete(quick));

        assertEquals(Kind.TIMEOUT, e.kind());
        assertTrue(e.fallbackAllowed());
        assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofSeconds(2)) < 0);
    }

    @Test
    void interruptedCallIsCancelledAndBlocksFallback() {
        replies.add(new Reply(200, OK_BODY, 0));
        Thread.currentThread().interrupt();
        try {
            ModelUnavailableException e = assertThrows(ModelUnavailableException.class, () -> gateway(Duration.ofSeconds(5)).complete(request()));

            assertEquals(Kind.CANCELLED, e.kind());
            assertFalse(e.fallbackAllowed());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void shortConnectTimeoutDoesNotCutSlowReplies() {
        // 连接超时只管建立连接：连接超时 300 毫秒、整体超时 5 秒，服务端 1 秒后才回复仍应成功。
        replies.add(new Reply(200, OK_BODY, 1000));
        OpenAiCompatModelGateway gateway = new OpenAiCompatModelGateway(KEY, baseUrl, "fake-model", Duration.ofSeconds(5), Duration.ofMillis(300), 8000,
                Duration.ofMillis(10), json);

        assertEquals(Duration.ofMillis(300), gateway.connectTimeout());
        assertEquals("{\"ok\":true}", gateway.complete(request()).text());
    }

    @Test
    void connectionErrorHidesDetails() {
        server.stop(0);
        server = null;

        ModelUnavailableException e = assertThrows(ModelUnavailableException.class, () -> gateway(Duration.ofSeconds(2)).complete(request()));

        assertTrue(e.getMessage().startsWith("无法连接模型服务："), e.getMessage());
        assertFalse(e.getMessage().contains(KEY));
        assertEquals(Kind.NETWORK, e.kind());
        assertTrue(e.fallbackAllowed());
    }
}
