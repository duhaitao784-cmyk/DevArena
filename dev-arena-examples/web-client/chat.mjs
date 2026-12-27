// 浏览器和 Node.js 共用的 POST + SSE 示例。由调用方决定何时回查或重试。
export async function streamChat(origin, request, { signal, onOpen, onDelta } = {}) {
    const response = await fetch(new URL('/api/v1/chat/stream', origin), {
        method: 'POST',
        credentials: 'omit',
        headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream' },
        body: JSON.stringify(request),
        signal
    });
    return readChatStream(response, { onOpen, onDelta });
}

export class ChatError extends Error {
    constructor(response, code, message) {
        super(message);
        this.name = 'ChatError';
        this.status = response.status;
        this.code = code;
        this.headers = response.headers;
    }
}

export async function readChatStream(response, { onOpen, onDelta } = {}) {
    const { headers, status } = response;
    const type = headers.get('Content-Type')?.split(';')[0].trim().toLowerCase();
    if (!response.ok) {
        if (type === 'application/json') {
            const error = await response.json();
            throw new ChatError(response, error.code, error.message);
        }
        await response.body?.cancel();
        throw new ChatError(response, 'HTTP_' + status, '聊天请求失败，HTTP ' + status);
    }
    if (type !== 'text/event-stream' || !response.body) {
        await response.body?.cancel();
        throw new ChatError(response, 'INVALID_STREAM', '没有收到事件流');
    }

    // UTF-8 字符和事件分隔符都可能横跨网络分块。空行才表示一条事件结束。
    const reader = response.body.pipeThrough(new TextDecoderStream('utf-8', { fatal: true })).getReader();
    let pending = '', content = '';
    try {
        onOpen?.(headers);
        while (true) {
            const chunk = await reader.read();
            if (chunk.done) throw new ChatError(response, 'STREAM_INTERRUPTED', '连接已关闭，未收到结束事件');
            const packets = (pending + chunk.value).split(/\r?\n\r?\n/);
            pending = packets.pop();
            for (const packet of packets) {
                const lines = packet.split(/\r?\n/);
                const event = lines.find(line => line.startsWith('event:'))?.slice(6).trim();
                if (!['delta', 'error', 'done'].includes(event)) continue;
                const data = JSON.parse(lines.filter(line => line.startsWith('data:'))
                    .map(line => line.slice(5).trimStart()).join('\n'));
                if (event === 'error') throw new ChatError(response, data.code, data.message);
                if (event === 'done') {
                    if (!content.trim() || !data?.sessionId) {
                        throw new ChatError(response, 'INVALID_STREAM', '回答或会话编号缺失');
                    }
                    return { ...data, content, executionId: headers.get('X-Execution-Id') };
                }
                if (typeof data.content !== 'string') {
                    throw new ChatError(response, 'INVALID_STREAM', '回答片段格式错误');
                }
                content += data.content;
                onDelta?.(data.content);
            }
        }
    } finally {
        // 保留原始的取消、断连或解析异常。
        await reader.cancel().catch(() => {});
        reader.releaseLock();
    }
}
