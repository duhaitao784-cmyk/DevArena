package com.devarena;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.devarena.evaluation.EvaluationReport;
import com.devarena.evaluation.EvaluationReport.Result;
import com.devarena.execution.ExecutionMonitor;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionDetail.Status;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@TestPropertySource("classpath:execution-defaults.properties")
class AgentRegressionTest {

    private static final String API = "/api/v1/evaluations";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Test
    void runAllCasesAndFailTheBuildOnAnyRegression() throws Exception {
        var response = mvc.perform(post(API + "/run").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.containsHeader(ExecutionMonitor.HEADER)).isFalse();
        var report = json.readValue(response.getContentAsByteArray(), EvaluationReport.class);
        var directory = Files.createDirectories(Path.of("target", "agent-evaluation"));
        json.writerWithDefaultPrettyPrinter().writeValue(directory.resolve("report.json").toFile(), report);
        String template = new ClassPathResource("evaluation-report.html").getContentAsString(StandardCharsets.UTF_8);
        // 避免标题等字符串提前结束内嵌的 JSON 数据块。报告打开时无需网络或后端服务。
        String data = json.writeValueAsString(report).replace("<", "\\u003c");
        Files.writeString(directory.resolve("report.html"), template.replace("{{report}}", data));

        var failures = report.results().stream().filter(row -> !row.passed())
                .map(row -> row.id() + (row.errorCode() == null ? "" : " " + row.errorCode()) + " "
                        + row.checks().stream().filter(check -> !check.passed())
                        .map(check -> check.code() + " " + check.detail()).toList()).toList();
        assertThat(failures).as("Agent 回归失败，详见 %s", directory.toAbsolutePath()).isEmpty();
        assertThat(report.provider()).isEqualTo("demo");
        assertThat(report.total()).isEqualTo(24);
        assertThat(report.results()).hasSize(report.total()).extracting(Result::id).doesNotHaveDuplicates();
        assertThat(report.results()).extracting(Result::operation).contains(Operation.values());
        assertThat(report.results()).filteredOn(row -> row.status() == Status.FAILED)
                .extracting(Result::id).containsExactlyInAnyOrder("budget-no-tools", "budget-models", "budget-tools");
        assertThat(report.results()).filteredOn(row -> row.status() == Status.SKIPPED)
                .extracting(Result::id).containsExactlyInAnyOrder("room-role", "tea-role");
        assertThat(report.passed()).isEqualTo(report.total());
        assertThat(report.failed()).isZero();
        assertThat(report.passRate()).isEqualTo(100);
        assertThat(report.modelCalls()).isEqualTo(26);
        assertThat(report.toolCalls()).isEqualTo(8);
        assertThat(report.reportedCalls()).isZero();
        assertThat(report.totalTokens()).isNull();
        assertThat(response.getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("【本地演示】", "sourceQuote", "sourceMessageId", "toolContext", "5000元", "60 分钟");
    }

    @Test
    void exposeOnlyPublicCaseFieldsAndSupportFiltering() throws Exception {
        var response = mvc.perform(get(API + "/cases")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(24)).andReturn().getResponse();
        for (var row : json.readTree(response.getContentAsByteArray())) {
            assertThat(row.propertyNames()).containsExactlyInAnyOrder("id", "title", "scenarioId", "operation", "question");
        }
        mvc.perform(post(API + "/run").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\":\"tea-shop\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(9))
                .andExpect(jsonPath("$.passed").value(9));
        mvc.perform(post(API + "/run").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"DEMO\",\"caseId\":\"budget-models\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.results[0].passed").value(true))
                .andExpect(jsonPath("$.results[0].errorCode").value("MODEL_CALL_LIMIT"))
                .andExpect(jsonPath("$.results[0].limits.maxModelCalls").value(2))
                .andExpect(jsonPath("$.results[0].modelCalls").value(2))
                .andExpect(jsonPath("$.results[0].tools.length()").value(1))
                .andExpect(jsonPath("$.results[0].tools[0]").value("searchRequirements"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"mode\":\"LIVE\"}", "{\"mode\":\"auto\"}", "{\"mode\":1}",
            "{\"caseId\":\"\"}", "{\"scenarioId\":\" \"}", "{\"projectId\":1}", "{\"question\":\"test\"}",
            "{\"caseId\":\"room-hours\",\"maxModelCalls\":999}"})
    void rejectInvalidModesAndOverrides(String request) throws Exception {
        mvc.perform(post(API + "/run").contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void neverReportAnEmptySelectionAsPassingOrSilentlyReplaceLiveWithDemo() throws Exception {
        mvc.perform(post(API + "/run").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"caseId\":\"room-hours\",\"scenarioId\":\"tea-shop\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EVALUATION_CASE_NOT_FOUND"));
        mvc.perform(post(API + "/run").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"LIVE\",\"caseId\":\"room-hours\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LIVE_EVALUATION_DISABLED"));
    }
}
