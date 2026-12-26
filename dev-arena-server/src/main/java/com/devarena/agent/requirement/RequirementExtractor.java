package com.devarena.agent.requirement;

import java.util.List;

import com.devarena.execution.model.AgentActivity;
import com.devarena.requirement.model.InterviewTurn;
import com.devarena.requirement.model.RequirementCandidate;

public interface RequirementExtractor {

    List<RequirementCandidate> extract(List<InterviewTurn> turns, AgentActivity activity);
}
