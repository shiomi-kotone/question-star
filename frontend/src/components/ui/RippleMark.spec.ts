import { describe, expect, it } from 'vitest'
import RippleMark from './RippleMark.vue'
import { renderHtml } from './testing'

describe('RippleMark', () => {
  it('默认循环播放，三圈同心圆加一个源点', async () => {
    const { html } = await renderHtml(RippleMark)
    expect(html).toContain('data-mode="loop"')
    expect(html.match(/class="ring"/g)).toHaveLength(3)
    expect(html.match(/class="source"/g)).toHaveLength(1)
    // 同心：圆心都在 24,24。
    expect(html.match(/cx="24"/g)).toHaveLength(4)
    expect(html.match(/cy="24"/g)).toHaveLength(4)
  })

  it('每一圈都扩散到最外圈的大小（半径 × 放大倍数 = 21）', async () => {
    const { html } = await renderHtml(RippleMark)
    const rings = [...html.matchAll(/<circle[^>]*class="ring"[^>]*>/g)].map(([tag]) => ({
      radius: Number(/ r="([\d.]+)"/.exec(tag)?.[1]),
      grow: Number(/--grow:([\d.]+)/.exec(tag)?.[1]),
      order: Number(/--order:(\d+)/.exec(tag)?.[1]),
    }))
    expect(rings.map((ring) => ring.radius)).toEqual([7, 14, 21])
    expect(rings.map((ring) => ring.order)).toEqual([0, 1, 2])
    for (const ring of rings) expect(ring.radius * ring.grow).toBeCloseTo(21)
  })

  it('size 控制宽高', async () => {
    const { html } = await renderHtml(RippleMark, { size: 56 })
    expect(html).toContain('width="56"')
    expect(html).toContain('height="56"')
    expect(html).toMatch(/viewBox="0 0 48 48"/i)
  })

  it('once 模式只播放一次', async () => {
    const { html } = await renderHtml(RippleMark, { mode: 'once' })
    expect(html).toContain('data-mode="once"')
  })

  it('static 模式显示同样的三圈静止同心圆', async () => {
    const { html } = await renderHtml(RippleMark, { mode: 'static' })
    expect(html).toContain('data-mode="static"')
    expect(html.match(/class="ring"/g)).toHaveLength(3)
    expect(html.match(/class="source"/g)).toHaveLength(1)
  })

  it('不传 label 时只作装饰，传了就有可读名称', async () => {
    const plain = (await renderHtml(RippleMark)).html
    expect(plain).toContain('aria-hidden="true"')
    expect(plain).not.toContain('role=')

    const labelled = (await renderHtml(RippleMark, { label: '加载中' })).html
    expect(labelled).toContain('role="img"')
    expect(labelled).toContain('aria-label="加载中"')
    expect(labelled).not.toContain('aria-hidden')
  })
})
