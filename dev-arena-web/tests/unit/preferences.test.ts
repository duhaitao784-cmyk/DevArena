import { createPinia, setActivePinia } from 'pinia'
import { nextTick } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { parsePreferences, usePreferences } from '../../src/stores/preferences'

describe('本地工作台', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
  })
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('只接受已知值和合法场景编号', () => {
    expect(
      parsePreferences({
        theme: 'custom',
        layout: 'invalid',
        collapsed: 1,
        recent: 'a',
        favorites: ['study-room', null, '../dir', 'study-room', 5],
      }),
    ).toEqual({
      theme: 'light',
      layout: 'grid',
      collapsed: false,
      recent: [],
      favorites: ['study-room'],
    })
  })

  it('收藏可以取消，最近访问保留 20 个不同场景，重新访问会置顶', async () => {
    const setItem = vi.fn()
    vi.stubGlobal('localStorage', { getItem: () => null, setItem })
    const state = usePreferences()
    expect(state.toggleFavorite('tea-shop')).toBe(true)
    expect(state.toggleFavorite('tea-shop')).toBe(false)
    for (let i = 0; i < 22; i++) state.visit('scene-' + i)
    state.visit('scene-7')
    await nextTick()
    expect(state.recent[0]).toBe('scene-7')
    expect(state.recent).toHaveLength(20)
    expect(new Set(state.recent).size).toBe(20)
    const value = JSON.parse(setItem.mock.calls[0]![1])
    expect(value.recent).toEqual(state.recent)
    expect(value.favorites).toEqual([])
    expect(Object.keys(value).sort()).toEqual(['collapsed', 'favorites', 'layout', 'recent', 'theme'])
  })

  it('损坏或被浏览器禁用的存储不会阻止页面工作', async () => {
    vi.stubGlobal('localStorage', {
      getItem: () => '{',
      setItem: () => {
        throw new Error('quota')
      },
    })
    const state = usePreferences()
    expect(state.persistent).toBe(false)
    state.visit('tea-shop')
    await nextTick()
    expect(state.persistent).toBe(false)
    expect(state.recent).toEqual(['tea-shop'])
  })
})
