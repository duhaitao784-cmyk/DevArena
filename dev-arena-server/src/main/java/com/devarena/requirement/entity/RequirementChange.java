package com.devarena.requirement.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.devarena.common.persistence.BaseEntity;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("requirement_change")
public class RequirementChange extends BaseEntity {

    private Long requirementId;
    private Integer version;
    private ChangeType changeType;
    /** 变更后的需求快照，由 MySQL 的 JSON 列校验。 */
    private String snapshot;
    private String reason;
    @TableField(exist = false)
    private Long changeRequestId;

    public enum ChangeType { CREATED, UPDATED, CONFIRMED, REJECTED, REOPENED }
}
