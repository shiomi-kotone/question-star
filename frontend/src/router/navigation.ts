/** 问卷内导航的顺序来自项目说明，页面编号见 docs/页面清单.md。 */
export interface SurveyNavItem {
  name: string
  path: string
  label: string
  pageId: string
  summary: string
  /** 由场景包提供的页面：只有问卷所属的包在 pages 里声明了它，导航才显示（PKG-01）。 */
  page?: string
}

export const surveyNav: SurveyNavItem[] = [
  { name: 'survey-overview', path: 'overview', label: '概览', pageId: 'P-30', summary: '回收量、完成率和问卷状态' },
  { name: 'survey-research', path: 'research', label: '研究', pageId: 'P-45', summary: '研究问题和题目对照', page: 'research' },
  { name: 'survey-edit', path: 'edit', label: '编辑', pageId: 'P-31', summary: '题组、题目和属性设置' },
  { name: 'survey-flow', path: 'flow', label: '逻辑', pageId: 'P-32', summary: '问卷流程和编译报告' },
  { name: 'survey-theme', path: 'theme', label: '外观', pageId: 'P-33', summary: '欢迎页、填写方式、结束页和配色' },
  { name: 'survey-distribute', path: 'distribute', label: '投放', pageId: 'P-35', summary: '填写链接和访问规则' },
  { name: 'survey-responses', path: 'responses', label: '答卷', pageId: 'P-37', summary: '答卷明细和质量标记' },
  { name: 'survey-stream', path: 'stream', label: '水流', pageId: 'P-44', summary: '答卷在流程上的流向和流失点' },
  { name: 'survey-analysis', path: 'analysis', label: '分析', pageId: 'P-39', summary: '基础统计和交叉分析' },
  { name: 'survey-report', path: 'report', label: '报告', pageId: 'P-40', summary: '按研究问题组织的研究报告' },
]

/** 问卷所属场景包的专用页面加上通用页面。路由照常注册，直接打开地址也能进，页面自己说明类型不符。 */
export function visibleNav(pages: readonly string[]): SurveyNavItem[] {
  return surveyNav.filter((item) => !item.page || pages.includes(item.page))
}
