package com.devarena;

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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
