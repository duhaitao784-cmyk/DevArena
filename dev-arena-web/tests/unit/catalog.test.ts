import { describe, expect, it } from 'vitest'
import { publicAgent, publicScenario, uniqueList, type Scenario } from '../../src/api/catalog'
import { filterScenarios, onShelf } from '../../src/library'
import { scenePresentation } from '../../src/content'

const room: Scenario = {
  id: 'study-room',
  revision: 2,
  brief: { name: '自习室预约', summary: '选座', task: '讨论规则', difficulty: 'BEGINNER' },
}
const tea: Scenario = {
  id: 'tea-shop',
  revision: 1,
  brief: { name: '茶饮店自提', summary: '取餐', task: '讨论流程', difficulty: 'ADVANCED' },
}
const items = [room, tea]

describe('公开场景', () => {
  it('离线简介从仓库生成，只保留白名单字段', () => {
    const catalog = __PUBLIC_SCENARIOS__
    expect(catalog.map((item) => item.id)).toContain('study-room')
    expect(catalog.map((item) => item.id)).toContain('tea-shop')
    for (const scene of catalog) {
      expect(Object.keys(scene).sort()).toEqual(['brief', 'id', 'revision'])
      expect(Object.keys(scene.brief).sort()).toEqual(['difficulty', 'name', 'summary', 'task'])
    }
    expect(
      publicScenario({ ...room, context: { fact: '保密' }, brief: { ...room.brief, rules: ['私有'] } }),
    ).toEqual(room)
  })

  it.each([
    null,
    {},
    { ...room, id: '../hidden' },
    { ...room, revision: -1 },
    { ...room, revision: 1.5 },
    { ...room, brief: { ...room.brief, difficulty: 'constructor' } },
    { ...room, brief: { ...room.brief, summary: '  ' } },
  ])('拒绝非法简介 %#', (raw) => {
    expect(() => publicScenario(raw)).toThrow()
  })

  it('空列表合法，重复或损坏的列表不可用', () => {
    expect(uniqueList([], publicScenario)).toEqual([])
    expect(() => uniqueList('html', publicScenario)).toThrow()
    expect(() => uniqueList([room, room], publicScenario)).toThrow()
    expect(() =>
      publicAgent({ name: '店主', id: 'client', objective: '介绍业务', capabilities: [1] }),
    ).toThrow()
  })

  it('未配置插图的新场景仍有封面和通用提问', () => {
    expect(scenePresentation('book-store').cover).toBe('/arena.webp')
    expect(scenePresentation('constructor').person).toBe('AI 甲方')
  })
})

describe('场景查找', () => {
  it('按本地编号排序并忽略失效场景', () => {
    expect(onShelf(items, ['missing', tea.id, room.id])).toEqual([tea, room])
    expect(onShelf(items, [])).toEqual([])
    expect(onShelf(items)).toEqual(items)
  })

  it('支持多关键词交集、角色和难度', () => {
    expect(filterScenarios(items, '  STUDY   规则  ')).toEqual([room])
    expect(filterScenarios(items, '林店长', 'ADVANCED')).toEqual([tea])
    expect(filterScenarios(items, '王经理', 'ADVANCED')).toEqual([])
    expect(filterScenarios(items, '   ')).toEqual(items)
  })
})
