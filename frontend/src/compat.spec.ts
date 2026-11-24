import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'
import { fileURLToPath } from 'node:url'
import { describe, expect, it, vi } from 'vitest'
import { copyText, randomUUID } from './platform'

/** 浏览器兼容（NFR-05）。 */
const SRC = fileURLToPath(new URL('.', import.meta.url))

function sources(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const path = join(dir, name)
    if (statSync(path).isDirectory()) return sources(path)
    return /\.(ts|vue)$/.test(name) && !name.endsWith('.spec.ts') ? [path] : []
  })
}

describe('只在安全上下文里才有的接口统一走 platform.ts', () => {
  it('业务代码不直接调用 crypto.randomUUID 和 navigator.clipboard', () => {
    const offenders = sources(SRC)
      .filter((path) => !path.endsWith('platform.ts'))
      .filter((path) => /crypto\.randomUUID|navigator\.clipboard/.test(readFileSync(path, 'utf8')))
      .map((path) => relative(SRC, path))
    expect(offenders).toEqual([])
  })
})

describe('后备做法', () => {
  it('没有 randomUUID 时用 getRandomValues 拼出 v4 UUID', () => {
    const source = { getRandomValues: <T extends ArrayBufferView>(array: T) => { new Uint8Array(array.buffer).fill(0xff); return array } }
    const id = randomUUID(source)
    expect(id).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
    expect(id).toBe('ffffffff-ffff-4fff-bfff-ffffffffffff')
    expect(randomUUID({ randomUUID: () => 'native', getRandomValues: source.getRandomValues })).toBe('native')
  })

  it('非安全上下文不用 Clipboard API，改用隐藏文本框加 copy 命令', async () => {
    const writeText = vi.fn(async () => undefined)
    const area = { value: '', style: {} as Record<string, string>, setAttribute: vi.fn(), select: vi.fn(), remove: vi.fn() }
    const document = { body: { appendChild: vi.fn() }, createElement: vi.fn(() => area), execCommand: vi.fn(() => true) } as unknown as Document
    expect(await copyText('链接', { navigator: { clipboard: { writeText } }, isSecureContext: false, document })).toBe(true)
    expect(writeText).not.toHaveBeenCalled()
    expect(area.value).toBe('链接')
    expect(area.remove).toHaveBeenCalled()
  })

  it('安全上下文用 Clipboard API；两种都不行时返回 false', async () => {
    const writeText = vi.fn(async () => undefined)
    expect(await copyText('a', { navigator: { clipboard: { writeText } }, isSecureContext: true })).toBe(true)
    expect(writeText).toHaveBeenCalledWith('a')
    expect(await copyText('a', { isSecureContext: false })).toBe(false)
  })
})
