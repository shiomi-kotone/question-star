import { createPinia, setActivePinia } from 'pinia'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { PackInfo } from '@/api/packs'

const listPacks = vi.fn<() => Promise<PackInfo[]>>()
vi.mock('@/api/packs', () => ({ listPacks: () => listPacks() }))

const { usePackStore } = await import('./packs')

const PACKS: PackInfo[] = [
  { kind: 'survey', label: '普通调查', summary: '', features: [], pages: [] },
  { kind: 'research', label: '研究问卷', summary: '', features: ['research-questions'], pages: ['research'] },
]

describe('场景包 store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    listPacks.mockReset()
  })

  it('只取一次，同时调用共用一个请求', async () => {
    listPacks.mockResolvedValue(PACKS)
    const store = usePackStore()
    await Promise.all([store.ensure(), store.ensure()])
    await store.ensure()
    expect(listPacks).toHaveBeenCalledTimes(1)
    expect(store.label('research')).toBe('研究问卷')
  })

  it('没注册的类型按普通调查给页面，名称显示原值', async () => {
    listPacks.mockResolvedValue(PACKS)
    const store = usePackStore()
    expect(store.label('research')).toBe('')
    await store.ensure()
    expect(store.pagesOf('research')).toEqual(['research'])
    expect(store.pagesOf('old-kind')).toEqual([])
    expect(store.label('old-kind')).toBe('old-kind')
  })

  it('失败后记下原因，下次调用重试', async () => {
    listPacks.mockRejectedValueOnce({ message: '网络断了' }).mockResolvedValueOnce(PACKS)
    const store = usePackStore()
    await store.ensure()
    expect(store.failure).toBe('网络断了')
    expect(store.packs).toBeNull()
    await store.ensure()
    expect(store.failure).toBe('')
    expect(store.packs).toHaveLength(2)
  })
})
