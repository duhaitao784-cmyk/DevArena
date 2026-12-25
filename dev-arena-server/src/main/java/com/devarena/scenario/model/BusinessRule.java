package com.devarena.scenario.model;

import java.util.List;
import java.util.Map;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record BusinessRule(
        @NotBlank @Pattern(regexp = Scenario.ID_PATTERN) String id,
        @NotBlank String topic,
        @NotNull RuleKind kind,
        @NotNull Disclosure disclosure,
        List<@NotBlank String> examples,
        @NotBlank String statement,
        Map<String, Object> params
) {
    public BusinessRule {
        examples = examples == null ? List.of() : List.copyOf(examples);
        params = params == null ? Map.of() : Map.copyOf(params);
    }

    public enum RuleKind { FACT, CONSTRAINT, PREFERENCE, OPEN_QUESTION }

    public enum Disclosure { OPENING, ON_TOPIC }
}
