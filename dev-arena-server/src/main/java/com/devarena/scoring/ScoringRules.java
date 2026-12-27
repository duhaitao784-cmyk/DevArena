package com.devarena.scoring;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.Assert;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;

/** 公开规则与实际分值共用同一份配置。配置只能选择已实现的指标，不能执行表达式。 */
public record ScoringRules(String version, List<Dimension> dimensions) {

    @JsonProperty
    public int maxScore() {
        return dimensions.stream().mapToInt(Dimension::points).sum();
    }

    @JsonProperty
    public List<String> policy() {
        return List.of("各指标按份数比例计分。已得分和已确定分分别四舍五入至两位小数，差额为失分。",
                "得分除以适用分值后乘 100。未发生变更申请时排除对应权重。",
                "证据不全时只给出当前分数区间。尚无证据、场景无法评估或当前清理待核对时不公布总分和区间。",
                "评分反映已记录的处理进度和验证结果，不评判沟通质量、审批理由或排障思路。");
    }

    public enum Area { REQUIREMENTS, CHANGES, IMPLEMENTATION, INCIDENTS }

    public enum Metric {
        TURN_ANALYSIS(Area.REQUIREMENTS),
        REQUIREMENT_REVIEW(Area.REQUIREMENTS),
        SOURCE_TRACE(Area.REQUIREMENTS),
        CHANGE_RESOLUTION(Area.CHANGES),
        ACCEPTANCE_CHECKS(Area.IMPLEMENTATION),
        REQUIREMENT_VERIFICATION(Area.IMPLEMENTATION),
        INCIDENT_RESULTS(Area.INCIDENTS);

        private final Area area;

        Metric(Area area) {
            this.area = area;
        }
    }

    public record Rule(Metric id, String title, int points, String description) {
        public Rule {
            Assert.notNull(id, "缺少评分指标");
            Assert.hasText(title, id + " 缺少标题");
            Assert.isTrue(points > 0 && points <= 100, id + " 分值应为 1 至 100 的整数");
            Assert.hasText(description, id + " 缺少计分说明");
        }
    }

    public record Dimension(Area id, String title, List<Rule> rules) {
        public Dimension {
            Assert.notNull(id, "缺少评分维度");
            Assert.hasText(title, id + " 缺少标题");
            Assert.notEmpty(rules, id + " 缺少指标");
            rules = List.copyOf(rules);
        }

        @JsonProperty
        public int points() {
            return rules.stream().mapToInt(Rule::points).sum();
        }
    }

    public ScoringRules {
        Assert.isTrue(version != null && version.matches("[0-9]+[.][0-9]+[.][0-9]+"), "无效的评分规则版本");
        Assert.notEmpty(dimensions, "缺少评分维度");
        dimensions = List.copyOf(dimensions);
        var areas = EnumSet.noneOf(Area.class);
        var metrics = EnumSet.noneOf(Metric.class);
        for (var dimension : dimensions) {
            Assert.isTrue(areas.add(dimension.id()), "重复的评分维度 " + dimension.id());
            for (var rule : dimension.rules()) {
                Assert.isTrue(rule.id().area == dimension.id(), "评分指标所在维度有误 " + rule.id());
                Assert.isTrue(metrics.add(rule.id()), "重复的评分指标 " + rule.id());
            }
        }
        Assert.isTrue(areas.equals(EnumSet.allOf(Area.class)) && metrics.equals(EnumSet.allOf(Metric.class)),
                "评分维度或指标不完整");
        Assert.isTrue(dimensions.stream().mapToInt(Dimension::points).sum() == 100, "总分必须为 100");
    }

    static ScoringRules load() throws IOException {
        var resource = new ClassPathResource("scoring/project-rules.json");
        return parse(resource.getContentAsString(StandardCharsets.UTF_8));
    }

    static ScoringRules parse(String json) {
        return JsonMapper.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .withCoercionConfig(String.class, config -> config
                        .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
                .build().readValue(json, ScoringRules.class);
    }
}
