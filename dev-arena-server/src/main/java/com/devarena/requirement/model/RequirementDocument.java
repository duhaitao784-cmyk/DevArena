package com.devarena.requirement.model;

import java.util.List;
import java.util.Locale;

import com.devarena.project.entity.Project;
import com.devarena.requirement.entity.Requirement;

import static com.devarena.common.markdown.Markdown.plain;

/** 清单只接收当前生效的字段，未决申请、采访原文和内部意见不进入文档。 */
public final class RequirementDocument {

    private RequirementDocument() {
    }

    public record Entry(long id, int version, Requirement.Kind kind, String title, String description,
                        Long changeRequestId) {
    }

    public static String render(Project project, List<Entry> entries) {
        var text = new StringBuilder("# ").append(plain(project.getName())).append(" · 已确认需求\n\n")
                .append("项目 ").append(project.getId()).append(" · 场景 ").append(plain(project.getScenarioId()))
                .append(" · 场景版本 ").append(project.getScenarioRevision())
                .append(" · 共 ").append(entries.size()).append(" 条\n");
        for (var entry : entries) {
            text.append("\n## REQ-").append(String.format(Locale.ROOT, "%03d", entry.id()))
                    .append(" · ").append(plain(entry.title())).append("\n\n")
                    .append("需求版本 ").append(entry.version()).append(" · ").append(label(entry.kind()));
            if (entry.changeRequestId() != null) {
                text.append(" · 变更申请 ").append(entry.changeRequestId());
            }
            text.append("\n\n**内容** ").append(plain(entry.description())).append("\n");
        }
        return text.toString();
    }

    private static String label(Requirement.Kind kind) {
        return switch (kind) {
            case FEATURE -> "功能诉求";
            case CONSTRAINT -> "硬性约束";
            case PREFERENCE -> "可协商偏好";
            case FACT -> "经营事实";
            case null -> "未分类";
        };
    }
}
