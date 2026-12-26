package com.devarena.requirement.vo;

import java.util.List;

import com.devarena.requirement.model.RequirementSource;

public record RequirementAnswer(long projectId, String answer, List<RequirementSource> sources,
                                List<ToolCall> toolCalls) {

    /** 按执行顺序返回，省略模型原始参数、提示词和未被引用的记录。 */
    public record ToolCall(String name, int resultCount, boolean hasMore) {
    }
}
