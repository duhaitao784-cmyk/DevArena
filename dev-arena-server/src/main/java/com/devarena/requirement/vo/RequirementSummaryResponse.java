package com.devarena.requirement.vo;

import java.util.Map;

import com.devarena.requirement.entity.Requirement;

/** 状态数量覆盖整个项目，提取进度仅对应选中的会话。两者来自同一个只读快照。 */
public record RequirementSummaryResponse(long projectId, Map<Requirement.Status, Long> counts,
                                         int batchRounds, SessionProgress session) {

    public record SessionProgress(String sessionId, String title, long latestSequence, long extractedThrough) {
    }
}
