package com.devarena.requirement.model;

import com.devarena.requirement.entity.Requirement;

/** 模型无权选择项目、状态、版本或数据库主键。 */
public record RequirementCandidate(long sourceMessageId, String sourceQuote, Requirement.Kind kind,
                                   String title, String description) {
}
