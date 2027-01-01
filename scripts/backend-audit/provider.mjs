import assert from 'node:assert/strict';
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
            if (mock.mode === 'unavailable') {
                res.writeHead(500, { 'content-type': 'application/json' });
                return res.end(JSON.stringify({ error: { message: 'LOCAL_PRIVATE_DETAIL' } }));
            }
            const base = { id: 'local', created: 1, model: 'local' };
            if (mock.mode === 'client') {
                mock.lastRequest = data;
                if (!data.stream) {
                    res.writeHead(200, { 'content-type': 'application/json' });
                    return res.end(JSON.stringify({
                        ...base, object: 'chat.completion',
                        choices: [{ index: 0, message: { role: 'assistant', content: '原预约保留。' }, finish_reason: 'stop' }]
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
