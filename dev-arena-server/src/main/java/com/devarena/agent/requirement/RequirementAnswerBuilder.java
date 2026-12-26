package com.devarena.agent.requirement;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import com.devarena.requirement.model.RequirementSource;
import com.devarena.requirement.vo.RequirementAnswer;
import com.devarena.tool.requirement.RequirementTools;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;

import static com.devarena.agent.requirement.RequirementQuestionAnswerer.JSON;
import static com.devarena.agent.requirement.RequirementQuestionAnswerer.invalidAnswer;

/** 只从本次实际工具响应中解析证据。模型只能引用编号和版本，不能决定返回的业务字段。 */
final class RequirementAnswerBuilder {

    private record Key(long id, int version) {
    }

    private final long projectId;
    private final Map<Key, RequirementSource> available = new LinkedHashMap<>();
    private final List<RequirementAnswer.ToolCall> trace = new ArrayList<>();

    RequirementAnswerBuilder(long projectId) {
        this.projectId = projectId;
    }

    void record(ToolResponseMessage results) {
        for (var response : results.getResponses()) {
            var page = JSON.readValue(response.responseData(), RequirementTools.Page.class);
            trace.add(new RequirementAnswer.ToolCall(response.name(), page.results().size(), page.hasMore()));
            for (var item : page.results()) {
                available.put(new Key(item.id(), item.version()), item);
            }
        }
    }

    RequirementAnswer finish(String content) {
        if (trace.isEmpty()) {
            throw invalidAnswer();
        }
        if (available.isEmpty()) {
            return new RequirementAnswer(projectId, "本次查询未找到匹配的需求记录。", List.of(), List.copyOf(trace));
        }
        if (!StringUtils.hasText(content) || content.length() > 16_384) {
            throw invalidAnswer();
        }
        String text = content.strip();
        if (text.startsWith("```json") && text.endsWith("```") && text.length() >= 10) {
            text = text.substring(7, text.length() - 3).strip();
        }
        try {
            var result = JSON.readTree(text);
            var answer = result.path("answer");
            var sources = result.path("sources");
            if (!result.isObject() || result.size() != 2 || !answer.isString()
                    || answer.asString().isBlank() || answer.asString().length() > 4000
                    || !sources.isArray() || sources.isEmpty() || sources.size() > available.size()) {
                throw invalidAnswer();
            }
            var verified = new LinkedHashSet<RequirementSource>();
            for (var source : sources) {
                var id = source.path("id");
                var version = source.path("version");
                if (!source.isObject() || source.size() != 2 || !id.isIntegralNumber() || !id.canConvertToLong()
                        || !version.isIntegralNumber() || !version.canConvertToInt()) {
                    throw invalidAnswer();
                }
                var record = available.get(new Key(id.asLong(), version.asInt()));
                if (record == null || !verified.add(record)) {
                    throw invalidAnswer();
                }
            }
            return new RequirementAnswer(projectId, answer.asString().strip(), List.copyOf(verified), List.copyOf(trace));
        } catch (JacksonException ex) {
            throw invalidAnswer();
        }
    }
}
