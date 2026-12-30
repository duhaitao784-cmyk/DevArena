package com.devarena.agent.requirement;

import java.util.List;

import com.devarena.TestExecutions;
import com.devarena.common.exception.ApiException;
import com.devarena.requirement.entity.Requirement.Kind;
import com.devarena.requirement.model.InterviewBatch;
import com.devarena.requirement.model.InterviewTurn;
import com.devarena.requirement.model.RequirementCandidate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class RequirementExtractorTest {

    private static final String QUOTE = "按门店当地日期计算，今天算第 0 天，从今天到第 7 天都可以预约，含首尾两天。";
    private static final List<InterviewTurn> TURNS = List.of(new InterviewTurn("能提前 17 天吗？", 42, QUOTE));
    private static final String VALID = """
            {"requirements":[{"sourceMessageId":42,"sourceQuote":"%s","kind":"CONSTRAINT",
             "title":"可预约日期","description":"最早可提前 7 天预约。"}]}
            """.formatted(QUOTE);

    @Test
    void analystSkipsEmptyBatchesAndOnlyReturnsVerifiedCandidates() {
        var batch = new InterviewBatch(0, TURNS);
        var questions = mock(RequirementQuestionAnswerer.class);
        var analyst = new RequirementAnalystAgent((turns, activity) -> {
            assertThat(turns).isEqualTo(TURNS);
            return AiRequirementExtractor.parse(VALID);
        }, questions);
        assertThat(analyst.execute(new InterviewBatch(0, List.of()), TestExecutions.analyst())).isEmpty();
        var drafts = analyst.execute(batch, TestExecutions.analyst());
        assertThat(drafts).hasSize(1);
        assertThatThrownBy(drafts::clear).isInstanceOf(UnsupportedOperationException.class);
        var ungrounded = new RequirementAnalystAgent(
                (turns, activity) -> AiRequirementExtractor.parse(VALID.replace("42", "41")), questions);
        assertThatThrownBy(() -> ungrounded.execute(batch, TestExecutions.analyst()))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.error().code()).isEqualTo("INVALID_EXTRACTION"));
        verifyNoInteractions(questions);
    }

    @Test
    void checksJsonAndGroundsOnlyInTheAnswer() {
        var results = AiRequirementExtractor.parse(VALID);
        RequirementEvidence.verify(TURNS, results);
        assertThat(results).singleElement().satisfies(r -> {
            assertThat(r.kind()).isEqualTo(Kind.CONSTRAINT);
            assertThat(r.sourceMessageId()).isEqualTo(42);
            assertThat(r.sourceQuote()).isEqualTo(QUOTE);
        });
        assertThat(AiRequirementExtractor.parse("```json\n" + VALID + "```")).isEqualTo(results);
        assertThat(AiRequirementExtractor.parse("{\"requirements\":[]}")).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "格式错误", "null", "[]", "{}", "{\"requirements\":null}",
            "{\"requirements\":{}}", "{\"requirements\":[null]}", "{\"requirements\":[]}{}",
            "{\"requirements\":[],\"status\":\"CONFIRMED\"}", "{\"requirements\":[],\"requirements\":[]}"})
    void refusesMalformedResponsesWithoutExposingTheirContents(String output) {
        assertThatThrownBy(() -> AiRequirementExtractor.parse(output))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.error().code()).isEqualTo("INVALID_EXTRACTION"));
    }

    @Test
    void refusesCoercedIdsOverlongValuesAndExtraFields() {
        for (var invalid : List.of(VALID.replace("42", "\"42\""), VALID.replace("42", "42.0"),
                VALID.replace("42", "9223372036854775808"), VALID.replace("CONSTRAINT", "OPEN_QUESTION"),
                VALID.replace("可预约日期", " "), VALID.replace("可预约日期", "字".repeat(201)),
                VALID.replace("可预约日期", "标题\",\"version\":1,\"id\":\"1"),
                VALID.replace("\"可预约日期\"", "false"), " ".repeat(65536) + VALID)) {
            assertThatThrownBy(() -> RequirementEvidence.verify(TURNS, AiRequirementExtractor.parse(invalid)))
                    .isInstanceOf(ApiException.class);
        }
    }

    @Test
    void rejectsStudentProposalsFabricatedNumbersAndUnrelatedEvidence() {
        for (var invalid : List.of(VALID.replace(QUOTE, "能提前 17 天吗？"), VALID.replace("42", "41"),
                VALID.replace("最早可提前 7 天", "最早可提前 17 天"), VALID.replace("含首尾两天", "周末除外"),
                VALID.replace("可预约日期", "提前 30 天"))) {
            assertThatThrownBy(() -> RequirementEvidence.verify(TURNS, AiRequirementExtractor.parse(invalid)))
                    .isInstanceOfSatisfying(ApiException.class,
                            ex -> assertThat(ex.error().code()).isEqualTo("INVALID_EXTRACTION"));
        }
    }

    @Test
    void demoPreservesTheWindowBoundaryOnlyWhenTheClientActuallySaidIt() {
        String full = QUOTE + "开始时间正好是现在可以订，已经过去的时段不能订。";
        var turns = List.of(new InterviewTurn("能提前几天？", 2, QUOTE),
                new InterviewTurn("现在能订吗？", 4, "【本地演示】" + full));
        var result = new DemoRequirementExtractor().extract(turns, TestExecutions.analyst());
        RequirementEvidence.verify(turns, result);
        assertThat(result).extracting(RequirementCandidate::sourceQuote).containsExactly(QUOTE, full);
    }

    @Test
    void demoUsesDisclosedRepliesOnlyAndPreservesNegotiableLanguage() {
        String preference = "我倾向于让顾客至少提前 30 分钟取消，正好到这个时间也可以。具体时长能商量。";
        var turns = List.of(new InterviewTurn(QUOTE, 2, "还没商量好。"),
                new InterviewTurn("取消时间和迟到怎么办？", 4, "【本地演示】" + preference + "店里还没定过迟到多久释放座位。"));
        var result = new DemoRequirementExtractor().extract(turns, TestExecutions.analyst());
        RequirementEvidence.verify(turns, result);
        assertThat(result).extracting(RequirementCandidate::sourceQuote).containsExactly(preference);
        assertThat(result.getFirst().kind()).isEqualTo(Kind.PREFERENCE);
    }
}
