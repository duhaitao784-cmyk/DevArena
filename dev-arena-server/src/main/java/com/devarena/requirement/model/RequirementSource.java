package com.devarena.requirement.model;

import com.devarena.requirement.entity.Requirement;

/** 工具和回答共用的需求投影。只包含业务字段，历史版本会显式标注为非当前版本。 */
public record RequirementSource(long id, int version, Requirement.Status status, Requirement.Kind kind,
                                String title, String description, boolean currentVersion) {
}
