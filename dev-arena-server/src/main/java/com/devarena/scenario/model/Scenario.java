package com.devarena.scenario.model;

import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/** schemaVersion 标识文件格式，revision 标识整套场景的内容版本。 */
public record Scenario(
        int schemaVersion,
        @NotBlank @Pattern(regexp = Scenario.ID_PATTERN) String id,
        @Positive int revision,
        @NotNull @Valid Brief brief,
        @NotEmpty Map<String, Object> context
) {
    public static final String ID_PATTERN = "[a-z][a-z0-9]*(-[a-z0-9]+)*";

    public Scenario {
        context = context == null ? Map.of() : Map.copyOf(context);
    }

    /** 仅包含允许向学员展示的项目信息。 */
    public record Brief(@NotBlank String name, @NotNull Difficulty difficulty,
                        @NotBlank String summary, @NotBlank String task) {
    }

    public enum Difficulty { BEGINNER, INTERMEDIATE, ADVANCED }
}
