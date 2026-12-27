package com.devarena.scoring;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.devarena.scoring.ScoringRules.Area;
import com.devarena.scoring.ScoringRules.Dimension;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScoringRulesTest {

    @Test
    void packagedRulesHaveOneOfEachImplementedMetricAndExactlyOneHundredPoints() throws IOException {
        var rules = ScoringRules.load();
        assertThat(rules.version()).isEqualTo("1.0.2");
        assertThat(rules.maxScore()).isEqualTo(100);
        assertThat(rules.dimensions()).extracting(Dimension::id).containsExactly(Area.values());
        assertThat(rules.dimensions()).extracting(Dimension::points).containsExactly(25, 15, 35, 25);
        assertThat(rules.dimensions()).flatExtracting(Dimension::rules).extracting(ScoringRules.Rule::id)
                .containsExactlyInAnyOrder(ScoringRules.Metric.values());
        assertThatThrownBy(() -> rules.dimensions().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> rules.dimensions().getFirst().rules().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsUnknownPropertiesTrailingDocumentsDuplicateKeysAndImplicitTypeConversions() throws IOException {
        var source = new ClassPathResource("scoring/project-rules.json").getContentAsString(StandardCharsets.UTF_8);
        for (var changed : List.of(
                source + "\n{}",
                source.replace("\"version\":", "\"version\":\"9.9.9\", \"version\":"),
                source.replace("\"version\":", "\"unknown\":0,\"version\":"),
                source.replace("\"version\":", "\"maxScore\":200,\"version\":"),
                source.replace("\"version\":", "\"policy\":[\"unknown\"],\"version\":"),
                source.replace("\"rules\":", "\"points\":1,\"rules\":"),
                source.replace("\"1.0.2\"", "\" \""),
                source.replace("\"需求分析\"", "1.5"),
                source.replace("\"需求分析\"", "\"\""),
                source.replace("\"TURN_ANALYSIS\"", "\"UNKNOWN\""),
                source.replace("\"TURN_ANALYSIS\"", "0"),
                source.replace("\"points\": 5", "\"points\": \"5\""),
                source.replace("\"points\": 5", "\"points\": 5.1"),
                source.replace("\"points\": 5", "\"points\": 4"),
                source.replace("\"points\": 5", "\"points\": 0"),
                source.replace("\"points\": 5", "\"points\": 5000000000"),
                source.replace("\"points\": 5", "\"points\": null"))) {
            assertThat(changed).isNotEqualTo(source);
            assertThatThrownBy(() -> ScoringRules.parse(changed), "应拒绝的输入 %s", changed)
                    .isInstanceOf(RuntimeException.class);
        }
    }

    @Test
    void sumAloneCannotJustifyDuplicatedMissingOrMisplacedMetrics() throws IOException {
        var dimensions = new ArrayList<>(ScoringRules.load().dimensions());
        var first = dimensions.getFirst();
        var rows = first.rules();
        dimensions.set(0, new Dimension(first.id(), first.title(), List.of(rows.get(0), rows.get(1), rows.get(1))));
        assertThatThrownBy(() -> new ScoringRules("1.0.2", dimensions)).hasMessageContaining("重复");
        dimensions.set(0, new Dimension(first.id(), first.title(), rows.subList(0, 2)));
        assertThatThrownBy(() -> new ScoringRules("1.0.2", dimensions)).hasMessageContaining("不完整");
        dimensions.set(0, new Dimension(Area.IMPLEMENTATION, first.title(), rows));
        assertThatThrownBy(() -> new ScoringRules("1.0.2", dimensions)).hasMessageContaining("维度");
        dimensions.set(0, first);
        dimensions.add(first);
        assertThatThrownBy(() -> new ScoringRules("1.0.2", dimensions)).hasMessageContaining("重复");
    }
}
