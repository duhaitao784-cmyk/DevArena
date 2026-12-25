package com.devarena.scenario.vo;

import com.devarena.scenario.model.Scenario;
import com.devarena.scenario.model.ScenarioDefinition;

/** 学员端使用字段白名单，避免序列化甲方档案、经营背景和未披露的规则。 */
public record ScenarioResponse(String id, int revision, Scenario.Brief brief) {

    public static ScenarioResponse from(ScenarioDefinition definition) {
        Scenario scenario = definition.scenario();
        return new ScenarioResponse(scenario.id(), scenario.revision(), scenario.brief());
    }
}
