package com.devarena.conversation.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.devarena.common.persistence.BaseEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("message")
public class ChatMessage extends BaseEntity {

    private Long projectId;
    private Long conversationId;
    private Long sequenceNo;
    private Role role;
    private String content;

    public enum Role { USER, ASSISTANT }
}
