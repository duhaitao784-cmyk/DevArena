package com.devarena.requirement.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.devarena.common.persistence.UpdatableEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("requirement")
public class Requirement extends UpdatableEntity {

    private Long projectId;
    private Long sourceMessageId;
    private String sourceQuote;
    private Kind kind;
    private String title;
    private String description;
    private Status status;
    private Integer version;

    public enum Status { DRAFT, CONFIRMED, REJECTED }

    public enum Kind { FEATURE, CONSTRAINT, PREFERENCE, FACT }
}
