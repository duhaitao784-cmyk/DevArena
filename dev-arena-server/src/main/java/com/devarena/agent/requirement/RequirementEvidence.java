package com.devarena.agent.requirement;

import java.util.HashMap;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.devarena.common.exception.ApiException;
import com.devarena.requirement.model.InterviewTurn;
import com.devarena.requirement.model.RequirementCandidate;
import org.springframework.http.HttpStatus;

/** 只接受本批甲方消息的连续原文，任何一条不合格都不能推进会话进度。 */
public final class RequirementEvidence {

    private static final Pattern NUMBER = Pattern.compile("\\p{Nd}+(?:[.:：]\\p{Nd}+)*");

    private RequirementEvidence() {
    }

    public static void verify(List<InterviewTurn> turns, List<RequirementCandidate> candidates) {
        var answers = new HashMap<Long, String>();
        turns.forEach(turn -> answers.put(turn.sourceMessageId(), turn.answer()));
        for (var candidate : candidates) {
            String answer = answers.get(candidate.sourceMessageId());
            String quote = candidate.sourceQuote();
            if (answer == null || !valid(quote, 600) || !answer.contains(quote)
                    || !valid(candidate.title(), 200) || !valid(candidate.description(), 1000)
                    || candidate.kind() == null) {
                throw invalid();
            }
            // 避免把学员建议的数字当成甲方已经提出的条件，例如把 7 天误写成 17 天。
            var numbers = NUMBER.matcher(quote).results().map(MatchResult::group).collect(Collectors.toSet());
            String draft = candidate.title() + "\n" + candidate.description();
            if (!NUMBER.matcher(draft).results().allMatch(match -> numbers.contains(match.group()))) {
                throw invalid();
            }
        }
    }

    private static boolean valid(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max;
    }

    static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "INVALID_EXTRACTION",
                "提取结果格式不正确或缺少甲方原文依据，本批未保存，请重试");
    }
}
