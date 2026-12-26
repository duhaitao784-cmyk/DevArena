package com.devarena.scenario.model;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record BusinessRule(
        @NotBlank @Pattern(regexp = Scenario.ID_PATTERN) String id,
        @NotBlank String topic,
        @NotNull RuleKind kind,
        @NotNull Disclosure disclosure,
        List<@NotBlank String> examples,
        List<@NotBlank String> keywords,
        @NotBlank String statement,
        Map<String, Object> params
) {
    public static final java.util.regex.Pattern PLACEHOLDER =
            java.util.regex.Pattern.compile("\\{([a-zA-Z][a-zA-Z0-9_]*)}");

    public BusinessRule {
        examples = examples == null ? List.of() : List.copyOf(examples);
        keywords = keywords == null ? List.of() : List.copyOf(keywords);
        params = params == null ? Map.of() : Map.copyOf(params);
    }

    /** 只替换原句中的占位符，参数值里的花括号、美元符号和反斜杠保持原样。 */
    public String renderedStatement() {
        return PLACEHOLDER.matcher(statement).replaceAll(match ->
                Matcher.quoteReplacement(params.get(match.group(1)).toString()));
    }

    public enum RuleKind { FACT, CONSTRAINT, PREFERENCE, OPEN_QUESTION }

    public enum Disclosure { OPENING, ON_TOPIC }
}
