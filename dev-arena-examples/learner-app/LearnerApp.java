import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import com.sun.net.httpserver.HttpServer;

/** 在仓库根目录用 JDK 17 或 21 运行 java dev-arena-examples/learner-app/LearnerApp.java */
public class LearnerApp {

    private static final String PATH = "/dev-arena/v1/manifest";

    public static void main(String[] args) throws IOException {
        String scenario = args.length > 0 ? args[0] : "study-room";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 8081;
        if (!("study-room".equals(scenario) || "tea-shop".equals(scenario))
                || port < 1024 || port > 65535 || args.length > 2) {
            throw new IllegalArgumentException("用法 java LearnerApp.java [study-room|tea-shop] [端口]");
        }

        // 示例只有接入接口，尚未实现业务动作，故 capabilities 留空。
        byte[] manifest = """
                {
                  "protocolVersion": 1,
                  "scenarioId": "%s",
                  "scenarioRevision": 2,
                  "applicationVersion": "0.1.0",
                  "status": "UP",
                  "capabilities": []
                }
                """.formatted(scenario).getBytes(StandardCharsets.UTF_8);

        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext(PATH, exchange -> {
            try (exchange) {
                if (!PATH.equals(exchange.getRequestURI().toString())) {
                    exchange.sendResponseHeaders(404, -1);
                } else if (!"GET".equals(exchange.getRequestMethod())) {
                    exchange.getResponseHeaders().set("Allow", "GET");
                    exchange.sendResponseHeaders(405, -1);
                } else {
                    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                    exchange.getResponseHeaders().set("Cache-Control", "no-store");
                    exchange.sendResponseHeaders(200, manifest.length);
                    exchange.getResponseBody().write(manifest);
                }
            }
        });
        server.start();
        System.out.println("DevArena " + scenario + "  http://127.0.0.1:" + port + PATH);
    }
}
