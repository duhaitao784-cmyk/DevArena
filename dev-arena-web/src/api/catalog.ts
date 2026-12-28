export const difficulties = {
  BEGINNER: '入门',
  INTERMEDIATE: '进阶',
  ADVANCED: '高级',
} as const
export type Difficulty = keyof typeof difficulties

export interface Scenario {
  id: string
  revision: number
  brief: {
    name: string
    summary: string
    task: string
    difficulty: Difficulty
  }
}

export interface Agent {
  id: string
  name: string
  objective: string
  capabilities: string[]
}

export function isObject(value: unknown): value is Record<string, unknown> {
  return !!value && typeof value === 'object' && !Array.isArray(value)
}

export function requiredText(value: unknown): string {
  if (typeof value !== 'string' || !value.trim()) throw new Error('接口缺少必要的文本字段')
  return value
}

export function member<T extends Record<string, string>>(options: T, value: unknown) {
  if (typeof value !== 'string' || !Object.hasOwn(options, value)) throw new Error('未知类型或状态')
  return value as keyof T
}

export function validId(value: string) {
  return /^[a-z][a-z0-9]*(-[a-z0-9]+)*$/.test(value)
}

// 构建时和加载接口时共用同一份白名单，只保留公开简介，避免把场景背景或业务规则打包给浏览器。
export function publicScenario(raw: unknown): Scenario {
  if (!isObject(raw) || !isObject(raw.brief)) throw new Error('场景缺少公开简介')
  const id = requiredText(raw.id)
  const revision = raw.revision
  const difficulty = requiredText(raw.brief.difficulty)
  if (
    !validId(id) ||
    typeof revision !== 'number' ||
    !Number.isSafeInteger(revision) ||
    revision < 1 ||
    !Object.hasOwn(difficulties, difficulty)
  ) {
    throw new Error('场景编号、版本或难度不合法')
  }
  return {
    id,
    revision,
    brief: {
      name: requiredText(raw.brief.name),
      summary: requiredText(raw.brief.summary),
      task: requiredText(raw.brief.task),
      difficulty: difficulty as Difficulty,
    },
  }
}

export function publicAgent(raw: unknown): Agent {
  if (!isObject(raw) || !Array.isArray(raw.capabilities)) throw new Error('AI 角色数据不完整')
  return {
    id: requiredText(raw.id),
    name: requiredText(raw.name),
    objective: requiredText(raw.objective),
    capabilities: raw.capabilities.map(requiredText),
  }
}

export function uniqueList<T extends { id: string }>(data: unknown, parse: (item: unknown) => T): T[] {
  if (!Array.isArray(data)) throw new Error('接口未返回列表')
  const items = data.map(parse)
  if (new Set(items.map((item) => item.id)).size !== items.length) throw new Error('列表中有重复编号')
  return items
}
