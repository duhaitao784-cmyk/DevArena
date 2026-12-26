package com.devarena.conversation.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.devarena.common.persistence.UpdatableEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("conversation")
public class Conversation extends UpdatableEntity {

    private Long projectId;
    private String sessionId;
    private String title;
    private Long extractedThrough;
}
