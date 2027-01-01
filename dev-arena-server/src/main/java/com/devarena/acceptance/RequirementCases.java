package com.devarena.acceptance;

import java.util.HashSet;
import java.util.List;

import com.devarena.acceptance.StudyRoomSuite.Step;
import com.devarena.common.exception.ApiException;
import com.devarena.requirement.entity.Requirement.Kind;

/** 验收只保存追溯所需的版本、标题和关联，不复制需求正文、对话或来源原文。 */
public record RequirementCases(long requirementId, int requirementVersion, String title, Kind kind,
                               int mappingVersion, List<String> caseIds) {

    private static final List<String> CURRENT_IDS = StudyRoomSuite.current().cases().stream()
            .map(StudyRoomSuite.Case::id).toList();
    public static final List<String> WINDOW_CASES = List.of(Step.LAST_BOOKABLE_DAY.name(), Step.OUTSIDE_WINDOW.name());

    public RequirementCases {
        // 历史快照可以来自旧套件。这里只检查记录自身，不能用当前编号列表改写旧关联。
        if (requirementId <= 0 || requirementVersion <= 0 || title == null || title.isBlank()
                || mappingVersion < 0 || caseIds == null || mappingVersion == 0 && !caseIds.isEmpty()
                || caseIds.stream().anyMatch(id -> id == null || id.isBlank())
                || new HashSet<>(caseIds).size() != caseIds.size()) {
            throw new IllegalArgumentException("需求与用例关联记录不完整");
        }
        caseIds = List.copyOf(caseIds);
    }

    boolean matchesCurrentSuite() {
        return CURRENT_IDS.containsAll(caseIds);
    }

    static List<String> ordered(List<String> ids) {
        var selected = new HashSet<>(ids);
        if (selected.size() != ids.size()) {
            throw ApiException.invalid("验收用例编号不能重复");
        }
        var ordered = CURRENT_IDS.stream().filter(selected::contains).toList();
        if (ordered.size() != ids.size()) {
            throw ApiException.invalid("请使用当前自习室验收套件中的用例编号");
        }
        return ordered;
    }

    /** 仅对能明确对应现有检查的标题给出候选。取消动作没有验证取消提前量。 */
    List<String> suggestions() {
        if (kind == Kind.PREFERENCE) {
            return List.of();
        }
        return switch (title) {
            case "可提前预约的日期范围", "预约日期范围", "预约窗口" -> WINDOW_CASES;
            case "门店营业时间", "营业时间限制" -> List.of(Step.OUTSIDE_HOURS.name());
            case "选择预约时间和座位", "顾客自主选座" -> List.of(Step.SELECT_SEAT.name(), Step.CREATE.name());
            case "座位冲突", "座位预约冲突", "防止重复占座" ->
                    List.of(Step.HIDE_OCCUPIED.name(), Step.REJECT_OVERLAP.name());
            case "取消后释放座位" -> List.of(Step.RELEASE.name(), Step.REBOOK.name());
            default -> List.of();
        };
    }
}
