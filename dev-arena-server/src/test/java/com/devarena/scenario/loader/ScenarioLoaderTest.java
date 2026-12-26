package com.devarena.scenario.loader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import com.devarena.scenario.service.ScenarioService;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class ScenarioLoaderTest {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final ScenarioLoader LOADER = new ScenarioLoader(FACTORY.getValidator());
    private static final String SCENARIO = "scenario.yml";
    private static final String PROFILE = "client-profile.yml";
    private static final String RULES = "business-rules.yml";

    @TempDir
    Path root;

    Path folder;

    @BeforeEach
    void prepare() throws IOException {
        folder = writeScenario("hotel");
    }

    @AfterAll
    static void closeValidator() {
        FACTORY.close();
    }

    private Path writeScenario(String id) throws IOException {
        Path dir = Files.createDirectory(root.resolve(id));
        Files.writeString(dir.resolve(SCENARIO), """
                schemaVersion: 1
                id: %s
                revision: 2
                brief: {name: 酒店预订, difficulty: INTERMEDIATE, summary: 提供在线预订, task: 了解入住流程}
                context: {rooms: 8, deposit: false}
                """.formatted(id));
        Files.writeString(dir.resolve(PROFILE), """
                displayName: 李经理
                role: 经营者
                technicalLevel: BASIC
                tone: 直接
                priorities: [减少等待时间]
                openingGoal: 介绍预订流程
                responseStyle: [简洁]
                """);
        Files.writeString(dir.resolve(RULES), """
                rules:
                  - id: booking
                    topic: 预订
                    kind: CONSTRAINT
                    disclosure: OPENING
                    statement: 房间不能重复预订
                  - id: check-in
                    topic: 入住
                    kind: FACT
                    disclosure: ON_TOPIC
                    examples: [几点可以入住？]
                    statement: "最早 {startTime} 入住"
                    params: {startTime: "14:00"}
                """);
        return dir;
    }

    @Test
    void explicitRootReplacesBundledScenariosAndServiceKeepsAnImmutableSnapshot() throws Exception {
        writeScenario("airport");
        Files.createDirectory(root.resolve(".draft"));
        Files.writeString(root.resolve("README.md"), "notes");
        var service = new ScenarioService(LOADER, root.toString());
        Files.delete(folder.resolve(PROFILE));

        assertThat(service.list()).extracting(entry -> entry.scenario().id()).containsExactly("airport", "hotel");
        var hotel = service.findById("hotel").orElseThrow();
        assertThat(hotel.client().displayName()).isEqualTo("李经理");
        assertThat(hotel.scenario().context()).containsEntry("rooms", 8).containsEntry("deposit", false);
        assertThat(hotel.rules().getFirst().examples()).isEmpty();
        assertThat(hotel.rules().getLast().keywords()).isEmpty();
        assertThat(hotel.rules().getLast().params()).containsEntry("startTime", "14:00");
        assertThatThrownBy(() -> hotel.scenario().context().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> hotel.client().priorities().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> hotel.rules().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> hotel.rules().getLast().params().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void selectsDefaultByIdOrCatalogOrderAndRejectsAnUnknownId() throws IOException {
        writeScenario("airport");
        var service = new ScenarioService(LOADER, root.toString());
        assertThat(service.selectDefault(" ").scenario().id()).isEqualTo("airport");
        assertThat(service.selectDefault(" hotel ").scenario().id()).isEqualTo("hotel");
        assertThatThrownBy(() -> service.selectDefault("missing"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("missing").hasMessageContaining("devarena.scenarios.default-id");
    }

    @Test
    void invalidOrEmptyConfiguredDirectoryDoesNotFallBackToExamples() throws IOException {
        Path missing = root.resolve("missing");
        assertThatThrownBy(() -> LOADER.loadAll(missing.toString()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("missing");
        Files.createDirectory(missing);
        assertThatThrownBy(() -> LOADER.loadAll(missing.toString()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("没有场景子目录");
    }

    @ParameterizedTest
    @ValueSource(strings = {SCENARIO, PROFILE, RULES})
    void missingFilePreventsPartialCatalog(String filename) throws IOException {
        writeScenario("airport");
        Files.delete(folder.resolve(filename));
        assertThatThrownBy(() -> new ScenarioService(LOADER, root.toString()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("hotel").hasMessageContaining(filename);
    }

    static Stream<Arguments> invalidFiles() {
        return Stream.of(
                arguments(SCENARIO, "schemaVersion: 1", "schemaVersion: 9", "schemaVersion"),
                arguments(SCENARIO, "id: hotel", "id: other", "目录名"),
                arguments(SCENARIO, "revision: 2", "revision: 0", "revision"),
                arguments(SCENARIO, "revision: 2", "revision: '2'", "revision"),
                arguments(SCENARIO, "revision: 2", "revision: 2\nrevision: 3", "revision"),
                arguments(SCENARIO, "name: 酒店预订", "name: '  '", "brief.name"),
                arguments(SCENARIO, "rooms: 8", "rooms: [8]", "context.rooms"),
                arguments(SCENARIO, "rooms: 8", "rooms: null", "context.rooms"),
                arguments(SCENARIO, "rooms: 8", "since: 2026-01-01", "context.since"),
                arguments(SCENARIO, "rooms: 8", "true: 8", "context"),
                arguments(SCENARIO, "difficulty: INTERMEDIATE", "difficulty: 1", "difficulty"),
                arguments(PROFILE, "displayName: 李经理", "displayName: 2", "displayName"),
                arguments(PROFILE, "displayName: 李经理", "displayName: false", "displayName"),
                arguments(PROFILE, "technicalLevel: BASIC", "technicalLevel: EXPERT", "technicalLevel"),
                arguments(PROFILE, "priorities: [减少等待时间]", "priorities: []", "priorities"),
                arguments(PROFILE, "priorities: [减少等待时间]", "priorities: [null]", "priorities[0]"),
                arguments(PROFILE, "responseStyle:", "responseStyles:", "responseStyles"),
                arguments(RULES, "id: check-in", "id: booking", "重复"),
                arguments(RULES, "topic: 入住", "topic: ''", "rules[1].topic"),
                arguments(RULES, "kind: FACT", "kind: UNKNOWN", "kind"),
                arguments(RULES, "examples: [几点可以入住？]", "examples: []", "examples"),
                arguments(RULES, "topic: 入住", "topic: 入住\n    keywords: ['  ']", "keywords"),
                arguments(RULES, "topic: 入住", "topic: 入住\n    keywords: [123]", "keywords"),
                arguments(RULES, "topic: 入住", "topic: 入住\n    keywords: 进房", "keywords"),
                arguments(RULES, "disclosure: OPENING", "disclosure: ON_TOPIC", "examples"),
                arguments(RULES, "{startTime} 入住", "{missing} 入住", "missing"),
                arguments(RULES, "{startTime} 入住", "入住", "startTime"),
                arguments(RULES, "{startTime} 入住", "{{startTime}} 入住", "占位符"),
                arguments(RULES, "startTime: \"14:00\"", "startTime: {nested: true}", "check-in.params"),
                arguments(RULES, "rules:", "rules: [", "行"));
    }

    @ParameterizedTest
    @MethodSource("invalidFiles")
    void reportsFileAndOffendingField(String filename, String before, String after, String diagnostic)
            throws IOException {
        Path file = folder.resolve(filename);
        String source = Files.readString(file);
        assertThat(source).contains(before);
        Files.writeString(file, source.replace(before, after));

        assertThatThrownBy(() -> LOADER.loadAll(root.toString()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(filename).hasMessageContaining(diagnostic);
    }
}
