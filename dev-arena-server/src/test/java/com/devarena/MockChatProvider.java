package com.devarena;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 只监听回环地址，模拟 OpenAI 和 DeepSeek 共用的 Chat Completions 协议。 */
final class MockChatProvider implements AutoCloseable {

    static final String API_KEY = "local-test-key";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    enum IncompleteStream { EOF, DONE_ONLY, USAGE_ONLY }

    record Completion(String text, int input, int output, String finishReason) {
        String usage() {
            return """
                    {"prompt_tokens":%d,"completion_tokens":%d,"total_tokens":%d}
                    """.formatted(input, output, input + output).strip();
        }
    }

    private final HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private final String baseUrl;
    private volatile JsonNode lastRequest;
    private volatile Function<JsonNode, ?> responder = request -> "现在靠手写登记。";

    MockChatProvider(String prefix) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Thread::startVirtualThread);
        server.createContext(prefix + "/chat/completions", this::complete);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + prefix;
    }

    String baseUrl() {
        return baseUrl;
    }

    JsonNode lastRequest() {
        return lastRequest;
    }

    int requestCount() {
        return requests.get();
    }

    void replyWith(String reply) {
        respondUsing(request -> reply);
    }

    /** 可返回普通文本、工具调用列表，或使用 null 模拟上游失败。 */
    void respondUsing(Function<JsonNode, ?> responder) {
        this.responder = responder;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void complete(HttpExchange exchange) throws IOException {
        try (exchange) {
            JsonNode request = JSON.readTree(exchange.getRequestBody());
            requests.incrementAndGet();
            lastRequest = request;
            Object reply = responder.apply(request);
            // 历史中可能保留上次失败的提问，只有本轮用户消息可以触发模拟故障。
            var messages = request.get("messages");
            var current = messages.get(messages.size() - 1);
            if (!("Bearer " + API_KEY).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                exchange.sendResponseHeaders(401, -1);
            } else if (reply == null || "模拟上游故障".equals(current.get("content").asString())) {
                respond(exchange, 500, "application/json", "{\"error\":{\"message\":\"private-detail\"}}");
            } else if (reply instanceof List<?> calls) {
                respond(exchange, 200, "application/json", """
                        {"id":"c3","object":"chat.completion","created":1,"model":"local-test-model",
                         "usage":{"prompt_tokens":11,"completion_tokens":4,"total_tokens":15},
                         "choices":[{"index":0,"message":{"role":"assistant","content":null,"tool_calls":%s},
                         "finish_reason":"tool_calls"}]}
                        """.formatted(JSON.writeValueAsString(calls)));
            } else if (reply instanceof IncompleteStream ending && request.path("stream").asBoolean(false)) {
                String tail = switch (ending) {
                    case EOF -> "";
                    case DONE_ONLY -> "data: [DONE]\n\n";
                    case USAGE_ONLY -> """
                            data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"local-test-model","choices":[],"usage":{"prompt_tokens":8,"completion_tokens":2,"total_tokens":10}}

                            data: [DONE]

                            """;
                };
                respond(exchange, 200, "text/event-stream", """
                        data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"local-test-model","choices":[{"index":0,"delta":{"role":"assistant","content":"前半段"}}]}

                        """ + tail);
            } else if (request.path("stream").asBoolean(false)) {
                var result = reply instanceof Completion value ? value : new Completion("120 个座位。", 13, 6, "stop");
                respond(exchange, 200, "text/event-stream", """
                        data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"local-test-model","choices":[{"index":0,"delta":{"role":"assistant","content":"共有"}}]}

                        data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"local-test-model","choices":[{"index":0,"delta":{"content":%s},"finish_reason":"%s"}]}

                        data: {"id":"c1","object":"chat.completion.chunk","created":1,"model":"local-test-model","choices":[],"usage":%s}

                        data: [DONE]

                        """.formatted(JSON.writeValueAsString(result.text()), result.finishReason(), result.usage()));
            } else {
                var result = reply instanceof Completion value ? value : new Completion((String) reply, 11, 4, "stop");
                respond(exchange, 200, "application/json", """
                        {"id":"c2","object":"chat.completion","created":1,"model":"local-test-model",
                         "usage":%s,
                         "choices":[{"index":0,"message":{"role":"assistant","content":%s},"finish_reason":"%s"}]}
                        """.formatted(result.usage(), JSON.writeValueAsString(result.text()), result.finishReason()));
            }
        }
    }

    private static void respond(HttpExchange exchange, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
