package com.devarena.conversation.vo;

import java.util.List;

public record ConversationDetailResponse(ConversationResponse conversation, List<MessageResponse> messages,
                                         boolean hasEarlier) {
}
