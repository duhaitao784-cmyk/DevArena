package com.devarena;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import com.devarena.agent.client.ClientPromptBuilder;
import com.devarena.integration.model.IntegrationContract;
import com.devarena.integration.model.StudyRoomAction;
import com.devarena.scenario.model.BusinessRule;
import com.devarena.scenario.model.ClientProfile;
import com.devarena.scenario.service.ScenarioService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
@ActiveProfiles("demo")
@AutoConfigureMockMvc
class ScenarioControllerTest {

    private static final String SCENARIOS = "/api/v1/scenarios";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    ScenarioService service;

    @Autowired
    ClientPromptBuilder prompts;

    @Test
    void scoringRulesArePublicInDemoButProjectScoresNeedMysql() throws Exception {
        mvc.perform(get("/api/v1/scoring/rules")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.version").value("1.0.2"))
                .andExpect(jsonPath("$.maxScore").value(100))
                .andExpect(jsonPath("$.dimensions.length()").value(4))
                .andExpect(jsonPath("$.dimensions[0].points").value(25))
                .andExpect(jsonPath("$.dimensions[2].rules[0].id").value("ACCEPTANCE_CHECKS"))
                .andExpect(jsonPath("$.policy").isNotEmpty());
        mvc.perform(get("/api/v1/scoring/rules").param("version", "old")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/projects/1/review/score")).andExpect(status().isNotFound());
    }

    @Test
    void exposesOnlyTheIncidentBriefAndKeepsTheDirectorPlanOutOfTheInterview() throws Exception {
        String path = SCENARIOS + "/study-room/incidents";
        var menu = query(path);
        assertThat(menu.propertyNames()).containsExactlyInAnyOrder("scenarioId", "scenarioRevision",
                "catalogRevision", "suiteVersion", "executionEnabled", "incidents");
        assertThat(menu.get("executionEnabled").asBoolean()).isFalse();
        assertThat(menu.get("suiteVersion")).isEqualTo(query(SCENARIOS + "/study-room/acceptance-cases")
                .get("suiteVersion"));
        assertThat(menu.get("incidents").valueStream().map(row -> row.get("id").asString()).toList())
                .containsExactly("booking-01", "booking-02", "booking-03");
        var catalog = service.findIncidentCatalog("study-room").orElseThrow();
        var scenario = service.findById("study-room").orElseThrow();
        var prompt = prompts.forTurn(prompts.buildBase(scenario), scenario.rules());
        for (int i = 0; i < catalog.incidents().size(); i++) {
            var incident = catalog.incidents().get(i);
            var summary = menu.get("incidents").get(i);
            assertThat(summary.propertyNames()).containsExactlyInAnyOrder("id", "title", "difficulty", "symptom",
                    "executionEnabled");
            assertThat(summary.get("executionEnabled").asBoolean()).isFalse();
            var detail = query(path + "/" + incident.id());
            assertThat(detail.propertyNames()).containsExactlyInAnyOrder("id", "scenarioId", "scenarioRevision",
                    "catalogRevision", "brief", "executionEnabled");
            assertThat(detail.get("executionEnabled").asBoolean()).isFalse();
            assertThat(detail.get("brief").propertyNames())
                    .containsExactlyInAnyOrder("title", "difficulty", "symptom", "task");
            assertThat(detail.at("/brief/title")).isEqualTo(summary.get("title"));
            assertThat(detail.at("/brief/task").asString()).isEqualTo(incident.brief().task());
            assertThat(prompt).doesNotContain(incident.id(), incident.brief().title(), incident.plan().expected(),
                    incident.plan().action().name());
            assertThat(json.writeValueAsString(incident)).doesNotContain("baselineCaseIds", "plan", "evidence");
        }
        mvc.perform(get("/api/v1/projects/1/incidents/preflight")).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/projects/1/incidents/booking-01/run")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/projects/1/incidents/runs")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/projects/1/incidents/review")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/projects/1/incidents/review/document")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/projects/1/review")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/projects/1/review/events")).andExpect(status().isNotFound());
        mvc.perform(post("/dev-arena/v1/mock/notifications").contentType("application/json").content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void distinguishesAnEmptyCatalogFromAnUnknownProjectScenarioOrIncident() throws Exception {
        var tea = query(SCENARIOS + "/tea-shop/incidents");
        assertThat(tea.get("incidents").size()).isZero();
        assertThat(tea.get("catalogRevision").isNull()).isTrue();
        for (var path : List.of("/tea-shop/incidents/booking-01", "/study-room/incidents/unknown")) {
            mvc.perform(get(SCENARIOS + path)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("INCIDENT_NOT_FOUND"));
        }
        for (var path : List.of("/unknown/incidents", "/unknown/incidents/booking-01")) {
            mvc.perform(get(SCENARIOS + path)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("SCENARIO_NOT_FOUND"));
        }
    }

    @Test
    void publishesTheIntegrationContractWithoutPrivateScenarioRulesOrADatabase() throws Exception {
        var study = query(SCENARIOS + "/study-room/integration-contract");
        assertThat(study.propertyNames()).containsExactlyInAnyOrder("protocolVersion", "manifestPath",
                "scenarioId", "scenarioRevision", "supportedCapabilities");
        assertThat(study.get("protocolVersion").asInt()).isOne();
        assertThat(study.get("manifestPath").asString()).isEqualTo("/dev-arena/v1/manifest");
        assertThat(study.get("scenarioRevision").asInt()).isEqualTo(2);
        assertThat(study.get("supportedCapabilities").toString()).contains("CREATE_RESERVATION").doesNotContain("CREATE_ORDER");
        var tea = query(SCENARIOS + "/tea-shop/integration-contract");
        assertThat(tea.get("supportedCapabilities").toString()).contains("CREATE_ORDER").doesNotContain("CREATE_RESERVATION");
        mvc.perform(get(SCENARIOS + "/no-such-scenario/integration-contract"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SCENARIO_NOT_FOUND"));
        mvc.perform(get("/api/v1/projects/1/integration")).andExpect(status().isNotFound());
    }

    @Test
    void listsTheStudyRoomAcceptanceSuiteWithoutMysqlOrPrivateRuleParameters() throws Exception {
        var suite = query(SCENARIOS + "/study-room/acceptance-cases");
        assertThat(suite.get("scenarioId").asString()).isEqualTo("study-room");
        assertThat(suite.get("suiteVersion").asString()).isEqualTo("0.5.3");
        var required = suite.get("requiredCapabilities").valueStream().map(JsonNode::asString).toList();
        assertThat(required).hasSize(4).doesNotContain("RESERVATION_NOTIFICATION");
        assertThat(query(SCENARIOS + "/study-room/integration-contract").get("supportedCapabilities")
                .valueStream().map(JsonNode::asString).toList()).containsAll(required).contains("RESERVATION_NOTIFICATION");
        var cases = suite.get("cases");
        assertThat(cases.size()).isEqualTo(15);
        assertThat(cases.valueStream().map(item -> item.get("id").asString()).toList())
                .doesNotHaveDuplicates().contains("CREATE", "REJECT_OVERLAP", "RELEASE", "REBOOK");
        for (var item : cases) {
            assertThat(item.propertyNames()).containsExactlyInAnyOrder("id", "title", "expected");
        }
        assertThat(suite.toString()).doesNotContain("minNoticeMinutes", "maxDaysAhead", "08:00", "23:00");
    }

    @Test
    void publishesTheSamePathsAndCapabilitiesInTheLearnerOpenApiDocument() throws Exception {
        var response = mvc.perform(get(SCENARIOS + "/study-room/integration-contract/openapi"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/yaml"))
                .andReturn().getResponse();
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        var yaml = new Yaml(new SafeConstructor(options));
        Object model = yaml.load(response.getContentAsString(StandardCharsets.UTF_8));
        JsonNode document = json.valueToTree(model);
        assertThat(document.get("openapi").asString()).isEqualTo("3.1.0");
        var paths = document.get("paths");
        assertThat(paths.size()).isEqualTo(StudyRoomAction.values().length + 1);
        assertThat(paths.get(IntegrationContract.MANIFEST_PATH).has("get")).isTrue();
        var capabilities = document.at("/components/schemas/Manifest/properties/capabilities/items/enum");
        assertThat(capabilities).isEqualTo(query(SCENARIOS + "/study-room/integration-contract").get("supportedCapabilities"));
        assertThat(document.at("/components/parameters/ProjectId/name").asString()).isEqualTo("X-DevArena-Project-Id");
        for (var action : StudyRoomAction.values()) {
            var path = action.path("exampleId").replace("exampleId", "{reservationId}");
            var operation = paths.get(path).get(action.method().toLowerCase(Locale.ROOT));
            assertThat(operation.get("operationId").asString()).isEqualTo(action.name());
            assertThat(operation.at("/parameters/0/$ref").asString()).isEqualTo("#/components/parameters/ProjectId");
            if (action == StudyRoomAction.CREATE_RESERVATION) {
                var token = operation.at("/parameters/1");
                assertThat(token.get("name").asString()).isEqualTo("X-DevArena-Notification-Token");
                assertThat(token.get("in").asString()).isEqualTo("header");
                assertThat(token.get("required").asBoolean()).isFalse();
            }
            if (action.method().equals("POST")) {
                assertThat(operation.at("/requestBody/content").has("application/x-www-form-urlencoded")).isTrue();
            }
        }
        checkReferences(document, document);
    }

    private void checkReferences(JsonNode document, JsonNode node) {
        if (node.has("$ref")) {
            String ref = node.get("$ref").asString();
            assertThat(ref).startsWith("#/components/");
            assertThat(document.at(ref.substring(1)).isMissingNode()).as(ref).isFalse();
        }
        node.valueStream().forEach(child -> checkReferences(document, child));
    }

    @Test
    void loadsAllThreeStudyRoomFilesAtStartup() {
        var definition = service.findById("study-room").orElseThrow();
        assertThat(definition.scenario().context()).containsEntry("seatCount", 120);
        assertThat(definition.client().displayName()).isEqualTo("王经理");
        assertThat(definition.client().technicalLevel()).isEqualTo(ClientProfile.TechnicalLevel.NON_TECHNICAL);
        assertThat(definition.rules()).hasSize(8);
        assertThat(definition.rules()).filteredOn(rule -> rule.id().equals("cancel-notice"))
                .singleElement().satisfies(rule -> {
                    assertThat(rule.kind()).isEqualTo(BusinessRule.RuleKind.PREFERENCE);
                    assertThat(rule.params()).containsEntry("minNoticeMinutes", 30);
                });
        assertThat(definition.rules()).filteredOn(rule -> rule.id().equals("no-show"))
                .singleElement().satisfies(rule -> {
                    assertThat(rule.kind()).isEqualTo(BusinessRule.RuleKind.OPEN_QUESTION);
                    assertThat(rule.params()).isEmpty();
                });
    }

    @Test
    void listAndDetailExposeOnlyThePublicBrief() throws Exception {
        JsonNode list = query(SCENARIOS);
        assertThat(list.isArray()).isTrue();
        assertThat(list.valueStream().map(entry -> entry.get("id").asString()).toList())
                .isSorted().doesNotHaveDuplicates().contains("study-room", "tea-shop");
        for (JsonNode entry : list) {
            assertThat(entry.propertyNames()).containsExactlyInAnyOrder("id", "revision", "brief");
            assertThat(entry.get("brief").propertyNames())
                    .containsExactlyInAnyOrder("name", "difficulty", "summary", "task");
        }

        JsonNode detail = query(SCENARIOS + "/study-room");
        assertThat(detail.get("id").asString()).isEqualTo("study-room");
        assertThat(detail.get("revision").asInt()).isPositive();
        assertThat(detail.at("/brief/name").asString()).isEqualTo("自习室预约系统");
        assertThat(detail.at("/brief/difficulty").asString()).isEqualTo("BEGINNER");
        JsonNode tea = query(SCENARIOS + "/tea-shop");
        assertThat(tea.at("/brief/name").asString()).isEqualTo("茶饮店自提点单系统");
        assertThat(list.valueStream().toList()).contains(detail, tea);
    }

    @Test
    void missingScenarioUsesTheStandardErrorBody() throws Exception {
        mvc.perform(get(SCENARIOS + "/unknown-scenario"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("SCENARIO_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("场景不存在"));
    }

    private JsonNode query(String path) throws Exception {
        var response = mvc.perform(get(path))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }
}
