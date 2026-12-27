import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { isDeepStrictEqual } from 'node:util';
import { events, request } from './examples.mjs';

// 两个适配器都指向这个回环服务。仅处理评审示例和流式结束语义测试。
export function createProvider() {
    const mock = { calls: 0, mode: 'review' };
    mock.server = createServer(async (req, res) => {
        try {
            assert(['/v1/chat/completions', '/chat/completions'].includes(req.url));
            const chunks = [];
            for await (const part of req) chunks.push(part);
            const data = JSON.parse(Buffer.concat(chunks).toString());
            mock.calls++;
            const base = { id: 'local', created: 1, model: 'local' };
            if (data.stream) {
                res.writeHead(200, { 'content-type': 'text/event-stream' });
                const chunk = data => res.write('data: ' + JSON.stringify({
                    ...base, object: 'chat.completion.chunk', ...data
                }) + '\n\n');
                const send = choice => chunk({ choices: [{ index: 0, ...choice }] });
                send({ delta: { role: 'assistant', content: '前半段' } });
                if (mock.mode === 'eof') return res.end();
                if (mock.mode === 'complete') {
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
