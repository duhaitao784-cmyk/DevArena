package com.devarena;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.devarena.clienttask.ClientTaskService;
import com.devarena.clienttask.DeliveryHistory;
import com.devarena.clienttask.RegressionService;
import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import com.sun.net.httpserver.HttpExchange;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

class ClientTaskIT extends StudyRoomRunTestSupport {

    @Autowired ClientTaskService service;
    @Autowired DeliveryHistory deliveries;
    @Autowired RegressionService regressions;

    private String root;
    private String tasks;
    private String changes;
    private String notebook;
    private long requirement;

    @BeforeEach
    void paths() {
        root = "/api/v1/projects/" + project;
        tasks = root + "/client-tasks";
        changes = root + "/change-requests";
        notebook = root + "/regressions";
    }

    private void confirmWindow() throws Exception {
        confirmWindow(ask(UUID.randomUUID().toString(), "最远可以提前几天预约？").get("sessionId").asString());
    }

    private void confirmWindow(String session) throws Exception {
        var draft = send(post(root + "/requirements/extract").content(json.writeValueAsBytes(
                Map.of("sessionId", session))), 200).at("/created/0");
        assertThat(draft.get("description").asString()).contains("第 7 天").doesNotContain("10 天");
        requirement = draft.get("id").asLong();
        send(post(root + "/requirements/" + requirement + "/confirm").content("{\"version\":1}"), 200);
    }

    @Test
    void aLetterNeedsNoChatOrAutomaticRequestAndOnlyItsOwnThreadKnowsAboutTheProposal() throws Exception {
        connect(app.url());
        assertThat(list().isEmpty()).isTrue();
        var before = read(root + "/conversations");
        assertThat(before.isEmpty()).isTrue();
        var baseline = execute();
        var letter = latest("RECEIVED");
        assertThat(letter.get("baselineRunId")).isEqualTo(baseline.get("runId"));
        assertThat(letter.get("message").asString()).contains("7 天", "10 天");
        assertThat(letter.get("hasReply").asBoolean()).isFalse();
        assertThat(read(root + "/conversations")).isEqualTo(before);
        assertThat(read(changes).isEmpty()).isTrue();
        execute();
        assertThat(list().size()).isOne();
        assertThat(latest("RECEIVED")).isEqualTo(letter);

        String contact = tasks + "/" + letter.get("id").asLong() + "/conversation";
        String session;
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var one = pool.submit(() -> send(post(contact), 200));
            var two = pool.submit(() -> send(post(contact), 200));
            assertThat(one.get()).isEqualTo(two.get());
            session = one.get().get("sessionId").asString();
        }
        assertThat(read(root + "/conversations").size()).isEqualTo(before.size() + 1);
        assertThat(latest("RECEIVED").get("sessionId").asString()).isEqualTo(session);
        assertThat(ask(session, "我之前订好的座位怎么办？").get("content").asString())
                .contains("希望改成 10 天", "批准前仍按 7 天执行", "已经确认的预约要保留");
        assertThat(ask(session, "假期怎么算最后一天？").get("content").asString()).contains("如果获批", "第 10 天", "第 11 天");
        assertThat(ask(session, "为什么要延长？").get("content").asString()).contains("提前安排返乡");
        assertThat(ask(session, "目前最多可以提前几天预约？这次想改到几天，之前订好的座位怎么办？")
                .get("content").asString()).contains("第 7 天", "希望改成 10 天", "预约要保留")
                .doesNotContain("现在最多提前 7 天预约");
        assertThat(latest("CLARIFIED").get("hasReply").asBoolean()).isTrue();
        assertThat(ask(UUID.randomUUID().toString(), "最多提前几天预约？").get("content").asString())
                .contains("第 7 天").doesNotContain("10 天");
        assertThat(read(root + "/acceptance/plan").at("/bookingWindowRule/maxDaysAhead").asInt()).isEqualTo(7);

        confirmWindow(session);
        send(post(changes).content("""
                {"clientTaskId":%d,"requirementId":%d,"version":2,"description":"直接指定来信","reason":"试用","impact":"检查"}
                """.formatted(letter.get("id").asLong(), requirement)), 400);
        long request = propose(letter, 2);
        assertThat(latest("PENDING").get("requestId").asLong()).isEqualTo(request);
        send(post(changes + "/" + request + "/reject").content("{\"version\":2,\"reason\":\"请补充影响分析\"}"), 200);
        latest("REJECTED");
        assertThat(ask(session, "这次能改吗？").get("content").asString()).contains("驳回", "仍按 7 天");
        long revised = propose(letter, 2);
        approve(revised, 2);
        assertThat(latest("MAPPING").get("requestId").asLong()).isEqualTo(revised);
        assertThat(ask(session, "审批结果如何？").get("content").asString()).contains("现在最多提前 10 天", "已经批准");
        assertThat(read(changes + "/" + request).get("clientTaskId")).isEqualTo(letter.get("id"));
    }

    @Test
    void onlyLatestMatchingPassingEvidenceCanBeDeliveredAndEveryChallengeAppearsOnce() throws Exception {
        confirmWindow();
        connect(app.url());
        String first = execute().get("runId").asString();
        int version = 2;
        for (String kind : List.of("HOLIDAY", "RESTORE", "EXAM")) {
            var letter = latest("RECEIVED");
            assertThat(letter.get("kind").asString()).isEqualTo(kind);
            long id = letter.get("id").asLong();
            String deliver = tasks + "/" + id + "/deliver";
            error(post(deliver).content(receipt(first)), "CLIENT_TASK_CHANGED");
            long request = propose(letter, version);
            approve(request, version);
            latest("MAPPING");
            map(++version);
            latest("RETEST");
            // 学员未动代码时，新边界实际失败。相同项目切换到新实现后才允许交付。
            assertThat(execute().get("passed").asInt()).isEqualTo(14);
            latest("RETEST");
            implement(letter.get("toDays").asInt());
            var pass = execute();
            assertThat(pass.get("passed").asInt()).isEqualTo(15);
            assertThat(latest("READY").get("deliveryRunId")).isEqualTo(pass.get("runId"));
            var again = execute();
            error(post(deliver).content(receipt(pass.get("runId").asString())), "CLIENT_TASK_CHANGED");
            String body = receipt(again.get("runId").asString());
            JsonNode done;
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                var one = pool.submit(() -> send(post(deliver).content(body), 200));
                var two = pool.submit(() -> send(post(deliver).content(body), 200));
                done = one.get();
                assertThat(two.get()).isEqualTo(done);
            }
            assertThat(done.get("stage").asString()).isEqualTo("DELIVERED");
            var review = done.get("lastDelivery");
            assertThat(review.get("status").asString()).isEqualTo("PASSED");
            assertThat(review.get("attempt").asInt()).isOne();
            assertThat(review.at("/feedback/focus").asString()).isEqualTo("ACCEPTED");
            assertThat(review.at("/inspection/checks")).hasSize(6);
            assertThat(review.at("/inspection/checks").valueStream().allMatch(
                    item -> "PASSED".equals(item.get("status").asString()))).isTrue();
            assertThat(review.at("/inspection/cleanup/verifiedCancelled").asInt()).isOne();
            assertThat(read(tasks + "/" + id + "/deliveries").get(0)).isEqualTo(review);
            int calls = app.calls();
            assertThat(done.get("deliveryRunId")).isEqualTo(again.get("runId"));
            assertThat(send(post(deliver).content(body), 200)).isEqualTo(done);
            assertThat(list().valueStream().filter(row -> row.get("id").asLong() == id).findFirst()).contains(done);
            assertThat(app.calls()).isEqualTo(calls);
        }
        execute();
        assertThat(list().size()).isEqualTo(3);
        assertThat(list().valueStream().allMatch(row -> "DELIVERED".equals(row.get("stage").asString()))).isTrue();
        var totals = read(root + "/review").at("/delivery/totals");
        assertThat(totals.get("delivered").asInt()).isEqualTo(3);
        assertThat(totals.get("firstPassRate").asDouble()).isEqualTo(100);
        assertThat(totals.get("acceptanceRate").asDouble()).isEqualTo(100);
        assertThat(totals.get("samplesPassed").asInt()).isZero();
    }

    @Test
    void aPendingManualChangeDefersTheLetterUntilTheNextPassedRun() throws Exception {
        confirmWindow();
        connect(app.url());
        var other = send(post(changes).content("""
                {"requirementId":%d,"version":2,"description":"手动提议延长到十天","reason":"假期","impact":"重新验收",
                 "bookingWindowChange":{"baseChangeId":0,"fromDays":7,"toDays":10}}
                """.formatted(requirement)), 201);
        assertThat(other.has("clientTaskId")).isFalse();
        assertThat(execute().get("passed").asInt()).isEqualTo(15);
        assertThat(list().isEmpty()).isTrue();
        send(post(changes + "/" + other.get("id") + "/reject").content("{\"version\":2,\"reason\":\"等待甲方确认\"}"), 200);
        assertThat(list().isEmpty()).isTrue();
        var next = execute();
        var letter = latest("RECEIVED");
        assertThat(letter.get("baselineRunId")).isEqualTo(next.get("runId"));
        assertThat(letter.path("requestId").isNumber()).isFalse();
    }

    @Test
    void deliveryNeedsBothBoundariesAtTheCurrentMappingAndConnectionVersion() throws Exception {
        confirmWindow();
        connect(app.url());
        execute();
        var letter = latest("RECEIVED");
        String path = tasks + "/" + letter.get("id") + "/deliver";
        approve(propose(letter, 2), 2);
        implement(10);
        map(3, List.of("LAST_BOOKABLE_DAY"));
        var incomplete = execute();
        assertThat(incomplete.get("passed").asInt()).isEqualTo(15);
        latest("MAPPING");
        error(post(path).content(receipt(incomplete.get("runId").asString())), "CLIENT_TASK_CHANGED");
        map(3);
        latest("RETEST");
        var pass = execute();
        assertThat(latest("READY").get("deliveryRunId")).isEqualTo(pass.get("runId"));
        send(post(integration + "/check").content("{\"version\":2}"), 200);
        latest("RETEST");
        error(post(path).content(receipt(pass.get("runId").asString())), "CLIENT_TASK_CHANGED");
        var rerun = send(post(run).content("{\"version\":3}"), 200);
        assertThat(latest("READY").get("deliveryRunId")).isEqualTo(rerun.get("runId"));
    }

    @Test
    void failedOrIncompleteDeliveriesAndOutdatedRulesDoNotAdvanceTheTask() throws Exception {
        confirmWindow();
        connect(app.url());
        implement(3);
        assertThat(execute().get("passed").asInt()).isEqualTo(14);
        assertThat(list().isEmpty()).isTrue();
        implement(7);
        execute();
        var letter = latest("RECEIVED");
        var text = send(post(changes).content("""
                {"requirementId":%d,"version":2,"description":"将预约天数调整为 10 天。","reason":"仅文案","impact":"更新说明"}
                """.formatted(requirement)), 201);
        assertThat(text.has("clientTaskId")).isFalse();
        approve(text.get("id").asLong(), 2);
        latest("RECEIVED");
        var other = send(post(changes).content("""
                {"requirementId":%d,"version":3,"description":"改为 5 天","reason":"其他安排","impact":"调整范围",
                 "bookingWindowChange":{"baseChangeId":0,"fromDays":7,"toDays":5}}
                """.formatted(requirement)), 201);
        assertThat(other.has("clientTaskId")).isFalse();
        approve(other.get("id").asLong(), 3);
        latest("SUPERSEDED");
        error(post(tasks + "/" + letter.get("id").asLong() + "/conversation"), "CLIENT_TASK_CHANGED");
    }

    @Test
    void noNewTaskForAnApplicationWithIncompleteSelfTests() throws Exception {
        app.handle(exchange -> {
            var reply = forward(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/manifest")) {
                String body = reply.body().strip();
                reply = new Reply(200, body.substring(0, body.length() - 1) + """
                        ,"bookingWindow":{"suiteVersion":"2","maxDaysAhead":7,"buildId":"1234567812345678",
                        "results":{"YESTERDAY":"FAILED","PAST_TODAY":"PASSED","NOW":"PASSED","LATER_TODAY":"PASSED",
                        "TOMORROW":"PASSED","LAST_EVENING":"PASSED","FIRST_OUTSIDE":"PASSED","BOTH_ACTIONS":"PASSED"}}}
                        """);
            }
            reply.send(exchange);
        });
        connect(app.url());
        assertThat(execute().get("passed").asInt()).isEqualTo(15);
        assertThat(list().isEmpty()).isTrue();
    }

    @Test
    void archivedAndUnrelatedProjectsCannotOperateOnThisLetter() throws Exception {
        connect(app.url());
        var runId = execute().get("runId").asString();
        var original = list();
        String path = "/client-tasks/" + original.at("/0/id").asLong();
        for (String scenario : List.of("tea-shop", "study-room")) {
            long other = projects.create(new CreateProjectRequest("另一家店", scenario)).getId();
            String otherRoot = "/api/v1/projects/" + other;
            assertThat(read(otherRoot + "/client-tasks").isEmpty()).isTrue();
            send(post(otherRoot + path + "/conversation"), 404);
            send(post(otherRoot + path + "/deliver").content(receipt(runId)), 404);
        }
        send(post(root + path + "/deliver").content("{\"runId\":\"" + runId + "\",\"stage\":\"READY\"}"), 400);
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        error(post(root + path + "/conversation"), "PROJECT_ARCHIVED");
        error(post(root + path + "/deliver").content(receipt(runId)), "PROJECT_ARCHIVED");
        assertThat(list()).isEqualTo(original);
    }

    private JsonNode ask(String session, String question) throws Exception {
        return send(post("/api/v1/chat").content(json.writeValueAsBytes(
                Map.of("projectId", project, "sessionId", session, "message", question))), 200);
    }

    private JsonNode read(String path) throws Exception {
        return send(get(path), 200);
    }

    private JsonNode list() throws Exception {
        return read(tasks);
    }

    private JsonNode latest(String stage) throws Exception {
        var letter = list().get(0);
        assertThat(letter.get("stage").asString()).isEqualTo(stage);
        return letter;
    }

    private long propose(JsonNode task, int version) throws Exception {
        var request = send(post(changes).content(json.writeValueAsBytes(Map.of(
                "requirementId", requirement, "version", version, "description", "预约上限改为 " + task.get("toDays") + " 天",
                "reason", "响应王经理来信", "impact", "修改查询和创建规则，保留旧单", "kind", "CONSTRAINT",
                "bookingWindowChange", Map.of("baseChangeId", task.get("baseChangeId"),
                        "fromDays", task.get("fromDays"), "toDays", task.get("toDays"))))), 201);
        assertThat(request.get("clientTaskId")).isEqualTo(task.get("id"));
        return request.get("id").asLong();
    }

    private void approve(long id, int version) throws Exception {
        send(post(changes + "/" + id + "/approve").content("{\"version\":" + version + "}"), 200);
    }

    private void map(int version) throws Exception {
        map(version, List.of("LAST_BOOKABLE_DAY", "OUTSIDE_WINDOW"));
    }

    private void map(int version, List<String> cases) throws Exception {
        String path = root + "/requirements/" + requirement + "/acceptance-cases";
        var info = read(path);
        send(put(path).content(json.writeValueAsBytes(Map.of("requirementVersion", version,
                "suiteVersion", info.get("suiteVersion"), "mappingVersion", info.get("mappingVersion"),
                "caseIds", cases))), 200);
    }

    private static String receipt(String id) {
        return "{\"runId\":\"" + id + "\"}";
    }

    // 测试代理的接入版本保持不变，将查询和下单分别转发给真正按指定天数运行的参考应用。
    private static final Map<Integer, SampleLearner> versions = new HashMap<>();

    @AfterAll
    static void closeVersions() throws Exception {
        for (var learner : versions.values()) {
            learner.close();
        }
        versions.clear();
    }

    private SampleLearner learner(int query, int creation) throws Exception {
        if (query == 7 && creation == 7) {
            return sample;
        }
        int key = query * 100 + creation;
        if (!versions.containsKey(key)) {
            versions.put(key, SampleLearner.start("2030-06-01T07:31", 8080, query, creation));
        }
        return versions.get(key);
    }

    private Reply proxy(HttpExchange exchange, SampleLearner learner) throws IOException {
        return exchange.getRequestURI().getPath().endsWith("/manifest") ? forward(exchange)
                : forward(exchange, exchange.getRequestBody().readAllBytes(), learner, null);
    }

    private void implement(int days) throws Exception {
        implement(days, days);
    }

    private void implement(int query, int creation) throws Exception {
        var version = learner(query, creation);
        app.handle(exchange -> proxy(exchange, version).send(exchange));
    }

    private String ready(int createDays) throws Exception {
        confirmWindow();
        connect(app.url());
        execute();
        var letter = latest("RECEIVED");
        approve(propose(letter, 2), 2);
        map(3);
        implement(10, createDays);
        assertThat(execute().get("passed").asInt()).isEqualTo(15);
        latest("READY");
        return tasks + "/" + letter.get("id").asLong();
    }

    @Test
    void missingCreationChangeRequiresReworkAndOnlyANewPassingReportCanBeResubmitted() throws Exception {
        String path = ready(7);
        String session = send(post(path + "/conversation"), 200).get("sessionId").asString();
        String first = latest("READY").get("deliveryRunId").asString();
        String endpoint = path + "/deliver";
        var rejected = send(post(endpoint).content(receipt(first)), 200);
        assertThat(rejected).isEqualTo(latest("REWORK"));
        var failed = rejected.get("lastDelivery");
        assertThat(failed.get("status").asString()).isEqualTo("REWORK");
        assertThat(failed.at("/feedback/message").asString()).contains("第 10 天", "能查到空位", "超出预约范围");
        assertThat(failed.at("/inspection/checks/2/code").asString()).isEqualTo("OUTSIDE_BOOKING_WINDOW");
        assertThat(failed.at("/inspection/cleanup/status").asString()).isEqualTo("NOT_NEEDED");
        assertThat(ask(session, "为什么需要返工？").get("content").asString()).contains("能查到空位");
        assertThat(ask(UUID.randomUUID().toString(), "为什么需要返工？").get("content").asString()).doesNotContain("能查到空位");
        assertThat(list()).hasSize(1);
        assertThat(read(history)).hasSize(2);
        int calls = app.calls();
        var repeated = send(post(endpoint).content(receipt(first)), 200);
        assertThat(repeated.get("lastDelivery")).isEqualTo(failed);
        assertThat(repeated.get("hasReply").asBoolean()).isTrue();
        assertThat(app.calls()).isEqualTo(calls);

        implement(10);
        var report = execute();
        error(post(endpoint).content(receipt(first)), "CLIENT_TASK_CHANGED");
        var accepted = send(post(endpoint).content(receipt(report.get("runId").asString())), 200);
        assertThat(accepted.at("/lastDelivery/attempt").asInt()).isEqualTo(2);
        assertThat(accepted.at("/lastDelivery/status").asString()).isEqualTo("PASSED");
        assertThat(accepted.at("/lastDelivery/feedback/message").asString()).contains("上次没通过的「最后一天订座」");
        assertThat(latest("RECEIVED").get("kind").asString()).isEqualTo("RESTORE");
        var attempts = read(path + "/deliveries");
        assertThat(attempts).hasSize(2);
        assertThat(attempts.get(0)).isEqualTo(accepted.get("lastDelivery"));
        assertThat(attempts.get(1)).isEqualTo(failed);
        assertThat(read(path + "/deliveries?before=2&limit=1").get(0)).isEqualTo(failed);
        assertThat(read(path + "/deliveries?before=1").isEmpty()).isTrue();
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        assertThat(read(path + "/deliveries")).isEqualTo(attempts);
        assertThat(list().get(1)).isEqualTo(accepted);
    }

    @Test
    void reviewsRepeatedReworkAndKeepsBothSnapshotsIndependentOfCurrentProgressAndScore() throws Exception {
        String path = ready(7);
        String review = root + "/review";
        String reports = review + "/reports";
        var score = read(review + "/score");
        String first = latest("READY").get("deliveryRunId").asString();
        var trial = send(post(path + "/deliver").content(receipt(first)), 200).get("lastDelivery");
        assertThat(read(review + "/score")).isEqualTo(score);
        String second = execute().get("runId").asString();
        send(post(path + "/deliver").content(receipt(second)), 200);
        int calls = app.calls();
        var performance = read(review).get("delivery");
        assertThat(performance.at("/totals/rework").asInt()).isEqualTo(2);
        assertThat(performance.at("/totals/issues").asInt()).isOne();
        assertThat(performance.at("/totals/firstPassRate").asDouble()).isZero();
        assertThat(performance.at("/tasks/0/issues/0/failed/runId").asString()).isEqualTo(second);
        assertThat(performance.at("/tasks/0/issues/0/fixed").isNull()).isTrue();
        assertThat(performance.toString()).doesNotContain("guest-", "reservationId", "customerId", "seatId", "feedback", "inspection");
        var early = send(post(review + "/feedback").content("{}"), 200);
        assertThat(early.at("/delivery/performance")).isEqualTo(performance);
        assertThat(early.at("/delivery/action").asString()).contains("第 10 天", "查询", "下单");
        assertThat(early.at("/summary").asString()).contains("返工", "最后一天订座");
        var from = read(reports + "/latest");
        assertThat(from.get("feedback")).isEqualTo(early);
        assertThat(app.calls()).isEqualTo(calls);

        implement(10);
        String latestRun = execute().get("runId").asString();
        var readyAgain = send(post(review + "/feedback").content("{}"), 200);
        assertThat(readyAgain.at("/delivery/goal").asString()).contains("重新交付");
        assertThat(readyAgain.at("/delivery/performance/totals/resolved").asInt()).isZero();
        send(post(path + "/deliver").content(receipt(latestRun)), 200);
        calls = app.calls();
        var done = send(post(review + "/feedback").content("{}"), 200);
        var to = read(reports + "/latest");
        assertThat(done.at("/delivery/performance/totals/received").asInt()).isEqualTo(2);
        assertThat(done.at("/delivery/performance/totals/evaluated").asInt()).isOne();
        assertThat(done.at("/delivery/performance/totals/resolved").asInt()).isOne();
        assertThat(done.at("/delivery/performance/totals/acceptanceRate").asDouble()).isEqualTo(100);
        assertThat(done.at("/delivery/performance/tasks/1/issues/0/fixed/runId").asString()).isEqualTo(latestRun);
        assertThat(done.at("/delivery/goal").asString()).contains("回归测试");
        assertThat(done.at("/delivery/evidence").asString()).contains("第 2 次未通过", "第 3 次已通过");
        String before = from.get("reportId").asString();
        String after = to.get("reportId").asString();
        assertThat(read(reports + "/" + before)).isEqualTo(from);
        var comparison = read(reports + "/compare?fromReportId=" + before + "&toReportId=" + after);
        assertThat(comparison.at("/from/delivery")).isEqualTo(early.get("delivery"));
        assertThat(comparison.at("/to/delivery")).isEqualTo(done.get("delivery"));
        assertThat(read(path + "/deliveries/1")).isEqualTo(trial);
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void oldReportsStayIndependentAndInconsistentDeliverySnapshotsAreRejected() throws Exception {
        var path = ready(7);
        var reports = root + "/review/reports";
        send(post(root + "/review/feedback").content("{}"), 200);
        String before = read(reports + "/latest").get("reportId").asString();
        // 模拟 V1.3.2 的格式 1 快照。升级后再产生交付记录，旧评审仍然没有这一项。
        jdbc.update("""
                UPDATE project_review_report SET feedback = JSON_REMOVE(feedback, '$.delivery'),
                       checksum = UNHEX(SHA2(CONCAT(report_id, feedback), 256))
                 WHERE project_id = ? AND report_id = ?
                """, project, before);
        send(post(path + "/deliver").content(receipt(latest("READY").get("deliveryRunId").asString())), 200);
        send(post(root + "/review/feedback").content("{}"), 200);
        String after = read(reports + "/latest").get("reportId").asString();
        int calls = app.calls();
        assertThat(read(reports + "/" + before).get("feedback").has("delivery")).isFalse();
        var comparison = read(reports + "/compare?fromReportId=" + before + "&toReportId=" + after);
        assertThat(comparison.at("/from/delivery").isNull()).isTrue();
        assertThat(comparison.at("/to/delivery/performance/totals/rework").asInt()).isOne();
        jdbc.update("""
                UPDATE project_review_report SET feedback = JSON_SET(feedback, '$.delivery.performance.totals.rework', 62),
                       checksum = UNHEX(SHA2(CONCAT(report_id, feedback), 256))
                 WHERE project_id = ? AND report_id = ?
                """, project, after);
        assertThat(send(get(reports + "/" + after), 500).path("code").asString()).isEqualTo("PROJECT_REPORT_INVALID");
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void deliveryTimelinePagesByStableReportKeyAndAlwaysOpensTheRightReceipt() throws Exception {
        String path = ready(7);
        String events = root + "/review/events";
        var letter = latest("READY");
        var first = send(post(path + "/deliver").content(receipt(letter.get("deliveryRunId").asString())), 200);
        implement(10);
        var second = send(post(path + "/deliver").content(receipt(execute().get("runId").asString())), 200);
        int calls = app.calls();
        var letters = read(events + "?type=CLIENT_TASK").get("events");
        assertThat(letters).hasSize(2);
        assertThat(letters.at("/0/details/taskId")).isEqualTo(letter.get("id"));
        assertThat(letters.at("/0/details/baselineRunId")).isEqualTo(letter.get("baselineRunId"));
        assertThat(letters.at("/0/occurredAt")).isEqualTo(letter.get("createdAt"));
        String url = events + "?type=CLIENT_DELIVERY&limit=1";
        var page = read(url);
        var cursor = page.get("nextAfter").asString();
        var next = read(url + "&after=" + cursor);
        assertThat(next.get("nextAfter").isNull()).isTrue();
        for (var result : List.of(page, next)) {
            var event = result.at("/events/0");
            var original = result == page ? first.get("lastDelivery") : second.get("lastDelivery");
            assertThat(event.get("occurredAt")).isEqualTo(original.get("startedAt"));
            assertThat(event.get("status")).isEqualTo(original.get("status"));
            assertThat(event.at("/details/runId")).isEqualTo(original.get("runId"));
            assertThat(read(event.get("source").asString())).isEqualTo(original);
        }
        long other = projects.create(new CreateProjectRequest("分店", "study-room")).getId();
        send(get("/api/v1/projects/" + other + "/review/events?after=" + cursor), 404);
        send(get(events + "?type=CLIENT_TASK&after=" + cursor), 400);
        send(get("/api/v1/projects/" + other + "/client-tasks/" + letter.get("id") + "/deliveries/1"), 404);
        send(get(path + "/deliveries/3"), 404);
        send(get(path + "/deliveries/0"), 400);
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        assertThat(read(url)).isEqualTo(page);
        assertThat(read(path + "/deliveries/1")).isEqualTo(first.get("lastDelivery"));
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void anInterruptedTrialBecomesReadOnlyEvidenceAndNeverResumesWritingOnRestart() throws Exception {
        String path = ready(10);
        var task = latest("READY");
        String runId = task.get("deliveryRunId").asString();
        int calls = app.calls();
        service.begin(project, task.get("id").asLong(), runId);
        assertThat(latest("REVIEWING").at("/lastDelivery/status").asString()).isEqualTo("REVIEWING");
        assertThat(read(root + "/review").at("/delivery/totals/reviewing").asInt()).isOne();
        deliveries.recover();
        var recovered = latest("BLOCKED");
        assertThat(recovered.at("/lastDelivery/feedback/focus").asString()).isEqualTo("INTERRUPTED");
        assertThat(recovered.at("/lastDelivery/runId").asString()).isEqualTo(runId);
        var pending = send(post(root + "/review/feedback").content("{}"), 200).get("delivery");
        assertThat(pending.at("/performance/totals/firstPassRate").isNull()).isTrue();
        assertThat(pending.get("action").asString()).contains("暂停下单");
        deliveries.recover();
        assertThat(send(post(path + "/deliver").content(receipt(runId)), 200)).isEqualTo(recovered);
        assertThat(read(path + "/deliveries")).hasSize(1);
        assertThat(app.calls()).isEqualTo(calls);

        String fresh = execute().get("runId").asString();
        var accepted = send(post(path + "/deliver").content(receipt(fresh)), 200);
        assertThat(accepted.get("stage").asString()).isEqualTo("DELIVERED");
        assertThat(accepted.at("/lastDelivery/attempt").asInt()).isEqualTo(2);
        assertThat(read(path + "/deliveries").get(1)).isEqualTo(recovered.get("lastDelivery"));
        var totals = read(root + "/review").at("/delivery/totals");
        assertThat(totals.get("blocked").asInt()).isOne();
        assertThat(totals.get("firstPassRate").asDouble()).isEqualTo(100);
        assertThat(totals.get("rework").asInt()).isZero();
    }

    @Test
    void aFailedSaveKeepsTheCleanupCopyAndDoesNotCloseOrRetryTheTask() throws Exception {
        String path = ready(10);
        String runId = latest("READY").get("deliveryRunId").asString();
        // 只在本测试的临时数据库拒绝完成这次交付，允许先写入验收中记录。
        jdbc.execute("ALTER TABLE client_delivery ADD CONSTRAINT test_refuse_delivery CHECK (project_id <> "
                + project + " OR status = 'REVIEWING')");
        try {
            var failure = send(post(path + "/deliver").content(receipt(runId)), 503);
            assertThat(failure.get("code").asString()).isEqualTo("DELIVERY_SAVE_FAILED");
            assertThat(failure.at("/receipt/runId").asString()).isEqualTo(runId);
            assertThat(failure.at("/receipt/inspection/cleanup/status").asString()).isEqualTo("VERIFIED");
            assertThat(failure.toString()).doesNotContain("test_refuse_delivery", "UPDATE client_delivery");
            int calls = app.calls();
            assertThat(list()).hasSize(1);
            assertThat(send(post(path + "/deliver").content(receipt(runId)), 200)).isEqualTo(latest("REVIEWING"));
            assertThat(app.calls()).isEqualTo(calls);
        } finally {
            jdbc.execute("ALTER TABLE client_delivery DROP CONSTRAINT test_refuse_delivery");
            deliveries.recover();
        }
        assertThat(latest("BLOCKED").at("/lastDelivery/feedback/focus").asString()).isEqualTo("INTERRUPTED");
    }

    @Test
    void corruptedEvidenceDoesNotBecomeAValidDeliveryOrExposeStoredJson() throws Exception {
        String path = ready(10);
        String runId = latest("READY").get("deliveryRunId").asString();
        send(post(path + "/deliver").content(receipt(runId)), 200);
        jdbc.update("""
                UPDATE client_delivery SET receipt = JSON_SET(receipt, '$.inspection.checks[2].id', 'private-detail')
                 WHERE project_id = ? AND run_id = ?
                """, project, runId);
        int calls = app.calls();
        var failure = send(get(path + "/deliveries"), 500);
        assertThat(send(get(root + "/review"), 500)).isEqualTo(failure);
        assertThat(read(root + "/review/score").get("status").asString()).isNotBlank();
        assertThat(failure.get("code").asString()).isEqualTo("DELIVERY_RECEIPT_INVALID");
        assertThat(failure.toString()).doesNotContain("private-detail");
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void aReplayThatClaimsToHaveCreatedAnotherOrderIsNotAPass() throws Exception {
        String path = ready(10);
        var learner = learner(10, 10);
        var posts = new AtomicInteger();
        app.handle(exchange -> {
            var reply = proxy(exchange, learner);
            if (exchange.getRequestURI().getPath().endsWith("/reservations") && posts.incrementAndGet() == 2) {
                reply = new Reply(201, reply.body());
            }
            reply.send(exchange);
        });
        String id = latest("READY").get("deliveryRunId").asString();
        var failed = send(post(path + "/deliver").content(receipt(id)), 200);
        assertThat(failed).isEqualTo(latest("REWORK"));
        var proof = failed.get("lastDelivery");
        assertThat(proof.at("/feedback/focus").asString()).isEqualTo("LAST_REPLAY");
        assertThat(proof.at("/inspection/checks/3/code").asString()).isEqualTo("REPLAY_MISMATCH");
        assertThat(proof.at("/inspection/checks/4/status").asString()).isEqualTo("SKIPPED");
        assertThat(proof.at("/inspection/cleanup/verifiedCancelled").asInt()).isOne();
        assertThat(posts.get()).isEqualTo(2);
    }

    @Test
    void deliveriesFromBeforeV13KeepTheirOriginalReportWithoutSynthesizingTrials() throws Exception {
        String path = ready(10);
        var task = latest("READY");
        String runId = task.get("deliveryRunId").asString();
        int calls = app.calls();
        assertThat(jdbc.update("""
                UPDATE client_change_task SET delivered_run_id = ?, delivered_at = CURRENT_TIMESTAMP(3)
                 WHERE project_id = ? AND id = ?
                """, runId, project, task.get("id").asLong())).isOne();
        var historical = latest("DELIVERED");
        assertThat(historical.get("deliveryRunId").asString()).isEqualTo(runId);
        assertThat(historical.path("lastDelivery").isObject()).isFalse();
        assertThat(send(post(path + "/deliver").content(receipt(runId)), 200)).isEqualTo(historical);
        assertThat(read(path + "/deliveries").isEmpty()).isTrue();
        var totals = read(root + "/review").at("/delivery/totals");
        assertThat(totals.get("delivered").asInt()).isOne();
        assertThat(totals.get("legacy").asInt()).isOne();
        assertThat(totals.get("attempts").asInt()).isZero();
        assertThat(totals.get("acceptanceRate").isNull()).isTrue();
        var event = read(root + "/review/events?type=CLIENT_DELIVERY").at("/events/0");
        assertThat(event.get("status").asString()).isEqualTo("LEGACY");
        assertThat(event.at("/details/attempt").isNull()).isTrue();
        assertThat(event.at("/details/runId").asString()).isEqualTo(runId);
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void creatingOutsideWindowIsARealBusinessFailureAndBothKnownOrdersAreCleanedUp() throws Exception {
        String path = ready(11);
        String id = latest("READY").get("deliveryRunId").asString();
        var item = send(post(path + "/deliver").content(receipt(id)), 200);
        assertThat(item).isEqualTo(latest("REWORK"));
        var result = item.get("lastDelivery");
        assertThat(result.at("/feedback/focus").asString()).isEqualTo("OUTSIDE_CREATE");
        assertThat(result.at("/inspection/checks/4/code").asString()).isEqualTo("CREATION_ALLOWED");
        assertThat(result.at("/inspection/cleanup/verifiedCancelled").asInt()).isEqualTo(2);
        assertThat(result.at("/inspection/cleanup/status").asString()).isEqualTo("VERIFIED");
    }

    @Test
    void fullSeatsAreNotReworkAndUnreadableWritesAreNeverBlindlyRetried() throws Exception {
        String path = ready(10);
        var learner = learner(10, 10);
        String id = latest("READY").get("deliveryRunId").asString();
        app.handle(exchange -> {
            var reply = proxy(exchange, learner);
            if (exchange.getRequestURI().getPath().endsWith("/available")) {
                reply = new Reply(200, """
                        {"projectId":%d,"date":"2030-06-11","startTime":"09:00","endTime":"10:00","availableSeatIds":[]}
                        """.formatted(project));
            }
            reply.send(exchange);
        });
        send(post(path + "/deliver").content(receipt(id)), 200);
        var noSeat = latest("BLOCKED").get("lastDelivery");
        assertThat(noSeat.at("/feedback/focus").asString()).isEqualTo("NO_SEAT");
        assertThat(noSeat.at("/inspection/checks/0/status").asString()).isEqualTo("BLOCKED");
        assertThat(noSeat.at("/inspection/cleanup/status").asString()).isEqualTo("NOT_NEEDED");
        assertThat(send(post(root + "/review/feedback").content("{}"), 200)
                .at("/delivery/action").asString()).contains("空位");

        implement(10);
        String fresh = execute().get("runId").asString();
        var writes = new AtomicInteger();
        app.handle(exchange -> {
            if ("POST".equals(exchange.getRequestMethod())) {
                writes.incrementAndGet();
                new Reply(201, "{\"private-details\":\"not a receipt\"}").send(exchange);
            } else {
                proxy(exchange, learner).send(exchange);
            }
        });
        var blocked = send(post(path + "/deliver").content(receipt(fresh)), 200);
        assertThat(blocked).isEqualTo(latest("BLOCKED"));
        var result = blocked.get("lastDelivery");
        assertThat(result.at("/feedback/focus").asString()).isEqualTo("CLEANUP");
        assertThat(result.at("/inspection/checks/2/actual").asString()).contains("先核对原请求");
        assertThat(result.at("/inspection/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
        assertThat(result.at("/inspection/cleanup/pending/0/requestId").asString()).isEqualTo("client-" + fresh + "-last");
        assertThat(send(post(path + "/deliver").content(receipt(fresh)), 200)).isEqualTo(blocked);
        assertThat(writes.get()).isOne();
        var stats = read(root + "/review").at("/delivery/totals");
        assertThat(stats.get("blocked").asInt()).isEqualTo(2);
        assertThat(stats.get("cleanupReviews").asInt()).isOne();
        assertThat(stats.get("issues").asInt()).isZero();
        assertThat(read(notebook).get("items").isEmpty()).isTrue();
        assertThat(stats.get("evaluated").asInt()).isZero();
    }

    @Test
    void anOldOrderSampleCanBlockDeliveryEvenWhenAllSixHttpChecksPassed() throws Exception {
        String path = ready(10);
        var learner = learner(10, 10);
        app.handle(exchange -> {
            var reply = proxy(exchange, learner);
            if (exchange.getRequestURI().getPath().endsWith("/manifest")) {
                String body = reply.body().strip();
                reply = new Reply(200, body.substring(0, body.length() - 1) + """
                        ,"bookingWindow":{"suiteVersion":"2","maxDaysAhead":10,"buildId":"1234567812345678",
                        "existingOrders":{"7":"FAILED","10":"PASSED"},
                        "results":{"YESTERDAY":"PASSED","PAST_TODAY":"PASSED","NOW":"PASSED","LATER_TODAY":"PASSED",
                        "TOMORROW":"PASSED","LAST_EVENING":"PASSED","FIRST_OUTSIDE":"PASSED","BOTH_ACTIONS":"PASSED"}}}
                        """);
            }
            reply.send(exchange);
        });
        send(post(integration + "/check").content("{\"version\":2}"), 200);
        String id = send(post(run).content("{\"version\":3}"), 200).get("runId").asString();
        var review = send(post(path + "/deliver").content(receipt(id)), 200).get("lastDelivery");
        assertThat(review.get("status").asString()).isEqualTo("REWORK");
        assertThat(review.at("/feedback/focus").asString()).isEqualTo("OLD_ORDER");
        assertThat(review.at("/inspection/existingOrder").asString()).isEqualTo("FAILED");
        assertThat(review.at("/inspection/checks").valueStream().allMatch(
                check -> check.get("status").asString().equals("PASSED"))).isTrue();
        var book = read(notebook);
        int calls = app.calls();
        String target = notebook + "/" + book.at("/items/0/taskId").asLong() + "/OLD_ORDER/run";
        var result = send(post(target).content(practiceBody(book)), 200);
        assertThat(result.at("/status").asString()).isEqualTo("FAILED");
        assertThat(result.at("/inspection/checks").isEmpty()).isTrue();
        assertThat(app.calls()).isEqualTo(calls);
        implement(10);
        send(post(integration + "/check").content("{\"version\":3}"), 200);
        var blocked = send(post(target).content(practiceBody(read(notebook))), 200);
        assertThat(blocked.at("/status").asString()).isEqualTo("BLOCKED");
        assertThat(blocked.at("/reason").asString()).contains("旧单样本");
        assertThat(read(notebook).at("/items/0/state").asString()).isEqualTo("PENDING");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void inFlightPracticeExcludesDeliveryAndAcceptanceButAllowsAnApprovalToInvalidateIt(boolean batch) throws Exception {
        String target = batch ? notebook + "/" + twoExercises().at("/items/1/taskId").asLong() + "/LAST_CREATE"
                : creationExercise();
        var book = read(notebook);
        String body = practiceBody(book);
        String batchRequest = batchBody(book, batch ? new int[]{1, 0} : new int[]{0});
        var learner = learner(10, 10);
        var gate = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        app.handle(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/reservations")) {
                gate.countDown();
                try {
                    if (!release.await(4, TimeUnit.SECONDS)) {
                        throw new IOException("未及时放行");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException(ex);
                }
            }
            proxy(exchange, learner).send(exchange);
        });
        var proposal = send(post(changes).content(json.writeValueAsBytes(Map.of(
                "requirementId", requirement, "version", 3, "description", "改为 3 天", "kind", "CONSTRAINT",
                "reason", "考前座位紧张", "impact", "缩短可订范围", "bookingWindowChange", Map.of(
                        "baseChangeId", read(notebook).get("ruleChangeId"), "fromDays", 10, "toDays", 3)))), 201);
        var task = latest("REWORK");
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = pool.submit(() -> batch ? send(post(notebook + "/batches").content(batchRequest), 200)
                    : send(post(target + "/run").content(body), 200));
            try {
                assertThat(gate.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(read(target + "/runs").at("/0/status").asString()).isEqualTo("RUNNING");
                if (batch) {
                    var running = read(notebook + "/batches").get(0);
                    assertThat(running.at("/items/0/run/status").asString()).isEqualTo("RUNNING");
                    assertThat(running.get("skipped").asInt()).isOne();
                }
                error(request(), "REGRESSION_IN_PROGRESS");
                error(post(notebook + "/batches").content(batchRequest), "REGRESSION_IN_PROGRESS");
                error(post(target + "/run").content(body), "REGRESSION_IN_PROGRESS");
                error(post(tasks + "/" + task.get("id").asLong() + "/deliver")
                        .content(receipt(task.at("/lastDelivery/runId").asString())), "REGRESSION_IN_PROGRESS");
                approve(proposal.get("id").asLong(), 3);
            } finally {
                release.countDown();
            }
            var result = pending.get();
            if (batch) {
                assertThat(result.get("status").asString()).isEqualTo("PAUSED");
                assertThat(result.get("skipped").asInt()).isOne();
                assertThat(result.at("/items/1/run").isNull()).isTrue();
                result = result.at("/items/0/run");
            }
            assertThat(result.get("status").asString()).isEqualTo("BLOCKED");
            assertThat(result.at("/inspection/cleanup/status").asString()).isEqualTo("VERIFIED");
            assertThat(read(notebook).at("/items/0/action").asString()).contains("第 3 天");
        }
    }

    private JsonNode twoExercises() throws Exception {
        creationExercise();
        var task = latest("REWORK");
        implement(10, 11);
        var report = execute();
        send(post(tasks + "/" + task.get("id").asLong() + "/deliver").content(receipt(report.get("runId").asString())), 200);
        var book = read(notebook);
        assertThat(book.get("items")).hasSize(2);
        assertThat(book.at("/items/0/check").asString()).isEqualTo("OUTSIDE_CREATE");
        assertThat(book.at("/items/1/check").asString()).isEqualTo("LAST_CREATE");
        assertThat(book.at("/summary/pending").asInt()).isEqualTo(2);
        return book;
    }

    private String batchBody(JsonNode book, int... indices) {
        var selected = java.util.Arrays.stream(indices).mapToObj(index -> {
            var item = book.get("items").get(index);
            return Map.of("taskId", item.get("taskId"), "check", item.get("check"),
                    "failedAttempt", item.at("/failed/attempt"), "attempts", item.get("attempts"));
        }).toList();
        return json.writeValueAsString(Map.of("batchId", UUID.randomUUID().toString(),
                "integrationVersion", book.get("integrationVersion"), "ruleChangeId", book.get("ruleChangeId"),
                "items", selected));
    }

    @Test
    void batchContinuesPastBusinessFailureAndComparesTheSameChecksWithoutChangingDelivery() throws Exception {
        String path = notebook + "/batches";
        var book = twoExercises();
        var task = latest("REWORK");
        var score = read(root + "/review/score");
        var reports = read(history);
        var request = batchBody(book, 0, 1);
        var first = send(post(path).content(request), 200);
        assertThat(first.get("status").asString()).isEqualTo("COMPLETED");
        assertThat(first.get("failed").asInt()).isOne();
        assertThat(first.get("passed").asInt()).isOne();
        assertThat(first.at("/items/0/status").asString()).isEqualTo("FAILED");
        assertThat(first.at("/items/0/run/inspection/cleanup/status").asString()).isEqualTo("VERIFIED");
        assertThat(first.at("/items/1/status").asString()).isEqualTo("PASSED");
        assertThat(first.at("/items/1/previous").isNull()).isTrue();
        int calls = app.calls();
        assertThat(send(post(path).content(request), 200)).isEqualTo(first);
        assertThat(read(path + "/" + first.get("batchId").asString())).isEqualTo(first);
        for (var item : first.get("items")) {
            String exercise = notebook + "/" + item.get("taskId").asLong() + "/" + item.get("check").asString();
            assertThat(read(exercise + "/runs").get(0)).isEqualTo(item.get("run"));
            assertThat(item.get("runId")).isEqualTo(item.at("/run/runId"));
        }
        assertThat(app.calls()).isEqualTo(calls);
        var next = read(notebook);
        assertThat(next.at("/summary/failed").asInt()).isOne();
        assertThat(next.at("/summary/verified").asInt()).isOne();
        var retry = send(post(path).content(batchBody(next, 0)), 200);
        assertThat(retry.get("items")).hasSize(1);
        assertThat(retry.at("/items/0/previous/batchId")).isEqualTo(first.get("batchId"));
        var repeated = read(notebook);
        assertThat(repeated.at("/summary/repeated").asInt()).isOne();
        assertThat(repeated.at("/items/0/failures").asInt()).isEqualTo(2);
        var feedback = send(post(root + "/review/feedback").content("{}"), 200);
        assertThat(feedback.at("/delivery/regression")).isEqualTo(repeated.get("summary"));
        assertThat(feedback.at("/delivery/regression/advice").asString()).contains("超限订座", "2 次");
        var saved = read(root + "/review/reports/latest");

        implement(10, 7);
        var third = send(post(path).content(batchBody(repeated, 1, 0)), 200);
        assertThat(third.at("/items/0/previous/attempt").asInt()).isOne();
        assertThat(third.at("/items/0/previous/status").asString()).isEqualTo("PASSED");
        assertThat(third.at("/items/0/status").asString()).isEqualTo("FAILED");
        assertThat(third.at("/items/1/previous/attempt").asInt()).isEqualTo(2);
        assertThat(third.at("/items/1/previous/status").asString()).isEqualTo("FAILED");
        assertThat(third.at("/items/1/status").asString()).isEqualTo("PASSED");
        assertThat(read(path + "?before=3&limit=1").get(0)).isEqualTo(retry);
        assertThat(read(path + "?before=2").get(0)).isEqualTo(first);
        assertThat(read(path + "?before=1").isEmpty()).isTrue();
        assertThat(read(root + "/review/reports/latest")).isEqualTo(saved);
        assertThat(read(history)).isEqualTo(reports);
        assertThat(read(root + "/review/score")).isEqualTo(score);
        assertThat(latest("REWORK")).isEqualTo(task);

        var old = read(notebook);
        implement(10);
        send(post(integration + "/check").content("{\"version\":2}"), 200);
        error(post(path).content(batchBody(old, 0)), "INTEGRATION_VERSION_CONFLICT");
        var fresh = read(notebook);
        assertThat(fresh.at("/summary/stale").asInt()).isEqualTo(2);
        var report = send(post(run).content("{\"version\":3}"), 200);
        var done = send(post(path).content(batchBody(fresh, 0, 1)), 200);
        assertThat(done.get("passed").asInt()).isEqualTo(2);
        assertThat(read(notebook).at("/summary/verified").asInt()).isEqualTo(2);
        assertThat(latest("READY").get("deliveryRunId")).isEqualTo(report.get("runId"));
        send(post(tasks + "/" + task.get("id").asLong() + "/deliver").content(receipt(report.get("runId").asString())), 200);
        approve(propose(latest("RECEIVED"), 3), 3);
        error(post(path).content(batchBody(read(notebook), 0).replace("\"ruleChangeId\":" + read(notebook).get("ruleChangeId"),
                "\"ruleChangeId\":" + book.get("ruleChangeId"))), "ACCEPTANCE_RULE_CHANGED");
        var restored = read(notebook);
        assertThat(restored.at("/summary/stale").asInt()).isEqualTo(2);
        implement(7);
        var now = send(post(path).content(batchBody(restored, 0, 1)), 200);
        assertThat(now.get("maxDaysAhead").asInt()).isEqualTo(7);
        assertThat(now.get("passed").asInt()).isEqualTo(2);
        assertThat(now.at("/items/0/previous/maxDaysAhead").asInt()).isEqualTo(10);
        assertThat(read(path + "/" + first.get("batchId").asString())).isEqualTo(first);
    }

    @Test
    void batchValidatesTheWholeSelectionAndVersionBeforeMakingAnyCalls() throws Exception {
        var book = twoExercises();
        String path = notebook + "/batches";
        String valid = batchBody(book, 0, 1);
        int before = app.calls();
        for (String body : List.of(batchBody(book), batchBody(book, 1, 1), valid + "{}",
                valid.replace("\"items\":", "\"items\":[],\"items\":"),
                valid.replace("\"attempts\":0", "\"attempts\":\"0\""),
                valid.replace("\"attempts\":0", "\"attempts\":0,\"status\":\"PASSED\""),
                valid.replace("\"batchId\":\"", "\"batchId\":\"bad-"),
                valid.replace("\"items\":", "\"mode\":\"LIVE\",\"items\":"))) {
            send(post(path).content(body), 400);
        }
        send(post(path + "?all=1").content(valid), 400);
        send(post(path).content(valid.replace("LAST_CREATE", "LAST_REPLAY")), 404);
        error(post(path).content(valid.replace("\"failedAttempt\":1", "\"failedAttempt\":3")), "REGRESSION_BATCH_CHANGED");
        error(post(path).content(valid.replace("\"attempts\":0", "\"attempts\":1")), "REGRESSION_BATCH_CHANGED");
        assertThat(read(path).isEmpty()).isTrue();
        send(get(path + "?limit=31"), 400);
        send(get(path + "?before=0"), 400);
        assertThat(app.calls()).isEqualTo(before);
        var batch = send(post(path).content(valid), 200);
        String id = batch.get("batchId").asString();
        before = app.calls();
        error(post(path).content(valid.replace("LAST_CREATE", "LAST_QUERY")), "REGRESSION_BATCH_CHANGED");
        error(post(path).content(batchBody(book, 0, 1)), "REGRESSION_BATCH_CHANGED");
        var other = projects.create(new CreateProjectRequest("其他项目", "study-room")).getId();
        var otherPath = "/api/v1/projects/" + other + "/regressions/batches";
        send(get(otherPath + "/" + id), 404);
        send(post(otherPath).content(valid), 404);
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        error(post(path).content(batchBody(read(notebook), 0)), "PROJECT_ARCHIVED");
        assertThat(read(path + "/" + id)).isEqualTo(batch);
        assertThat(app.calls()).isEqualTo(before);
        jdbc.update("UPDATE regression_batch SET plan=JSON_SET(plan, '$.targets[0].selection.check', 'private-details') WHERE project_id=?", project);
        assertThat(send(get(path), 500).get("code").asString()).isEqualTo("REGRESSION_BATCH_INVALID");
    }

    @Test
    void unconfirmedWritePausesTheBatchAndDoesNotConsumeTheSecondItem() throws Exception {
        var book = twoExercises();
        String path = notebook + "/batches";
        var learner = learner(10, 10);
        var writes = new AtomicInteger();
        app.handle(exchange -> {
            if ("POST".equals(exchange.getRequestMethod())) {
                writes.incrementAndGet();
                new Reply(201, "{\"private-details\":\"not a receipt\"}").send(exchange);
            } else {
                proxy(exchange, learner).send(exchange);
            }
        });
        var batch = send(post(path).content(batchBody(book, 1, 0)), 200);
        assertThat(batch.get("status").asString()).isEqualTo("PAUSED");
        assertThat(batch.get("blocked").asInt()).isOne();
        assertThat(batch.get("skipped").asInt()).isOne();
        assertThat(batch.at("/items/0/run/inspection/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
        assertThat(batch.at("/items/1/status").asString()).isEqualTo("SKIPPED");
        assertThat(batch.at("/items/1/run").isNull()).isTrue();
        var after = read(notebook);
        assertThat(after.at("/summary/cleanupReviews").asInt()).isOne();
        assertThat(after.at("/summary/blocked").asInt()).isOne();
        assertThat(after.at("/summary/pending").asInt()).isOne();
        assertThat(after.at("/items/0/attempts").asInt()).isZero();
        assertThat(send(post(root + "/review/feedback").content("{}"), 200)
                .at("/delivery/goal").asString()).contains("清理");
        assertThat(writes.get()).isOne();
        assertThat(read(path).get(0)).isEqualTo(batch);
    }

    @Test
    void failedBatchSaveReturnsTheCleanupCopyAndRecoveryDoesNotResumeTheQueue() throws Exception {
        var book = twoExercises();
        String path = notebook + "/batches";
        String body = batchBody(book, 0, 1);
        int calls;
        jdbc.execute("ALTER TABLE regression_batch ADD CONSTRAINT test_refuse_batch CHECK (project_id <> "
                + project + " OR status = 'RUNNING')");
        try {
            var failure = send(post(path).content(body), 503);
            assertThat(failure.get("code").asString()).isEqualTo("REGRESSION_BATCH_SAVE_FAILED");
            assertThat(failure.at("/receipt/items/1/run/inspection/cleanup/status").asString()).isEqualTo("VERIFIED");
            assertThat(failure.at("/receipt/items/0/status").asString()).isEqualTo("FAILED");
            calls = app.calls();
            var replay = send(post(path).content(body), 200);
            assertThat(replay.get("status").asString()).isEqualTo("RUNNING");
            assertThat(read(notebook).get("activeBatchId")).isEqualTo(replay.get("batchId"));
            error(post(path).content(batchBody(read(notebook), 0)), "REGRESSION_BATCH_CHANGED");
        } finally {
            jdbc.execute("ALTER TABLE regression_batch DROP CONSTRAINT test_refuse_batch");
            regressions.recover();
        }
        assertThat(app.calls()).isEqualTo(calls);
        var paused = read(path).get(0);
        assertThat(paused.get("status").asString()).isEqualTo("PAUSED");
        assertThat(paused.at("/items/0/status").asString()).isEqualTo("FAILED");
        assertThat(paused.at("/items/1/status").asString()).isEqualTo("BLOCKED");
        assertThat(read(notebook).get("activeBatchId").isNull()).isTrue();
        assertThat(send(post(path).content(body), 200)).isEqualTo(paused);
        assertThat(app.calls()).isEqualTo(calls);
    }

    private String practiceBody(JsonNode book) {
        return json.writeValueAsString(Map.of("runId", UUID.randomUUID().toString(),
                "integrationVersion", book.get("integrationVersion"), "ruleChangeId", book.get("ruleChangeId"),
                "failedAttempt", book.at("/items/0/failed/attempt")));
    }

    private String creationExercise() throws Exception {
        String path = ready(7);
        var task = latest("READY");
        assertThat(read(notebook).get("items").isEmpty()).isTrue();
        send(post(path + "/deliver").content(receipt(task.get("deliveryRunId").asString())), 200);
        return notebook + "/" + task.get("id").asLong() + "/LAST_CREATE";
    }

    @Test
    void exercisesAreIndependentOfScoreDeliveryAndSavedAdviceAndFollowTheCurrentApproval() throws Exception {
        var target = creationExercise();
        var book = read(notebook);
        var score = read(root + "/review/score");
        var reports = read(history);
        var letter = latest("REWORK");
        assertThat(book.get("items")).hasSize(1);
        assertThat(book.at("/items/0/state").asString()).isEqualTo("PENDING");
        var advice = send(post(root + "/review/feedback").content("{}"), 200);
        var saved = read(root + "/review/reports/latest");
        assertThat(advice.at("/delivery/practice/check").asString()).isEqualTo("LAST_CREATE");
        assertThat(advice.at("/delivery/practice/action")).isEqualTo(book.at("/items/0/action"));
        var body = practiceBody(book);
        var failed = send(post(target + "/run").content(body), 200);
        assertThat(failed.get("status").asString()).isEqualTo("FAILED");
        assertThat(failed.at("/inspection/checks")).hasSize(2);
        assertThat(failed.at("/inspection/checks/1/code").asString()).isEqualTo("OUTSIDE_BOOKING_WINDOW");
        assertThat(failed.at("/inspection/cleanup/status").asString()).isEqualTo("NOT_NEEDED");
        int calls = app.calls();
        assertThat(send(post(target + "/run").content(body), 200)).isEqualTo(failed);
        assertThat(read(target + "/runs/" + failed.get("runId").asString())).isEqualTo(failed);
        assertThat(read(notebook).at("/items/0/state").asString()).isEqualTo("REGRESSED");
        var retry = send(post(root + "/review/feedback").content("{}"), 200);
        assertThat(retry.at("/delivery/practice/state").asString()).isEqualTo("REGRESSED");
        assertThat(retry.at("/delivery/question").asString()).contains("再次");
        assertThat(app.calls()).isEqualTo(calls);

        implement(10);
        var passed = send(post(target + "/run").content(practiceBody(book)), 200);
        assertThat(passed.get("status").asString()).isEqualTo("PASSED");
        assertThat(passed.at("/inspection/cleanup/status").asString()).isEqualTo("VERIFIED");
        assertThat(read(notebook).at("/items/0/state").asString()).isEqualTo("VERIFIED");
        assertThat(read(target + "/runs?limit=1").get(0)).isEqualTo(passed);
        assertThat(read(target + "/runs?before=2").get(0)).isEqualTo(failed);
        assertThat(read(history)).isEqualTo(reports);
        assertThat(latest("REWORK")).isEqualTo(letter);
        assertThat(read(root + "/review/score")).isEqualTo(score);
        var feedback = send(post(root + "/review/feedback").content("{}"), 200);
        assertThat(feedback.at("/delivery/practice/state").asString()).isEqualTo("VERIFIED");
        assertThat(feedback.at("/delivery/performance/totals/resolved").asInt()).isZero();
        String delivery = tasks + "/" + letter.get("id").asLong() + "/deliver";
        error(post(delivery).content(receipt(passed.get("runId").asString())), "CLIENT_TASK_CHANGED");
        send(post(delivery).content(receipt(execute().get("runId").asString())), 200);
        assertThat(read(notebook).at("/items/0/fixed/attempt").asInt()).isEqualTo(2);
        approve(propose(latest("RECEIVED"), 3), 3);
        var restored = read(notebook);
        assertThat(restored.at("/items/0/state").asString()).isEqualTo("FIXED");
        assertThat(restored.at("/items/0/toDays").asInt()).isEqualTo(10);
        assertThat(restored.at("/items/0/action").asString()).contains("第 7 天");
        assertThat(restored.at("/items/0/latest")).isEqualTo(passed);
        error(post(target + "/run").content(practiceBody(book)), "ACCEPTANCE_RULE_CHANGED");
        implement(7);
        var now = send(post(target + "/run").content(practiceBody(restored)), 200);
        assertThat(now.at("/inspection/checks/1/slot/date").asString()).isEqualTo("2030-06-08");
        assertThat(now.at("/status").asString()).isEqualTo("PASSED");
        assertThat(read(root + "/review/reports/" + saved.get("reportId").asString())).isEqualTo(saved);
        send(post(integration + "/check").content("{\"version\":2}"), 200);
        error(post(target + "/run").content(practiceBody(restored)), "INTEGRATION_VERSION_CONFLICT");
        assertThat(read(notebook).at("/items/0/state").asString()).isEqualTo("FIXED");
    }

    @Test
    void onlyRealFailuresCanRunAndTheOriginalEvidenceCannotBeSubstituted() throws Exception {
        var target = creationExercise();
        var book = read(notebook);
        String body = practiceBody(book);
        int before = app.calls();
        for (String invalid : List.of(body + "{}", body.replace("}", ",\"ruleChangeId\":0}"),
                body.replace("}", ",\"maxDaysAhead\":7}"), body.replace("}", ",\"mode\":\"LIVE\"}"),
                body.replace("\"failedAttempt\":1", "\"failedAttempt\":\"1\""), body.replace("\"runId\":\"", "\"runId\":\"X"))) {
            send(post(target + "/run").content(invalid), 400);
        }
        send(post(target + "/run?mode=DEMO").content(body), 400);
        send(post(target.replace("LAST_CREATE", "LAST_QUERY") + "/run").content(body), 404);
        send(post(target.replace("LAST_CREATE", "INVALID") + "/run").content(body), 404);
        send(get(target + "/runs?limit=31"), 400);
        send(get(target + "/runs?before=0"), 400);
        assertThat(app.calls()).isEqualTo(before);
        var first = send(post(target + "/run").content(body), 200);
        var path = target + "/runs/" + first.get("runId").asString();
        var other = projects.create(new CreateProjectRequest("另一家店", "study-room")).getId();
        send(get(path.replace(root, "/api/v1/projects/" + other)), 404);
        send(get(path.replace("LAST_CREATE", "LAST_QUERY")), 404);
        String next = execute().get("runId").asString();
        send(post(tasks + "/" + book.at("/items/0/taskId").asLong() + "/deliver").content(receipt(next)), 200);
        var updated = read(notebook);
        assertThat(updated.get("items")).hasSize(1);
        assertThat(updated.at("/items/0/state").asString()).isEqualTo("PENDING");
        assertThat(updated.at("/items/0/failed/attempt").asInt()).isEqualTo(2);
        error(post(target + "/run").content(practiceBody(book)), "REGRESSION_CHANGED");
        error(post(target + "/run").content(body.replace("\"failedAttempt\":1", "\"failedAttempt\":2")), "REGRESSION_CHANGED");
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        error(post(target + "/run").content(practiceBody(updated)), "PROJECT_ARCHIVED");
        assertThat(read(notebook).get("unavailable").asString()).contains("归档");
        assertThat(read(path)).isEqualTo(first);
    }

    @Test
    void anUnconfirmedPracticeReturnsCleanupEvidenceAndRecoveryNeverRetriesTheBooking() throws Exception {
        String target = creationExercise();
        String body = practiceBody(read(notebook));
        implement(10);
        jdbc.execute("ALTER TABLE regression_run ADD CONSTRAINT test_refuse_practice CHECK (project_id <> "
                + project + " OR status = 'RUNNING')");
        int calls;
        try {
            var failure = send(post(target + "/run").content(body), 503);
            assertThat(failure.get("code").asString()).isEqualTo("REGRESSION_SAVE_FAILED");
            assertThat(failure.at("/receipt/inspection/cleanup/status").asString()).isEqualTo("VERIFIED");
            calls = app.calls();
            assertThat(send(post(target + "/run").content(body), 200).get("status").asString()).isEqualTo("RUNNING");
            error(post(target + "/run").content(practiceBody(read(notebook))), "REGRESSION_CHANGED");
        } finally {
            jdbc.execute("ALTER TABLE regression_run DROP CONSTRAINT test_refuse_practice");
            regressions.recover();
        }
        var result = read(target + "/runs").get(0);
        assertThat(result.get("status").asString()).isEqualTo("BLOCKED");
        assertThat(result.get("reason").asString()).contains("practice-" + result.get("runId").asString());
        assertThat(app.calls()).isEqualTo(calls);
        jdbc.update("UPDATE regression_run SET receipt = JSON_SET(receipt, '$.check', 'private-details') WHERE project_id = ?", project);
        assertThat(send(get(notebook), 500).get("code").asString()).isEqualTo("REGRESSION_RECEIPT_INVALID");
        assertThat(read(root + "/review/score").get("status").asString()).isNotBlank();
    }

    @Test
    void onlyExplicitModeIsAcceptedAndArchivedHistoryCannotBeReadAcrossProjects() throws Exception {
        String path = ready(10);
        String id = latest("READY").get("deliveryRunId").asString();
        String delivery = path + "/deliver";
        String input = "{\"runId\":\"" + id + "\",";
        int before = app.calls();
        for (String extra : List.of("\"status\":\"PASSED\"", "\"mode\":null", "\"mode\":1", "\"mode\":\"auto\"",
                "\"mode\":\"DEMO\",\"mode\":\"LIVE\"", "\"runId\":\"" + id + "\"")) {
            send(post(delivery).content(input + extra + "}"), 400);
        }
        send(post(delivery).content(receipt(id) + "{}"), 400);
        send(post(delivery + "?mode=LIVE").content(receipt(id)), 400);
        error(post(delivery).content(input + "\"mode\":\"LIVE\"}"), "LIVE_DELIVERY_DISABLED");
        send(get(path + "/deliveries?limit=0"), 400);
        send(get(path + "/deliveries?before=-1"), 400);
        send(get(path + "/deliveries?limit=31"), 400);
        assertThat(read(path + "/deliveries").isEmpty()).isTrue();
        assertThat(app.calls()).isEqualTo(before);
        var ok = send(post(delivery).content(input + "\"mode\":\"DEMO\"}"), 200);
        assertThat(ok.at("/lastDelivery/feedback/source").asString()).isEqualTo("DEMO");
        long other = projects.create(new CreateProjectRequest("其他门店", "study-room")).getId();
        send(get("/api/v1/projects/" + other + "/client-tasks/" + ok.get("id").asLong() + "/deliveries"), 404);
    }

    @Test
    void inFlightCheckBlocksOtherRunsDoesNotHoldProjectLockAndPreservesCleanupIfMappingChanges() throws Exception {
        String path = ready(10);
        var learner = learner(10, 10);
        var gate = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var posts = new AtomicInteger();
        app.handle(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/reservations") && posts.incrementAndGet() == 1) {
                gate.countDown();
                try {
                    if (!release.await(4, TimeUnit.SECONDS)) {
                        throw new IOException("未及时放行");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException(ex);
                }
            }
            proxy(exchange, learner).send(exchange);
        });
        String body = receipt(latest("READY").get("deliveryRunId").asString());
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = pool.submit(() -> send(post(path + "/deliver").content(body), 200));
            try {
                assertThat(gate.await(5, TimeUnit.SECONDS)).isTrue();
                latest("REVIEWING");
                error(request(), "DELIVERY_IN_PROGRESS");
                map(3, List.of("LAST_BOOKABLE_DAY"));
            } finally {
                release.countDown();
            }
            var end = pending.get();
            assertThat(end).isEqualTo(latest("MAPPING"));
            assertThat(end.at("/lastDelivery/status").asString()).isEqualTo("BLOCKED");
            assertThat(end.at("/lastDelivery/feedback/focus").asString()).isEqualTo("STALE");
            assertThat(end.at("/lastDelivery/inspection/cleanup/status").asString()).isEqualTo("VERIFIED");
            assertThat(posts.get()).isEqualTo(3);
        }
    }
}
