package com.devarena.scenario.loader;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import com.devarena.incident.IncidentCatalog;
import com.devarena.scenario.model.BusinessRule;
import com.devarena.scenario.model.ClientProfile;
import com.devarena.scenario.model.Scenario;
import com.devarena.scenario.model.ScenarioDefinition;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import static com.devarena.scenario.loader.ScenarioYamlReader.invalid;

@Component
public class ScenarioLoader {

    private static final String ROOT = "dev-arena-scenarios";

    private final ScenarioYamlReader reader;

    public ScenarioLoader(Validator validator) {
        reader = new ScenarioYamlReader(validator);
    }

    public Map<String, ScenarioDefinition> loadAll(String configuredPath) {
        return loadSnapshot(configuredPath).definitions();
    }

    /** 同一次扫描读取业务场景和可选演练目录，避免把演练计划放进传给甲方的 ScenarioDefinition。 */
    public record Snapshot(Map<String, ScenarioDefinition> definitions, Map<String, IncidentCatalog> incidents) {
        public Snapshot {
            definitions = Collections.unmodifiableMap(new TreeMap<>(definitions));
            incidents = Map.copyOf(incidents);
        }
    }

    public Snapshot loadSnapshot(String configuredPath) {
        var definitions = new TreeMap<String, ScenarioDefinition>();
        var incidents = new TreeMap<String, IncidentCatalog>();
        try {
            for (Resource manifest : discover(configuredPath)) {
                ScenarioDefinition definition = load(manifest);
                String id = definition.scenario().id();
                if (definitions.putIfAbsent(id, definition) != null) {
                    throw invalid(manifest, "场景 id 重复 " + id);
                }
                Resource file = manifest.createRelative("incidents.yml");
                if (file.exists()) {
                    var catalog = reader.read(file, IncidentCatalog.class);
                    try {
                        catalog.validateFor(definition.scenario());
                    } catch (IllegalArgumentException ex) {
                        throw invalid(file, ex.getMessage());
                    }
                    incidents.put(id, catalog);
                }
            }
        } catch (IOException | UncheckedIOException ex) {
            throw new IllegalStateException("无法读取场景目录或文件", ex);
        }
        return new Snapshot(definitions, incidents);
    }

    private List<Resource> discover(String configuredPath) throws IOException {
        if (!configuredPath.isBlank()) {
            return scanDirectory(Path.of(configuredPath).toAbsolutePath().normalize());
        }
        // IDEA 可从仓库根目录或后端模块启动。外部目录存在时整套使用，不混入打包时的旧场景。
        Path cwd = Path.of("").toAbsolutePath();
        Path root = cwd.resolve(ROOT);
        if (Files.notExists(root) && cwd.endsWith("dev-arena-server")) {
            root = cwd.resolveSibling(ROOT);
        }
        if (!Files.notExists(root)) {
            return scanDirectory(root);
        }
        var resolver = new PathMatchingResourcePatternResolver();
        Resource[] bundled = resolver.getResources("classpath*:/" + ROOT + "/*/scenario.yml");
        if (bundled.length == 0) {
            throw new IllegalStateException("找不到场景，请通过 devarena.scenarios.path 指定场景根目录");
        }
        return List.of(bundled);
    }

    private List<Resource> scanDirectory(Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            throw new IllegalStateException("场景目录不存在或不是目录 " + root);
        }
        try (var entries = Files.list(root)) {
            List<Resource> manifests = entries
                    .filter(path -> !path.getFileName().toString().startsWith("."))
                    .filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                    .sorted()
                    .<Resource>map(path -> new FileSystemResource(path.resolve("scenario.yml")))
                    .toList();
            if (manifests.isEmpty()) {
                throw new IllegalStateException("场景目录中没有场景子目录 " + root);
            }
            return manifests;
        }
    }

    private ScenarioDefinition load(Resource manifest) throws IOException {
        Scenario scenario = reader.read(manifest, Scenario.class);
        if (scenario.schemaVersion() != 1) {
            throw invalid(manifest, "仅支持 schemaVersion 1");
        }
        if (!manifest.getURL().getPath().endsWith("/" + scenario.id() + "/scenario.yml")) {
            throw invalid(manifest, "场景 id 必须与目录名一致，当前为 " + scenario.id());
        }
        validateFlatMap(manifest, "context", scenario.context());

        ClientProfile client = reader.read(manifest.createRelative("client-profile.yml"), ClientProfile.class);
        Resource rulesFile = manifest.createRelative("business-rules.yml");
        List<BusinessRule> rules = reader.read(rulesFile, RuleFile.class).rules();
        validateRules(rulesFile, rules);
        return new ScenarioDefinition(scenario, client, rules);
    }

    private void validateRules(Resource file, List<BusinessRule> rules) {
        var ids = new HashSet<String>();
        for (BusinessRule rule : rules) {
            if (!ids.add(rule.id())) {
                throw invalid(file, "规则 id 重复 " + rule.id());
            }
            if (rule.disclosure() == BusinessRule.Disclosure.ON_TOPIC && rule.examples().isEmpty()) {
                throw invalid(file, rule.id() + " 的 ON_TOPIC 规则必须提供 examples");
            }
            validateFlatMap(file, rule.id() + ".params", rule.params());
            var matcher = BusinessRule.PLACEHOLDER.matcher(rule.statement());
            var names = matcher.results().map(match -> match.group(1)).collect(Collectors.toSet());
            String remaining = matcher.replaceAll("");
            if (remaining.contains("{") || remaining.contains("}") || !names.equals(rule.params().keySet())) {
                throw invalid(file, rule.id() + " 的 statement 占位符 " + names
                        + " 和 params " + rule.params().keySet() + " 必须一一对应");
            }
        }
    }

    private void validateFlatMap(Resource file, String field, Map<String, Object> values) {
        values.forEach((key, value) -> {
            if (value instanceof Map<?, ?> || value instanceof List<?>) {
                throw invalid(file, field + "." + key + " 不允许嵌套对象或列表");
            }
        });
    }

    private record RuleFile(@NotEmpty List<@NotNull @Valid BusinessRule> rules) {
    }
}
