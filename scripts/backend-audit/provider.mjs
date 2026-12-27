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
                const send = choice => res.write('data: ' + JSON.stringify({
                    ...base, object: 'chat.completion.chunk', choices: [{ index: 0, ...choice }]
                }) + '\n\n');
                send({ delta: { role: 'assistant', content: '前半段' } });
                if (mock.mode === 'eof') return res.end();
                if (mock.mode === 'complete') {
                    send({ delta: { content: '和后半段。' }, finish_reason: 'stop' });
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
    for (const mode of ['eof', 'done-without-finish']) {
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
        const names = events(partial.body).map(e => e.name);
        const messages = await request(origin, history);
        const id = partial.headers.valueOf('X-Execution-Id');
        const trace = await request(origin, project + '/executions/' + id);
        const status = trace.body.execution.status;
        const passed = names.at(-1) === 'error' && !names.includes('done') && status === 'FAILED'
            && isDeepStrictEqual(saved.body, messages.body);
        console.log(passed ? '通过' : '未通过', provider, mode, names.join(' → '), status, '消息数', messages.body.length);
        if (!passed) failures++;
    }
    return failures;
}
