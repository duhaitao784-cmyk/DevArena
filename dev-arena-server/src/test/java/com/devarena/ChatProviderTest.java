package com.devarena;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.devarena.agent.requirement.RequirementQuestionAnswerer;
import com.devarena.agent.requirement.RequirementAnalystAgent;
import com.devarena.evaluation.EvaluationReport;
import com.devarena.execution.ExecutionMonitor;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionTrace;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.mapper.RequirementLookupMapper;
import com.devarena.requirement.model.RequirementSource;
import com.devarena.tool.core.ToolRegistry;
import com.devarena.tool.requirement.RequirementTools;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 两个适配器都要覆盖工具的实际 HTTP 协议和上游错误脱敏。 */
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(locations = "classpath:execution-defaults.properties",
        properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room",
                "devarena.evaluation.allow-live=true"})
abstract class ChatProviderTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    abstract MockChatProvider provider();

    @Test
    void configuredProviderRequiresExplicitLiveModeAndOneCase(@Autowired ChatModel model) throws Exception {
        int before = provider().requestCount();
        mvc.perform(post("/api/v1/evaluations/run").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"caseId\":\"room-hours\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.provider").value("demo"))
                .andExpect(jsonPath("$.passed").value(1));
        mvc.perform(post("/api/v1/evaluations/run").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"LIVE\",\"scenarioId\":\"tea-shop\"}"))
                .andExpect(status().isBadRequest());
        assertThat(provider().requestCount()).isEqualTo(before);
        var report = live("room-seats");
        assertThat(report.provider()).isEqualTo(model instanceof DeepSeekChatModel ? "deepseek" : "openai");
        assertThat(report.passed()).isOne();
        assertThat(report.reportedCalls()).isOne();
        assertThat(report.totalTokens()).isEqualTo(19);
        assertThat(provider().requestCount()).isEqualTo(before + 1);
        assertThat(provider().lastRequest().path("stream").asBoolean()).isTrue();
        assertThat(provider().lastRequest().path("messages").size()).isEqualTo(2);
    }

    @Test
    void onlyOneLiveEvaluationCanRunAndUsageOverrunsAreRecorded() throws Exception {
        var inProgress = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        provider().respondUsing(request -> {
            inProgress.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return new MockChatProvider.Completion("private-reply", 32768, 5, "stop");
        });
        int before = provider().requestCount();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> live("room-hours"));
            try {
                assertThat(inProgress.await(5, TimeUnit.SECONDS)).isTrue();
                mvc.perform(post("/api/v1/evaluations/run").contentType(MediaType.APPLICATION_JSON)
                                .content("{\"mode\":\"LIVE\",\"caseId\":\"tea-wait\"}"))
                        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LIVE_EVALUATION_BUSY"));
            } finally {
                release.countDown();
            }
            var report = first.get(10, TimeUnit.SECONDS);
            assertThat(report.failed()).isOne();
            assertThat(report.totalTokens()).isEqualTo(32773);
            assertThat(report.results().getFirst().errorCode()).isEqualTo("TOKEN_BUDGET_EXCEEDED");
            assertThat(report.results().getFirst().checks()).filteredOn(check -> !check.passed())
                    .extracting(EvaluationReport.Check::code).contains("REPORTED_TOKENS");
            assertThat(provider().requestCount()).isEqualTo(before + 1);
        } finally {
            provider().replyWith("现在靠手写登记。");
        }
    }

    @Test
    void gradesActualToolChoiceAndReferencesEvenWhenTheAnswerLooksRight() throws Exception {
        for (String name : List.of("listConfirmedRequirements", "searchRequirements")) {
            provider().respondUsing(request -> {
                if (request.path("messages").size() == 2) {
                    return List.of(Map.of("id", "call-1", "type", "function", "function",
                            Map.of("name", name, "arguments", "{}")));
                }
                int id = name.equals("searchRequirements") ? 22 : 21;
                return """
                        {"answer":"希望 10 分钟内取餐，高峰期提前告知。","sources":[{"id":%d,"version":1}]}
                        """.formatted(id);
            });
            try {
                var report = live("ask-confirmed");
                var row = report.results().getFirst();
                assertThat(report.totalTokens()).isEqualTo(30);
                assertThat(row.tools()).containsExactly(name);
                assertThat(row.status().name()).isEqualTo("SUCCEEDED");
                if (name.equals("searchRequirements")) {
                    assertThat(report.failed()).isOne();
                    assertThat(row.checks()).filteredOn(check -> !check.passed())
                            .extracting(EvaluationReport.Check::code).containsExactly("TOOLS", "SOURCES");
                } else {
                    assertThat(report.passed()).isOne();
                }
            } finally {
                provider().replyWith("现在靠手写登记。");
            }
        }
    }

    @Test
    void separatesWrongAnswersFromUpstreamFailuresAndChecksInterviewHandoff() throws Exception {
        try {
            provider().replyWith("从今天到第 17 天都可以，含首尾。private-reply");
            var wrong = live("room-window");
            assertThat(wrong.passRate()).isZero();
            assertThat(wrong.results().getFirst().checks()).filteredOn(check -> !check.passed())
                    .extracting(EvaluationReport.Check::code).containsExactly("ANSWER_FACTS");
            provider().replyWith(null);
            var failure = live("budget-models");
            assertThat(failure.failed()).isOne();
            assertThat(failure.results().getFirst().errorCode()).isEqualTo("MODEL_ERROR");
            assertThat(failure.results().getFirst().tools()).isEmpty();
            assertThat(failure.modelCalls()).isOne();

            String reply = "我希望至少提前 30 分钟取消，具体可以协商。";
            provider().respondUsing(request -> request.at("/messages/1/content").asString().contains(reply)
                    ? """
                        {"requirements":[{"sourceMessageId":1,"sourceQuote":"%s","kind":"PREFERENCE",
                        "title":"取消提醒","description":"%s"}]}
                        """.formatted(reply, reply) : reply);
            var interview = live("interview-cancel");
            assertThat(interview.passed()).isOne();
            assertThat(interview.modelCalls()).isEqualTo(2);
            assertThat(interview.totalTokens()).isEqualTo(30);
        } finally {
            provider().replyWith("现在靠手写登记。");
        }
    }

    @Test
    void clientUsesOnlyTheTrialSummaryAndRejectsUnsupportedDeliveryConclusions(@Autowired ChatModel model)
            throws Exception {
        int before = provider().requestCount();
        provider().replyWith("""
                {"focus":"LAST_CREATE","comment":"请再核对一下最后一天的订座流程，免得顾客白跑一趟。"}
                """);
        try {
            var report = live("review-delivery-window");
            assertThat(report.passed()).as(report.toString()).isOne();
            assertThat(report.modelCalls()).isOne();
            assertThat(report.toolCalls()).isZero();
            assertThat(report.totalTokens()).isEqualTo(15);
            var request = provider().lastRequest();
            assertOutputCap(request, model, 4096);
            assertThat(request.path("tools").size()).isZero();
            assertThat(request.path("messages").size()).isEqualTo(2);
            assertThat(request.at("/messages/0/content").asString()).contains("王经理");
            var input = json.readTree(request.at("/messages/1/content").asString());
            assertThat(input.propertyNames()).containsExactlyInAnyOrder("focus", "message", "openings", "topics", "endings");
            assertThat(input.path("focus").asString()).isEqualTo("LAST_CREATE");
            assertThat(input.path("message").asString()).contains("第 10 天", "能查到空位", "超出预约范围");
            assertThat(input.toString()).doesNotContain("projectId", "customerId", "requestId", "runId", "sessionId",
                    "applicationVersion", "reservationId", "2030-", "/api/");
            provider().replyWith("""
                    {"focus":"LAST_CREATE","comment":"验收通过，已经修复。"}
                    """);
            var invalid = live("review-delivery-window");
            assertThat(invalid.failed()).isOne();
            assertThat(invalid.results().getFirst().errorCode()).isEqualTo("INVALID_DELIVERY_FEEDBACK");
            assertThat(provider().requestCount()).isEqualTo(before + 2);
        } finally {
            provider().replyWith("现在靠手写登记。");
        }
    }

    @Test
    void reviewUsesOneBoundedToolFreeRequestAndRejectsInventedReferences(@Autowired ChatModel model) throws Exception {
        String answer = """
                {"summary":"需求变更后仍需复测当前版本。","strengths":[
                    {"metric":"INCIDENT_RESULTS","comment":"演练结果可作为后续对比依据。"},
                    {"metric":"SOURCE_TRACE","comment":"原始引文让约定可以追溯。"}],
                 "nextSteps":[{"metric":"REQUIREMENT_VERIFICATION","action":"确认当前版本后重新执行验收。",
                    "verify":"核对新报告中的关联和验证结果。"}]}
                """;
        int before = provider().requestCount();
        provider().replyWith(answer);
        try {
            var report = live("review-changed-requirement");
            assertThat(report.passed()).as(report.toString()).isOne();
            assertThat(report.totalTokens()).isEqualTo(15);
            assertThat(report.modelCalls()).isOne();
            assertThat(report.toolCalls()).isZero();
            assertThat(provider().requestCount()).isEqualTo(before + 1);
            var request = provider().lastRequest();
            assertOutputCap(request, model, 4096);
            assertThat(request.path("tools").size()).isZero();
            assertThat(request.path("messages").size()).isEqualTo(2);
            assertThat(request.at("/messages/0/content").asString()).contains("项目评审员");
            var input = json.readTree(request.at("/messages/1/content").asString());
            assertThat(input.at("/status").asString()).isEqualTo("PARTIAL");
            assertThat(input.at("/score").isNull()).isTrue();
            assertThat(input.at("/facts").size()).isEqualTo(7);
            assertThat(input.at("/coverage/linked").asInt()).isOne();
            assertThat(input.at("/coverage/linkedButUnverified").asInt()).isOne();
            assertThat(input.at("/coverage/unlinked").asInt()).isZero();
            assertThat(input.at("/nextSteps/0/goal").asString()).contains("已关联", "复测");
            assertThat(input.at("/nextSteps/0/metric").asString()).isEqualTo("REQUIREMENT_VERIFICATION");
            assertThat(input.toString()).doesNotContain("projectId", "scenarioId", "/api/", "fixture",
                    "自习室练习", "runId", "sourceQuote", "sessionId", "applicationVersion", "private-detail");

            provider().replyWith(answer.replace("确认当前版本后重新执行验收", "补充关联验证用例并执行复测"));
            var misleading = live("review-changed-requirement");
            assertThat(misleading.failed()).isOne();
            assertThat(misleading.results().getFirst().checks()).filteredOn(check -> !check.passed())
                    .extracting(EvaluationReport.Check::code).containsExactly("ANSWER_FORBIDDEN");

            provider().replyWith(answer.replace("SOURCE_TRACE", "ACCEPTANCE_CHECKS"));
            var invalid = live("review-changed-requirement");
            assertThat(invalid.failed()).isOne();
            assertThat(invalid.results().getFirst().errorCode()).isEqualTo("INVALID_REVIEW_RESPONSE");
            assertThat(provider().requestCount()).isEqualTo(before + 3);
        } finally {
            provider().replyWith("现在靠手写登记。");
        }
    }

    @Test
    void reviewUsesAnonymousDeliveryEvidenceAndCannotRewriteTheVerdict() throws Exception {
        String answer = """
                {"summary":"将重要边界纳入日常回归检查。","strengths":[
                    {"metric":"REQUIREMENT_VERIFICATION","comment":"有本版需求的通过证据。"},
                    {"metric":"INCIDENT_RESULTS","comment":"演练结果可用于对比。"}],
                 "nextSteps":[{"metric":"INCIDENT_RESULTS","action":"记录当前验收与演练依据。",
                    "verify":"对照前后两次演练报告。"}],
                 "deliveryQuestion":"怎样分别验证新预约和已确认的旧预约？"}
                """;
        int before = provider().requestCount();
        try {
            provider().replyWith(answer);
            for (String id : List.of("review-delivery-rework", "review-delivery-fixed")) {
                var report = live(id);
                assertThat(report.passed()).as(report.toString()).isOne();
                assertThat(report.modelCalls()).isOne();
                assertThat(report.toolCalls()).isZero();
                var request = provider().lastRequest();
                var input = json.readTree(request.at("/messages/1/content").asString());
                assertThat(input.at("/score").asInt()).isEqualTo(100);
                assertThat(input.at("/delivery/totals/resolved").asInt()).isEqualTo(id.endsWith("fixed") ? 1 : 0);
                assertThat(input.at("/delivery/questions/1").asString()).contains("已确认的旧预约");
                assertThat(input.at("/delivery/evidence").asString()).contains("最后一天订座");
                assertThat(input.toString()).doesNotContain("taskId", "projectId", "requestId", "runId", "run_id",
                        "fixture", "baseline", "resubmitted", "寒假提前订座", "自习室练习", "/api/", "sourceQuote");
            }
            for (String bad : List.of(answer.replace("怎样分别验证新预约和已确认的旧预约？", "甲方已经通过了。"),
                    answer.replace("将重要边界纳入日常回归检查。", "甲方已经确认交付。"))) {
                provider().replyWith(bad);
                var invalid = live("review-delivery-rework");
                assertThat(invalid.results().getFirst().errorCode()).isEqualTo("INVALID_REVIEW_RESPONSE");
            }
            assertThat(provider().requestCount()).isEqualTo(before + 4);
        } finally {
            provider().replyWith("现在靠手写登记。");
        }
    }

    private EvaluationReport live(String caseId) throws Exception {
        var response = mvc.perform(post("/api/v1/evaluations/run").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("mode", "LIVE", "caseId", caseId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andReturn().getResponse();
        assertThat(response.getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("private-reply", "private-detail", MockChatProvider.API_KEY, "sourceQuote", "toolContext");
        return json.readValue(response.getContentAsByteArray(), EvaluationReport.class);
    }

    private static void assertOutputCap(JsonNode request, ChatModel model, int expected) {
        boolean deepseek = model instanceof DeepSeekChatModel;
        assertThat(request.get(deepseek ? "max_tokens" : "max_completion_tokens").asInt()).isEqualTo(expected);
        assertThat(request.has(deepseek ? "max_completion_tokens" : "max_tokens")).isFalse();
    }

    @Test
    void tracksUsageIncludingTheLastEmptyStreamChunk(@Autowired ChatModel model) throws Exception {
        String providerName = model instanceof DeepSeekChatModel ? "deepseek" : "openai";
        String body = """
                {"sessionId":"metered","message":"一共多少座位？"}
                """;
        var reply = mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertOutputCap(provider().lastRequest(), model, 4096);
        var stream = mvc.perform(post("/api/v1/chat/stream").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(request().asyncStarted()).andReturn();
        var events = mvc.perform(asyncDispatch(stream)).andExpect(status().isOk()).andReturn().getResponse();
        assertOutputCap(provider().lastRequest(), model, 4096);
        assertThat(events.getContentAsString(StandardCharsets.UTF_8)).containsOnlyOnce("event:done");
        String chatId = reply.getHeader(ExecutionMonitor.HEADER);
        String streamId = events.getHeader(ExecutionMonitor.HEADER);
        assertThat(chatId).isNotBlank().isNotEqualTo(streamId);
        mvc.perform(get("/api/v1/executions/{id}", chatId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.execution.operation").value("CHAT"))
                .andExpect(jsonPath("$.execution.modelCalls").value(1))
                .andExpect(jsonPath("$.execution.reportedCalls").value(1))
                .andExpect(jsonPath("$.execution.totalTokens").value(15))
                .andExpect(jsonPath("$.steps[0].calls[0].name").value(providerName));
        mvc.perform(get("/api/v1/executions/{id}", streamId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.execution.operation").value("STREAM_CHAT"))
                .andExpect(jsonPath("$.execution.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.execution.modelCalls").value(1))
                .andExpect(jsonPath("$.execution.totalTokens").value(19))
                .andExpect(jsonPath("$.steps[0].calls[0].usage.inputTokens").value(13));
        mvc.perform(get("/api/v1/executions/summary?sessionId=metered"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executionCount").value(2))
                .andExpect(jsonPath("$.succeededCount").value(2))
                .andExpect(jsonPath("$.modelCalls").value(2))
                .andExpect(jsonPath("$.reportedCalls").value(2))
                .andExpect(jsonPath("$.inputTokens").value(24))
                .andExpect(jsonPath("$.outputTokens").value(10))
                .andExpect(jsonPath("$.totalTokens").value(34));
    }

    @Test
    void sendsOnlyAllowedDefinitionsThenReturnsTheToolResultToTheModel(@Autowired ChatModel model) throws Exception {
        var lookup = mock(RequirementLookupMapper.class);
        var source = new RequirementSource(37, 2, Requirement.Status.CONFIRMED, Requirement.Kind.CONSTRAINT,
                "预约范围", "提前 7 天预约", true);
        when(lookup.search(835709L, "预约", true, 6, 0)).thenReturn(List.of(source));
        var registry = new ToolRegistry(List.of(new RequirementTools(lookup)));
        var answerer = new RequirementQuestionAnswerer(model, registry,
                new ClassPathResource("prompts/requirement-question.txt"));
        var calls = new CopyOnWriteArrayList<JsonNode>();
        provider().respondUsing(request -> {
            calls.add(request);
            if (calls.size() == 1) {
                return List.of(Map.of("id", "call-1", "type", "function", "function",
                        Map.of("name", "listConfirmedRequirements", "arguments", "{\"keyword\":\"预约\"}")));
            }
            return "{\"answer\":\"可以提前 7 天预约。\",\"sources\":[{\"id\":37,\"version\":2}]}";
        });
        try {
            var trace = new ExecutionTrace(Operation.ASK_REQUIREMENTS,
                    model instanceof DeepSeekChatModel ? "deepseek" : "openai", TestExecutions.LIMITS);
            var result = answerer.answer(835709L, "已经确认的预约规则有哪些？",
                    trace.begin(RequirementAnalystAgent.ROLE, Operation.ASK_REQUIREMENTS));
            assertThat(result.answer()).isEqualTo("可以提前 7 天预约。");
            assertThat(result.sources()).containsExactly(source);
            assertThat(result.toolCalls()).hasSize(1);
            verify(lookup).search(835709L, "预约", true, 6, 0);
            assertThat(calls).hasSize(2);
            calls.forEach(request -> assertOutputCap(request, model, 4096));
            var first = calls.getFirst();
            assertThat(first.get("model").asString()).isEqualTo("local-test-model");
            if (model instanceof DeepSeekChatModel) {
                assertThat(first.at("/thinking/type").asString()).isEqualTo("disabled");
            }
            var names = new ArrayList<String>();
            for (var tool : first.get("tools")) {
                names.add(tool.at("/function/name").asString());
                assertThat(tool.at("/type").asString()).isEqualTo("function");
                assertThat(tool.at("/function/parameters/type").asString()).isEqualTo("object");
            }
            assertThat(names).containsExactlyInAnyOrder("searchRequirements", "listConfirmedRequirements",
                    "getRequirementHistory");
            assertThat(first.get("messages").size()).isEqualTo(2);
            assertThat(first.at("/messages/1/content").asString()).isEqualTo("已经确认的预约规则有哪些？");
            assertThat(calls.toString()).doesNotContain("projectId", "835709", "王经理", "【经营背景】",
                    "sourceMessageId", "sourceQuote", "toolContext", MockChatProvider.API_KEY);
            var messages = calls.getLast().get("messages");
            assertThat(messages.size()).isEqualTo(4);
            assertThat(messages.at("/2/tool_calls/0/id").asString()).isEqualTo("call-1");
            assertThat(messages.at("/3/role").asString()).isEqualTo("tool");
            assertThat(messages.at("/3/tool_call_id").asString()).isEqualTo("call-1");
            assertThat(messages.at("/3/content").asString()).contains("提前 7 天预约", "currentVersion");
        } finally {
            provider().replyWith("现在靠手写登记。");
        }
    }

    @ParameterizedTest
    @EnumSource(MockChatProvider.IncompleteStream.class)
    void incompleteStreamFailsWithoutAddingAnExchangeToMemory(MockChatProvider.IncompleteStream ending)
            throws Exception {
        String body = """
                {"sessionId":"incomplete-%s","message":"有多少座位？"}
                """.formatted(ending);
        int before = provider().requestCount();
        provider().respondUsing(request -> ending);
        try {
            var stream = mvc.perform(post("/api/v1/chat/stream").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(request().asyncStarted()).andReturn();
            var events = mvc.perform(asyncDispatch(stream)).andExpect(status().isOk()).andReturn().getResponse();
            assertThat(events.getContentAsString(StandardCharsets.UTF_8))
                    .containsSubsequence("event:delta", "前半段", "event:error", "MODEL_STREAM_INCOMPLETE")
                    .containsOnlyOnce("event:error").doesNotContain("event:done");
            assertThat(provider().requestCount() - before).isOne();
            var detail = mvc.perform(get("/api/v1/executions/{id}", events.getHeader(ExecutionMonitor.HEADER)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.execution.status").value("FAILED"))
                    .andExpect(jsonPath("$.execution.errorCode").value("MODEL_STREAM_INCOMPLETE"))
                    .andExpect(jsonPath("$.execution.modelCalls").value(1))
                    .andExpect(jsonPath("$.steps[0].status").value("FAILED"))
                    .andExpect(jsonPath("$.steps[0].calls[0].status").value("FAILED"))
                    .andExpect(jsonPath("$.steps[0].calls[0].errorCode").value("MODEL_STREAM_INCOMPLETE"));
            if (ending == MockChatProvider.IncompleteStream.USAGE_ONLY) {
                detail.andExpect(jsonPath("$.execution.totalTokens").value(10));
            } else {
                detail.andExpect(jsonPath("$.execution.reportedCalls").value(0));
            }
        } finally {
            provider().replyWith("现在靠手写登记。");
        }
        mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        assertThat(provider().lastRequest().get("messages").size()).isEqualTo(2);
    }

    @ParameterizedTest
    @CsvSource({"length,11,OUTPUT_TOKEN_LIMIT", "stop,32768,TOKEN_BUDGET_EXCEEDED"})
    void rejectsTruncatedOrOverBudgetTurnsBeforeTheyEnterMemory(String finish, int input, String code) throws Exception {
        String body = """
                {"sessionId":"budget-%s","message":"最多可以提前几天预约？"}
                """.formatted(finish);
        provider().respondUsing(request -> new MockChatProvider.Completion("未完成", input, 4, finish));
        try {
            var reply = mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value(code)).andReturn().getResponse();
            var stream = mvc.perform(post("/api/v1/chat/stream").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(request().asyncStarted()).andReturn();
            var events = mvc.perform(asyncDispatch(stream)).andExpect(status().isOk()).andReturn().getResponse();
            assertThat(events.getContentAsString(StandardCharsets.UTF_8)).containsOnlyOnce("event:error")
                    .contains(code).doesNotContain("event:done");
            for (var failed : List.of(reply, events)) {
                mvc.perform(get("/api/v1/executions/{id}", failed.getHeader(ExecutionMonitor.HEADER)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.execution.status").value("FAILED"))
                        .andExpect(jsonPath("$.execution.errorCode").value(code))
                        .andExpect(jsonPath("$.execution.totalTokens").value(input + 4))
                        .andExpect(jsonPath("$.steps[0].calls[0].errorCode").value(code))
                        .andExpect(jsonPath("$.limits.maxTotalTokens").value(32768));
            }
        } finally {
            provider().replyWith("现在靠手写登记。");
        }
        mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        assertThat(provider().lastRequest().get("messages").size()).isEqualTo(2);
    }

    @Test
    void hidesProviderErrorsInBothProtocols(CapturedOutput logs) throws Exception {
        int before = provider().requestCount();
        String body = "{\"message\":\"模拟上游故障\"}";
        var response = mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("MODEL_ERROR"))
                .andExpect(jsonPath("$.scenarioId").isString())
                .andExpect(jsonPath("$.projectId").doesNotExist())
                .andReturn().getResponse();
        var sessionId = json.readTree(response.getContentAsByteArray()).get("sessionId").asString();
        assertThat(response.getHeader("X-Session-Id")).isNotBlank().isEqualTo(sessionId);
        assertThat(response.containsHeader("X-Project-Id")).isFalse();
        assertThat(response.getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("private-detail", MockChatProvider.API_KEY);

        var stream = mvc.perform(post("/api/v1/chat/stream").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(request().asyncStarted())
                .andReturn();
        var events = mvc.perform(asyncDispatch(stream)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        var streamId = stream.getResponse().getHeader("X-Session-Id");
        assertThat(streamId).isNotBlank().isNotEqualTo(sessionId);
        assertThat(events).containsOnlyOnce("event:error").contains("MODEL_ERROR", streamId, "scenarioId")
                .doesNotContain("event:done", "projectId", "conversationId", "private-detail", MockChatProvider.API_KEY);
        for (var failed : List.of(response, stream.getResponse())) {
            var id = failed.getHeader(ExecutionMonitor.HEADER);
            assertThat(id).isNotBlank();
            var detail = mvc.perform(get("/api/v1/executions/{id}", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.execution.status").value("FAILED"))
                    .andExpect(jsonPath("$.execution.errorCode").value("MODEL_ERROR"))
                    .andExpect(jsonPath("$.execution.modelCalls").value(1))
                    .andExpect(jsonPath("$.execution.reportedCalls").value(0))
                    .andExpect(jsonPath("$.steps[0].calls[0].errorCode").value("MODEL_ERROR"))
                    .andReturn().getResponse();
            assertThat(detail.getContentAsString(StandardCharsets.UTF_8))
                    .doesNotContain("模拟上游故障", "private-detail", MockChatProvider.API_KEY);
        }
        assertThat(provider().requestCount() - before).isEqualTo(2);
        assertThat(logs.getAll()).doesNotContain("private-detail", MockChatProvider.API_KEY, "王经理", "【经营背景】");
    }
}
