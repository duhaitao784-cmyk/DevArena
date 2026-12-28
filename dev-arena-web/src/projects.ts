import type { Project, Conversation } from './api/projects'
import type { Scenario } from './api/catalog'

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

export function conversationName(item: Conversation) {
  return item.title || '访谈 · ' + item.sessionId.slice(0, 8)
}
