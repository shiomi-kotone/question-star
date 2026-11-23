import { createRouter, createWebHistory, type RouteComponent } from 'vue-router'
import { decide } from '@/auth/guard'
import { useAuthStore } from '@/stores/auth'
import { surveyNav } from './navigation'

declare module 'vue-router' {
  interface RouteMeta {
    /** 页面占满内容区，不限制最大宽度。 */
    wide?: boolean
    /** 要登录（ACC-01）。工作区的页面都要，填写端和首页不要。 */
    requiresAuth?: boolean
    /** 只给管理员（ACC-02）。 */
    requiresAdmin?: boolean
    /** 登录页、初始化页：已登录时回工作区。 */
    guestOnly?: boolean
  }
}

/** 已经实现的问卷页面，其余的显示占位页。 */
const surveyPages: Record<string, () => Promise<RouteComponent>> = {
  'survey-overview': () => import('@/views/survey/OverviewView.vue'),
  'survey-research': () => import('@/views/survey/ResearchView.vue'),
  'survey-edit': () => import('@/views/survey/EditorView.vue'),
  'survey-flow': () => import('@/views/survey/FlowView.vue'),
  'survey-theme': () => import('@/views/survey/ThemeView.vue'),
  'survey-distribute': () => import('@/views/survey/DistributeView.vue'),
  'survey-responses': () => import('@/views/survey/ResponsesView.vue'),
  'survey-stream': () => import('@/views/survey/StreamView.vue'),
  'survey-analysis': () => import('@/views/survey/AnalysisView.vue'),
  'survey-report': () => import('@/views/survey/ReportView.vue'),
}

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'landing', component: () => import('@/views/LandingView.vue') },
    { path: '/login', name: 'login', component: () => import('@/views/auth/LoginView.vue'), meta: { guestOnly: true } },
    { path: '/setup', name: 'setup', component: () => import('@/views/auth/SetupView.vue'), meta: { guestOnly: true } },
    {
      path: '/app',
      component: () => import('@/layouts/WorkspaceLayout.vue'),
      meta: { requiresAuth: true },
      children: [
        {
          path: '',
          name: 'dashboard',
          component: () => import('@/views/app/SurveysView.vue'),
          props: { trashed: false },
        },
        { path: 'library', name: 'library', component: () => import('@/views/app/LibraryView.vue') },
        { path: 'templates', name: 'templates', component: () => import('@/views/app/TemplatesView.vue') },
        {
          path: 'trash',
          name: 'trash',
          component: () => import('@/views/app/SurveysView.vue'),
          props: { trashed: true },
        },
        { path: 'admin/users', name: 'admin-users', component: () => import('@/views/app/AdminUsersView.vue'), meta: { requiresAdmin: true } },
      ],
    },
    {
      path: '/app/s/:surveyId',
      component: () => import('@/layouts/SurveyLayout.vue'),
      meta: { requiresAuth: true },
      redirect: (to) => ({ name: 'survey-overview', params: to.params }),
      children: [
        ...surveyNav.map((item) => ({
          path: item.path,
          name: item.name,
          component: surveyPages[item.name] ?? (() => import('@/views/PagePlaceholder.vue')),
          props: surveyPages[item.name] ? false : { pageId: item.pageId, title: item.label, summary: item.summary },
          meta: { wide: item.name === 'survey-edit' || item.name === 'survey-flow' || item.name === 'survey-stream' },
        })),
        { path: 'preview', name: 'survey-preview', component: () => import('@/views/survey/PreviewView.vue') },
      ],
    },
    // 名单链接的个人链接（DST-12）多一段个人码：/f/投放码/个人码
    { path: '/f/:code/:invite?', name: 'fill', component: () => import('@/views/fill/FillView.vue') },
    { path: '/receipt', name: 'receipt', component: () => import('@/views/receipt/ReceiptView.vue') },
    { path: '/share/:token', name: 'share', component: () => import('@/views/share/SharedReportView.vue') },
    { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('@/views/NotFoundView.vue') },
  ],
})

/** 进工作区前确认登录（ACC-01）。没登录时去登录页，系统还没初始化时去初始化页。 */
router.beforeEach(async (to) => {
  const requiresAuth = to.matched.some((record) => record.meta.requiresAuth)
  const requiresAdmin = to.matched.some((record) => record.meta.requiresAdmin)
  const guestOnly = to.matched.some((record) => record.meta.guestOnly)
  if (!requiresAuth && !guestOnly) return true
  const auth = useAuthStore()
  let account = null
  try {
    account = await auth.ensure()
  } catch {
    // 后端没启动时放行，页面自己会显示连不上的提示。
    return true
  }
  let status = auth.status
  if (!account && requiresAuth && !status) {
    try {
      status = await auth.loadStatus()
    } catch {
      status = null
    }
  }
  const destination = decide({ path: to.path, fullPath: to.fullPath, requiresAuth, requiresAdmin, guestOnly, account, status })
  return destination.kind === 'allow' ? true : { path: destination.path, query: destination.query }
})

export default router
