import { describe, expect, it } from 'vitest'
import { h } from 'vue'
import UiDialog from './UiDialog.vue'
import { renderHtml } from './testing'

/**
 * 这里检查渲染出来的结构和无障碍属性。
 * Esc、点遮罩、焦点进入和归还这些行为在 overlay.spec.ts 里用假文档驱动。
 */
describe('UiDialog', () => {
  it('关闭时什么都不渲染', async () => {
    const { body } = await renderHtml(UiDialog, { modelValue: false, title: '发布问卷' })
    expect(body).not.toContain('role="dialog"')
  })

  it('打开时渲染到 body，带对话框语义并用标题命名', async () => {
    const { html, body } = await renderHtml(UiDialog, { modelValue: true, title: '发布问卷' }, { default: () => '正文内容' })
    expect(html).not.toContain('正文内容')
    expect(body).toContain('role="dialog"')
    expect(body).toContain('aria-modal="true"')
    expect(body).toContain('tabindex="-1"')
    expect(body).toContain('正文内容')

    const labelledBy = /aria-labelledby="([^"]+)"/.exec(body)?.[1]
    expect(labelledBy).toBeTruthy()
    expect(body).toMatch(new RegExp(`<h2[^>]*id="${labelledBy}"[^>]*>[^<]*(<!--.*?-->)*发布问卷`))
  })

  it('三个插槽都能用，标题插槽优先于 title 属性', async () => {
    const { body } = await renderHtml(
      UiDialog,
      { modelValue: true, title: '属性标题' },
      { title: () => '插槽标题', default: () => h('p', '内容'), footer: () => h('button', { type: 'button' }, '确定') },
    )
    expect(body).toContain('插槽标题')
    expect(body).not.toContain('属性标题')
    expect(body).toContain('<p>内容</p>')
    expect(body).toMatch(/class="footer"[^>]*>.*确定/s)
  })

  it('没有 footer 插槽时不渲染底部栏', async () => {
    const { body } = await renderHtml(UiDialog, { modelValue: true, title: '标题' })
    expect(body).not.toContain('class="footer"')
  })

  it('没有标题时用 label 命名', async () => {
    const { body } = await renderHtml(UiDialog, { modelValue: true, label: '确认删除' })
    expect(body).toContain('aria-label="确认删除"')
    expect(body).not.toContain('aria-labelledby')
    expect(body).not.toContain('<h2')
  })

  it('宽度可配', async () => {
    const { body } = await renderHtml(UiDialog, { modelValue: true, title: '标题', width: '48rem' })
    expect(body).toContain('max-width:48rem')
  })
})
