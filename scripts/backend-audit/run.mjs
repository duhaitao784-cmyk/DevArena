// 用已构建的 JAR 回放本仓库的示例。仅使用新建的临时 MySQL、学员进程和模拟模型。
import assert from 'node:assert/strict';
import { execFileSync, spawn } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import { once } from 'node:events';
import { mkdtempSync, readdirSync, rmdirSync } from 'node:fs';
import { createServer } from 'node:net';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { setTimeout as wait } from 'node:timers/promises';
import { checkDemoReads, replay } from './examples.mjs';
import { checkClientTask, checkDelivery, checkFirstTurn, checkStreamEnd, createProvider } from './provider.mjs';
import { checkWeb, checkWebChat } from './web.mjs';

const args = process.argv.slice(2);
if (args.includes('--help')) {
    console.log('node scripts/backend-audit/run.mjs [--check-stream-end | --check-first-turn | --check-client-tasks | --check-web | --check-workbench]');
    console.log('默认回放全部 .http 文件。--check-stream-end 检查流式结束状态与用量。');
    console.log('--check-first-turn 检查首轮失败恢复、重复提交和字段校验。两种专项都使用本机模拟模型。');
    console.log('--check-client-tasks 使用本机模拟模型检查来信隔离、专项验收、反馈回退、返工重交和两次项目评审。');
    console.log('--check-web 使用本地演示模式检查跨域、错误、流式聊天和文件下载。');
    console.log('--check-workbench 用真实浏览器完成自习室项目全流程，需要先安装工作台依赖和浏览器。');
    process.exit(0);
}
const checks = new Map([['--check-stream-end', checkStreamEnd], ['--check-first-turn', checkFirstTurn]]);
const workbench = args[0] === '--check-workbench';
const clientTasks = args[0] === '--check-client-tasks';
assert(!args.length || args.length === 1 && (checks.has(args[0]) || args[0] === '--check-web' || workbench || clientTasks),
    '不支持的参数，使用 --help 查看');
const root = resolve(import.meta.dirname, '../..');
const directory = join(root, 'dev-arena-server');
const target = join(directory, 'target');
const jars = readdirSync(target).filter(name => /^dev-arena-server-.*\.jar$/.test(name));
assert.equal(jars.length, 1, '请先在 dev-arena-server 中执行 Maven clean verify');
const jar = join(target, jars[0]);
const java = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', 'java') : 'java';
const work = mkdtempSync(join(tmpdir(), 'devarena-audit-'));
const children = new Set();
const mock = createProvider();
const password = randomUUID();
let database;

// Java 进程不继承开发用的模型和数据库配置，也不在含有 .env 的目录启动。
const env = Object.fromEntries(Object.entries(process.env).filter(([name]) =>
    /^(path|systemroot|windir|home|userprofile|tmpdir|tmp|temp|lang|java_home)$/i.test(name)));
Object.assign(env, {
    DEVARENA_DB_HOST: '127.0.0.1', DEVARENA_DB_PASSWORD: password,
    OPENAI_API_KEY: 'audit-local', DEEPSEEK_API_KEY: 'audit-local'
});

function docker(options, extra = {}) {
    return execFileSync('docker', options, {
        env: { ...process.env, ...extra }, encoding: 'utf8', timeout: 60_000, windowsHide: true
    }).trim();
}

async function startDatabase() {
    database = docker(['run', '--detach', '--rm', '--pull=never', '-p', '127.0.0.1::3306',
        '-e', 'MYSQL_DATABASE=devarena', '-e', 'MYSQL_USER=devarena_app',
        '-e', 'MYSQL_PASSWORD', '-e', 'MYSQL_ROOT_PASSWORD', 'mysql:8.4'],
        { MYSQL_PASSWORD: password, MYSQL_ROOT_PASSWORD: randomUUID() });
    const mapping = docker(['port', database, '3306/tcp']);
    assert.match(mapping, /^127\.0\.0\.1:\d+$/);
    env.DEVARENA_DB_PORT = mapping.split(':')[1];
    for (let i = 0; i < 90; i++) {
        if (docker(['exec', database, 'sh', '-c',
            'MYSQL_PWD="$MYSQL_PASSWORD" mysql -h 127.0.0.1 -u "$MYSQL_USER" -D "$MYSQL_DATABASE" -sNe "SELECT 1" 2>/dev/null || :'
        ]) === '1') return;
        await wait(500);
    }
    throw new Error('临时 MySQL 未就绪');
}

async function start(options, ready, overrides = {}) {
    const child = spawn(java, ['-Dfile.encoding=UTF-8', ...options], {
        env: { ...env, ...overrides }, cwd: work, windowsHide: true, stdio: ['ignore', 'pipe', 'pipe']
    });
    children.add(child);
    let log = '', failure;
    child.on('error', error => { failure = error; });
    child.on('close', () => children.delete(child));
    for (const stream of [child.stdout, child.stderr]) {
        stream.on('data', data => { log = (log + data).slice(-8000); });
    }
    for (let i = 0; i < 600 && children.has(child); i++) {
        const match = ready.exec(log);
        if (match) return { child, port: match[1] };
        await wait(100);
    }
    throw failure || new Error('Java 启动失败，请确认 JDK 21 和构建结果。\n' + log.slice(-1200));
}

async function stop(child) {
    if (!children.has(child)) return;
    const closed = once(child, 'close');
    child.kill();
    await closed;
}

async function listen(server) {
    server.listen(0, '127.0.0.1');
    await once(server, 'listening');
    return server.address().port;
}

async function audit() {
    await startDatabase();
    const provider = 'http://127.0.0.1:' + await listen(mock.server);
    const reservation = createServer();
    const port = await listen(reservation);
    reservation.close();
    const origin = 'http://127.0.0.1:' + port;
    const serve = async profile => start([
        '-jar', jar, '--server.address=127.0.0.1', '--server.port=' + port, '--spring.profiles.active=' + profile,
        '--spring.ai.deepseek.base-url=' + provider, '--spring.ai.deepseek.chat.base-url=' + provider,
        '--spring.ai.openai.base-url=' + provider + '/v1', '--devarena.evaluation.allow-live=false'
    ], /Started DevArenaApplication in/);

    if (args[0] === '--check-web') {
        const demo = await serve('demo');
        await checkWeb(origin);
        await stop(demo.child);
        const app = await serve('demo,mysql');
        await checkWebChat(origin);
        await stop(app.child);
        assert.equal(mock.calls, 0);
        return;
    }
    if (checks.has(args[0])) {
        let failures = 0;
        for (const name of ['deepseek', 'openai']) {
            const app = await serve(name + ',mysql');
            failures += await checks.get(args[0])(origin, name, mock);
            await stop(app.child);
        }
        if (failures) process.exitCode = 1;
        return;
    }

    const learner = await start(['-Dlearner.notificationPort=' + port,
        join(root, 'dev-arena-examples/learner-app/LearnerApp.java'), 'study-room', '0'],
        /DevArena study-room\s+http:\/\/127\.0\.0\.1:(\d+)/);
    env.DEVARENA_INTEGRATION_ALLOWED_PORTS = learner.port;
    if (clientTasks) {
        const variant = createDays => start([join(root, 'dev-arena-examples/learner-app/LearnerApp.java'),
            'study-room', '0'], /DevArena study-room\s+http:\/\/127\.0\.0\.1:(\d+)/,
            { DEVARENA_SAMPLE_QUERY_DAYS: '10', DEVARENA_SAMPLE_CREATE_DAYS: createDays });
        const incomplete = await variant('7');
        const fixed = await variant('10');
        env.DEVARENA_INTEGRATION_ALLOWED_PORTS = [learner.port, incomplete.port, fixed.port].join(',');
        for (const name of ['deepseek', 'openai']) {
            const app = await serve(name + ',mysql');
            const before = mock.calls;
            const { variables } = await replay(directory, 'acceptance', origin, 'http://127.0.0.1:' + learner.port);
            assert.equal(mock.calls, before, '自动来信和建立会话不应消耗模型额度');
            await checkClientTask(origin, name, mock, variables);
            await checkDelivery(origin, name, mock, variables, incomplete.port, fixed.port);
            await stop(app.child);
        }
        return;
    }
    if (workbench) {
        // 仅此专项需要前端依赖。端口来自本进程创建的服务，不能指向开发实例。
        const { checkWorkbench } = await import('../../dev-arena-web/scripts/workbench.mjs');
        const app = await serve('demo,mysql');
        await checkWorkbench(origin, 'http://127.0.0.1:' + learner.port);
        await stop(app.child);
        assert.equal(mock.calls, 0, '本地演练不应调用模型');
        return;
    }
    const files = readdirSync(directory).filter(file => file.endsWith('.http')).map(file => file.slice(0, -5));
    let count = 0, fbProject;
    for (const profile of ['demo', 'demo,mysql', 'deepseek,mysql']) {
        const app = await serve(profile);
        for (const name of files) {
            const required = name === 'requests' ? 'demo' : name === 'project-feedback-live' ? 'deepseek,mysql' : 'demo,mysql';
            if (profile !== required) continue;
            const result = await replay(directory, name, origin, 'http://127.0.0.1:' + learner.port, { fbProject });
            if (name === 'project-feedback') fbProject = result.variables.get('fbProject');
            count += result.count;
        }
        if (profile === 'demo') await checkDemoReads(origin);
        await stop(app.child);
    }
    assert.equal(mock.calls, 1, 'LIVE 评审应只访问一次本机模拟模型');
    console.log('已回放', files.length, '份示例，共', count, '个请求。');
}

function cleanup() {
    process.off('exit', cleanup);
    for (const child of children) child.kill();
    mock.server.closeAllConnections();
    mock.server.close();
    if (database) docker(['stop', '-t', '5', database]);
    rmdirSync(work);
}

// 浏览器异常退出时也只回收本进程创建的容器和子进程。
process.once('exit', cleanup);
process.once('SIGINT', () => { cleanup(); process.exit(130); });
process.once('SIGTERM', () => { cleanup(); process.exit(143); });
try {
    await audit();
} finally {
    await Promise.all([...children].map(stop));
    cleanup();
}
