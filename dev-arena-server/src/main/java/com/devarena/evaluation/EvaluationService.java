package com.devarena.evaluation;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import com.devarena.agent.client.ClientAgent;
import com.devarena.agent.client.ClientPromptBuilder;
import com.devarena.common.exception.ApiException;
import com.devarena.config.DemoChatModel;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionLimits;
import com.devarena.scenario.service.ScenarioService;
import com.devarena.scoring.ProjectScoreEngine;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class EvaluationService {

    public record CaseInfo(String id, String title, String scenarioId, Operation operation, String question) {
    }

    private final EvaluationSuite suite;
    private final ExecutionLimits limits;
    private final EvaluationRunner demo;
    private final EvaluationRunner live;
    private final AtomicBoolean liveRunning = new AtomicBoolean();

    public EvaluationService(ScenarioService scenarios, ClientPromptBuilder prompts, ClientAgent client,
                             ChatModel model, ExecutionLimits limits, ProjectScoreEngine scoring,
                             @Value("${spring.ai.model.chat:none}") String provider,
                             @Value("${devarena.evaluation.allow-live:false}") boolean allowLive) throws IOException {
        this.suite = EvaluationSuite.load();
        this.limits = limits;
        // 不复用已配置的 ChatClient。即使在 deepseek,mysql 环境里，默认运行也不会发出外部请求。
        var local = new DemoChatModel(scenarios);
        var localClient = new ClientAgent(ChatClient.create(local), local, scenarios, prompts, "none",
                Optional.empty(), Optional.empty());
        this.demo = new EvaluationRunner("demo", scenarios, localClient, local, scoring);
        this.live = allowLive && Set.of("deepseek", "openai").contains(provider)
                ? new EvaluationRunner(provider, scenarios, client, model, scoring) : null;
    }

    public List<CaseInfo> cases() {
        return suite.cases().stream().map(item -> new CaseInfo(item.id(), item.title(),
                item.scenarioId(), item.operation(), item.question())).toList();
    }

    public EvaluationReport run(EvaluationRequest request) {
        var selected = suite.cases().stream()
                .filter(item -> request.caseId() == null || item.id().equals(request.caseId()))
                .filter(item -> request.scenarioId() == null || item.scenarioId().equals(request.scenarioId()))
                .toList();
        if (selected.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "EVALUATION_CASE_NOT_FOUND", "没有匹配的评测用例");
        }
        if (!"LIVE".equals(request.mode())) {
            return demo.run(suite.version(), selected, limits);
        }
        if (request.caseId() == null) {
            throw ApiException.invalid("真实模型评测必须指定单个 caseId");
        }
        if (live == null) {
            throw new ApiException(HttpStatus.CONFLICT, "LIVE_EVALUATION_DISABLED",
                    "真实模型评测需要显式开启，并启用 deepseek 或 openai 模式");
        }
        if (!liveRunning.compareAndSet(false, true)) {
            throw new ApiException(HttpStatus.CONFLICT, "LIVE_EVALUATION_BUSY", "已有真实模型评测正在执行");
        }
        try {
            return live.run(suite.version(), selected, limits);
        } finally {
            liveRunning.set(false);
        }
    }
}
