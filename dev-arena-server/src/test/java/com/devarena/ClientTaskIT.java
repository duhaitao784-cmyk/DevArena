package com.devarena;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;

import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

class ClientTaskIT extends StudyRoomRunTestSupport {

    private String root;
    private String tasks;
    private String changes;
    private long requirement;

    @BeforeEach
    void paths() {
        root = "/api/v1/projects/" + project;
        tasks = root + "/client-tasks";
        changes = root + "/change-requests";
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
            assertThat(done.get("deliveryRunId")).isEqualTo(again.get("runId"));
            assertThat(send(post(deliver).content(body), 200)).isEqualTo(done);
            assertThat(list().valueStream().filter(row -> row.get("id").asLong() == id).findFirst()).contains(done);
        }
        execute();
        assertThat(list().size()).isEqualTo(3);
        assertThat(list().valueStream().allMatch(row -> "DELIVERED".equals(row.get("stage").asString()))).isTrue();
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

    // 只替换参考应用固定为 7 天的窗口边界，其余业务和清理仍真实执行。
    private void implement(int days) {
        app.handle(exchange -> {
            var reply = forward(exchange);
            var uri = exchange.getRequestURI();
            String query = uri.getQuery();
            if (uri.getPath().endsWith("/available") && days == 10
                    && query.matches(".*date=2030-06-(09|10|11).*")) {
                String date = query.substring(query.indexOf("date=") + 5, query.indexOf("date=") + 15);
                reply = new Reply(200, """
                        {"projectId":%d,"date":"%s","startTime":"09:00","endTime":"10:00","availableSeatIds":[]}
                        """.formatted(project, date));
            } else if (uri.getPath().endsWith("/available") && days == 3
                    && (query.contains("date=2030-06-05") || query.contains("date=2030-06-08"))) {
                reply = new Reply(422, "{\"code\":\"OUTSIDE_BOOKING_WINDOW\"}");
            }
            reply.send(exchange);
        });
    }
}
