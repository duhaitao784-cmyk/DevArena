import { difficulties, type Difficulty, type Scenario } from './api/catalog'
import { scenePresentation } from './content'

export type Shelf = 'scenarios' | 'favorites' | 'recent'

export function onShelf(scenarios: Scenario[], order?: string[]) {
  if (!order) return scenarios
  const byId = new Map(scenarios.map((item) => [item.id, item]))
  return order.map((id) => byId.get(id)).filter((item) => item !== undefined)
}

export function filterScenarios(items: Scenario[], query: string, difficulty?: Difficulty) {
  const words = query.trim().toLowerCase().split(/\s+/)
  return items.filter(({ id, brief }) => {
    if (difficulty && brief.difficulty !== difficulty) return false
    const presentation = scenePresentation(id)
    const text = [
      id,
      brief.name,
      brief.summary,
      brief.task,
      difficulties[brief.difficulty],
      presentation.person,
      presentation.role,
    ]
      .join(' ')
      .toLowerCase()
    return words.every((word) => text.includes(word))
  })
}
