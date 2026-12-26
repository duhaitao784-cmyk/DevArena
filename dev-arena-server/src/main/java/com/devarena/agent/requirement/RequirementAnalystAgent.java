package com.devarena.agent.requirement;

import java.util.List;

import com.devarena.agent.core.Agent;
import com.devarena.agent.core.AgentRole;
import com.devarena.requirement.model.InterviewBatch;
import com.devarena.requirement.model.RequirementCandidate;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** 分析员只看本批采访，不持有场景档案、甲方聊天记忆或数据库写入权限。 */
@Component
@Profile("mysql")
public class RequirementAnalystAgent implements Agent<InterviewBatch, List<RequirementCandidate>> {

    public static final AgentRole<RequirementAnalystAgent> ROLE = new AgentRole<>(RequirementAnalystAgent.class,
            new AgentRole.Info("requirement-analyst", "需求分析员", "从已保存的采访中提取有甲方原话依据的需求草稿",
                    List.of("EXTRACT_REQUIREMENTS")));

    private final RequirementExtractor extractor;

    public RequirementAnalystAgent(RequirementExtractor extractor) {
        this.extractor = extractor;
    }

    @Override
    public AgentRole<RequirementAnalystAgent> role() {
        return ROLE;
    }

    @Override
    public List<RequirementCandidate> execute(InterviewBatch batch) {
        if (batch.turns().isEmpty()) {
            return List.of();
        }
        var candidates = List.copyOf(extractor.extract(batch.turns()));
        RequirementEvidence.verify(batch.turns(), candidates);
        return candidates;
    }
}
