package com.devarena.agent.reviewer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.devarena.agent.core.Agent;
import com.devarena.agent.core.AgentRole;
import com.devarena.clienttask.DeliveryReview;
import com.devarena.clienttask.RegressionChecklist;
import com.devarena.clienttask.RegressionNotebook.Practice;
import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.execution.model.AgentActivity;
import com.devarena.scoring.ProjectScore;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@Profile("mysql")
public class ProjectReviewerAgent implements Agent<ProjectReviewerAgent.Context, ProjectFeedback> {

    public static final AgentRole<ProjectReviewerAgent> ROLE = new AgentRole<>(ProjectReviewerAgent.class,
            new AgentRole.Info("project-reviewer", "项目评审员", "根据评分依据和甲方交付回执解释项目表现，提出可验证的练习建议",
                    List.of("REVIEW_PROJECT")));

    public record Context(ProjectScore score, ProjectFeedback.Mode mode, DeliveryReview delivery, Practice practice,
                          RegressionChecklist.Summary regression) {
    }

    private final ChatModel model;
    private final String provider;
    private final String instructions;
    private final Set<Long> running = ConcurrentHashMap.newKeySet();

    public ProjectReviewerAgent(ChatModel model, @Value("${spring.ai.model.chat:none}") String provider,
                                @Value("classpath:prompts/project-reviewer.txt") Resource prompt) throws IOException {
        this.model = model;
        this.provider = provider;
        this.instructions = prompt.getContentAsString(StandardCharsets.UTF_8);
    }

    @Override
    public AgentRole<ProjectReviewerAgent> role() {
        return ROLE;
    }

    @Override
    public ProjectFeedback execute(Context context, AgentActivity activity) {
        var plan = ReviewPlan.prepare(context.score(), context.mode(), context.delivery(), context.practice(),
                context.regression());
        activity.checkTime();
        if (plan.status() == ProjectFeedback.Status.SKIPPED) {
            activity.skip();
            return plan;
        }
        if (context.mode() != ProjectFeedback.Mode.LIVE) {
            return plan;
        }
        if (!Set.of("deepseek", "openai").contains(provider)) {
            throw new ApiException(HttpStatus.CONFLICT, "LIVE_REVIEW_DISABLED",
                    "真实评审需要启用 deepseek 或 openai 模式，也可以使用 DEMO 在本地生成建议");
        }
        long projectId = context.score().projectId();
        if (!running.add(projectId)) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_REVIEW_BUSY", "该项目已有真实模型评审正在执行");
        }
        try {
            var feedback = generate(plan, activity);
            activity.checkTime();
            return feedback;
        } finally {
            running.remove(projectId);
        }
    }

    private ProjectFeedback generate(ProjectFeedback plan, AgentActivity activity) {
        // 只调用一次模型。不继承聊天记忆、工具回调或客户端提交的文本。
        // 从适配器自己的选项构建，保留 DeepSeek 的思考模式和 OpenAI 的输出上限字段。
        var defaults = model.getOptions();
        var limit = activity.outputOptions();
        var options = defaults == null ? limit.build() : defaults.mutate().combineWith(limit).build();
        var prompt = new Prompt(List.of(new SystemMessage(instructions), new UserMessage(ReviewerExchange.input(plan))),
                options);
        ChatResponse response;
        try {
            response = activity.model(() -> model.call(prompt));
        } catch (RuntimeException ex) {
            throw ChatException.modelFailure(ex);
        }
        if (response == null || response.getResults().size() != 1 || response.getResult().getOutput() == null
                || response.getResult().getOutput().hasToolCalls()) {
            throw ReviewerExchange.invalid();
        }
        return ReviewerExchange.read(response.getResult().getOutput().getText(), plan, provider);
    }
}
