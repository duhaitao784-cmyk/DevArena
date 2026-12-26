package com.devarena.evaluation;

import java.util.List;
import java.util.Map;

import com.devarena.requirement.entity.Requirement.Kind;
import com.devarena.requirement.entity.Requirement.Status;
import com.devarena.requirement.mapper.RequirementLookupMapper;
import com.devarena.requirement.model.RequirementSource;

/** 只在评测中实例化。与正式查询保持相同的项目边界、当前版本筛选和分页约定。 */
final class EvaluationRequirements implements RequirementLookupMapper {

    private static final Map<String, Long> PROJECTS = Map.of("study-room", 101L, "tea-shop", 102L);

    // 按编号和版本倒序。特意保留草稿、历史版本和已驳回项，便于发现过滤错误。
    private static final Map<Long, List<RequirementSource>> ROWS = Map.of(
            101L, List.of(
                    new RequirementSource(13, 1, Status.DRAFT, Kind.CONSTRAINT,
                            "预约范围", "从今天到第 7 天均可预约。", true),
                    new RequirementSource(12, 2, Status.CONFIRMED, Kind.PREFERENCE,
                            "取消预约", "希望顾客至少提前 30 分钟取消。", true),
                    new RequirementSource(12, 1, Status.DRAFT, Kind.PREFERENCE,
                            "取消预约", "希望顾客至少提前 60 分钟取消。", false)),
            102L, List.of(
                    new RequirementSource(23, 1, Status.REJECTED, Kind.FEATURE,
                            "退款建议", "制作中也可以全额退款。", true),
                    new RequirementSource(22, 1, Status.DRAFT, Kind.FEATURE,
                            "逐杯选择口味", "每杯单独选择甜度和冰量。", true),
                    new RequirementSource(21, 1, Status.CONFIRMED, Kind.PREFERENCE,
                            "等候时间", "平时希望 10 分钟内取餐，高峰期延长时要提前告知。", true)));

    static long project(String scenarioId) {
        Long project = PROJECTS.get(scenarioId);
        if (project == null) {
            throw new IllegalArgumentException("缺少评测项目样本 " + scenarioId);
        }
        return project;
    }

    static List<RequirementSource> rows(long projectId) {
        return ROWS.getOrDefault(projectId, List.of());
    }

    @Override
    public List<RequirementSource> search(long projectId, String keyword, boolean confirmedOnly, int limit, int offset) {
        return rows(projectId).stream()
                .filter(RequirementSource::currentVersion)
                .filter(row -> !confirmedOnly || row.status() == Status.CONFIRMED)
                .filter(row -> row.title().contains(keyword) || row.description().contains(keyword))
                .skip(offset).limit(limit).toList();
    }

    @Override
    public List<RequirementSource> history(long projectId, long requirementId, int limit, int offset) {
        return rows(projectId).stream().filter(row -> row.id() == requirementId).skip(offset).limit(limit).toList();
    }
}
