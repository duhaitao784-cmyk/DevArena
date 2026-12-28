import { ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { isObject, validId } from '../api/catalog'

const key = 'devarena:workspace:v1'
const maxRecent = 20
export type Appearance = 'light' | 'dark'
export type Layout = 'grid' | 'list'

function ids(value: unknown): string[] {
  if (!Array.isArray(value)) return []
  return [...new Set(value.filter((id) => typeof id === 'string' && validId(id)))]
}

export function parsePreferences(value: unknown) {
  const raw = isObject(value) ? value : {}
  return {
    favorites: ids(raw.favorites),
    recent: ids(raw.recent).slice(0, maxRecent),
    theme: raw.theme === 'dark' ? ('dark' as const) : ('light' as const),
    layout: raw.layout === 'list' ? ('list' as const) : ('grid' as const),
    collapsed: raw.collapsed === true,
  }
}

export const usePreferences = defineStore('preferences', () => {
  const persistent = ref(true)
  let saved: unknown
  try {
    saved = JSON.parse(localStorage.getItem(key) ?? '{}')
  } catch {
    persistent.value = false
  }
  const preferences = parsePreferences(saved)
  const theme = ref<Appearance>(preferences.theme)
  const layout = ref<Layout>(preferences.layout)
  const collapsed = ref(preferences.collapsed)
  const favorites = ref(preferences.favorites)
  const recent = ref(preferences.recent)

  watch([theme, layout, collapsed, favorites, recent], () => {
    try {
      // 浏览器只保存界面偏好和场景编号，不保存问题、回答、密钥或后端返回的会话信息。
      localStorage.setItem(
        key,
        JSON.stringify({
          theme: theme.value,
          layout: layout.value,
          collapsed: collapsed.value,
          favorites: favorites.value,
          recent: recent.value,
        }),
      )
      persistent.value = true
    } catch {
      persistent.value = false
    }
  })

  function toggleFavorite(id: string) {
    const had = favorites.value.includes(id)
    favorites.value = had ? favorites.value.filter((item) => item !== id) : [id, ...favorites.value]
    return !had
  }

  function visit(id: string) {
    recent.value = [id, ...recent.value.filter((item) => item !== id)].slice(0, maxRecent)
  }

  return { theme, layout, collapsed, favorites, recent, persistent, toggleFavorite, visit }
})
