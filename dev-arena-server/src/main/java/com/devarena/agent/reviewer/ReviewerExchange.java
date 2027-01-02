package com.devarena.agent.reviewer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import com.devarena.agent.reviewer.ProjectFeedback.NextStep;
import com.devarena.agent.reviewer.ProjectFeedback.Strength;
import com.devarena.clienttask.DeliveryReview;
import com.devarena.common.exception.ApiException;
import com.devarena.scoring.ProjectScore;
import com.devarena.scoring.ScoringRules.Metric;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.http.HttpStatus;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 出站只列出允许交给模型的汇总字段。入站逐条匹配评审计划，来源、事实、分数及顺序始终由服务端保留。 */
final class ReviewerExchange {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final Pattern PROSE = Pattern.compile("[\\p{IsHan} ，。、；！？：‘’“”（）《》「」…—]+");
    private static final Pattern GRADE = Pattern.compile("满分|[零〇一二两三四五六七八九十百千万壹贰叁肆伍陆柒捌玖拾佰点]+分|分数|总分|评级|打分");
    private static final Pattern DELIVERY_CLAIM = Pattern.compile(
            "交付|返工|收货|试订|旧单|王经理|专项复测|批量复测|回归练习|回归清单|错题|甲方.{0,8}(?:通过|确认完成|认可|验收|接受)|扣分");

    private ReviewerExchange() {
    }

    private record Fact(Metric metric, String title, ProjectScore.State state, String evidence) {
    }

    private record Goal(Metric metric, String goal) {
    }

    private record Coverage(int linked, int linkedButUnverified, int unlinked) {
    }

    private record Delivery(DeliveryReview.Totals totals, String evidence, String goal, List<String> questions) {
        static Delivery of(DeliveryAdvice advice) {
            if (advice == null || advice.performance().totals().attempts() == 0) {
                return null;
            }
            // 不发送题目、练习编号、应用信息或建议原文。清单计数只用于选择追问，不计入评分。
            var summary = advice.regression();
            String evidence = advice.evidence();
            if (summary != null) {
                evidence += "回归清单共 " + summary.total() + " 项，已验证 " + summary.verified()
                        + " 项，失败 " + summary.failed() + " 项，阻塞 " + summary.blocked()
                        + " 项，待验证 " + summary.pending() + " 项，其中旧结论 " + summary.stale()
                        + " 项。历史反复失败 " + summary.repeated() + " 项，清理待核实 " + summary.cleanupReviews() + " 项。";
            }
            return new Delivery(advice.performance().totals(), evidence, advice.goal(),
                    DeliveryAdvice.questions(advice.task().stage(), summary));
        }
    }

    private record Brief(String rulesVersion, ProjectScore.Status status, BigDecimal score, ProjectScore.Range range,
                         ProjectScore.Points points, Coverage coverage, List<Fact> facts,
                         List<Metric> strengths, List<Goal> nextSteps,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Delivery delivery) {
    }

    static String input(ProjectFeedback plan) {
        var score = plan.assessment();
        var coverage = score.verification().coverage();
        var links = new Coverage(coverage.covered(), coverage.notRun(), coverage.uncovered());
        var facts = score.dimensions().stream().flatMap(d -> d.items().stream())
                .map(item -> new Fact(item.id(), item.title(), item.state(), item.detail())).toList();
        return JSON.writeValueAsString(new Brief(score.rulesVersion(), score.status(), score.score(), score.range(),
                score.points(), links, facts, plan.strengths().stream().map(Strength::metric).toList(),
                plan.nextSteps().stream().map(step -> new Goal(step.metric(), step.goal())).toList(),
                Delivery.of(plan.delivery())));
    }

    static ProjectFeedback read(String raw, ProjectFeedback plan, String provider) {
        if (raw == null || raw.isBlank() || raw.length() > 16_384) {
            throw invalid();
        }
        String body = raw.strip();
        if (body.startsWith("```json") && body.endsWith("```") && body.length() >= 10) {
            body = body.substring(7, body.length() - 3).strip();
        }
        try {
            var root = JSON.readTree(body);
            var delivery = plan.delivery();
            var brief = Delivery.of(delivery);
            if (!root.isObject() || root.size() != (brief == null ? 3 : 4)) {
                throw invalid();
            }
            if (brief != null) {
                var question = root.path("deliveryQuestion");
                if (!question.isString() || !brief.questions().contains(question.asString())) {
                    throw invalid();
                }
                delivery = delivery.withQuestion(question.asString());
            }
            var comments = array(root, "strengths", plan.strengths().size());
            var suggestions = array(root, "nextSteps", plan.nextSteps().size());
            var strengths = new ArrayList<Strength>();
            var steps = new ArrayList<NextStep>();
            for (var original : plan.strengths()) {
                var row = comments.get(strengths.size());
                requireMetric(row, original.metric(), 2);
                strengths.add(new Strength(original.metric(), original.evidence(), original.source(), text(row, "comment")));
            }
            for (var original : plan.nextSteps()) {
                var row = suggestions.get(steps.size());
                requireMetric(row, original.metric(), 3);
                steps.add(new NextStep(original.priority(), original.metric(), original.evidence(), original.source(),
                        original.goal(), text(row, "action"), text(row, "verify")));
            }
            var summary = text(root, "summary");
            if (brief != null && (claim(summary) || strengths.stream().anyMatch(s -> claim(s.comment()))
                    || steps.stream().anyMatch(s -> claim(s.action()) || claim(s.verify())))) {
                throw invalid();
            }
            return new ProjectFeedback(plan.agentId(), ProjectFeedback.Mode.LIVE, provider, ProjectFeedback.Status.GENERATED,
                    plan.assessment(), summary, strengths, steps, delivery);
        } catch (JacksonException ex) {
            // 不把可能包含模型正文的解析异常传入日志、执行记录或响应。
            throw invalid();
        }
    }

    private static boolean claim(String value) {
        return DELIVERY_CLAIM.matcher(value.replace(" ", "")).find();
    }

    private static JsonNode array(JsonNode node, String key, int expected) {
        var rows = node.path(key);
        if (!rows.isArray() || rows.size() != expected) {
            throw invalid();
        }
        return rows;
    }

    private static void requireMetric(JsonNode row, Metric metric, int fields) {
        if (!row.isObject() || row.size() != fields || !row.path("metric").isString()
                || !row.get("metric").asString().equals(metric.name())) {
            throw invalid();
        }
    }

    private static String text(JsonNode row, String key) {
        var node = row.path(key);
        if (!node.isString()) {
            throw invalid();
        }
        var value = node.asString().strip();
        if (value.length() < 4 || value.length() > 180 || !PROSE.matcher(value).matches()
                || value.codePoints().filter(Character::isIdeographic).count() < 4 || GRADE.matcher(value).find()) {
            throw invalid();
        }
        return value;
    }

    static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "INVALID_REVIEW_RESPONSE",
                "评审结果格式或指标引用不符合要求，请先查看原始评分和复盘记录");
    }
}
