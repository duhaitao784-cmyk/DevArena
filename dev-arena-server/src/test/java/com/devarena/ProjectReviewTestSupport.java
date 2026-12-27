package com.devarena;

import java.util.List;
import java.util.Map;

import com.devarena.acceptance.StudyRoomSuite;
import org.junit.jupiter.api.BeforeEach;
import tools.jackson.databind.JsonNode;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 通过项目接口准备复盘和评分所需的同一套采访、需求、变更与用例关联。 */
abstract class ProjectReviewTestSupport extends StudyRoomRunTestSupport {

    String base;
    String review;
    String events;

    @BeforeEach
    void paths() {
        base = "/api/v1/projects/" + project;
        review = base + "/review";
        events = review + "/events";
    }

    JsonNode read(String path) throws Exception {
        var response = mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    JsonNode interview() throws Exception {
        return send(post("/api/v1/workflows/interview").content(json.writeValueAsBytes(Map.of(
                "projectId", project, "message", "最多可以提前几天预约？"))), 200);
    }

    long confirm() throws Exception {
        long id = interview().at("/extraction/created/0/id").asLong();
        send(post(base + "/requirements/" + id + "/confirm").content("{\"version\":1}"), 200);
        return id;
    }

    void map(long id, int version) throws Exception {
        send(put(base + "/requirements/" + id + "/acceptance-cases").content(json.writeValueAsBytes(Map.of(
                "suiteVersion", StudyRoomSuite.current().suiteVersion(), "requirementVersion", version,
                "mappingVersion", 0, "caseIds", List.of("LAST_BOOKABLE_DAY", "OUTSIDE_WINDOW")))), 200);
    }

    long propose(long id) throws Exception {
        return send(post(base + "/change-requests").content(json.writeValueAsBytes(Map.of(
                "requirementId", id, "version", 2, "description", "在预约界面标注最晚日期",
                "reason", "补充日期展示", "impact", "需调整日期提示"))), 201).get("id").asLong();
    }
}
