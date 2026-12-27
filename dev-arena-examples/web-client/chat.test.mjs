import assert from 'node:assert/strict';
import test from 'node:test';
import { ChatError, readChatStream } from './chat.mjs';

function stream(text, chunkSize = Infinity) {
    const bytes = new TextEncoder().encode(text);
    return new Response(new ReadableStream({
        start(controller) {
            for (let i = 0; i < bytes.length; i += chunkSize) {
                controller.enqueue(bytes.slice(i, i + chunkSize));
            }
            controller.close();
        }
    }), { headers: { 'Content-Type': 'text/event-stream;charset=UTF-8', 'X-Execution-Id': 'run-1' } });
}

const delta = 'event:delta\ndata:{"content":"自习室📖"}\n\n';
const end = 'event: done\ndata: {"sessionId":"chat-1","content":""}\n\n';

test('合并连续事件，逐字节切分的中文、表情和 CRLF 都能还原', async () => {
    const text = ': ping\n\n' + delta + 'event:delta\ndata: {"content":\ndata: "已预约"}\n\n' + end;
    for (const response of [stream(text), stream(text.replaceAll('\n', '\r\n'), 1)]) {
        const updates = [];
        const reply = await readChatStream(response, {
            onOpen: headers => updates.push(headers.get('X-Execution-Id')),
            onDelta: part => updates.push(part)
        });
        assert.deepEqual(updates, ['run-1', '自习室📖', '已预约']);
        assert.deepEqual(reply, { sessionId: 'chat-1', content: '自习室📖已预约', executionId: 'run-1' });
    }
});

test('开流前的 JSON 错误保留 HTTP 状态和可恢复的编号', async () => {
    const response = Response.json({ code: 'SESSION_BUSY', message: '会话忙' },
        { status: 409, headers: { 'X-Session-Id': 'chat-1' } });
    await assert.rejects(readChatStream(response), error => error instanceof ChatError && error.status === 409
        && error.code === 'SESSION_BUSY' && error.headers.get('X-Session-Id') === 'chat-1');
});

test('开流后 error 优先，之前的片段不能当作完整回答', async () => {
    const response = stream(delta + 'event:error\ndata:{"code":"MODEL_STREAM_INCOMPLETE","message":"中断"}\n\n' + end);
    await assert.rejects(readChatStream(response), { status: 200, code: 'MODEL_STREAM_INCOMPLETE' });
});

test('正常关闭但缺少完整 done 仍算中断', async () => {
    for (const text of ['', delta, delta + end.trimEnd()]) {
        await assert.rejects(readChatStream(stream(text)), { code: 'STREAM_INTERRUPTED' });
    }
});

test('代理返回 HTML 或损坏的事件时不会确认成功', async () => {
    await assert.rejects(readChatStream(new Response('bad gateway', { status: 502 })), { code: 'HTTP_502' });
    await assert.rejects(readChatStream(new Response('<html>')), { code: 'INVALID_STREAM' });
    await assert.rejects(readChatStream(stream(end)), { code: 'INVALID_STREAM' });
    await assert.rejects(readChatStream(stream(delta + 'event:done\ndata:{}\n\n')), { code: 'INVALID_STREAM' });
    await assert.rejects(readChatStream(stream('event:delta\ndata:{}\n\n' + end)), { code: 'INVALID_STREAM' });
    await assert.rejects(readChatStream(stream('event:delta\ndata:{\n\n' + end)), SyntaxError);
});

test('浏览器主动取消时保留原始异常', async () => {
    const body = new ReadableStream({
        start(controller) { controller.error(new DOMException('取消', 'AbortError')); }
    });
    const response = new Response(body, { headers: { 'Content-Type': 'text/event-stream' } });
    await assert.rejects(readChatStream(response), { name: 'AbortError' });
});
