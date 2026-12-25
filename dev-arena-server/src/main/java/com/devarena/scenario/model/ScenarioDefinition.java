package com.devarena.scenario.model;

import java.util.List;

/** 一套场景可供多个演练共用，会话历史和需求确认状态不写入这里。 */
public record ScenarioDefinition(Scenario scenario, ClientProfile client, List<BusinessRule> rules) {
    public ScenarioDefinition {
        rules = List.copyOf(rules);
    }
}
