package com.devarena.agent.reviewer;

import java.util.List;

import com.devarena.scoring.ProjectScore;
import com.devarena.scoring.ScoringRules.Metric;
import com.fasterxml.jackson.annotation.JsonInclude;

/** 分数、事实与来源由后端提供。项目评审入口会将成功生成的评语和当时的评分一起保存。 */
public record ProjectFeedback(String agentId, Mode mode, String provider, Status status, ProjectScore assessment,
                              String summary, List<Strength> strengths, List<NextStep> nextSteps,
                              @JsonInclude(JsonInclude.Include.NON_NULL) DeliveryAdvice delivery) {

    public enum Mode { DEMO, LIVE }

    public enum Status { GENERATED, SKIPPED }

    public record Strength(Metric metric, String evidence, String source, String comment) {
    }

    public record NextStep(int priority, Metric metric, String evidence, String source,
                           String goal, String action, String verify) {
    }

    public ProjectFeedback {
        strengths = List.copyOf(strengths);
        nextSteps = List.copyOf(nextSteps);
    }
}
