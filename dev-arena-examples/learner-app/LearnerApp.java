import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** 在仓库根目录用 JDK 17 或 21 运行 java dev-arena-examples/learner-app/LearnerApp.java */
public class LearnerApp {

    private static final String MANIFEST = "/dev-arena/v1/manifest";
    private static final String ROOM = "/dev-arena/v1/study-room";
    private static final String TOKEN = "X-DevArena-Notification-Token";
    private static final String ID = "[A-Za-z0-9][A-Za-z0-9_-]{0,63}";
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final List<String> SEATS = IntStream.rangeClosed(1, 120)
            .mapToObj(n -> String.format(Locale.ROOT, "S%03d", n)).toList();

    private final Map<Long, StudyRoom> projects = new ConcurrentHashMap<>();
    private final Clock clock;
    private final int noticeMinutes;
    private final URI notificationTarget;
    private final HttpClient notifications;
    private final int queryDays;
    private final int createDays;

    private LearnerApp(Clock clock, int noticeMinutes, int notificationPort) {
        this.clock = clock;
        this.noticeMinutes = noticeMinutes;
        // 同一份演示应用可模拟只改了查询的版本。学员模板仍从自己的 Java 实现读取规则。
        queryDays = window("DEVARENA_SAMPLE_QUERY_DAYS", 7);
        createDays = window("DEVARENA_SAMPLE_CREATE_DAYS", queryDays);
        notificationTarget = notificationPort == 0 ? null
                : URI.create("http://127.0.0.1:" + notificationPort + "/dev-arena/v1/mock/notifications");
        notifications = notificationPort == 0 ? null : HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2)).version(HttpClient.Version.HTTP_1_1)
                .proxy(HttpClient.Builder.NO_PROXY).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    private static int window(String name, int fallback) {
        String input = System.getenv(name);
        if (input == null || input.isBlank()) {
            return fallback;
        }
        if (!input.matches("[1-9]|[12][0-9]|30")) {
            throw new IllegalArgumentException(name + " 须为 1 至 30 天");
        }
        return Integer.parseInt(input);
    }

    public static void main(String[] args) throws IOException {
        String scenario = args.length > 0 ? args[0] : "study-room";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 8081;
        int notice = Integer.parseInt(System.getProperty("learner.cancelNoticeMinutes", "30"));
        if (!("study-room".equals(scenario) || "tea-shop".equals(scenario))
                || (port < 1024 && port != 0) || port > 65535 || args.length > 2 || notice < 0) {
            throw new IllegalArgumentException("用法 java LearnerApp.java [study-room|tea-shop] [端口]，取消提前量不得为负");
        }
        String fixed = System.getProperty("learner.now");
        Clock clock = fixed == null ? Clock.system(ZONE)
                : Clock.fixed(LocalDateTime.parse(fixed).atZone(ZONE).toInstant(), ZONE);
        boolean study = "study-room".equals(scenario);
        int notificationPort = study ? Integer.parseInt(System.getProperty("learner.notificationPort", "8080")) : 0;
        if (notificationPort != 0 && (notificationPort < 1024 || notificationPort > 65535 || notificationPort == port)) {
            throw new IllegalArgumentException("模拟通知服务需使用独立的本机端口，设为 0 可关闭此能力");
        }
        var app = new LearnerApp(clock, notice, notificationPort);
        String notification = notificationPort == 0 ? "" : ",\"RESERVATION_NOTIFICATION\"";
        String capabilities = study ? """
                ["QUERY_AVAILABLE_SEATS","CREATE_RESERVATION","QUERY_RESERVATION","CANCEL_RESERVATION"%s]
                """.formatted(notification) : "[]";
        String build = app.queryDays == 7 && app.createDays == 7 ? "0.3.0"
                : "0.3.0-q" + app.queryDays + "-c" + app.createDays;
        String manifest = """
                {"protocolVersion":1,"scenarioId":"%s","scenarioRevision":2,
                 "applicationVersion":"%s","status":"UP","capabilities":%s}
                """.formatted(scenario, study ? build : "0.2.0", capabilities.strip());

        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.createContext(MANIFEST, exchange -> {
            try (exchange) {
                if (!MANIFEST.equals(exchange.getRequestURI().toString())) {
                    exchange.sendResponseHeaders(404, -1);
                } else if (!"GET".equals(exchange.getRequestMethod())) {
                    exchange.getResponseHeaders().set("Allow", "GET");
                    exchange.sendResponseHeaders(405, -1);
                } else {
                    new Reply(200, manifest).send(exchange);
                }
            }
        });
        if (study) {
            server.createContext(ROOM + "/", app::handle);
        }
        server.start();
        System.out.println("DevArena " + scenario + "  http://127.0.0.1:" + server.getAddress().getPort() + MANIFEST);
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            Reply reply;
            try {
                reply = route(exchange);
            } catch (IllegalArgumentException | DateTimeException ex) {
                reply = error(400, "INVALID_REQUEST");
            }
            reply.send(exchange);
        }
    }

    private Reply route(HttpExchange exchange) throws IOException {
        var projectsHeader = exchange.getRequestHeaders().get("X-DevArena-Project-Id");
        if (projectsHeader == null || projectsHeader.size() != 1 || !projectsHeader.get(0).matches("[1-9][0-9]{0,18}")) {
            return error(400, "INVALID_REQUEST");
        }
        long projectId = Long.parseLong(projectsHeader.get(0));
        String path = exchange.getRequestURI().getRawPath();
        String method = exchange.getRequestMethod();
        String data = exchange.getRequestURI().getRawQuery();
        if ("POST".equals(method)) {
            String type = exchange.getRequestHeaders().getFirst("Content-Type");
            if (data != null || type == null
                    || !"application/x-www-form-urlencoded".equalsIgnoreCase(type.split(";", 2)[0].strip())) {
                return error(400, "INVALID_REQUEST");
            }
            byte[] bytes = exchange.getRequestBody().readNBytes(2049);
            if (bytes.length > 2048) {
                return error(400, "INVALID_REQUEST");
            }
            data = new String(bytes, StandardCharsets.UTF_8);
        }
        var room = projects.computeIfAbsent(projectId, StudyRoom::new);
        if (path.equals(ROOM + "/seats/available") && "GET".equals(method)) {
            return room.available(slot(fields(data, "date", "startTime", "endTime")));
        }
        if (path.equals(ROOM + "/reservations") && "POST".equals(method)) {
            var values = fields(data, "requestId", "customerId", "seatId", "date", "startTime", "endTime");
            var tokens = exchange.getRequestHeaders().get(TOKEN);
            if (tokens != null && (notificationTarget == null || tokens.size() != 1
                    || !tokens.get(0).matches("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}"))) {
                return error(400, "INVALID_REQUEST");
            }
            var reply = room.create(new Booking(id(values, "requestId"), id(values, "customerId"),
                    id(values, "seatId"), slot(values)));
            // 已经退出预约临界区。只通知本次实际创建的预约，不等待模拟服务送达。
            if (reply.status() == 201 && tokens != null) {
                notifyReservation(tokens.get(0), reply.body());
            }
            return reply;
        }
        String prefix = ROOM + "/reservations/";
        if (path.startsWith(prefix)) {
            String rest = path.substring(prefix.length());
            boolean cancel = rest.endsWith("/cancel");
            String reservationId = cancel ? rest.substring(0, rest.length() - "/cancel".length()) : rest;
            if (!reservationId.matches(ID) || !(cancel ? "POST" : "GET").equals(method)) {
                return error(400, "INVALID_REQUEST");
            }
            return room.find(reservationId, id(fields(data, "customerId"), "customerId"), cancel);
        }
        return error(404, "NOT_FOUND");
    }

    private void notifyReservation(String token, String confirmed) {
        var request = HttpRequest.newBuilder(notificationTarget)
                .header(TOKEN, token).header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(10)).POST(HttpRequest.BodyPublishers.ofString(confirmed)).build();
        try {
            notifications.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, failure) -> {
                if (failure != null || response.statusCode() != 200) {
                    notificationFailed();
                }
            });
        } catch (RuntimeException ex) {
            // 即使客户端无法提交异步任务，也保留已成功创建的预约和原始回执。
            notificationFailed();
        }
    }

    private static void notificationFailed() {
        System.err.println("模拟通知未获得送达回执，请检查后端端口和演练报告。预约仍然生效。");
    }

    private static Map<String, String> fields(String data, String... names) {
        if (data == null || data.length() > 2048) {
            throw new IllegalArgumentException();
        }
        var values = new HashMap<String, String>();
        for (String pair : data.split("&", -1)) {
            int separator = pair.indexOf('=');
            if (separator <= 0 || values.putIfAbsent(URLDecoder.decode(pair.substring(0, separator), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8)) != null) {
                throw new IllegalArgumentException();
            }
        }
        if (!values.keySet().equals(Set.of(names))) {
            throw new IllegalArgumentException();
        }
        return values;
    }

    private static String id(Map<String, String> values, String key) {
        String value = values.get(key);
        if (!value.matches(ID)) {
            throw new IllegalArgumentException();
        }
        return value;
    }

    private static Slot slot(Map<String, String> values) {
        String date = values.get("date");
        String start = values.get("startTime");
        String end = values.get("endTime");
        if (!date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || date.startsWith("0000")
                || !start.matches("[0-9]{2}:[0-9]{2}") || !end.matches("[0-9]{2}:[0-9]{2}")) {
            throw new IllegalArgumentException();
        }
        var slot = new Slot(LocalDate.parse(date), LocalTime.parse(start), LocalTime.parse(end));
        if (!slot.start().isBefore(slot.end())) {
            throw new IllegalArgumentException();
        }
        return slot;
    }

    private record Slot(LocalDate date, LocalTime start, LocalTime end) {
        boolean overlaps(Slot other) {
            return date.equals(other.date) && start.isBefore(other.end) && other.start.isBefore(end);
        }

        Reply rejection(LocalDateTime now, int days) {
            if (date.atTime(start).isBefore(now) || date.isAfter(now.toLocalDate().plusDays(days))) {
                return error(422, "OUTSIDE_BOOKING_WINDOW");
            }
            if (start.isBefore(LocalTime.of(8, 0)) || end.isAfter(LocalTime.of(23, 0))) {
                return error(422, "OUTSIDE_BUSINESS_HOURS");
            }
            return null;
        }

        String jsonFields() {
            return "\"date\":\"%s\",\"startTime\":\"%s\",\"endTime\":\"%s\"".formatted(date, start, end);
        }
    }

    private record Booking(String requestId, String customerId, String seatId, Slot slot) {
    }

    private record Reservation(String id, Booking booking, boolean cancelled) {
        Reply reply(long projectId, int status) {
            // 插入 JSON 的编号均经过 ID 白名单校验，日期与时间已经解析后重新格式化。
            return new Reply(status, """
                    {"projectId":%s,"reservationId":"%s","requestId":"%s","customerId":"%s",
                     "seatId":"%s",%s,"status":"%s"}
                    """.formatted(projectId, id, booking.requestId(), booking.customerId(), booking.seatId(),
                    booking.slot().jsonFields(), cancelled ? "CANCELLED" : "CONFIRMED"));
        }
    }

    /** 各练习独立保存预约。检查冲突和写入在同一临界区完成，避免并发重复预约。 */
    private final class StudyRoom {
        private final long projectId;
        private final Map<String, Reservation> reservations = new HashMap<>();
        private final Map<String, String> requests = new HashMap<>();

        StudyRoom(long projectId) {
            this.projectId = projectId;
        }

        synchronized Reply available(Slot slot) {
            var rejection = slot.rejection(LocalDateTime.now(clock), queryDays);
            if (rejection != null) {
                return rejection;
            }
            var occupied = reservations.values().stream()
                    .filter(r -> !r.cancelled() && slot.overlaps(r.booking().slot()))
                    .map(r -> r.booking().seatId()).collect(Collectors.toSet());
            String seats = SEATS.stream().filter(id -> !occupied.contains(id))
                    .map(id -> "\"" + id + "\"").collect(Collectors.joining(","));
            return new Reply(200, """
                    {"projectId":%s,%s,"availableSeatIds":[%s]}
                    """.formatted(projectId, slot.jsonFields(), seats));
        }

        synchronized Reply create(Booking booking) {
            String existingId = requests.get(booking.requestId());
            if (existingId != null) {
                var existing = reservations.get(existingId);
                return existing.booking().equals(booking) ? existing.reply(projectId, 200) : error(409, "REQUEST_ID_CONFLICT");
            }
            var rejection = booking.slot().rejection(LocalDateTime.now(clock), createDays);
            if (rejection != null) {
                return rejection;
            }
            if (!SEATS.contains(booking.seatId())) {
                return error(404, "SEAT_NOT_FOUND");
            }
            for (var existing : reservations.values()) {
                if (!existing.cancelled() && existing.booking().seatId().equals(booking.seatId())
                        && existing.booking().slot().overlaps(booking.slot())) {
                    return error(409, "SEAT_CONFLICT");
                }
            }
            var row = new Reservation(UUID.randomUUID().toString(), booking, false);
            reservations.put(row.id(), row);
            requests.put(booking.requestId(), row.id());
            return row.reply(projectId, 201);
        }

        synchronized Reply find(String id, String customerId, boolean cancel) {
            var row = reservations.get(id);
            if (row == null || !row.booking().customerId().equals(customerId)) {
                return error(404, "RESERVATION_NOT_FOUND");
            }
            if (cancel && !row.cancelled()) {
                var slot = row.booking().slot();
                if (LocalDateTime.now(clock).isAfter(slot.date().atTime(slot.start()).minusMinutes(noticeMinutes))) {
                    return error(422, "CANCELLATION_TOO_LATE");
                }
                row = new Reservation(id, row.booking(), true);
                reservations.put(id, row);
            }
            return row.reply(projectId, 200);
        }
    }

    private static Reply error(int status, String code) {
        return new Reply(status, "{\"code\":\"" + code + "\"}");
    }

    private record Reply(int status, String body) {
        void send(HttpExchange exchange) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
