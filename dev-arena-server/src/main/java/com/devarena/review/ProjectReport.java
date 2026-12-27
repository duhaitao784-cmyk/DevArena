package com.devarena.review;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.devarena.agent.reviewer.ProjectFeedback;
import com.devarena.agent.reviewer.ProjectFeedback.Mode;
import com.devarena.scoring.ProjectScore.Range;
import com.devarena.scoring.ProjectScore.Status;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/** 一份报告对应一次评审执行。评分和评语均来自生成时的同一份证据。 */
public record ProjectReport(String reportId, long projectId, Instant createdAt, int formatVersion,
                            ProjectFeedback feedback) {

    static String path(long projectId, String reportId) {
        return "/api/v1/projects/" + projectId + "/review/reports/" + reportId;
    }

    public record Page(long projectId, List<Summary> reports, String nextAfter) {
    }

    public record Summary(String reportId, Instant createdAt, Mode mode, String provider, String rulesVersion,
                          Status status, BigDecimal score, @JsonIgnore BigDecimal minimum, @JsonIgnore BigDecimal maximum) {
        @JsonProperty
        public Range range() {
            return minimum == null ? null : new Range(minimum, maximum);
        }
    }
}
