package com.devarena.requirement.model;

import com.devarena.common.exception.ApiException;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.vo.RequirementResponse;

/** 校正草稿和提出变更共用相同的字段规则。来源、状态、版本不属于可替换的内容。 */
public record RequirementContent(String title, String description, Requirement.Kind kind) {

    public static RequirementContent revise(RequirementResponse current, String title, String description,
                                            Requirement.Kind kind) {
        String nextTitle = title == null ? current.title() : title.strip();
        String nextDescription = description == null ? current.description() : description.strip();
        var nextKind = kind == null ? current.kind() : kind;
        if (nextTitle.isBlank() || nextDescription.isBlank()) {
            throw ApiException.invalid("需求标题和描述不能为空");
        }
        if (nextTitle.equals(current.title()) && nextDescription.equals(current.description())
                && nextKind == current.kind()) {
            throw ApiException.invalid("请至少修改标题、描述或需求类型中的一项");
        }
        return new RequirementContent(nextTitle, nextDescription, nextKind);
    }
}
