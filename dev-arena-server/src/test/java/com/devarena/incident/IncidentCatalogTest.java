package com.devarena.incident;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import com.devarena.incident.IncidentCatalog.Action;
import com.devarena.scenario.loader.ScenarioLoader;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class IncidentCatalogTest {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final ScenarioLoader LOADER = new ScenarioLoader(FACTORY.getValidator());

    @TempDir Path root;
    Path file;

    @BeforeEach
    void copyBundledExample() throws IOException {
        var room = Files.createDirectory(root.resolve("study-room"));
        for (var name : List.of("scenario.yml", "client-profile.yml", "business-rules.yml", "incidents.yml")) {
            try (var input = new ClassPathResource("dev-arena-scenarios/study-room/" + name).getInputStream()) {
                Files.copy(input, room.resolve(name));
            }
        }
        file = room.resolve("incidents.yml");
    }

    @AfterAll
    static void closeValidator() {
        FACTORY.close();
    }

    @Test
    void loadsAnImmutableCatalogSeparatelyFromTheInterviewAndDoesNotMixExternalAndBundledFiles() throws Exception {
        var loaded = LOADER.loadSnapshot(root.toString());
        var catalog = loaded.incidents().get("study-room");
        assertThat(catalog.revision()).isOne();
        assertThat(catalog.scenarioRevision()).isEqualTo(loaded.definitions().get("study-room").scenario().revision());
        assertThat(catalog.incidents()).extracting(row -> row.plan().action())
                .containsExactly(Action.RETRY_CREATE, Action.RACE_SEAT, Action.DELAY_NOTIFICATION);
        assertThat(catalog.incidents().get(0).plan().attempts()).isEqualTo(2);
        assertThat(catalog.incidents().get(1).plan().participants()).isEqualTo(2);
        assertThat(catalog.incidents().get(2).plan().delayMs()).isEqualTo(3000);
        assertThatThrownBy(loaded.incidents()::clear).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(catalog.incidents()::clear).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(catalog.incidents().getFirst().baselineCaseIds()::clear)
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(catalog.incidents().getFirst().plan().evidence()::clear)
                .isInstanceOf(UnsupportedOperationException.class);
        Files.delete(file);
        var external = LOADER.loadSnapshot(root.toString());
        assertThat(external.incidents()).isEmpty();
        assertThat(external.definitions()).isEqualTo(loaded.definitions());
        assertThat(catalog.incidents()).hasSize(3);
    }

    @Test
    void refusesAnUnrelatedCatalogEvenWhenTheFolderAndRevisionMatch() throws Exception {
        for (Path path : List.of(file, file.resolveSibling("scenario.yml"))) {
            Files.writeString(path, Files.readString(path).replace("study-room", "tea-shop"));
        }
        Files.move(file.getParent(), root.resolve("tea-shop"));
        assertThatThrownBy(() -> LOADER.loadSnapshot(root.toString()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("incidents.yml").hasMessageContaining("自习室");
    }

    static Stream<Arguments> invalidCatalogs() {
        return Stream.of(
                arguments("schemaVersion: 1", "schemaVersion: 2", "schemaVersion"),
                arguments("scenarioId: study-room", "scenarioId: tea-shop", "scenarioId"),
                arguments("scenarioRevision: 2", "scenarioRevision: 1", "scenarioRevision"),
                arguments("revision: 1", "revision: 0", "revision"),
                arguments("suiteVersion: \"0.5.3\"", "suiteVersion: \"0.0.1\"", "suiteVersion"),
                arguments("id: booking-02", "id: booking-01", "id 重复"),
                arguments("id: booking-01", "id: ../other", "incidents[0].id"),
                arguments("difficulty: BEGINNER", "difficulty: 1", "difficulty"),
                arguments("title: 我到底订了几次？", "title: ' '", "brief.title"),
                arguments("REPLAY_CREATE,", "UNKNOWN,", "未知用例"),
                arguments("REPLAY_CREATE,", "CREATE,", "编号重复"),
                arguments("REPLAY_CREATE,", "", "缺少 REPLAY_CREATE"),
                arguments("HIDE_OCCUPIED,", "", "HIDE_OCCUPIED"),
                arguments("QUERY_CANCELLED, RELEASE", "QUERY_CANCELLED", "清理用例"),
                arguments("action: RETRY_CREATE", "action: SEND_HTTP", "plan.action"),
                arguments("attempts: 2", "attempts: '2'", "attempts"),
                arguments("attempts: 2", "attempts: 4", "attempts"),
                arguments("attempts: 2", "", "attempts"),
                arguments("attempts: 2", "attempts: 2\n      delayMs: 200", "attempts"),
                arguments("participants: 2", "participants: 1", "participants"),
                arguments("participants: 2", "participants: 5", "participants"),
                arguments("delayMs: 3000", "delayMs: 99", "delayMs"),
                arguments("delayMs: 3000", "delayMs: 5001", "delayMs"),
                arguments("delayMs: 3000", "participants: 2", "delayMs"),
                arguments("delayMs: 3000", "delayMs: 200\n      delayMs: 300", "delayMs"),
                arguments("delayMs: 3000", "delayMs: 200\n      url: https://example.invalid", "plan.url"),
                arguments("CONCURRENT_WINDOW,", "", "并发时间"),
                arguments("REQUEST_RECEIPTS, RESERVATION_STATE", "REQUEST_RECEIPTS, CONCURRENT_WINDOW, RESERVATION_STATE",
                        "只有抢座动作"),
                arguments("CONCURRENT_WINDOW,", "CONCURRENT_WINDOW, NOTIFICATION_RECEIPTS,", "只有通知延迟动作"),
                arguments("NOTIFICATION_RECEIPTS,", "", "通知回执"),
                arguments("CLEANUP]", "CLEANUP, CLEANUP]", "重复"),
                arguments("CLEANUP]", "UNKNOWN]", "evidence"),
                arguments("REQUEST_RECEIPTS,", "", "清理证据"));
    }

    @ParameterizedTest
    @MethodSource("invalidCatalogs")
    void invalidFilesStopLoadingWithThePathAndReason(String before, String after, String reason) throws IOException {
        String valid = Files.readString(file);
        assertThat(valid).contains(before);
        Files.writeString(file, valid.replace(before, after));
        assertThatThrownBy(() -> LOADER.loadSnapshot(root.toString())).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("incidents.yml").hasMessageContaining(reason);
    }
}
