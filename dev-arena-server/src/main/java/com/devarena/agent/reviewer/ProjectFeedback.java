package com.devarena.agent.reviewer;

import java.util.List;

import com.devarena.scoring.ProjectScore;
import com.devarena.scoring.ScoringRules.Metric;

/** 分数、事实与来源由后端提供。生成的评语只在本次响应中返回。 */
public record ProjectFeedback(String agentId, Mode mode, String provider, Status status, ProjectScore assessment,
                              String summary, List<Strength> strengths, List<NextStep> nextSteps) {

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
