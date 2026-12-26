package com.devarena.agent.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.devarena.scenario.model.BusinessRule;
import com.devarena.scenario.model.BusinessRule.Disclosure;
import com.devarena.scenario.model.ClientProfile.TechnicalLevel;
import com.devarena.scenario.model.ScenarioDefinition;
import org.springframework.ai.chat.prompt.SystemPromptTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** 只使用启动时已校验的场景快照构建系统消息，学员发言单独作为用户消息传递。 */
@Component
public class ClientPromptBuilder {

    private final SystemPromptTemplate template;

    public ClientPromptBuilder(@Value("classpath:prompts/client-agent.st") Resource resource) throws IOException {
        template = new SystemPromptTemplate(resource.getContentAsString(StandardCharsets.UTF_8));
    }

    /** 只缓存场景公共的角色和开场信息，不把待追问的规则放进基础提示词。 */
    public String buildBase(ScenarioDefinition definition) {
        var scenario = definition.scenario();
        var client = definition.client();
        String context = scenario.context().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> "- " + entry.getKey() + " = " + entry.getValue())
                .collect(Collectors.joining("\n"));
        return template.render(Map.ofEntries(
                Map.entry("projectName", scenario.brief().name()),
                Map.entry("summary", scenario.brief().summary()),
                Map.entry("context", context),
                Map.entry("displayName", client.displayName()),
                Map.entry("role", client.role()),
                Map.entry("technicalLevel", describe(client.technicalLevel())),
                Map.entry("tone", client.tone()),
                Map.entry("priorities", bullets(client.priorities())),
                Map.entry("openingGoal", client.openingGoal()),
                Map.entry("responseStyle", bullets(client.responseStyle())),
                Map.entry("openingRules", rules(definition.rules(), Disclosure.OPENING))));
    }

    public String forTurn(String base, List<BusinessRule> topics) {
        if (topics.isEmpty()) {
            return base;
        }
        return base + "\n\n【本轮问到的业务细节】\n" + rules(topics, Disclosure.ON_TOPIC);
    }

    private static String describe(TechnicalLevel level) {
        return switch (level) {
            case NON_TECHNICAL -> "不熟悉软件开发，请用日常语言表达业务诉求。";
            case BASIC -> "了解一些软件常识，遇到陌生概念时请对方举例。";
            case TECHNICAL -> "熟悉软件开发，可以讨论技术取舍，重点说明业务影响。";
        };
    }

    private static String bullets(List<String> items) {
        return "- " + String.join("\n- ", items);
    }

    private static String rules(List<BusinessRule> rules, Disclosure disclosure) {
        var lines = rules.stream()
                .filter(rule -> rule.disclosure() == disclosure)
                .map(ClientPromptBuilder::formatRule)
                .toList();
        return lines.isEmpty() ? "无" : bullets(lines);
    }

    private static String formatRule(BusinessRule rule) {
        String stance = switch (rule.kind()) {
            case FACT -> "经营事实";
            case CONSTRAINT -> "硬性约束";
            case PREFERENCE -> "可协商偏好";
            case OPEN_QUESTION -> "尚未决定";
        };
        return "【" + stance + "】" + rule.topic() + "　" + rule.renderedStatement();
    }
}
