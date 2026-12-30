import { createRouter, createWebHistory } from 'vue-router'
import { LayoutGrid, Folders, Star, History, Bot, BookOpen } from '@lucide/vue'
import LibraryView from './views/LibraryView.vue'

export const navigation = [
  {
    title: '训练空间',
    links: [
      { name: 'scenarios', label: '场景大厅', icon: LayoutGrid },
      { name: 'projects', label: '我的项目', icon: Folders },
      { name: 'favorites', label: '我的收藏', icon: Star },
      { name: 'recent', label: '最近访问', icon: History },
    ],
  },
  {
    title: '资源中心',
    links: [
      { name: 'agents', label: 'AI 角色', icon: Bot },
      { name: 'guide', label: '使用指南', icon: BookOpen },
    ],
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: { name: 'scenarios' } },
    { path: '/scenarios', name: 'scenarios', component: LibraryView, props: { shelf: 'scenarios' } },
    { path: '/projects', name: 'projects', component: () => import('./views/ProjectsView.vue') },
    {
      path: '/projects/:id',
      name: 'project',
      component: () => import('./views/ProjectView.vue'),
      props: true,
    },
    { path: '/favorites', name: 'favorites', component: LibraryView, props: { shelf: 'favorites' } },
    { path: '/recent', name: 'recent', component: LibraryView, props: { shelf: 'recent' } },
    {
      path: '/scenarios/:id',
      name: 'detail',
      component: () => import('./views/ScenarioView.vue'),
      props: true,
    },
    { path: '/agents', name: 'agents', component: () => import('./views/AgentsView.vue') },
    { path: '/guide', name: 'guide', component: () => import('./views/GuideView.vue') },
    { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('./views/NotFoundView.vue') },
  ],
  scrollBehavior: (to, from, savedPosition) =>
    savedPosition || (to.path === from.path ? false : { top: 0 }),
})

export function pageTitle(name: unknown, view?: unknown) {
  if (name === 'detail') return '场景详情'
  if (name === 'project') {
    if (view === 'acceptance') return '接入与验收'
    if (view === 'incidents') return '故障演练中心'
    if (view === 'review') return '项目复盘'
    if (view === 'coverage') return '需求覆盖'
    if (view === 'changes') return '变更申请'
    return view === 'requirements' ? '需求管理' : '访谈工作台'
  }
  return (
    navigation.flatMap((item) => item.links).find((item) => item.name === name)?.label ?? '页面不存在'
  )
}
router.afterEach((to, _from, failure) => {
  if (failure) return
  document.title = `${pageTitle(to.name, to.query.view)} · DevArena`
})
export default router
