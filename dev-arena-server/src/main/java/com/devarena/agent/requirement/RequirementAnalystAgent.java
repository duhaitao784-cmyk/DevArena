package com.devarena.agent.requirement;

import java.util.List;

import com.devarena.agent.core.Agent;
import com.devarena.agent.core.AgentRole;
import com.devarena.execution.model.AgentActivity;
import com.devarena.requirement.model.InterviewBatch;
import com.devarena.requirement.model.RequirementCandidate;
import com.devarena.requirement.vo.RequirementAnswer;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 草稿提取和需求问答分别构造提示与上下文，不持有场景档案、甲方聊天记忆或数据库写入权限。 */
@Component
@Profile("mysql")
public class RequirementAnalystAgent implements Agent<InterviewBatch, List<RequirementCandidate>> {

    public static final AgentRole<RequirementAnalystAgent> ROLE = new AgentRole<>(RequirementAnalystAgent.class,
            new AgentRole.Info("requirement-analyst", "需求分析员", "从采访提取需求草稿，按项目查询需求和版本依据",
                    List.of("EXTRACT_REQUIREMENTS", "ASK_REQUIREMENTS")));

    private final RequirementExtractor extractor;
    private final RequirementQuestionAnswerer questions;

    public RequirementAnalystAgent(RequirementExtractor extractor, RequirementQuestionAnswerer questions) {
        this.extractor = extractor;
        this.questions = questions;
    }

    @Override
    public AgentRole<RequirementAnalystAgent> role() {
        return ROLE;
    }

    @Override
    public List<RequirementCandidate> execute(InterviewBatch batch, AgentActivity activity) {
        if (batch.turns().isEmpty()) {
            return List.of();
        }
        var candidates = List.copyOf(extractor.extract(batch.turns(), activity));
        RequirementEvidence.verify(batch.turns(), candidates);
        return candidates;
    }

    public RequirementAnswer ask(long projectId, String question, AgentActivity activity) {
        return questions.answer(projectId, question, activity);
    }
}
