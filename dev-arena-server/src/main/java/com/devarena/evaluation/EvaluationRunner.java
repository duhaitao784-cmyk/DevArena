package com.devarena.evaluation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

import com.devarena.agent.client.ClientAgent;
import com.devarena.agent.client.ClientTurnPolicy;
import com.devarena.agent.requirement.AiRequirementExtractor;
import com.devarena.agent.requirement.DemoRequirementExtractor;
import com.devarena.agent.requirement.RequirementAnalystAgent;
import com.devarena.agent.requirement.RequirementQuestionAnswerer;
import com.devarena.agent.reviewer.ProjectFeedback;
import com.devarena.agent.reviewer.ProjectReviewerAgent;
import com.devarena.acceptance.AcceptanceReport;
import com.devarena.clienttask.DeliveryFeedback;
import com.devarena.clienttask.DeliveryReceipt;
import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.conversation.service.ChatService;
import com.devarena.conversation.service.InMemoryChatStore;
import com.devarena.evaluation.EvaluationGrader.Output;
import com.devarena.evaluation.EvaluationSuite.Case;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionDetail.Status;
import com.devarena.execution.model.ExecutionLimits;
import com.devarena.execution.model.ExecutionTrace;
import com.devarena.orchestration.AgentRegistry;
import com.devarena.requirement.model.InterviewBatch;
import com.devarena.requirement.model.InterviewTurn;
import com.devarena.scenario.model.Scenario;
import com.devarena.scenario.service.ScenarioService;
import com.devarena.scoring.ProjectScoreEngine;
import com.devarena.tool.core.ToolRegistry;
import com.devarena.tool.requirement.RequirementTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.core.io.ClassPathResource;

/** 与训练共用角色、工具循环和预算实现。评测的会话、需求查询与跟踪对象均不连接业务存储。 */
final class EvaluationRunner {

    private static final Logger log = LoggerFactory.getLogger(EvaluationRunner.class);

    private final String provider;
    private final ScenarioService scenarios;
    private final AgentRegistry agents;
    private final RequirementAnalystAgent analyst;
    private final ProjectScoreEngine scoring;

    EvaluationRunner(String provider, ScenarioService scenarios, ClientAgent client, ChatModel model,
                     ProjectScoreEngine scoring) throws IOException {
        this.provider = provider;
        this.scenarios = scenarios;
        this.scoring = scoring;
        var tools = new ToolRegistry(List.of(new RequirementTools(new EvaluationRequirements())));
        var questions = new RequirementQuestionAnswerer(model, tools,
                new ClassPathResource("prompts/requirement-question.txt"));
        var extractor = "demo".equals(provider) ? new DemoRequirementExtractor()
                : new AiRequirementExtractor(ChatClient.create(model),
                        new ClassPathResource("prompts/requirement-extractor.txt").getContentAsString(StandardCharsets.UTF_8));
        this.analyst = new RequirementAnalystAgent(extractor, questions);
        var reviewer = new ProjectReviewerAgent(model, provider, new ClassPathResource("prompts/project-reviewer.txt"));
        this.agents = new AgentRegistry(List.of(client, analyst, reviewer));
    }

    EvaluationReport run(String version, List<Case> cases, ExecutionLimits limits) {
        long start = System.nanoTime();
        var results = cases.stream().map(item -> evaluate(item, limits)).toList();
        return EvaluationReport.summarize(version, provider, start, results);
    }

    private EvaluationReport.Result evaluate(Case item, ExecutionLimits limits) {
        var trace = new ExecutionTrace(item.operation(), provider, item.limits(limits));
        Output output = Output.EMPTY;
        String code = null;
        try {
            var scenario = scenarios.findById(item.scenarioId()).orElseThrow(ChatException::scenarioNotFound).scenario();
            output = switch (item.operation()) {
                case CHAT, STREAM_CHAT, INTERVIEW -> chat(item, scenario, trace);
                case EXTRACT_REQUIREMENTS -> extract(item, item.reply(), trace);
                case REVIEW_DELIVERY -> {
                    var activity = trace.begin(ClientAgent.ROLE, item.operation());
                    var check = new AcceptanceReport.Check("LAST_CREATE", "最后一天订座",
                            new AcceptanceReport.Slot("2030-06-11", "09:00", "10:00"), "预约已确认",
                            AcceptanceReport.Status.FAILED, "OUTSIDE_BOOKING_WINDOW", "422，超出预约范围", 1);
                    var cleanup = new AcceptanceReport.Cleanup(AcceptanceReport.CleanupStatus.NOT_NEEDED,
                            0, "NOT_CHECKED", List.of());
                    var facts = DeliveryFeedback.local(7, 10,
                            new DeliveryReceipt.Inspection(List.of(check), cleanup, null));
                    String comment = "demo".equals(provider) ? ""
                            : agents.require(ClientAgent.ROLE).reviewDelivery(facts, activity);
                    yield new Output(facts.message() + facts.nextStep() + comment, List.of(), null);
                }
                case REVIEW_PROJECT -> {
                    var activity = trace.begin(ProjectReviewerAgent.ROLE, item.operation());
                    var review = EvaluationReview.fixture(item.id());
                    var score = scoring.evaluate(review);
                    var mode = "demo".equals(provider) ? ProjectFeedback.Mode.DEMO : ProjectFeedback.Mode.LIVE;
                    var notebook = EvaluationReview.notebook(review);
                    var context = new ProjectReviewerAgent.Context(score, mode, review.delivery(),
                            notebook == null ? null : notebook.recommendation(),
                            notebook == null ? null : notebook.summary());
                    var feedback = agents.require(ProjectReviewerAgent.ROLE).execute(context, activity);
                    var advice = feedback.nextSteps().stream().map(step -> step.action() + step.verify())
                            .collect(Collectors.joining("。"));
                    var delivery = feedback.delivery();
                    String lesson = delivery == null ? "" : delivery.evidence() + delivery.goal() + delivery.action();
                    yield new Output(feedback.summary() + advice + lesson, List.of(), null, feedback);
                }
                case ASK_REQUIREMENTS -> {
                    var activity = trace.begin(RequirementAnalystAgent.ROLE, item.operation());
                    var answer = analyst.ask(EvaluationRequirements.project(item.scenarioId()), item.question(), activity);
                    yield new Output(answer.answer(), List.of(), answer);
                }
            };
        } catch (ApiException ex) {
            code = ex.error().code();
        } catch (RuntimeException ex) {
            log.warn("评测用例 {} 执行失败 ({})", item.id(), ex.getClass().getName());
            code = "INTERNAL_ERROR";
        }
        var detail = trace.finish(code == null ? Status.SUCCEEDED : Status.FAILED, code);
        return EvaluationGrader.grade(item, output, detail, !"demo".equals(provider));
    }

    private Output chat(Case item, Scenario scenario, ExecutionTrace trace) {
        var store = new InMemoryChatStore(DefaultSessionService.builder()
                .sessionRepository(InMemorySessionRepository.builder().build()).build());
        var chat = new ChatService(agents, store);
        var session = store.bind(trace.id(), null, scenario, scenario);
        String reply;
        if (item.operation() == Operation.STREAM_CHAT) {
            trace.bind(session);
            reply = chat.stream(session, item.question(), trace).collect(Collectors.joining()).block();
        } else {
            reply = chat.chat(session, item.question(), trace);
        }
        if (item.operation() == Operation.INTERVIEW && !ClientTurnPolicy.needsRedirect(item.question())) {
            // 在内存中交接刚得到的甲方原文。数据库提交和游标推进由 MySQL 集成测试覆盖。
            try {
                return extract(item, reply, trace);
            } catch (ApiException ex) {
                trace.analysisFailed(ex.error().code());
            }
        }
        return new Output(reply, List.of(), null);
    }

    private Output extract(Case item, String reply, ExecutionTrace trace) {
        var activity = trace.begin(RequirementAnalystAgent.ROLE, Operation.EXTRACT_REQUIREMENTS);
        var batch = new InterviewBatch(0, List.of(new InterviewTurn(item.question(), 1L, reply)));
        var drafts = analyst.execute(batch, activity);
        activity.checkTime();
        return new Output(reply, drafts, null);
    }
}
