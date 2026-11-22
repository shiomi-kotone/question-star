import { describe, expect, it } from 'vitest'
import { surveyNav, visibleNav } from './navigation'

describe('问卷内导航', () => {
  it('顺序和项目说明一致', () => {
    expect(surveyNav.map((item) => item.label)).toEqual(['概览', '研究', '编辑', '逻辑', '外观', '投放', '答卷', '水流', '分析', '报告'])
  })

  it('路由名和路径不重复', () => {
    expect(new Set(surveyNav.map((item) => item.name)).size).toBe(surveyNav.length)
    expect(new Set(surveyNav.map((item) => item.path)).size).toBe(surveyNav.length)
  })

  it('场景包提供的页面只在声明了它的包里显示', () => {
    expect(visibleNav([]).map((item) => item.label)).not.toContain('研究')
    expect(visibleNav(['research']).map((item) => item.label)).toEqual(surveyNav.map((item) => item.label))
    expect(visibleNav(['vote-board']).map((item) => item.label)).not.toContain('研究')
  })
})
