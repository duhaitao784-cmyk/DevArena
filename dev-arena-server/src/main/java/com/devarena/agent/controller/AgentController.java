package com.devarena.agent.controller;

import java.util.List;

import com.devarena.agent.core.AgentRole;
import com.devarena.orchestration.AgentRegistry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/agents")
public class AgentController {

    private final AgentRegistry agents;

    public AgentController(AgentRegistry agents) {
        this.agents = agents;
    }

    @GetMapping
    public List<AgentRole.Info> list() {
        return agents.list();
    }

    @GetMapping("/{id}")
    public AgentRole.Info detail(@PathVariable String id) {
        return agents.describe(id);
    }
}
