package com.devarena.requirement;

import java.util.List;

import com.devarena.project.entity.Project;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.model.RequirementDocument;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RequirementDocumentTest {

    @Test
    void generatedTextCannotTurnInterviewContentIntoMarkup() {
        var project = new Project();
        project.setName("练习\n# 伪造标题");
        project.setScenarioId("study-room");
        project.setScenarioRevision(1);
        var item = new RequirementDocument.Entry(7, 3, Requirement.Kind.FEATURE, "预约\r\n## 另一条需求",
                "![广告](https://example.org/track)\n<script>正文</script>**加粗** 📚", 9L);
        String markdown = RequirementDocument.render(project, List.of(item));
        assertThat(markdown).contains("## REQ-007", "功能诉求", "需求版本 3", "变更申请 9", "📚")
                .doesNotContain("![广告]", "<script>", "**加粗**", "\n# 伪造标题", "\n## 另一条需求");
        assertThat(markdown.lines().filter(line -> line.startsWith("#")).count()).isEqualTo(2);
    }

    @Test
    void distinctLabelsAndLargeIdsArePreserved() {
        var project = new Project();
        project.setName("演练");
        project.setScenarioId("tea-shop");
        project.setScenarioRevision(1);
        var items = List.of(new RequirementDocument.Entry(1234, 2, Requirement.Kind.CONSTRAINT, "标题", "描述", null),
                new RequirementDocument.Entry(1235, 4, Requirement.Kind.PREFERENCE, "标题", "描述", null),
                new RequirementDocument.Entry(1236, 6, Requirement.Kind.FACT, "标题", "描述", null));
        assertThat(RequirementDocument.render(project, items)).contains("REQ-1234", "硬性约束", "可协商偏好", "经营事实")
                .doesNotContain("变更申请");
    }
}
