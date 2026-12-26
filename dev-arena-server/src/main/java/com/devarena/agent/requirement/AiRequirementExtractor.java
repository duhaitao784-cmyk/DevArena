package com.devarena.agent.requirement;

import java.util.ArrayList;
import java.util.List;

import com.devarena.common.exception.ChatException;
import com.devarena.execution.model.AgentActivity;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.model.InterviewTurn;
import com.devarena.requirement.model.RequirementCandidate;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public class AiRequirementExtractor implements RequirementExtractor {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private final ChatClient client;
    private final String instructions;

    public AiRequirementExtractor(ChatClient client, String instructions) {
        this.client = client;
        this.instructions = instructions;
    }

    @Override
    public List<RequirementCandidate> extract(List<InterviewTurn> turns, AgentActivity activity) {
        String data = JSON.writeValueAsString(turns);
        String response;
        try {
            var request = client.prompt().messages(new SystemMessage(instructions), new UserMessage(data))
                    .options(activity.outputOptions());
            response = activity.content(() -> request.call().chatResponse());
        } catch (RuntimeException ex) {
            throw ChatException.modelFailure(ex);
        }
        return parse(response);
    }

    static List<RequirementCandidate> parse(String response) {
        if (response == null || response.isBlank() || response.length() > 65_536) {
            throw RequirementEvidence.invalid();
        }
        String body = response.strip();
        if (body.startsWith("```json") && body.endsWith("```") && body.length() >= 10) {
            body = body.substring(7, body.length() - 3).strip();
        }
        try {
            var root = JSON.readTree(body);
            var items = root.path("requirements");
            if (!root.isObject() || root.size() != 1 || !items.isArray() || items.size() > 20) {
                throw RequirementEvidence.invalid();
            }
            var candidates = new ArrayList<RequirementCandidate>();
            for (var item : items) {
                var id = item.path("sourceMessageId");
                if (!item.isObject() || item.size() != 5 || !id.isIntegralNumber() || !id.canConvertToLong()) {
                    throw RequirementEvidence.invalid();
                }
                candidates.add(new RequirementCandidate(id.asLong(), text(item, "sourceQuote"),
                        Requirement.Kind.valueOf(text(item, "kind")), text(item, "title"), text(item, "description")));
            }
            return candidates;
        } catch (JacksonException | IllegalArgumentException ex) {
            // 解析异常可能包含模型原文，禁止拼入日志和错误响应。
            throw RequirementEvidence.invalid();
        }
    }

    private static String text(JsonNode item, String field) {
        var node = item.path(field);
        if (!node.isString()) {
            throw RequirementEvidence.invalid();
        }
        return node.asString().strip();
    }
}
