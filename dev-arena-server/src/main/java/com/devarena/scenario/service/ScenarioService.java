package com.devarena.scenario.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.devarena.incident.IncidentCatalog;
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
    private final Map<String, IncidentCatalog> incidents;

    public ScenarioService(ScenarioLoader loader, @Value("${devarena.scenarios.path:}") String path) {
        var snapshot = loader.loadSnapshot(path);
        definitions = snapshot.definitions();
        incidents = snapshot.incidents();
        log.info("已加载 {} 个项目场景 {}", definitions.size(), definitions.keySet());
        log.info("已加载 {} 个故障演练场景", incidents.values().stream().mapToInt(c -> c.incidents().size()).sum());
    }

    public List<ScenarioDefinition> list() {
        return List.copyOf(definitions.values());
    }

    public Optional<ScenarioDefinition> findById(String id) {
        return Optional.ofNullable(definitions.get(id));
    }

    public Optional<IncidentCatalog> findIncidentCatalog(String scenarioId) {
        return Optional.ofNullable(incidents.get(scenarioId));
    }

    /** 未指定时沿用场景列表的 ID 排序。显式配置错误时不能静默换成另一个甲方。 */
    public ScenarioDefinition selectDefault(String configuredId) {
        if (configuredId.isBlank()) {
            return definitions.values().iterator().next();
        }
        return findById(configuredId.strip()).orElseThrow(() ->
                new IllegalStateException("找不到默认场景 " + configuredId + "，请检查 devarena.scenarios.default-id"));
    }
}
