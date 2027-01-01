package com.devarena.agent.client;

import java.util.List;

import com.devarena.clienttask.DeliveryFeedback;
import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.execution.model.AgentActivity;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.http.HttpStatus;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** 甲方的单轮补充意见。仅传受控的业务摘要，避免带入会话、凭证、原始回执或学员输入。 */
final class DeliveryVoice {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final String INSTRUCTIONS = """
            你是自习室的王经理。收到的是已核实的交付结果。请从顾客或店员角度，依照事实补充一句自然的业务请求。
            按照语气和场景，从 openings、topics、endings 各选一段依次原样连成 comment，避免和 message 重复。
            只返回 JSON 对象 {"focus":"原样复制输入的 focus","comment":"组合好的完整中文句子"}。
            不添加标点或额外内容，不修改验收结论，不评价代码、责任或分数。
            """;
    private final ChatModel model;

    DeliveryVoice(ChatModel model) {
        this.model = model;
    }

    private record Brief(String focus, String message, List<String> openings, List<String> topics, List<String> endings) {
        static Brief of(DeliveryFeedback facts) {
            var topics = switch (facts.focus()) {
                case "LAST_QUERY" -> List.of("最后一天的空位显示", "顾客选日期时看到的空位");
                case "LAST_CREATE" -> List.of("最后一天的订座流程", "顾客看到的空位能不能直接订下来",
                        "日期选到最后一天时，前台和顾客看到的可订范围是否一致");
                case "OUTSIDE_QUERY", "OUTSIDE_CREATE" -> List.of("超过预约期限时的提示", "最后可约日期之后的订座限制");
                case "LAST_REPLAY" -> List.of("重复点提交时显示的预约", "顾客再次提交后拿到的预约号");
                case "OLD_ORDER" -> List.of("原先确认的预约", "老顾客用原来的预约号能不能查到座位");
                case "CHECK_SAVED" -> List.of("再次提交后原来的座位还在不在", "试订记录和确认时的信息");
                case "ACCEPTED" -> List.of("这次的订座安排", "新的可预约日期和订座提示");
                case "NO_SEAT" -> List.of("试订时段的空位", "最后一天能用来试订的座位");
                case "CLEANUP" -> List.of("试订后座位的释放情况", "试订记录和实际空位");
                default -> List.of("这次试订的记录", "预约系统的试用情况");
            };
            boolean accepted = "ACCEPTED".equals(facts.focus());
            return new Brief(facts.focus(), facts.message(),
                    accepted ? List.of("请帮我把", "麻烦你把", "辛苦你把")
                            : List.of("请再核对一下", "麻烦你再确认一下", "辛苦你再看看"),
                    topics, accepted ? List.of("也讲给店员听。", "整理给前台同事，方便他们解答顾客的问题。")
                            : List.of("，免得顾客白跑一趟。", "，让前台同事心里有个底。", "，店员也好给顾客解释。"));
        }

        boolean accepts(String text) {
            for (var opening : openings) {
                for (var topic : topics) {
                    for (var ending : endings) {
                        if ((opening + topic + ending).equals(text)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
    }

    String comment(DeliveryFeedback facts, AgentActivity activity) {
        var input = Brief.of(facts);
        var defaults = model.getOptions();
        var limit = activity.outputOptions();
        var options = defaults == null ? limit.build() : defaults.mutate().combineWith(limit).build();
        var prompt = new Prompt(List.of(new SystemMessage(INSTRUCTIONS),
                new UserMessage(JSON.writeValueAsString(input))), options);
        ChatResponse response;
        try {
            response = activity.model(() -> model.call(prompt));
        } catch (RuntimeException ex) {
            throw ChatException.modelFailure(ex);
        }
        if (response == null || response.getResults().size() != 1 || response.getResult().getOutput() == null
                || response.getResult().getOutput().hasToolCalls()) {
            throw invalid();
        }
        return read(response.getResult().getOutput().getText(), facts);
    }

    static String read(String raw, DeliveryFeedback facts) {
        if (raw == null || raw.length() > 2048) {
            throw invalid();
        }
        var body = raw.strip();
        if (body.startsWith("```json") && body.endsWith("```") && body.length() >= 10) {
            body = body.substring(7, body.length() - 3).strip();
        }
        try {
            var node = JSON.readTree(body);
            if (node.isObject() && node.size() == 2 && node.path("focus").isString()
                    && facts.focus().equals(node.get("focus").asString()) && node.path("comment").isString()) {
                String text = node.get("comment").asString();
                if (Brief.of(facts).accepts(text)) {
                    return text;
                }
            }
        } catch (JacksonException ex) {
            // 不保存模型原文或解析异常。
        }
        throw invalid();
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "INVALID_DELIVERY_FEEDBACK", "甲方评语与交付依据不符");
    }
}
