package com.devarena;

import java.util.List;

import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "devarena.scenarios.path=", "devarena.scenarios.default-id=study-room", "server.address=127.0.0.1"})
class ProjectScoreIT extends ProjectReviewTestSupport {

    @LocalServerPort
    int port;

    private String baseline;

    private JsonNode score() throws Exception {
        return read(review + "/score");
    }

    private long prepare() throws Exception {
        long id = confirm();
        map(id, 2);
        connect(app.url());
        baseline = execute().get("runId").asString();
        return id;
    }

    private static void withheld(JsonNode result, String expected) {
        assertThat(result.get("status").asString()).isEqualTo(expected);
        assertThat(result.get("score").isNull()).isTrue();
        assertThat(result.get("range").isNull()).isTrue();
    }

    @Test
    void distinguishesEmptyProjectsDraftsAndMissingSuitesAndRejectsInvalidRequests() throws Exception {
        var empty = score();
        withheld(empty, "NO_EVIDENCE");
        assertThat(empty.get("rulesVersion")).isEqualTo(read("/api/v1/scoring/rules").get("version"));
        assertThat(empty.at("/points/applicable").asInt()).isEqualTo(85);
        assertThat(empty.at("/points/pending").asInt()).isEqualTo(85);
        assertThat(empty.at("/points/lost").asInt()).isZero();
        interview();
        var draft = score();
        assertThat(draft.get("status").asString()).isEqualTo("PARTIAL");
        assertThat(draft.get("score").isNull()).isTrue();
        assertThat(draft.at("/points/earned").asInt()).isEqualTo(5);
        assertThat(draft.at("/dimensions/0/items/1/counts/pending").asInt()).isOne();
        assertThat(draft.at("/range/minimum").asDouble()).isEqualTo(5.88);
        var other = projects.create(new CreateProjectRequest("另一项目", "study-room")).getId();
        withheld(read("/api/v1/projects/" + other + "/review/score"), "NO_EVIDENCE");
        var tea = projects.create(new CreateProjectRequest("茶饮店", "tea-shop")).getId();
        var unsupported = read("/api/v1/projects/" + tea + "/review/score");
        withheld(unsupported, "UNSUPPORTED");
        assertThat(unsupported.at("/dimensions/2/items/0/state").asString()).isEqualTo("UNAVAILABLE");
        jdbc.update("UPDATE project SET scenario_revision=99 WHERE id=?", project);
        withheld(score(), "UNSUPPORTED");
        for (var name : List.of("weights", "version", "asOfRunId", "projectId")) {
            send(get(review + "/score").param(name, "1"), 400);
        }
        send(get("/api/v1/projects/0/review/score"), 400);
        assertThat(send(get("/api/v1/projects/99999999/review/score"), 404).get("code").asString())
                .isEqualTo("PROJECT_NOT_FOUND");
    }

    @Test
    void scoresOneLatestResultPerTopicAndLetsEveryItemBeAuditedWithoutReplayingAnything() throws Exception {
        prepare();
        expectDrillResult(baseline, "booking-01", "RETRY_VERIFIED");
        var first = score();
        assertThat(first.get("status").asString()).isEqualTo("PARTIAL");
        assertThat(first.at("/range/minimum").asDouble()).isEqualTo(80.39);
        assertThat(first.at("/range/maximum").asInt()).isEqualTo(100);
        assertThat(first.at("/points/pending").asDouble()).isEqualTo(16.67);
        expectDrillResult(baseline, "booking-01", "RETRY_VERIFIED");
        assertThat(score().get("points")).isEqualTo(first.get("points"));
        String last;
        try (var learner = SampleLearner.start("2030-06-01T07:31", port)) {
            forwardRaceAndNotification(learner);
            expectDrillResult(baseline, "booking-02", "RACE_VERIFIED");
            last = expectDrillResult(baseline, "booking-03", "NOTIFICATION_DELAY_VERIFIED");
        }
        int calls = app.calls();
        var updated = projects.get(project).getUpdatedAt();
        var result = score();
        assertThat(result.get("status").asString()).isEqualTo("SCORED");
        assertThat(result.get("score").asDouble()).isEqualTo(100);
        assertThat(result.get("range").isNull()).isTrue();
        assertThat(result.at("/points/earned").asInt()).isEqualTo(85);
        assertThat(result.at("/points/excluded").asInt()).isEqualTo(15);
        assertThat(result.get("verification")).isEqualTo(read(review).get("verification"));
        assertThat(result.at("/verification/incidents/runCount").asInt()).isEqualTo(4);
        assertThat(result.at("/dimensions/3/items/0/counts/met").asInt()).isEqualTo(3);
        assertThat(result.at("/dimensions/3/items/0/source").asString())
                .isEqualTo(incidents + "/review?asOfRunId=" + last);
        assertThat(result.toString()).doesNotContain("最多可以提前", "sourceQuote", "customerId",
                "reservationId", "guest-", "http://", "receiptId", "steps", "pendingRequests");
        for (var area : result.get("dimensions")) {
            for (var item : area.get("items")) {
                String source = item.get("source").asString();
                assertThat(source).startsWith(base + "/");
                send(get(source), 200);
            }
        }
        assertThat(score()).isEqualTo(result);
        assertThat(app.calls()).isEqualTo(calls);
        assertThat(projects.get(project).getUpdatedAt()).isEqualTo(updated);
        assertThat(send(get(history), 200).size()).isOne();
        assertThat(send(get(incidents + "/runs"), 200).size()).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agent_execution WHERE project_id=?", Long.class, project))
                .isOne();

        app.handle(exchange -> {
            var reply = forward(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/reservations")) {
                reply = new Reply(201, reply.body());
            }
            reply.send(exchange);
        });
        expectDrillResult(baseline, "booking-01", "DUPLICATE_CREATION");
        var failed = score();
        assertThat(failed.get("status").asString()).isEqualTo("SCORED");
        assertThat(failed.at("/points/lost").asDouble()).isEqualTo(8.33);
        assertThat(failed.get("score").asDouble()).isEqualTo(90.20);
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        assertThat(score()).isEqualTo(failed);
    }

    @Test
    void approvingANewVersionInvalidatesCoverageAndRetestingStartsANewDrillBaseline() throws Exception {
        long id = prepare();
        expectDrillResult(baseline, "booking-01", "RETRY_VERIFIED");
        long request = propose(id);
        var pending = score();
        assertThat(pending.at("/points/applicable").asInt()).isEqualTo(100);
        assertThat(pending.at("/dimensions/1/points/pending").asInt()).isEqualTo(15);
        assertThat(pending.at("/dimensions/2/points/earned").asInt()).isEqualTo(35);
        send(post(base + "/change-requests/" + request + "/approve").content("{\"version\":2}"), 200);
        var changed = score();
        assertThat(changed.at("/dimensions/1/points/earned").asInt()).isEqualTo(15);
        assertThat(changed.at("/dimensions/2/points/earned").asInt()).isEqualTo(20);
        assertThat(changed.at("/dimensions/2/points/pending").asInt()).isEqualTo(15);
        assertThat(changed.at("/verification/coverage/uncovered").asInt()).isOne();
        map(id, 3);
        assertThat(score().at("/verification/coverage/notRun").asInt()).isOne();
        var next = execute().get("runId").asString();
        var retested = score();
        assertThat(retested.at("/verification/incidents/acceptanceRunId").asString()).isEqualTo(next);
        assertThat(retested.at("/dimensions/2/points/earned").asInt()).isEqualTo(35);
        assertThat(retested.at("/dimensions/3/points/pending").asInt()).isEqualTo(25);
        assertThat(retested.at("/range/minimum").asInt()).isEqualTo(75);
        assertThat(retested.toString()).doesNotContain("需调整日期提示", "补充日期展示", "在预约界面标注最晚日期");
        send(delete(integration).param("version", "2"), 200);
        var stale = score();
        assertThat(stale.at("/verification/state").asString()).isEqualTo("STALE");
        assertThat(stale.at("/points/pending").asInt()).isEqualTo(60);
        assertThat(stale.at("/points/lost").asInt()).isZero();
        assertThat(stale.at("/dimensions/2/items/0/source").asString()).isEqualTo(history + "/" + next);
    }

    @Test
    void missingSourceLosesCreditButLegacyChecksWithoutASnapshotOnlyDeferCoverage() throws Exception {
        long id = prepare();
        jdbc.update("UPDATE requirement SET source_message_id=NULL, source_quote=NULL WHERE id=?", id);
        jdbc.update("UPDATE acceptance_run SET requirement_snapshot=NULL WHERE run_id=?", baseline);
        var legacy = score();
        assertThat(legacy.at("/dimensions/0/items/2/counts/missed").asInt()).isOne();
        assertThat(legacy.at("/points/lost").asInt()).isEqualTo(10);
        assertThat(legacy.at("/verification/coverage/reason").asString()).isEqualTo("NO_SNAPSHOT");
        assertThat(legacy.at("/dimensions/2/points/earned").asInt()).isEqualTo(20);
        assertThat(legacy.at("/points/pending").asInt()).isEqualTo(40);
        assertThat(legacy.at("/range/maximum").asDouble()).isEqualTo(88.24);
        jdbc.update("UPDATE acceptance_run SET evidence=JSON_SET(evidence,'$.checks[0].status','FAILED') WHERE run_id=?",
                baseline);
        assertThat(send(get(review + "/score"), 500).get("code").asString()).isEqualTo("ACCEPTANCE_REPORT_INVALID");
    }

    @Test
    void unresolvedCleanupHoldsBackTheCurrentGradeEvenAfterASuccessfulRetry() throws Exception {
        prepare();
        app.handle(exchange -> {
            var reply = forward(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/reservations") && reply.status() == 200) {
                reply = new Reply(200, reply.body().replaceFirst("\"reservationId\":\"[^\"]+\"", "\"reservationId\":\"unknown\""));
            }
            reply.send(exchange);
        });
        expectDrillResult(baseline, "booking-01", "REPLAY_MISMATCH");
        withheld(score(), "REVIEW_REQUIRED");
        app.handle(exchange -> forward(exchange).send(exchange));
        expectDrillResult(baseline, "booking-01", "RETRY_VERIFIED");
        var result = score();
        withheld(result, "REVIEW_REQUIRED");
        assertThat(result.at("/verification/incidents/cleanupReviewCount").asInt()).isOne();
        assertThat(result.at("/verification/incidents/passed").asInt()).isOne();
        execute();
        var fresh = score();
        assertThat(fresh.get("status").asString()).isEqualTo("PARTIAL");
        assertThat(fresh.at("/verification/incidents/cleanupReviewCount").asInt()).isZero();
        assertThat(fresh.get("findings")).isEqualTo(read(review).get("findings"));
    }
}
