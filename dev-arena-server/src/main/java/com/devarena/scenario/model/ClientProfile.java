package com.devarena.scenario.model;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public record ClientProfile(
        @NotBlank String displayName,
        @NotBlank String role,
        @NotNull TechnicalLevel technicalLevel,
        @NotBlank String tone,
        @NotEmpty List<@NotBlank String> priorities,
        @NotBlank String openingGoal,
        @NotEmpty List<@NotBlank String> responseStyle
) {
    public ClientProfile {
        priorities = priorities == null ? List.of() : List.copyOf(priorities);
        responseStyle = responseStyle == null ? List.of() : List.copyOf(responseStyle);
    }

    public enum TechnicalLevel { NON_TECHNICAL, BASIC, TECHNICAL }
}
