package com.devarena.requirement.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.devarena.common.persistence.BaseEntity;
import com.devarena.requirement.model.BookingWindowChange;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("requirement_change_request")
public class RequirementChangeRequest extends BaseEntity {

    private Long projectId;
    private Long requirementId;
    private Integer baseVersion;
    private String proposedTitle;
    private String proposedDescription;
    private Requirement.Kind proposedKind;
    private String reason;
    private String impact;
    private Long sourceMessageId;
    private String sourceQuote;
    private Status status;
    private String decisionReason;
    private Integer appliedVersion;
    private LocalDateTime decidedAt;
    private Long windowBaseChangeId;
    private Integer windowFromDays;
    private Integer windowToDays;
    private Long clientTaskId;

    public BookingWindowChange windowChange() {
        return windowToDays == null ? null : new BookingWindowChange(windowBaseChangeId, windowFromDays, windowToDays);
    }

    // 从固定的历史版本和本次引用的消息读取，避免后续改动影响旧申请的展示。
    @TableField(exist = false)
    private String baseSnapshot;
    @TableField(exist = false)
    private String sourceSessionId;
    @TableField(exist = false)
    private Long sourceSequenceNo;

    public enum Status { PENDING, APPROVED, REJECTED }
}
