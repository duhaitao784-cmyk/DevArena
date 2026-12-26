package com.devarena.requirement.model;

import java.util.ArrayList;
import java.util.List;

import com.devarena.common.exception.ChatException;
import com.devarena.conversation.entity.ChatMessage;

/** 按问答切分，每次从上次已提交的进度开始。 */
public record InterviewBatch(long previous, List<InterviewTurn> turns) {

    public static final int MESSAGE_LIMIT = 20;

    public InterviewBatch {
        turns = List.copyOf(turns);
    }

    public static InterviewBatch from(long previous, List<ChatMessage> rows) {
        var turns = new ArrayList<InterviewTurn>();
        int count = Math.min(rows.size(), MESSAGE_LIMIT);
        if (count % 2 != 0) {
            throw ChatException.incompleteHistory();
        }
        for (int i = 0; i < count; i += 2) {
            var question = rows.get(i);
            var answer = rows.get(i + 1);
            if (question.getSequenceNo() != previous + i + 1 || answer.getSequenceNo() != previous + i + 2
                    || question.getRole() != ChatMessage.Role.USER || answer.getRole() != ChatMessage.Role.ASSISTANT) {
                throw ChatException.incompleteHistory();
            }
            turns.add(new InterviewTurn(question.getContent(), answer.getId(), answer.getContent()));
        }
        return new InterviewBatch(previous, turns);
    }

    public long through() {
        return previous + 2L * turns.size();
    }
}
