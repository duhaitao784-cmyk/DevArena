package com.devarena.scenario.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.devarena.scenario.loader.ScenarioLoader;
import com.devarena.scenario.model.ScenarioDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class ScenarioService {

    private static final Logger log = LoggerFactory.getLogger(ScenarioService.class);

    private final Map<String, ScenarioDefinition> definitions;

    public ScenarioService(ScenarioLoader loader, @Value("${devarena.scenarios.path:}") String path) {
        definitions = loader.loadAll(path);
        log.info("已加载 {} 个项目场景 {}", definitions.size(), definitions.keySet());
    }

    public List<ScenarioDefinition> list() {
        return List.copyOf(definitions.values());
    }

    public Optional<ScenarioDefinition> findById(String id) {
        return Optional.ofNullable(definitions.get(id));
    }
}
