package com.devarena.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.devarena.tool.requirement.RequirementTools;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import tools.jackson.databind.json.JsonMapper;

/** 演示模型只负责发出工具调用和整理回传结果，查询仍由 Spring AI 执行。 */
final class DemoRequirementQuestions {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern NUMBER = Pattern.compile("(?i)(?:需求(?:编号)?|编号|#|REQ-)\\s*#?(\\d{1,18})(?!\\d)");
    private static final Pattern QUOTED = Pattern.compile("[“\"]([^”\"]{1,50})[”\"]");
    private static final Pattern CONFIRMED = Pattern.compile("已(?:经)?确认|确认了|生效|已达成|约定");

    private DemoRequirementQuestions() {
    }

    static ChatResponse call(Prompt prompt) {
        String question = prompt.getUserMessage().getText();
        boolean history = question.contains("历史") || question.contains("版本") || question.contains("变更");
        if (!(prompt.getLastUserOrToolResponseMessage() instanceof ToolResponseMessage tools)) {
            var id = NUMBER.matcher(question);
            if (history && id.find() && Long.parseLong(id.group(1)) > 0) {
                return tool(RequirementTools.HISTORY, Map.of("requirementId", Long.parseLong(id.group(1))));
            }
            boolean confirmed = CONFIRMED.matcher(question).find();
            var keyword = QUOTED.matcher(question);
            return tool(confirmed ? RequirementTools.CONFIRMED : RequirementTools.SEARCH,
                    keyword.find() ? Map.of("keyword", keyword.group(1)) : Map.of());
        }

        var result = tools.getResponses().getFirst();
        var page = JSON.readValue(result.responseData(), RequirementTools.Page.class);
        if (history && !RequirementTools.HISTORY.equals(result.name()) && page.results().size() == 1) {
            return tool(RequirementTools.HISTORY, Map.of("requirementId", page.results().getFirst().id()));
        }
        var lines = new ArrayList<String>();
        var sources = new ArrayList<Map<String, Number>>();
        for (var item : page.results()) {
            String status = switch (item.status()) {
                case DRAFT -> "草稿";
                case CONFIRMED -> "已确认";
                case REJECTED -> "已驳回";
                case null -> "状态未记录";
            };
            String title = item.title() == null ? "" : "「" + excerpt(item.title(), 50) + "」";
            String description = item.description() == null ? "此版本未记录描述。" : excerpt(item.description(), 230);
            lines.add("需求 " + item.id() + title + " 第 " + item.version() + " 版（"
                    + (item.currentVersion() ? "当前" : "历史") + "，" + status + "）" + description);
            sources.add(Map.of("id", item.id(), "version", item.version()));
        }
        if (history && !RequirementTools.HISTORY.equals(result.name()) && !page.results().isEmpty()) {
            lines.add("请指定一个需求编号再查版本历史。");
        }
        if (page.hasMore()) {
            lines.add("这里只列出了前 5 条，请用引号指定更具体的关键词或查看版本列表。");
        }
        String answer = "【本地演示】" + String.join("\n", lines);
        return response(new AssistantMessage(JSON.writeValueAsString(Map.of("answer", answer, "sources", sources))));
    }

    private static String excerpt(String text, int length) {
        return text.codePointCount(0, text.length()) > length
                ? text.substring(0, text.offsetByCodePoints(0, length)) + "…" : text;
    }

    private static ChatResponse tool(String name, Map<String, ?> args) {
        var call = new AssistantMessage.ToolCall("demo-" + name, "function", name, JSON.writeValueAsString(args));
        return response(AssistantMessage.builder().toolCalls(List.of(call)).build());
    }

    private static ChatResponse response(AssistantMessage message) {
        return new ChatResponse(List.of(new Generation(message)));
    }
}
