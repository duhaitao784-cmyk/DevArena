package com.devarena;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

/** 仅在随机回环端口运行。测试可独立改变清单及响应时序。 */
final class MockLearnerApp implements AutoCloseable {

    static final String MANIFEST = """
            {"protocolVersion":1,"scenarioId":"study-room","scenarioRevision":2,
             "applicationVersion":"1.0.0","status":"UP","capabilities":["QUERY_RESERVATION"]}
            """;

    static final String WINDOW = """
            "bookingWindow":{"suiteVersion":"1","buildId":"0123456789abcdef","results":{
              "YESTERDAY":"FAILED","PAST_TODAY":"ERROR","NOW":"PASSED","LATER_TODAY":"PASSED",
              "TOMORROW":"PASSED","LAST_EVENING":"PASSED","DAY_EIGHT":"PASSED","BOTH_ACTIONS":"PASSED"}},
            """;

    private final HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private volatile HttpHandler handler;

    MockLearnerApp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Thread::startVirtualThread);
        reply(MANIFEST);
        server.createContext("/", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                handler.handle(exchange);
            }
        });
        server.start();
    }

    int port() {
        return server.getAddress().getPort();
    }

    int calls() {
        return calls.get();
    }

    String url() {
        return "http://127.0.0.1:" + port();
    }

    void handle(HttpHandler handler) {
        this.handler = handler;
    }

    void reply(String json) {
        handle(exchange -> send(exchange, 200, "application/json; charset=utf-8", json));
    }

    static void send(HttpExchange exchange, int status, String type, String content) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, 0);
        exchange.getResponseBody().write(content.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
