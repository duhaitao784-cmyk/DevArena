package com.devarena.scoring;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import com.devarena.review.ProjectReview;
import com.devarena.review.ReviewFinding;
import com.devarena.scoring.ScoringRules.Area;
import com.devarena.scoring.ScoringRules.Metric;
import com.fasterxml.jackson.annotation.JsonProperty;

/** 得分、已确定的失分、尚无结论的分值和排除项相加始终等于权重。 */
public record ProjectScore(long projectId, String scenarioId, int scenarioRevision, String rulesVersion,
                           Status status, BigDecimal score, Range range, Points points,
                           ProjectReview.Verification verification, List<Dimension> dimensions,
                           List<ReviewFinding> findings) {

    public enum Status { NO_EVIDENCE, PARTIAL, SCORED, REVIEW_REQUIRED, UNSUPPORTED }

    public enum State { WAITING, PARTIAL, SCORED, NOT_APPLICABLE, UNAVAILABLE }

    public record Range(BigDecimal minimum, BigDecimal maximum) {
    }

    public record Dimension(Area id, String title, Points points, List<Item> items) {
    }

    public record Item(Metric id, String title, State state, Points points, Counts counts,
                       String detail, String source) {
    }

    /** 不同指标的计数单位分别是问答轮数、需求条数、申请份数、检查项数和演练题数。 */
    public record Counts(long total, long met, long missed, long pending) {
        public Counts {
            if (total < 0 || met < 0 || missed < 0 || pending < 0 || met > total || missed > total - met
                    || total - met - missed != pending) {
                throw new IllegalArgumentException("评分依据数量不一致");
            }
        }

        State state() {
            if (pending == total) {
                return State.WAITING;
            }
            return pending > 0 ? State.PARTIAL : State.SCORED;
        }
    }

    public record Points(int weight, BigDecimal earned, BigDecimal lost, BigDecimal pending, int excluded) {

        @JsonProperty
        public int applicable() {
            return weight - excluded;
        }

        static Points exclude(int weight) {
            return new Points(weight, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, weight);
        }

        static Points allocate(int weight, Counts counts) {
            var maximum = BigDecimal.valueOf(weight);
            if (counts.total() == 0) {
                return new Points(weight, BigDecimal.ZERO, BigDecimal.ZERO, maximum, 0);
            }
            // 分别取“已得”和“已确定”的累计边界，避免三等份独立四舍五入导致分值不守恒。
            var earned = fraction(maximum, counts.met(), counts.total());
            var settled = fraction(maximum, counts.met() + counts.missed(), counts.total());
            return new Points(weight, earned, settled.subtract(earned), maximum.subtract(settled), 0);
        }

        private static BigDecimal fraction(BigDecimal weight, long count, long total) {
            return weight.multiply(BigDecimal.valueOf(count)).divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
        }

        Points plus(Points other) {
            return new Points(weight + other.weight, earned.add(other.earned), lost.add(other.lost),
                    pending.add(other.pending), excluded + other.excluded);
        }

        BigDecimal percentage(BigDecimal value) {
            return value.multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(applicable()), 2, RoundingMode.HALF_UP);
        }
    }
}
