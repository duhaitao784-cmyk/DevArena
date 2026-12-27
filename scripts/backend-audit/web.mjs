import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { readChatStream } from '../../dev-arena-examples/web-client/chat.mjs';
import { request } from './examples.mjs';

const frontend = 'http://localhost:5173';
const json = 'application/json';
const sse = 'text/event-stream';
const chat = '/api/v1/chat';
const stream = chat + '/stream';

// Node 不执行浏览器的 CORS 检查，显式发送预检并核对实际响应头。
export async function checkWeb(origin) {
    const options = { 'Access-Control-Request-Method': 'POST', 'Access-Control-Request-Headers': 'content-type' };
    for (const from of [frontend, 'http://127.0.0.1:5173']) {
        const check = await request(origin, stream, 'OPTIONS', undefined, { Origin: from, ...options });
        assert.equal(check.status, 200);
        assert.equal(check.headers.valueOf('Access-Control-Allow-Origin'), from);
        assert.match(check.headers.valueOf('Access-Control-Allow-Methods'), /\bPOST\b/);
        assert.match(check.headers.valueOf('Access-Control-Allow-Headers'), /content-type/i);
        assert.equal(check.headers.valueOf('Access-Control-Allow-Credentials'), null);
        assert.equal(check.body, '');
    }
    const outside = await request(origin, '/dev-arena/v1/mock/notifications', 'OPTIONS', undefined,
        { Origin: frontend, ...options });
    assert.equal(outside.headers.valueOf('Access-Control-Allow-Origin'), null);

    const headers = { Origin: frontend, 'Content-Type': json, Accept: sse };
    const body = JSON.stringify({ message: '现在是怎么预约的？' });
    for (const [path, method, data, extra, status, code] of [
        ['/api/v1/projects', 'GET', undefined, { Accept: 'text/html' }, 404, 'ENDPOINT_NOT_FOUND'],
        ['/api/v1/scenarios/absent', 'GET', undefined, { Accept: json }, 404, 'SCENARIO_NOT_FOUND'],
        [stream, 'GET', undefined, {}, 405, 'METHOD_NOT_ALLOWED'],
        [chat, 'POST', body, {}, 406, 'NOT_ACCEPTABLE'],
        [chat, 'POST', body, { Accept: 'application/json;charset=UTF-16' }, 406, 'NOT_ACCEPTABLE'],
        [stream, 'POST', body, { Accept: json }, 406, 'NOT_ACCEPTABLE'],
        [stream, 'POST', body, { 'Content-Type': 'text/plain' }, 415, 'UNSUPPORTED_MEDIA_TYPE'],
        [stream, 'POST', '{}', {}, 400, 'INVALID_REQUEST'],
        [chat, 'POST', body, { Origin: 'http://localhost:5174', Accept: json }, 403, 'CORS_REJECTED'],
        [chat, 'OPTIONS', undefined, { ...options, 'Access-Control-Request-Headers': 'content-type, x-unexpected' },
            403, 'CORS_REJECTED']
    ]) {
        const result = await request(origin, path, method, data, { ...headers, ...extra });
        assert.deepEqual([result.status, result.body.code], [status, code]);
        assert.deepEqual(Object.keys(result.body).sort(), ['code', 'message']);
        assert(result.body.message);
        assert.equal(result.headers.valueOf('Access-Control-Allow-Origin'), status === 403 ? null : frontend);
        assert.equal(result.headers.valueOf('X-Execution-Id'), null);
        assert.equal(result.headers.valueOf('X-Session-Id'), null);
        if (status === 405) assert.equal(result.headers.valueOf('Allow'), 'POST');
        if (status === 415) assert.match(result.headers.valueOf('Accept'), /application\/json/);
    }
    console.log('demo 预检、回调隔离和 10 条错误用例通过');
}

export async function checkWebChat(origin) {
    const sessionId = randomUUID();
    const post = () => fetch(origin + stream, {
        method: 'POST', headers: { Origin: frontend, 'Content-Type': json, Accept: sse },
        body: JSON.stringify({ sessionId, firstTurnOnly: true, message: '最多可以提前几天预约？' }),
        signal: AbortSignal.timeout(15_000)
    });
    const response = await post();
    assert.equal(response.status, 200);
    const h = response.headers;
    assert.equal(h.get('Access-Control-Allow-Origin'), frontend);
    assert.equal(h.get('X-Accel-Buffering'), 'no');
    assert.match(h.get('Cache-Control'), /no-store/);
    assert.match(h.get('Cache-Control'), /no-transform/);
    const exposed = h.get('Access-Control-Expose-Headers').toLowerCase().split(/,\s*/);
    for (const name of ['x-session-id', 'x-project-id', 'x-execution-id', 'x-report-id', 'location',
        'content-disposition', 'allow', 'accept', 'accept-patch']) assert(exposed.includes(name), name);
    const parts = [];
    const reply = await readChatStream(response, { onDelta: chunk => parts.push(chunk) });
    assert.equal(reply.sessionId, sessionId);
    assert.equal(h.get('X-Session-Id'), sessionId);
    assert.equal(h.get('X-Project-Id'), String(reply.projectId));
    assert(reply.executionId && reply.content && reply.content === parts.join(''));

    await assert.rejects(readChatStream(await post()), { status: 200, code: 'FIRST_TURN_ALREADY_COMMITTED' });
    const project = '/api/v1/projects/' + reply.projectId;
    const history = await request(origin, project + '/conversations/' + sessionId + '/messages');
    assert.equal(history.body.length, 2);
    assert.equal(history.body[1].content, reply.content);
    const file = await request(origin, project + '/requirements/document', 'GET', undefined,
        { Origin: frontend, Accept: 'text/markdown' });
    assert.equal(file.status, 200);
    assert.equal(file.headers.valueOf('Access-Control-Allow-Origin'), frontend);
    assert.match(file.headers.valueOf('Content-Disposition'), /requirements\.md/);
    console.log('demo,mysql 流式回答、重复提交、消息回查和下载文件名通过');
}
