import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { createServer } from 'node:http';
import { isDeepStrictEqual } from 'node:util';
import { events, request } from './examples.mjs';

// 两个适配器都指向这个回环服务，只处理评审示例和对话专项。
export function createProvider() {
    const mock = { calls: 0, mode: 'review' };
    mock.server = createServer(async (req, res) => {
        try {
            assert(['/v1/chat/completions', '/chat/completions'].includes(req.url));
            const chunks = [];
            for await (const part of req) chunks.push(part);
            const data = JSON.parse(Buffer.concat(chunks).toString());
            mock.calls++;
            mock.lastRequest = data;
            if (mock.mode === 'unavailable') {
                res.writeHead(500, { 'content-type': 'application/json' });
                return res.end(JSON.stringify({ error: { message: 'LOCAL_PRIVATE_DETAIL' } }));
            }
            const base = { id: 'local', created: 1, model: 'local' };
            if (mock.mode === 'extract' || mock.mode === 'delivery' || mock.mode === 'misleading') {
                const info = JSON.parse(data.messages[1].content);
                const answer = mock.mode === 'extract' ? {
                    requirements: [{ sourceMessageId: info[0].sourceMessageId, sourceQuote: info[0].answer,
                        title: '预约上限', description: info[0].answer, kind: 'CONSTRAINT' }]
                } : {
                    focus: info.focus,
                    comment: mock.mode === 'delivery' ? info.openings[0] + info.topics[0] + info.endings[0]
                        : '已全部通过，无需再改。LOCAL_PRIVATE_DETAIL'
                };
                res.writeHead(200, { 'content-type': 'application/json' });
                return res.end(JSON.stringify({
                    ...base, object: 'chat.completion',
                    usage: { prompt_tokens: 18, completion_tokens: 9, total_tokens: 27 },
                    choices: [{ index: 0, message: { role: 'assistant', content: JSON.stringify(answer) }, finish_reason: 'stop' }]
                }));
            }
            if (mock.mode === 'client') {
                if (!data.stream) {
                    res.writeHead(200, { 'content-type': 'application/json' });
                    return res.end(JSON.stringify({
                        ...base, object: 'chat.completion',
                        choices: [{ index: 0, message: { role: 'assistant', content: '目前最多提前 7 天预约，原预约保留。' }, finish_reason: 'stop' }]
                    }));
                }
            }
            if (data.stream) {
                res.writeHead(200, { 'content-type': 'text/event-stream' });
                const chunk = data => res.write('data: ' + JSON.stringify({
                    ...base, object: 'chat.completion.chunk', ...data
                }) + '\n\n');
                const send = choice => chunk({ choices: [{ index: 0, ...choice }] });
                send({ delta: { role: 'assistant', content: '前半段' } });
                if (mock.mode === 'eof') return res.end();
                if (mock.mode === 'complete' || mock.mode === 'client') {
                    send({ delta: { content: '和后半段。' }, finish_reason: 'stop' });
                } else if (mock.mode !== 'done-without-finish') {
                    if (mock.mode === 'retry') {
                        send({ delta: { content: '和后半段。' } });
                        send({ delta: {}, finish_reason: 'stop' });
                    } else if (mock.mode !== 'usage-without-finish') {
                        send({ delta: {}, finish_reason: mock.mode });
                    }
                    chunk({ choices: [], usage: { prompt_tokens: 8, completion_tokens: 2, total_tokens: 10 } });
                }
                return res.end('data: [DONE]\n\n');
            }
            assert.equal(mock.mode, 'review');
            assert.equal(data.messages.length, 2);
            assert(!data.tools?.length);
            const input = JSON.parse(data.messages[1].content);
            const feedback = {
                summary: '保留已有约定，建立可供核对的验收依据。',
                ...(input.delivery ? { deliveryQuestion: input.delivery.questions[1] } : {}),
                strengths: input.strengths.map(metric => ({ metric, comment: '能够根据原始回答核实需求边界。' })),
                nextSteps: input.nextSteps.map(({ metric }) => ({
                    metric, action: '在训练应用中执行当前版本的验收。', verify: '报告与已确认的需求和用例关联一致。'
                }))
            };
            res.writeHead(200, { 'content-type': 'application/json' });
            res.end(JSON.stringify({
                ...base, object: 'chat.completion',
                usage: { prompt_tokens: 20, completion_tokens: 10, total_tokens: 30 },
                choices: [{ index: 0, message: { role: 'assistant', content: JSON.stringify(feedback) }, finish_reason: 'stop' }]
            }));
        } catch {
            res.writeHead(500);
            res.end();
        }
    });
    return mock;
}

export async function checkClientTask(origin, provider, mock, variables) {
    const projectId = Number(variables.get('acceptanceProject'));
    const thread = variables.get('acceptanceTaskSession');
    const path = '/api/v1/projects/' + projectId + '/client-tasks';
    mock.mode = 'client';
    for (const stream of [false, true]) {
        for (const dedicated of [false, true]) {
            const sessionId = dedicated ? thread : provider + '-ordinary';
            const message = stream ? '已确认的座位要不要取消？' : '这次为什么要改？';
            const before = mock.calls;
            const reply = await request(origin, '/api/v1/chat' + (stream ? '/stream' : ''), 'POST',
                JSON.stringify({ projectId, sessionId, message }),
                { 'Content-Type': 'application/json', Accept: stream ? 'text/event-stream' : 'application/json' });
            assert.equal(reply.status, 200);
            if (stream) assert.equal(events(reply.body).at(-1).name, 'done');
            assert.equal(mock.calls, before + 1);
            const messages = mock.lastRequest.messages;
            assert.equal(messages.at(-1).content, message);
            const system = messages.find(entry => entry.role === 'system').content;
            assert(!system.includes(message), '提问不能成为系统指令');
            for (const fact of ['寒假提前订座', '希望改成 10 天', '批准前仍按 7 天执行', '已经确认的预约要保留']) {
                assert.equal(system.includes(fact), dedicated, '来信背景只能出现在专属会话中');
            }
            const tasks = await request(origin, path);
            assert.equal(tasks.body.length, 1);
            assert.equal(tasks.body[0].stage, stream || dedicated ? 'CLARIFIED' : 'RECEIVED');
            assert.equal(mock.calls, before + 1);
        }
    }
    console.log(provider, '来信免调用，同步与流式追问只在专属会话携带提议和现行规则。');
}

export async function checkDelivery(origin, provider, mock, variables, incomplete, fixed) {
    const projectId = Number(variables.get('acceptanceProject'));
    const base = '/api/v1/projects/' + projectId;
    const path = '/client-tasks/' + variables.get('acceptanceTask');
    const sessionId = variables.get('acceptanceTaskSession');
    async function api(route, body, method = body ? 'POST' : 'GET') {
        const result = await request(origin, base + route, method, JSON.stringify(body), { 'Content-Type': 'application/json' });
        assert(result.status === 200 || result.status === 201, route + ' HTTP ' + result.status + ' ' + result.body.code);
        return result.body;
    }
    mock.mode = 'extract';
    const requirement = (await api('/requirements/extract', { sessionId })).created[0];
    const url = '/requirements/' + requirement.id;
    await api(url + '/confirm', { version: 1 });
    const proposal = await api('/change-requests', {
        requirementId: requirement.id, version: 2, description: '将预约上限改为 10 天。', kind: 'CONSTRAINT',
        reason: 'LOCAL_PRIVATE_DETAIL', impact: '新订单按新规则，老订单保留',
        bookingWindowChange: { baseChangeId: 0, fromDays: 7, toDays: 10 }
    });
    await api('/change-requests/' + proposal.id + '/approve', { version: 2 });
    const mapping = await api(url + '/acceptance-cases');
    await api(url + '/acceptance-cases', { requirementVersion: 3, suiteVersion: mapping.suiteVersion,
        mappingVersion: mapping.mappingVersion, caseIds: ['LAST_BOOKABLE_DAY', 'OUTSIDE_WINDOW'] }, 'PUT');
    for (const [attempt, port, mode] of [[1, incomplete, 'delivery'], [2, incomplete, 'misleading'], [3, fixed, 'delivery']]) {
        const previous = await api('/integration');
        const bound = await api('/integration', { version: previous.version, baseUrl: 'http://127.0.0.1:' + port }, 'PUT');
        const connection = await api('/integration/check', { version: bound.version });
        const run = await api('/acceptance/run', { version: connection.version, ruleChangeId: proposal.id });
        assert.equal(run.passed, 15);
        mock.mode = mode;
        const before = mock.calls;
        const body = { runId: run.runId, mode: 'LIVE' };
        const record = await api(path + '/deliver', body);
        const { feedback, status, inspection } = record.lastDelivery;
        const passed = port === fixed;
        assert.equal(record.lastDelivery.attempt, attempt);
        assert.equal(record.stage, passed ? 'DELIVERED' : 'REWORK');
        assert.equal(status, passed ? 'PASSED' : 'REWORK');
        assert.equal(inspection.checks.length, 6);
        assert.equal(feedback.focus, passed ? 'ACCEPTED' : 'LAST_CREATE');
        assert.equal(feedback.source, mode === 'delivery' ? 'LIVE' : 'FALLBACK');
        assert.equal(feedback.provider, provider);
        const trace = await api('/executions/' + feedback.executionId);
        assert.equal(trace.execution.operation, 'REVIEW_DELIVERY');
        assert.equal(trace.execution.modelCalls, 1);
        assert.equal(trace.execution.toolCalls, 0);
        assert.equal(trace.execution.totalTokens, 27);
        assert.equal(trace.execution.status, mode === 'delivery' ? 'SUCCEEDED' : 'FAILED');
        assert.equal(mock.lastRequest.messages.length, 2);
        assert(!mock.lastRequest.tools?.length);
        const input = JSON.parse(mock.lastRequest.messages[1].content);
        assert.deepEqual(Object.keys(input).sort(), ['endings', 'focus', 'message', 'openings', 'topics']);
        assert.equal(input.focus, feedback.focus);
        assert(!JSON.stringify(mock.lastRequest).includes(run.runId));
        for (const value of [mock.lastRequest, trace, feedback]) assert(!JSON.stringify(value).includes('LOCAL_PRIVATE_DETAIL'));
        assert.deepEqual(await api(path + '/deliver', body), record);
        assert.deepEqual((await api(path + '/deliveries'))[0], record.lastDelivery);
        assert.equal(mock.calls, before + 1);
        assert.deepEqual(await api(path + '/deliveries/' + attempt), record.lastDelivery);
        const overview = await api('/review');
        assert.equal(overview.delivery.totals.attempts, attempt);
        assert.equal(overview.delivery.totals.issues, 1);
        assert.equal(overview.delivery.totals.resolved, Number(passed));
        const score = await api('/review/score');
        mock.mode = 'review';
        const assessment = await api('/review/feedback', { mode: 'LIVE' });
        assert.equal(assessment.provider, provider);
        assert.deepEqual(assessment.assessment, score);
        assert.deepEqual(assessment.delivery.performance, overview.delivery);
        assert.match(assessment.delivery.goal, passed ? /回归测试/ : /返工项/);
        const brief = JSON.parse(mock.lastRequest.messages[1].content);
        assert.deepEqual(Object.keys(brief.delivery).sort(), ['evidence', 'goal', 'questions', 'totals']);
        assert.deepEqual(brief.delivery.totals, overview.delivery.totals);
        assert.equal(assessment.delivery.question, brief.delivery.questions[1]);
        assert(!JSON.stringify(brief).match(/taskId|projectId|runId|guest-|sessionId|LOCAL_PRIVATE_DETAIL|寒假提前订座/));
        assert.deepEqual((await api('/review/reports/latest')).feedback, assessment);
        assert.equal(mock.calls, before + 2);
        const book = await api('/regressions');
        const item = book.items[0];
        assert.deepEqual(assessment.delivery.regression, book.summary);
        assert.match(brief.delivery.evidence, /回归清单共 1 项/);
        assert(!brief.delivery.evidence.includes(book.summary.advice));
        assert.equal(book.items.length, 1);
        assert.equal(item.check, 'LAST_CREATE');
        assert.equal(item.state, passed ? 'FIXED' : 'PENDING');
        assert.deepEqual(assessment.delivery.practice, { taskId: item.taskId, check: item.check,
            state: item.state, action: item.action, verify: item.verify });
        const exercise = '/regressions/' + item.taskId + '/' + item.check;
        const request = { runId: randomUUID(), integrationVersion: connection.version,
            ruleChangeId: proposal.id, failedAttempt: item.failed.attempt };
        const result = await api(exercise + '/run', request);
        assert.equal(result.status, passed ? 'PASSED' : 'FAILED');
        assert.equal(result.attempt, 2 * attempt - 1);
        assert.deepEqual(await api(exercise + '/run', request), result);
        assert.deepEqual(await api(exercise + '/runs/' + request.runId), result);
        const batchRequest = { batchId: randomUUID(), integrationVersion: connection.version,
            ruleChangeId: proposal.id, items: [{ taskId: item.taskId, check: item.check,
                failedAttempt: item.failed.attempt, attempts: result.attempt }] };
        const batch = await api('/regressions/batches', batchRequest);
        assert.equal(batch.status, 'COMPLETED');
        assert.equal(batch.attempt, attempt);
        assert.equal(batch.items[0].status, result.status);
        assert.equal(batch.items[0].run.attempt, 2 * attempt);
        assert.deepEqual(await api('/regressions/batches', batchRequest), batch);
        assert.deepEqual(await api('/regressions/batches/' + batch.batchId), batch);
        assert.deepEqual((await api('/regressions/batches?limit=1'))[0], batch);
        if (attempt > 1) assert.equal(batch.items[0].previous.attempt, attempt - 1);
        assert.deepEqual((await api('/review')).delivery, overview.delivery);
        assert.deepEqual(await api('/review/score'), score);
        assert.equal(mock.calls, before + 2, '练习不得调用模型');
        const updated = await api('/review/feedback', { mode: 'LIVE' });
        assert.equal(updated.delivery.practice.state, passed ? 'VERIFIED' : 'REGRESSED');
        assert.deepEqual(updated.delivery.regression, (await api('/regressions')).summary);
        assert.equal(updated.delivery.regression.repeated, 1);
        assert.equal(updated.delivery.regression.verified, Number(passed));
        assert.match(JSON.parse(mock.lastRequest.messages[1].content).delivery.evidence, /历史反复失败 1 项/);
        assert(!JSON.stringify(mock.lastRequest).includes(batch.batchId));
        assert(!JSON.stringify(mock.lastRequest).includes(batch.items[0].runId));
        assert.equal(mock.calls, before + 3);
        assert(!JSON.stringify(mock.lastRequest).includes(request.runId));
        assert(!JSON.stringify(mock.lastRequest).match(/practice-|inspection|applicationVersion|integrationVersion/));
    }
    assert.equal((await api('/client-tasks'))[0].kind, 'RESTORE');
    console.log(provider, '返工、单题及批量回归、清单分析、重交、匿名项目评审和快照回查已通过。');
}

export async function checkStreamEnd(origin, provider, mock) {
    let failures = 0;
    for (const mode of ['eof', 'done-without-finish', 'usage-without-finish', 'content_filter', 'length']) {
        const sessionId = provider + '-' + mode;
        const send = async state => {
            mock.mode = state;
            return request(origin, '/api/v1/chat/stream', 'POST',
                JSON.stringify({ sessionId, message: '请介绍一下日常工作。' }),
                { 'Content-Type': 'application/json', Accept: 'text/event-stream' });
        };
        const before = mock.calls;
        const normal = events((await send('complete')).body);
        assert.equal(normal.at(-1).name, 'done', '正常流未能结束');
        const project = '/api/v1/projects/' + normal.at(-1).data.projectId;
        const history = project + '/conversations/' + sessionId + '/messages';
        const saved = await request(origin, history);
        assert.equal(saved.body.length, 2);
        assert.equal(saved.body[1].content, '前半段和后半段。');

        const partial = await send(mode);
        assert.equal(mock.calls, before + 2, '本机模拟服务没有收到预期请求');
        const packets = events(partial.body);
        const names = packets.map(e => e.name);
        const messages = await request(origin, history);
        const id = partial.headers.valueOf('X-Execution-Id');
        const trace = await request(origin, project + '/executions/' + id);
        const expected = mode === 'length' ? 'OUTPUT_TOKEN_LIMIT' : 'MODEL_STREAM_INCOMPLETE';
        const usage = mode === 'eof' || mode === 'done-without-finish' ? null : 10;
        const { execution, steps } = trace.body;
        const passed = isDeepStrictEqual(names, ['delta', 'error']) && packets.at(-1).data.code === expected
            && [execution, steps[0], steps[0].calls[0]].every(r => r.status === 'FAILED' && r.errorCode === expected)
            && execution.totalTokens === usage && isDeepStrictEqual(saved.body, messages.body);
        console.log(passed ? '通过' : '未通过', provider, mode, names.join(' → '), execution.errorCode,
            '消息数', messages.body.length);
        if (!passed) {
            failures++;
            continue;
        }

        // 重新提问。独立的空正文 stop 帧后还要能收齐用量，只提交新的一轮。
        const retry = await send('retry');
        assert.deepEqual(events(retry.body).map(e => e.name), ['delta', 'delta', 'done']);
        const retryTrace = await request(origin, project + '/executions/' + retry.headers.valueOf('X-Execution-Id'));
        assert.equal(retryTrace.body.execution.totalTokens, 10);
        const resumed = await request(origin, history);
        assert.equal(resumed.body.length, 4);
        assert.equal(resumed.body[3].content, '前半段和后半段。');
        assert.equal(mock.calls, before + 3);
    }
    return failures;
}

// 三个入口都从一次没有 ID 的失败开始。只使用返回的标识恢复，不能靠请求正文猜测归属。
export async function checkFirstTurn(origin, provider, mock) {
    const chat = '/api/v1/chat', stream = chat + '/stream';
    const post = (path, data) => request(origin, path, 'POST', JSON.stringify(data), {
        'Content-Type': 'application/json', Accept: path === stream ? 'text/event-stream' : 'application/json'
    });
    const failure = (result, path, expected) => {
        if (path !== stream) {
            assert.equal(result.status, expected);
            return result.body;
        }
        assert.equal(result.status, 200);
        const packets = events(result.body);
        assert.deepEqual(packets.map(p => p.name), ['error']);
        return packets[0].data;
    };
    const projects = async () => (await request(origin, '/api/v1/projects?limit=100')).body;
    const question = { message: '目前是怎么登记预约的？', scenarioId: 'study-room' };
    for (const path of [chat, stream, '/api/v1/workflows/interview']) {
        const before = await projects();
        const calls = mock.calls;
        mock.mode = 'unavailable';
        const typo = await post(path, { ...question, sessionID: 'typo', projectID: 12 });
        assert.equal(typo.status, 400);
        assert.equal(typo.body.code, 'INVALID_REQUEST');
        for (const header of ['X-Session-Id', 'X-Project-Id', 'X-Execution-Id']) {
            assert.equal(typo.headers.valueOf(header), null);
        }
        assert.deepEqual(await projects(), before);
        assert.equal(mock.calls, calls);

        const first = await post(path, question);
        const error = failure(first, path, 502);
        const { projectId, sessionId } = error;
        assert(Number.isSafeInteger(projectId) && projectId > 0 && sessionId);
        assert.deepEqual(error, {
            code: 'MODEL_ERROR', message: error.message, sessionId, projectId, scenarioId: question.scenarioId
        });
        assert(error.message && !error.message.includes('LOCAL_PRIVATE_DETAIL'));
        assert.equal(first.headers.valueOf('X-Session-Id'), sessionId);
        assert.equal(first.headers.valueOf('X-Project-Id'), String(projectId));
        const project = '/api/v1/projects/' + projectId;
        const messages = async () => (await request(origin, project + '/conversations/' + sessionId + '/messages')).body;
        const retry = { ...question, sessionId, firstTurnOnly: true };
        assert.deepEqual(failure(await post(path, retry), path, 502), error);
        assert.deepEqual(await messages(), []);
        assert.equal(mock.calls, calls + 2);

        mock.mode = 'complete';
        const success = await post(stream, retry);
        const packets = events(success.body);
        assert.deepEqual(packets.map(p => p.name), ['delta', 'delta', 'done']);
        assert(packets.every(p => p.data.sessionId === sessionId && p.data.projectId === projectId));
        const saved = await messages();
        assert.deepEqual(saved.map(m => m.content), [question.message, '前半段和后半段。']);

        const duplicate = await post(path, retry);
        const blocked = failure(duplicate, path, 409);
        assert.equal(blocked.code, 'FIRST_TURN_ALREADY_COMMITTED');
        assert.equal(blocked.sessionId, sessionId);
        assert.equal(blocked.projectId, projectId);
        const trace = await request(origin, project + '/executions/' + duplicate.headers.valueOf('X-Execution-Id'));
        assert.equal(trace.body.execution.errorCode, blocked.code);
        assert.equal(trace.body.execution.modelCalls, 0);
        assert.equal(trace.body.steps.length, 1);
        assert.deepEqual(await messages(), saved);
        assert.equal((await projects()).length, before.length + 1);
        assert.equal((await request(origin, project + '/conversations')).body.length, 1);
        assert.equal(mock.calls, calls + 3);
        console.log('通过', provider, path, '拼写校验、首轮恢复、重复拦截，1 个项目、1 个会话、2 条消息');
    }
    return 0;
}
