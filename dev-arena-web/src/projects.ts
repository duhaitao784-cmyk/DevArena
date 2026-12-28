import type { Project, Conversation, SavedMessage } from './api/projects'
import type { Scenario } from './api/catalog'

export function projectUnavailable(code?: string) {
  return (
    code === 'PROJECT_ARCHIVED' ||
    code === 'PROJECT_SCENARIO_UNAVAILABLE' ||
    code === 'PROJECT_NOT_FOUND'
  )
}

export function projectScene(project: Project, scenes: Scenario[]) {
  return scenes.find(
    (scene) => scene.id === project.scenarioId && scene.revision === project.scenarioRevision,
  )
}

const formatter = new Intl.DateTimeFormat('zh-CN', {
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hour12: false,
})

export function localTime(utc: string) {
  return formatter.format(new Date(utc))
}

export function conversationName(item: Pick<Conversation, 'title' | 'sessionId'>) {
  return item.title || '访谈 · ' + item.sessionId.slice(0, 8)
}

// 打开长会话时第一条可见消息可能不是序号 1。检查当前窗口及翻页接缝。
export function completeHistory(rows: SavedMessage[], hasEarlier: boolean) {
  const first = rows[0]?.sequenceNo ?? 1
  return (
    first > 1 === hasEarlier &&
    first % 2 === 1 &&
    rows.length % 2 === 0 &&
    new Set(rows.map((row) => row.id)).size === rows.length &&
    rows.every(
      (row, index) =>
        row.sequenceNo === first + index && row.role === (index % 2 === 0 ? 'USER' : 'ASSISTANT'),
    )
  )
}

export function containsExchange(rows: SavedMessage[], question: string, answer?: string) {
  return rows.some((row, index) => {
    const next = rows[index + 1]
    return (
      row.role === 'USER' &&
      row.content === question &&
      next?.role === 'ASSISTANT' &&
      next.sequenceNo === row.sequenceNo + 1 &&
      (answer === undefined || next.content === answer)
    )
  })
}
