// 只支持这个仓库已用到的 IDEA HTTP Client 语法。响应脚本与测试代码一样，需来自可信检出。
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { runInNewContext } from 'node:vm';

export async function request(origin, url, method = 'GET', body, headers = {}) {
    const target = new URL(url, origin);
    assert.equal(target.origin, origin, '请求超出本次启动的后端');
    const result = await fetch(target, {
        method, headers, body, redirect: 'error', signal: AbortSignal.timeout(90_000)
    });
    const type = result.headers.get('content-type') || '';
    return {
        status: result.status,
        headers: { valueOf: name => result.headers.get(name) },
        body: type.includes('application/json') ? await result.json() : await result.text()
    };
}

export function events(text) {
    return text.trim().split(/\r?\n\r?\n/).map(packet => ({
        name: packet.match(/^event: *(\w+)/m)?.[1],
        data: JSON.parse(packet.match(/^data: *(.+)$/m)?.[1])
    }));
}

// 早期示例仅在标题里标明预期结果。其余未写脚本的请求必须成功。
const expectedErrors = {
    'requests/4': [400, 'INVALID_REQUEST'],
    'requests/7': [404, 'SCENARIO_NOT_FOUND'],
    'requests/13': [409, 'SESSION_SCENARIO_MISMATCH'],
    'requests/14': [404, 'SCENARIO_NOT_FOUND'],
    'projects/11': [409, 'PROJECT_ARCHIVED']
};

function checkExample(name, step, response, url) {
    const expected = expectedErrors[name + '/' + step];
    if (expected) {
        assert.deepEqual([response.status, response.body.code], expected);
        return;
    }
    assert(response.status >= 200 && response.status < 300, '意外的 HTTP 状态');
    if (url.endsWith('/chat/stream')) {
        assert.match(response.headers.valueOf('content-type'), /^text\/event-stream/);
        const parts = events(response.body);
        assert(parts.length >= 2 && parts.at(-1).name === 'done');
        assert(parts.slice(0, -1).every(p => p.name === 'delta'));
        const scenario = name === 'requests' && step === 12 ? 'tea-shop' : 'study-room';
        assert(parts.every(p => p.data.scenarioId === scenario && p.data.sessionId === parts[0].data.sessionId));
    }
}

function checkResults(name, rows) {
    // 下标与 .http 中的步骤编号相同。
    switch (name) {
        case 'projects':
            assert.deepEqual(rows[6].map(m => m.sequenceNo), [3, 4]);
            assert.equal(rows[12].length, 4);
            assert.equal(rows[13].status, 'ACTIVE');
            assert.equal(rows[15].sessionId, rows[2].sessionId);
            assert.equal(rows[15].title, '预约流程与重复预约');
            assert.deepEqual(rows[16].conversation, rows[15]);
            assert.deepEqual(rows[16].messages, rows[6]);
            assert.equal(rows[16].hasEarlier, true);
            assert.deepEqual(rows[17].messages, rows[4]);
            assert.equal(rows[17].hasEarlier, false);
            break;
        case 'requirements': {
            const source = rows[4].find(m => m.id === rows[7].sourceMessageId);
            assert.equal(source.sequenceNo, rows[7].sourceSequenceNo);
            assert(source.content.includes(rows[7].sourceQuote));
            assert.deepEqual([rows[5].createdCount, rows[8].processedRounds, rows[10].processedRounds], [2, 0, 1]);
            assert.equal(rows[11].projectId, rows[7].projectId);
            assert.deepEqual(rows[11].counts, { DRAFT: 3, CONFIRMED: 0, REJECTED: 0 });
            assert.equal(rows[11].batchRounds, 10);
            assert.equal(rows[11].session.sessionId, rows[5].sessionId);
            assert.equal(rows[11].session.latestSequence, 8);
            assert.equal(rows[11].session.extractedThrough, rows[10].extractedThrough);
            assert.equal(rows[11].session.extractedThrough, 8);
            break;
        }
        case 'review':
            assert.equal(rows[8][0].kind, 'PREFERENCE');
            break;
        case 'change-requests':
            assert.match(rows[15], /20/);
            assert.notEqual(rows[4], rows[15]);
            break;
        case 'agents':
            assert.deepEqual([rows[5].length, rows[10].length, rows[11].processedRounds, rows[12].length], [2, 6, 0, 2]);
            break;
        case 'tools':
            assert.deepEqual([rows[1].length, rows[2].length, rows[12].length], [0, 3, 4]);
            assert.deepEqual(rows[13].map(r => r.status).sort(), ['CONFIRMED', 'DRAFT']);
            break;
        case 'executions':
            assert(rows[7].every(e => e.status === 'SKIPPED'));
            assert.deepEqual([rows[9].executionCount, rows[9].modelCalls, rows[9].toolCalls], [4, 4, 2]);
            assert.deepEqual([rows[13].executionCount, rows[13].modelCalls, rows[13].toolCalls], [3, 5, 2]);
            break;
        case 'budgets':
            assert.deepEqual([rows[7].executionCount, rows[8].length], [2, 2]);
    }
}

export async function replay(directory, name, origin, learner, seed = {}) {
    const file = readFileSync(join(directory, name + '.http'), 'utf8').replace(/\r/g, '');
    const [preamble, ...steps] = file.split(/^### .*\n/gm);
    assert(steps.length > 0 && steps.length === file.match(/^(GET|POST|PUT|DELETE|PATCH) /gm)?.length,
        name + ' 的示例格式已变化，请核对回放器');
    const variables = new Map(Object.entries(seed));
    const expand = text => text.replace(/\{\{(\w+)\}\}/g, (_, key) => {
        assert(variables.has(key), name + ' 缺少变量 ' + key);
        return variables.get(key);
    });
    for (const [, key, value] of preamble.matchAll(/^@(\w+) *= *(.+)$/gm)) {
        variables.set(key, expand(value)
            .replace('http://127.0.0.1:8080', origin).replace('http://localhost:8081', learner));
    }

    const client = { global: variables, assert: assert.ok };
    const rows = [null];
    for (const [index, block] of steps.entries()) {
        const step = index + 1;
        const [raw, script] = block.split(/^>\s*\{%/m);
        const [head, ...rest] = raw.trim().split('\n\n');
        const [line, ...fields] = head.split('\n');
        const [method, url] = line.split(' ');
        const headers = Object.fromEntries(fields.map(field => field.split(/: +/)));
        const data = rest.length ? expand(rest.join('\n\n')) : undefined;
        const response = await request(origin, expand(url), method, data, headers);
        try {
            if (script) {
                assert(script.trimEnd().endsWith('%}'));
                runInNewContext(script.trimEnd().slice(0, -2), { client, response }, { timeout: 2000 });
            } else {
                checkExample(name, step, response, url);
            }
        } catch (error) {
            throw new Error(name + ' 第 ' + step + ' 步，HTTP ' + response.status + '，' + error.message);
        }
        rows.push(response.body);
    }
    checkResults(name, rows);
    console.log('通过  ' + name + '.http  ' + steps.length);
    return { count: steps.length, variables };
}

// 补查 .http 文件中没有显式调用的四条客户端路由。
export async function checkDemoReads(origin) {
    const read = async path => {
        const response = await request(origin, '/api/v1' + path);
        assert.equal(response.status, 200, path);
        return response.body;
    };
    const list = await read('/executions');
    assert(list.length > 0);
    const id = list[0].executionId;
    assert.equal((await read('/executions/' + id)).execution.executionId, id);
    assert.equal((await read('/executions/summary')).executionCount, list.length);
    assert.match(await read('/scenarios/study-room/integration-contract/openapi'), /^openapi:/m);
    console.log('通过  本地执行记录列表、详情、汇总及自习室 OpenAPI');
}
