package com.devarena.agent.client;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import com.devarena.scenario.model.BusinessRule;
import com.devarena.scenario.model.BusinessRule.Disclosure;
import com.devarena.scenario.model.BusinessRule.RuleKind;
import com.devarena.scenario.model.ClientProfile;
import com.devarena.scenario.model.ClientProfile.TechnicalLevel;
import com.devarena.scenario.model.Scenario;
import com.devarena.scenario.model.ScenarioDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;

class ClientPromptBuilderTest {

    private ClientPromptBuilder prompts;

    @BeforeEach
    void loadTemplate() throws IOException {
        prompts = new ClientPromptBuilder(new ClassPathResource("prompts/client-agent.st"));
    }

    @Test
    void separatesOpeningAndFollowUpRulesAndPreservesTheirStance() {
        var hours = new BusinessRule("hours", "入住", RuleKind.FACT, Disclosure.ON_TOPIC,
                List.of("几点可以入住？", "中午能拿房卡吗？"), List.of("办理入住"), "最早 {start} 入住。", Map.of("start", "14:00"));
        var booking = new BusinessRule("booking", "房态", RuleKind.CONSTRAINT, Disclosure.OPENING,
                null, null, "一间房同一晚只能订一次。", null);
        var breakfast = new BusinessRule("breakfast", "早餐", RuleKind.PREFERENCE, Disclosure.ON_TOPIC,
                List.of("早餐另收费吗？"), null, "希望房费含早餐。", null);
        var pets = new BusinessRule("pets", "宠物", RuleKind.OPEN_QUESTION, Disclosure.ON_TOPIC,
                List.of("可以带猫吗？"), null, "还没想好。", null);

        var definition = hotel(TechnicalLevel.BASIC, List.of(hours, booking, breakfast, pets));
        String base = prompts.buildBase(definition);
        assertThat(base).contains("一间房同一晚只能订一次。")
                .doesNotContain("14:00", "希望房费含早餐", "宠物", "还没想好");
        String prompt = prompts.forTurn(base, ClientTurnPolicy.topics(definition, "几点可以入住？早餐另收费吗？可以带猫吗？"));
        assertThat(prompt).containsSubsequence("【开场可以主动谈】", "先介绍前台的困扰", "【硬性约束】房态",
                        "一间房同一晚只能订一次。", "【本轮问到的业务细节】", "【经营事实】入住",
                        "最早 14:00 入住。",
                        "【可协商偏好】早餐", "希望房费含早餐。", "【尚未决定】宠物", "还没想好。")
                .containsOnlyOnce("最早 14:00 入住。").containsOnlyOnce("一间房同一晚只能订一次。")
                .doesNotContain("{start}", "ON_TOPIC", "OPENING", "中午能拿房卡吗", "办理入住", "可以带猫吗");
        assertThat(prompts.forTurn(base, ClientTurnPolicy.topics(definition, "说说你最大的烦恼"))).isEqualTo(base);
    }

    @ParameterizedTest
    @CsvSource({"NON_TECHNICAL,不熟悉软件开发", "BASIC,了解一些软件常识", "TECHNICAL,可以讨论技术取舍"})
    void rendersCustomIdentityContextAndStyleWithoutStudyRoomDetails(TechnicalLevel level, String background) {
        var rule = new BusinessRule("queue", "排队", RuleKind.FACT, Disclosure.OPENING,
                null, null, "前台只有一个人。", null);
        var hotel = hotel(level, List.of(rule));
        String prompt = prompts.buildBase(hotel);
        assertThat(prompt).contains("李店长", "前台主管", "酒店预订", "想减少入住排队", background, "语速慢", "先听完再回答")
                .containsSubsequence("deposit = false", "rooms = 8", "缩短等待", "减少纸张")
                .doesNotContain("自习室", "王经理", "120", "学员任务", "ADVANCED", "null");
        assertThat(prompt).doesNotContain("【本轮问到的业务细节】");
        assertThat(prompts.buildBase(hotel)).isEqualTo(prompt);
    }

    @Test
    void substitutesRepeatedParametersOnlyOnceAndPreservesLiteralTemplateSyntax() {
        var rule = new BusinessRule("price", "房价", RuleKind.FACT, Disclosure.ON_TOPIC,
                List.of("多少钱？"), null, "{days} 晚 {price}，是否含税 {tax}，共 {days} 晚。",
                Map.of("price", "$100\\{days}{role}", "tax", true, "days", 2));
        var definition = hotel(TechnicalLevel.BASIC, List.of(rule));
        String prompt = prompts.forTurn(prompts.buildBase(definition), ClientTurnPolicy.topics(definition, "这个多少钱？"));
        assertThat(prompt).contains("2 晚 $100\\{days}{role}，是否含税 true，共 2 晚。")
                .containsSubsequence("【开场可以主动谈】", "先介绍前台的困扰", "无", "【本轮问到的业务细节】");
    }

    private ScenarioDefinition hotel(TechnicalLevel level, List<BusinessRule> rules) {
        var brief = new Scenario.Brief("酒店预订", Scenario.Difficulty.ADVANCED, "想减少入住排队", "学员任务");
        var scenario = new Scenario(1, "hotel", 2, brief, Map.of("rooms", 8, "deposit", false));
        var client = new ClientProfile("李店长", "前台主管", level, "语速慢",
                List.of("缩短等待", "减少纸张"), "先介绍前台的困扰。", List.of("先听完再回答"));
        return new ScenarioDefinition(scenario, client, rules);
    }
}
