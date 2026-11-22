import { describe, expect, it } from 'vitest'
import { h } from 'vue'
import UiDrawer from './UiDrawer.vue'
import { renderHtml } from './testing'

/** 结构和无障碍属性。键盘和焦点行为与弹窗共用 overlay.ts，见 overlay.spec.ts。 */
describe('UiDrawer', () => {
  it('关闭时什么都不渲染', async () => {
    const { body } = await renderHtml(UiDrawer, { modelValue: false, title: '结论溯源' })
    expect(body).not.toContain('role="dialog"')
  })

  it('打开时渲染到 body，带对话框语义并用标题命名', async () => {
    const { html, body } = await renderHtml(UiDrawer, { modelValue: true, title: '结论溯源' }, { default: () => '依据列表' })
    expect(html).not.toContain('依据列表')
    expect(body).toContain('role="dialog"')
    expect(body).toContain('aria-modal="true"')
    expect(body).toContain('tabindex="-1"')
    expect(body).toContain('依据列表')

    const labelledBy = /aria-labelledby="([^"]+)"/.exec(body)?.[1]
    expect(labelledBy).toBeTruthy()
    expect(body).toMatch(new RegExp(`<h2[^>]*id="${labelledBy}"`))
    expect(body).toContain('结论溯源')
  })

  it('默认宽度 36rem，可以配置', async () => {
    expect((await renderHtml(UiDrawer, { modelValue: true, title: '标题' })).body).toContain('width:36rem')
    expect((await renderHtml(UiDrawer, { modelValue: true, title: '标题', width: '28rem' })).body).toContain('width:28rem')
  })

  it('默认有关闭按钮，可以去掉', async () => {
    expect((await renderHtml(UiDrawer, { modelValue: true, title: '标题' })).body).toMatch(/<button[^>]*class="close"[^>]*>关闭/)
    expect((await renderHtml(UiDrawer, { modelValue: true, title: '标题', showClose: false })).body).not.toContain('class="close"')
  })

  it('没有标题时用 label 命名', async () => {
    const { body } = await renderHtml(UiDrawer, { modelValue: true, label: '筛选条件', showClose: false })
    expect(body).toContain('aria-label="筛选条件"')
    expect(body).not.toContain('aria-labelledby')
    expect(body).not.toContain('<header')
  })

  it('footer 插槽渲染在底部栏', async () => {
    const { body } = await renderHtml(UiDrawer, { modelValue: true, title: '标题' }, { footer: () => h('button', { type: 'button' }, '应用') })
    expect(body).toMatch(/class="footer"[^>]*>.*应用/s)
  })
})
