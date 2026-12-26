package com.devarena;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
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
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
@ActiveProfiles({"demo", "mysql"})
@AutoConfigureMockMvc
class ChangeRequestIT extends MySqlIntegrationTestSupport {

    private static final String CHAT = "/api/v1/chat";
    private static final String QUESTION = "顾客需要提前多久取消预约？这个时间能商量吗？";
    private static final String PROPOSED = "允许顾客在预约开始前至少 20 分钟取消，含恰好 20 分钟。";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate jdbc;

    private long projectId;
    private long id;
    private String project;
    private String item;
    private String requests;
    private JsonNode draft;

    @BeforeEach
    void createDraft() throws Exception {
        var chat = send(post(CHAT), Map.of("scenarioId", "study-room", "message", QUESTION), 200);
        projectId = chat.get("projectId").asLong();
        project = "/api/v1/projects/" + projectId;
        requests = project + "/change-requests";
        draft = send(post(project + "/requirements/extract"),
                Map.of("sessionId", chat.get("sessionId").asString()), 200).at("/created/0");
        id = draft.get("id").asLong();
        item = project + "/requirements/" + id;
    }

    @Test
    void approvedContentBecomesEffectiveOnceAndVersionDiffRemainsTraceable() throws Exception {
        var original = confirm();
        var before = read(item + "/changes/2");
        var body = proposal();
        body.put("kind", "CONSTRAINT");
        body.put("reason", "  试点门店协商了取消规则  ");
        var pending = send(post(requests), body, 201);
        String path = path(pending);
        assertThat(pending.get("status").asString()).isEqualTo("PENDING");
        assertThat(pending.get("baseVersion").asInt()).isEqualTo(2);
        assertThat(pending.get("appliedVersion").isNull()).isTrue();
        assertThat(pending.get("decidedAt").isNull()).isTrue();
        assertThat(pending.at("/before/description")).isEqualTo(original.get("description"));
        assertThat(pending.at("/proposed/description").asString()).isEqualTo(PROPOSED);
        assertThat(pending.at("/proposed/title")).isEqualTo(original.get("title"));
        assertThat(pending.get("reason").asString()).isEqualTo("试点门店协商了取消规则");
        assertThat(pending.get("impact").asString()).isEqualTo(body.get("impact"));
        assertThat(read(path)).isEqualTo(pending);
        assertThat(read(requests + "?requirementId=" + id + "&status=PENDING").get(0)).isEqualTo(pending);
        assertThat(read(item)).isEqualTo(original);
        assertThat(read(item + "/changes").size()).isEqualTo(2);

        var approved = send(post(path + "/approve"), Map.of("version", 2, "reason", "  双方同意  "), 200);
        assertThat(approved.get("status").asString()).isEqualTo("APPROVED");
        assertThat(approved.get("decisionReason").asString()).isEqualTo("双方同意");
        assertThat(approved.get("appliedVersion").asInt()).isEqualTo(3);
        assertThat(Instant.parse(approved.get("decidedAt").asString()))
                .isAfterOrEqualTo(Instant.parse(approved.get("createdAt").asString()));
        var updated = read(item);
        assertThat(updated.get("description").asString()).isEqualTo(PROPOSED);
        assertThat(updated.get("kind").asString()).isEqualTo("CONSTRAINT");
        assertThat(updated.get("status").asString()).isEqualTo("CONFIRMED");
        assertThat(updated.get("version").asInt()).isEqualTo(3);
        for (var field : List.of("sourceQuote", "sourceMessageId", "sourceSessionId", "sourceSequenceNo", "createdAt")) {
            assertThat(updated.get(field)).as(field).isEqualTo(original.get(field));
        }
        var history = read(item + "/changes");
        assertThat(history.size()).isEqualTo(3);
        assertThat(history.get(0)).isEqualTo(read(item + "/changes/3"));
        assertThat(history.at("/0/snapshot")).isEqualTo(updated);
        assertThat(history.at("/0/changeRequestId")).isEqualTo(pending.get("id"));
        assertThat(history.at("/0/reason")).isEqualTo(pending.get("reason"));
        assertThat(history.get(1)).isEqualTo(before);
        assertThat(before.has("changeRequestId")).isFalse();
        assertThat(history.at("/2/snapshot")).isEqualTo(draft);
        var diff = read(item + "/changes/compare?fromVersion=2&toVersion=3");
        assertThat(diff.get("differences").size()).isEqualTo(2);
        assertThat(diff.at("/differences/0/field").asString()).isEqualTo("description");
        assertThat(diff.at("/differences/0/before")).isEqualTo(original.get("description"));
        assertThat(diff.at("/differences/0/after")).isEqualTo(updated.get("description"));
        assertThat(diff.at("/differences/1/field").asString()).isEqualTo("kind");
        assertThat(read(item + "/changes/compare?fromVersion=1&toVersion=3")
                .at("/differences/2/field").asString()).isEqualTo("status");

        var second = send(post(requests), Map.of("requirementId", id, "version", 3, "title", "试点取消时限",
                "reason", "明确适用门店", "impact", "更新门店用语"), 201);
        send(post(path(second) + "/approve"), Map.of("version", 3), 200);
        assertThat(read(path)).isEqualTo(approved);
        assertThat(read(requests + "?status=APPROVED&offset=1&limit=1").get(0)).isEqualTo(approved);
        assertThat(read(item + "/changes/compare?fromVersion=3&toVersion=4")
                .at("/differences/0/field").asString()).isEqualTo("title");
    }

    @Test
    void rejectKeepsOriginalAndFreesThePendingSlot() throws Exception {
        var original = confirm();
        var first = send(post(requests), proposal(), 201);
        var path = path(first);
        conflict(post(requests), proposal(), "CHANGE_REQUEST_PENDING");
        conflict(post(item + "/reopen"), Map.of("version", 2, "reason", "重新编辑"), "CHANGE_REQUEST_PENDING");
        conflict(post(path + "/approve"), Map.of("version", 1), "REQUIREMENT_VERSION_CONFLICT");
        send(post(path + "/reject"), Map.of("version", 2, "reason", "   "), 400);
        send(post(path + "/approve"), Map.of("version", 2, "title", "不能夹带新修改"), 400);
        assertThat(read(path)).isEqualTo(first);
        var rejected = send(post(path + "/reject"), Map.of("version", 2, "reason", "暂缓实施"), 200);
        assertThat(rejected.get("status").asString()).isEqualTo("REJECTED");
        assertThat(rejected.get("decisionReason").asString()).isEqualTo("暂缓实施");
        assertThat(rejected.get("appliedVersion").isNull()).isTrue();
        assertThat(read(item)).isEqualTo(original);
        assertThat(read(item + "/changes").size()).isEqualTo(2);
        assertThat(read(requests + "?status=PENDING").size()).isZero();
        var next = send(post(requests), proposal(), 201);
        assertThat(next.get("id")).isNotEqualTo(first.get("id"));
        conflict(post(path + "/approve"), Map.of("version", 2), "CHANGE_REQUEST_DECIDED");
        conflict(post(path + "/reject"), Map.of("version", 2, "reason", "重复"), "CHANGE_REQUEST_DECIDED");
        assertThat(read(requests + "?status=REJECTED").get(0)).isEqualTo(rejected);
        send(post(path(next) + "/reject"), Map.of("version", 2, "reason", "同样原因"), 200);
        send(post(item + "/reopen"), Map.of("version", 2, "reason", "改正笔误"), 200);
        assertThat(read(path)).isEqualTo(rejected);
    }

    @Test
    void onlyConfirmedCurrentVersionsCanBeProposedAndNoopOrForgedFieldsFail() throws Exception {
        var body = proposal();
        body.put("version", 1);
        conflict(post(requests), body, "REQUIREMENT_STATUS_CONFLICT");
        confirm();
        conflict(post(requests), body, "REQUIREMENT_VERSION_CONFLICT");
        for (var field : List.of("version", "requirementId", "description", "reason", "impact")) {
            var invalid = proposal();
            invalid.remove(field);
            send(post(requests), invalid, 400);
        }
        for (var invalid : List.of(Map.of("impact", "  "), Map.of("reason", " ".repeat(2)),
                Map.of("impact", "字".repeat(1001)), Map.of("reason", "字".repeat(501)),
                Map.of("title", "字".repeat(201)), Map.of("description", "字".repeat(1001)),
                Map.of("title", " "), Map.of("description", " " + draft.get("description").asString() + " "),
                Map.of("kind", 0), Map.of("kind", "0"), Map.of("version", "2"), Map.of("version", 2.9),
                Map.of("status", "APPROVED"), Map.of("appliedVersion", 3), Map.of("projectId", 1))) {
            var candidate = proposal();
            candidate.putAll(invalid);
            send(post(requests), candidate, 400);
        }
        for (var query : List.of("?status=BAD", "?limit=0", "?limit=101", "?offset=-1", "?requirementId=0", "/0")) {
            mvc.perform(get(requests + query)).andExpect(status().isBadRequest());
        }
        for (var query : List.of("?fromVersion=2&toVersion=1", "?fromVersion=1&toVersion=1",
                "?fromVersion=0&toVersion=1", "?fromVersion=1")) {
            mvc.perform(get(item + "/changes/compare" + query)).andExpect(status().isBadRequest());
        }
        mvc.perform(get(item + "/changes/3")).andExpect(status().isNotFound());
        mvc.perform(get(item + "/changes/compare?fromVersion=1&toVersion=3")).andExpect(status().isNotFound());
        assertThat(read(requests).size()).isZero();
        assertThat(read(item + "/changes").size()).isEqualTo(2);
    }

    @Test
    void evidenceMustMatchAnAssistantAnswerFromTheSameProjectAndDoesNotReplaceOriginalQuote() throws Exception {
        var original = confirm();
        var chat = send(post(CHAT), Map.of("projectId", projectId, "message", QUESTION), 200);
        var messages = messages(chat);
        var other = send(post(CHAT), Map.of("scenarioId", "study-room", "message", QUESTION), 200);
        var otherMessages = messages(other);
        long answerId = messages.get(1).get("id").asLong();
        String quote = "具体时长能商量。";
        for (var fields : List.of(Map.of("sourceQuote", quote), Map.of("sourceMessageId", answerId),
                Map.of("sourceMessageId", answerId, "sourceQuote", "预约可以随时取消。"),
                Map.of("sourceMessageId", messages.get(0).get("id").asLong(), "sourceQuote", QUESTION),
                Map.of("sourceMessageId", otherMessages.get(1).get("id").asLong(), "sourceQuote", quote))) {
            var body = proposal();
            body.putAll(fields);
            send(post(requests), body, 400);
        }
        var body = proposal();
        body.put("sourceMessageId", answerId);
        body.put("sourceQuote", quote);
        var pending = send(post(requests), body, 201);
        var approved = send(post(path(pending) + "/approve"), Map.of("version", 2), 200);
        assertThat(approved.get("sourceMessageId").asLong()).isEqualTo(answerId);
        assertThat(approved.get("sourceQuote").asString()).isEqualTo(quote);
        assertThat(approved.get("sourceSequenceNo").asInt()).isEqualTo(2);
        assertThat(approved.get("sourceSessionId")).isEqualTo(chat.get("sessionId"));
        assertThat(read(item).get("sourceMessageId")).isEqualTo(original.get("sourceMessageId"));
        assertThat(messages(chat)).isEqualTo(messages);
    }

    @Test
    void enforcesProjectIsolationAndKeepsArchivedHistoryReadable() throws Exception {
        confirm();
        var pending = send(post(requests), proposal(), 201);
        var other = send(post(CHAT), Map.of("message", QUESTION), 200);
        String foreign = "/api/v1/projects/" + other.get("projectId").asLong();
        String wrong = foreign + "/change-requests/" + pending.get("id").asLong();
        mvc.perform(get(wrong)).andExpect(status().isNotFound());
        mvc.perform(get(foreign + "/change-requests?requirementId=" + id)).andExpect(status().isNotFound());
        mvc.perform(get(foreign + "/requirements/" + id + "/changes/2")).andExpect(status().isNotFound());
        mvc.perform(get(foreign + "/requirements/" + id + "/changes/compare?fromVersion=1&toVersion=2"))
                .andExpect(status().isNotFound());
        send(post(foreign + "/change-requests"), proposal(), 404);
        assertThat(send(post(wrong + "/approve"), Map.of("version", 2), 404).get("code").asString())
                .isEqualTo("CHANGE_REQUEST_NOT_FOUND");
        send(patch(project), Map.of("status", "ARCHIVED"), 200);
        conflict(post(requests), proposal(), "PROJECT_ARCHIVED");
        conflict(post(path(pending) + "/approve"), Map.of("version", 2), "PROJECT_ARCHIVED");
        conflict(post(path(pending) + "/reject"), Map.of("version", 2, "reason", "归档"), "PROJECT_ARCHIVED");
        assertThat(read(requests).get(0)).isEqualTo(pending);
        assertThat(read(path(pending))).isEqualTo(pending);
        assertThat(read(item + "/changes/2").get("version").asInt()).isEqualTo(2);
        send(patch(project), Map.of("status", "ACTIVE"), 200);
        jdbc.update("UPDATE project SET scenario_revision = scenario_revision + 1 WHERE id = ?", projectId);
        conflict(post(path(pending) + "/approve"), Map.of("version", 2), "PROJECT_SCENARIO_UNAVAILABLE");
        assertThat(read(path(pending))).isEqualTo(pending);
    }

    @Test
    void simultaneousProposalsAndConflictingDecisionsEachHaveOneWinner() throws Exception {
        confirm();
        var attempts = race(requests, requests, proposal(), 201);
        var pending = read(requests).get(0);
        assertThat(attempts).contains(pending);
        assertThat(attempts).anyMatch(row -> "CHANGE_REQUEST_PENDING".equals(row.path("code").asString("")));
        String path = path(pending);
        var decisions = race(path + "/approve", path + "/reject", Map.of("version", 2, "reason", "同时处理"), 200);
        var decided = read(path);
        assertThat(decisions).contains(decided);
        assertThat(decisions).anyMatch(row -> "CHANGE_REQUEST_DECIDED".equals(row.path("code").asString("")));
        int version = "APPROVED".equals(decided.get("status").asString()) ? 3 : 2;
        assertThat(read(item).get("version").asInt()).isEqualTo(version);
        assertThat(read(item + "/changes").size()).isEqualTo(version);
        assertThat(read(requests).size()).isOne();
    }

    @Test
    void failureDuringFinalDecisionRollsBackContentSnapshotAndProjectTime() throws Exception {
        var original = confirm();
        var pending = send(post(requests), proposal(), 201);
        var previous = read(project);
        // 仅隔离库中的本条需求会触发失败，验证最后一条 UPDATE 失败时整个审批都回滚。
        jdbc.execute("ALTER TABLE requirement_change_request ADD CONSTRAINT chk_test_decision "
                + "CHECK (requirement_id <> " + id + " OR status <> 'APPROVED')");
        try {
            var failure = send(post(path(pending) + "/approve"), Map.of("version", 2), 503);
            assertThat(failure.get("code").asString()).isEqualTo("DATABASE_UNAVAILABLE");
            assertThat(failure.toString()).doesNotContain("UPDATE", "chk_test_decision", PROPOSED);
            assertThat(read(path(pending))).isEqualTo(pending);
            assertThat(read(item)).isEqualTo(original);
            assertThat(read(item + "/changes").size()).isEqualTo(2);
            assertThat(read(project)).isEqualTo(previous);
        } finally {
            jdbc.execute("ALTER TABLE requirement_change_request DROP CHECK chk_test_decision");
        }
        send(post(path(pending) + "/approve"), Map.of("version", 2), 200);
        assertThat(read(item).get("version").asInt()).isEqualTo(3);
    }

    @Test
    void mysqlAlsoEnforcesOnePendingRequestPerRequirementAndValidDecisionLinks() throws Exception {
        confirm();
        var pending = send(post(requests), proposal(), 201);
        long requestId = pending.get("id").asLong();
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO requirement_change_request
                    (project_id, requirement_id, base_version, proposed_title, proposed_description, reason, impact)
                VALUES (?, ?, 2, '另一份申请', '修改描述', '理由', '影响')
                """, projectId, id)).isInstanceOf(DuplicateKeyException.class)
                .hasStackTraceContaining("uk_change_request_pending");
        assertThatThrownBy(() -> jdbc.update("""
                UPDATE requirement_change_request SET status = 'APPROVED',
                applied_version = 3, decided_at = CURRENT_TIMESTAMP(3) WHERE id = ?
                """, requestId)).isInstanceOf(DataIntegrityViolationException.class)
                .hasStackTraceContaining("fk_change_request_applied");
        assertThatThrownBy(() -> jdbc.update("""
                UPDATE requirement_change_request SET status = 'REJECTED', decided_at = CURRENT_TIMESTAMP(3)
                WHERE id = ?
                """, requestId)).isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("chk_change_request_decision");
        assertThat(read(path(pending))).isEqualTo(pending);
    }

    @Test
    void inconsistentHistoryCannotBecomeTheBasisOfAChange() throws Exception {
        confirm();
        jdbc.update("UPDATE requirement_change SET snapshot = JSON_OBJECT('version', 2) "
                + "WHERE requirement_id = ? AND version = 2", id);
        conflict(post(requests), proposal(), "REQUIREMENT_HISTORY_INCOMPLETE");
        assertThat(read(requests).size()).isZero();
    }

    @Test
    void documentChangesOnlyWhenTheEffectiveRequirementChanges() throws Exception {
        String title = draft.get("title").asString();
        String description = draft.get("description").asString();
        assertThat(document()).contains("共 0 条").doesNotContain(title, description);
        confirm();
        String initial = document();
        assertThat(initial).contains("共 1 条", "需求版本 2", title, description, "可协商偏好");
        var rejected = send(post(requests), proposal(), 201);
        assertThat(document()).isEqualTo(initial);
        send(post(path(rejected) + "/reject"), Map.of("version", 2, "reason", "仅内部可见"), 200);
        assertThat(document()).isEqualTo(initial);
        var accepted = send(post(requests), proposal(), 201);
        send(post(path(accepted) + "/approve"), Map.of("version", 2), 200);
        String updated = document();
        assertThat(updated).contains("需求版本 3", PROPOSED, "变更申请 " + accepted.get("id").asLong())
                .doesNotContain(description, "仅内部可见", accepted.get("impact").asString(), "PENDING");
        send(patch(project), Map.of("status", "ARCHIVED"), 200);
        assertThat(document()).isEqualTo(updated);
    }

    @Test
    void documentCoversMoreThanOnePageWithoutIncludingOtherProjectsOrRejectedItems() throws Exception {
        send(post(item + "/reject"), Map.of("version", 1, "reason", "暂缓"), 200);
        var other = send(post(CHAT), Map.of("message", QUESTION), 200);
        String insert = "INSERT INTO requirement (project_id, title, description, status) "
                + "VALUES (?, ?, '历史需求正文', 'CONFIRMED')";
        jdbc.update(insert, other.get("projectId").asLong(), "其他项目的需求");
        var rows = new ArrayList<Object[]>();
        for (int i = 1; i <= 101; i++) {
            rows.add(new Object[]{projectId, "需求条目 " + i});
        }
        jdbc.batchUpdate(insert, rows);
        String text = document();
        assertThat(text).contains("共 101 条", "需求条目 101", "未分类")
                .doesNotContain("其他项目的需求", draft.get("title").asString());
        assertThat(text.lines().filter(line -> line.startsWith("## REQ-")).count()).isEqualTo(101);
    }

    private String document() throws Exception {
        var result = mvc.perform(get(project + "/requirements/document")).andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(result.getContentType()).startsWith("text/markdown");
        assertThat(result.getHeader(HttpHeaders.CONTENT_DISPOSITION))
                .contains("attachment", "project-" + projectId + "-requirements.md");
        return new String(result.getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    private List<JsonNode> race(String left, String right, Object body, int success) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = pool.submit(() -> attempt(barrier, left, body, success));
            var b = pool.submit(() -> attempt(barrier, right, body, success));
            return List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        }
    }

    private JsonNode attempt(CyclicBarrier barrier, String path, Object body, int success) throws Exception {
        barrier.await(5, TimeUnit.SECONDS);
        var result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)))
                .andReturn().getResponse();
        assertThat(result.getStatus()).isIn(success, 409);
        return json.readTree(result.getContentAsByteArray());
    }

    private JsonNode confirm() throws Exception {
        return send(post(item + "/confirm"), Map.of("version", 1), 200);
    }

    private Map<String, Object> proposal() {
        return new HashMap<>(Map.of("requirementId", id, "version", 2, "description", PROPOSED,
                "reason", "试点门店希望缩短提前取消时限", "impact", "更新前端提示和取消接口的时间边界测试"));
    }

    private String path(JsonNode request) {
        return requests + "/" + request.get("id").asLong();
    }

    private JsonNode messages(JsonNode chat) throws Exception {
        return read("/api/v1/projects/" + chat.get("projectId").asLong()
                + "/conversations/" + chat.get("sessionId").asString() + "/messages");
    }

    private void conflict(MockHttpServletRequestBuilder request, Object body, String code) throws Exception {
        assertThat(send(request, body, 409).get("code").asString()).isEqualTo(code);
    }

    private JsonNode read(String path) throws Exception {
        var result = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(result.getContentAsByteArray());
    }

    private JsonNode send(MockHttpServletRequestBuilder request, Object body, int expected) throws Exception {
        var result = mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)))
                .andExpect(status().is(expected)).andReturn().getResponse();
        return json.readTree(result.getContentAsByteArray());
    }
}
