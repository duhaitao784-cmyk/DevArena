package com.devarena;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
@ActiveProfiles({"demo", "mysql"})
@AutoConfigureMockMvc
class RequirementReviewIT extends MySqlIntegrationTestSupport {

    private static final String CHAT = "/api/v1/chat";
    private static final String QUESTION = "最多可以提前几天预约？";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate jdbc;

    private String project;
    private String list;
    private String item;
    private String sessionId;
    private JsonNode draft;

    @BeforeEach
    void interviewAndExtract() throws Exception {
        var chat = send(post(CHAT), Map.of("scenarioId", "study-room", "message", QUESTION), 200);
        project = "/api/v1/projects/" + chat.get("projectId").asLong();
        sessionId = chat.get("sessionId").asString();
        list = project + "/requirements";
        draft = extract().at("/created/0");
        assertThat(draft.get("status").asString()).isEqualTo("DRAFT");
        item = list + "/" + draft.get("id").asLong();
    }

    @Test
    void editAndConfirmPreserveEvidenceAndReturnTheExactCommittedSnapshots() throws Exception {
        String messages = project + "/conversations/" + sessionId + "/messages";
        var interview = read(messages);
        var edited = send(patch(item), Map.of("version", 1, "title", "  顾客可预约的日期  ",
                "description", "  允许预约今天至第 7 天，含首尾两天。 ", "kind", "FEATURE",
                "reason", "  按顾客操作整理  "), 200);
        assertThat(edited.get("title").asString()).isEqualTo("顾客可预约的日期");
        assertThat(edited.get("description").asString()).isEqualTo("允许预约今天至第 7 天，含首尾两天。");
        assertThat(edited.get("kind").asString()).isEqualTo("FEATURE");
        assertThat(edited.get("status").asString()).isEqualTo("DRAFT");
        assertThat(edited.get("version").asInt()).isEqualTo(2);

        var confirmed = send(post(item + "/confirm"), Map.of("version", 2), 200);
        assertThat(confirmed.get("status").asString()).isEqualTo("CONFIRMED");
        assertThat(confirmed.get("version").asInt()).isEqualTo(3);
        assertThat(confirmed.get("title")).isEqualTo(edited.get("title"));
        for (String field : List.of("id", "projectId", "sourceMessageId", "sourceSessionId", "sourceSequenceNo",
                "sourceQuote", "createdAt")) {
            assertThat(confirmed.get(field)).as(field).isEqualTo(draft.get(field));
        }
        assertThat(read(item)).isEqualTo(confirmed);
        assertThat(read(list + "?status=DRAFT").size()).isZero();
        assertThat(read(list + "?status=CONFIRMED").get(0)).isEqualTo(confirmed);
        assertThat(read(messages)).isEqualTo(interview);

        var changes = read(item + "/changes");
        assertThat(changes.size()).isEqualTo(3);
        checkChange(changes.get(0), "CONFIRMED", confirmed);
        checkChange(changes.get(1), "UPDATED", edited);
        checkChange(changes.get(2), "CREATED", draft);
        assertThat(changes.at("/1/reason").asString()).isEqualTo("按顾客操作整理");
        var page = read(item + "/changes?offset=1&limit=1");
        assertThat(page.size()).isOne();
        assertThat(page.get(0)).isEqualTo(changes.get(1));
        assertThat(read(item + "/changes?offset=3").size()).isZero();
    }

    @Test
    void rejectionSurvivesRepeatedExtractionAndReopeningPreservesTheDecision() throws Exception {
        var rejected = send(post(item + "/reject"), Map.of("version", 1, "reason", "  需向甲方再次核对 "), 200);
        assertThat(rejected.get("status").asString()).isEqualTo("REJECTED");
        assertThat(read(list + "?status=REJECTED").get(0)).isEqualTo(rejected);
        send(post(CHAT), Map.of("sessionId", sessionId, "message", QUESTION), 200);
        var repeated = extract();
        assertThat(repeated.get("duplicateCount").asInt()).isOne();
        assertThat(repeated.get("createdCount").asInt()).isZero();
        assertThat(read(item)).isEqualTo(rejected);

        var reopened = send(post(item + "/reopen"), Map.of("version", 2, "reason", "已有补充说明"), 200);
        assertThat(reopened.get("status").asString()).isEqualTo("DRAFT");
        assertThat(reopened.get("version").asInt()).isEqualTo(3);
        var edited = send(patch(item), Map.of("version", 3, "title", "按当地日期确定预约范围"), 200);
        assertThat(edited.get("description")).isEqualTo(draft.get("description"));
        assertThat(edited.get("kind")).isEqualTo(draft.get("kind"));
        var confirmed = send(post(item + "/confirm"), Map.of("version", 4, "reason", "已核对原文"), 200);
        assertThat(confirmed.get("version").asInt()).isEqualTo(5);
        var changes = read(item + "/changes");
        checkChange(changes.get(2), "REOPENED", reopened);
        checkChange(changes.get(3), "REJECTED", rejected);
        assertThat(changes.at("/0/reason").asString()).isEqualTo("已核对原文");
        assertThat(changes.at("/2/reason").asString()).isEqualTo("已有补充说明");
        assertThat(changes.at("/3/reason").asString()).isEqualTo("需向甲方再次核对");
    }

    @Test
    void onlyDraftsCanBeEditedAndReviewedAndOnlyDecidedItemsCanReopen() throws Exception {
        var request = Map.of("version", 1, "reason", "更正");
        conflict(post(item + "/reopen"), request, "REQUIREMENT_STATUS_CONFLICT");
        for (var action : List.of("/confirm", "/reject")) {
            var decided = send(post(item + action), request, 200);
            int version = decided.get("version").asInt();
            var next = Map.of("version", version, "reason", "更正");
            conflict(patch(item), Map.of("version", version, "kind", "FEATURE"), "REQUIREMENT_STATUS_CONFLICT");
            conflict(post(item + "/confirm"), next, "REQUIREMENT_STATUS_CONFLICT");
            conflict(post(item + "/reject"), next, "REQUIREMENT_STATUS_CONFLICT");
            send(post(item + "/reopen"), Map.of("version", version, "reason", "  "), 400);
            assertThat(read(item)).isEqualTo(decided);
            var reopened = send(post(item + "/reopen"), next, 200);
            request = Map.of("version", reopened.get("version").asInt(), "reason", "更正");
        }
        assertThat(read(item + "/changes").size()).isEqualTo(5);
    }

    @Test
    void staleDecisionsNeverApproveAnUnseenEditOrReplaceANewerVersion() throws Exception {
        var edited = send(patch(item), Map.of("version", 1, "description", "每天按门店当地日期计算。"), 200);
        conflict(patch(item), Map.of("version", 1, "title", "覆盖它"), "REQUIREMENT_VERSION_CONFLICT");
        for (var action : List.of("/confirm", "/reject", "/reopen")) {
            conflict(post(item + action), Map.of("version", 1, "reason", "旧页面"), "REQUIREMENT_VERSION_CONFLICT");
        }
        assertThat(read(item)).isEqualTo(edited);
        assertThat(read(item + "/changes").size()).isEqualTo(2);
    }

    @Test
    void invalidVersionsReasonsAndDraftContentNeverProduceAnAuditEntry() throws Exception {
        for (var version : List.of(0, -1, "1", true, 1.1, 2147483648L)) {
            send(post(item + "/confirm"), Map.of("version", version), 400);
            send(patch(item), Map.of("version", version, "title", "修改标题"), 400);
        }
        var missing = send(post(item + "/confirm"), Map.of(), 400);
        assertThat(missing.get("message").asString()).isEqualTo("请提供当前需求版本");
        mvc.perform(post(item + "/confirm").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":2,\"version\":1}")).andExpect(status().isBadRequest());
        send(patch(item), Map.of("title", "缺少版本"), 400);
        send(post(item + "/reject"), Map.of("version", 1), 400);
        var longReason = send(post(item + "/reject"), Map.of("version", 1, "reason", "长".repeat(501)), 400);
        assertThat(longReason.get("message").asString()).isEqualTo("原因不能超过 500 个字符");
        for (var reason : List.of("\t ", true)) {
            send(post(item + "/reject"), Map.of("version", 1, "reason", reason), 400);
        }
        for (var input : List.of(Map.of("version", 1), Map.of("version", 1, "title", "   "),
                Map.of("version", 1, "title", " " + draft.get("title").asString() + " "),
                Map.of("version", 1, "description", "\t"), Map.of("version", 1, "title", "a".repeat(201)),
                Map.of("version", 1, "description", "a".repeat(1001)), Map.of("version", 1, "title", 7),
                Map.of("version", 1, "kind", 0), Map.of("version", 1, "kind", "0"),
                Map.of("version", 1, "kind", "MISSING"), Map.of("version", 1, "reason", "只有理由"))) {
            send(patch(item), input, 400);
        }
        for (String field : List.of("sourceMessageId", "sourceSessionId", "sourceQuote", "projectId", "status")) {
            send(patch(item), Map.of("version", 1, "title", "新标题", field, "伪造"), 400);
        }
        send(post(item + "/confirm"), Map.of("version", 1, "title", "确认时偷换内容"), 400);
        for (String params : List.of("?offset=-1", "?limit=101", "?limit=0")) {
            mvc.perform(get(item + "/changes" + params)).andExpect(status().isBadRequest());
        }
        assertThat(read(item)).isEqualTo(draft);
        assertThat(read(item + "/changes").size()).isOne();
    }

    @Test
    void projectScopeAndReadOnlyProjectsAlsoApplyToHistoryAndReviews() throws Exception {
        var other = send(post(CHAT), Map.of("message", QUESTION), 200);
        String foreign = "/api/v1/projects/" + other.get("projectId").asLong()
                + "/requirements/" + draft.get("id").asLong();
        mvc.perform(get(foreign + "/changes")).andExpect(status().isNotFound());
        var title = Map.of("version", 1, "title", "新标题");
        var confirm = Map.of("version", 1);
        assertThat(send(patch(foreign), title, 404).get("code").asString()).isEqualTo("REQUIREMENT_NOT_FOUND");
        assertThat(send(post(foreign + "/confirm"), confirm, 404).get("code").asString())
                .isEqualTo("REQUIREMENT_NOT_FOUND");
        send(patch(project), Map.of("status", "ARCHIVED"), 200);
        conflict(patch(item), title, "PROJECT_ARCHIVED");
        conflict(post(item + "/confirm"), confirm, "PROJECT_ARCHIVED");
        checkChange(read(item + "/changes").get(0), "CREATED", draft);
        send(patch(project), Map.of("status", "ACTIVE"), 200);
        jdbc.update("UPDATE project SET scenario_revision = scenario_revision + 1 WHERE id = ?",
                draft.get("projectId").asLong());
        conflict(post(item + "/confirm"), confirm, "PROJECT_SCENARIO_UNAVAILABLE");
        assertThat(read(item)).isEqualTo(draft);
        assertThat(read(item + "/changes").size()).isOne();
    }

    @Test
    void concurrentConfirmAndRejectProduceExactlyOneNewVersion() throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var confirm = pool.submit(() -> race(barrier, "/confirm"));
            var reject = pool.submit(() -> race(barrier, "/reject"));
            var results = List.of(confirm.get(10, TimeUnit.SECONDS), reject.get(10, TimeUnit.SECONDS));
            var current = read(item);
            assertThat(results).contains(current);
            assertThat(results).anyMatch(result ->
                    "REQUIREMENT_VERSION_CONFLICT".equals(result.path("code").asString("")));
            assertThat(current.get("version").asInt()).isEqualTo(2);
            var changes = read(item + "/changes");
            assertThat(changes.size()).isEqualTo(2);
            checkChange(changes.get(0), current.get("status").asString(), current);
        }
    }

    @Test
    void failedSnapshotInsertRollsBackTheUpdatedRequirement() throws Exception {
        // 仅在隔离库中占用下一版本，迫使快照写入触发唯一键冲突。
        jdbc.update("""
                INSERT INTO requirement_change (requirement_id, version, change_type, snapshot)
                VALUES (?, 2, 'UPDATED', JSON_OBJECT('version', 2))
                """, draft.get("id").asLong());
        var history = read(item + "/changes");
        var failure = send(patch(item), Map.of("version", 1, "title", "不能提交的版本"), 503);
        assertThat(failure.get("code").asString()).isEqualTo("DATABASE_UNAVAILABLE");
        assertThat(failure.toString()).doesNotContain("INSERT", "不能提交", "requirement_change");
        assertThat(read(item)).isEqualTo(draft);
        assertThat(read(item + "/changes")).isEqualTo(history);
    }

    private JsonNode race(CyclicBarrier barrier, String action) throws Exception {
        var body = json.writeValueAsBytes(Map.of("version", 1, "reason", "同时审核"));
        barrier.await(5, TimeUnit.SECONDS);
        var response = mvc.perform(post(item + action).contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn().getResponse();
        assertThat(response.getStatus()).isIn(200, 409);
        return json.readTree(response.getContentAsByteArray());
    }

    private void checkChange(JsonNode change, String type, JsonNode snapshot) {
        assertThat(change.get("changeType").asString()).isEqualTo(type);
        assertThat(change.get("version")).isEqualTo(snapshot.get("version"));
        assertThat(change.get("snapshot")).isEqualTo(snapshot);
        assertThat(Instant.parse(change.get("createdAt").asString()))
                .isAfterOrEqualTo(Instant.parse(snapshot.get("updatedAt").asString()));
    }

    private JsonNode extract() throws Exception {
        return send(post(list + "/extract"), Map.of("sessionId", sessionId), 200);
    }

    private void conflict(MockHttpServletRequestBuilder request, Object body, String code) throws Exception {
        assertThat(send(request, body, 409).get("code").asString()).isEqualTo(code);
    }

    private JsonNode send(MockHttpServletRequestBuilder request, Object body, int expected) throws Exception {
        var response = mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)))
                .andExpect(status().is(expected)).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    private JsonNode read(String path) throws Exception {
        var response = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }
}
