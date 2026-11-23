import { createHash } from 'node:crypto'
import { describe, expect, it } from 'vitest'
import { hasLeadingZeros, sha256Hex, sha256Words, solve } from './humanCheck'

describe('人机验证', () => {
  it('SHA-256 和标准测试向量、Node 的实现一致', () => {
    expect(sha256Hex('')).toBe('e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855')
    expect(sha256Hex('abc')).toBe('ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad')
    // 跨过 55、56、64 字节的分块边界
    for (const length of [1, 55, 56, 63, 64, 65, 119, 120, 200]) {
      const text = 'v1.1795400000.18.' + 'x'.repeat(length) + ':123'
      expect(sha256Hex(text)).toBe(createHash('sha256').update(text, 'ascii').digest('hex'))
    }
  })

  it('前导零位数', () => {
    expect(hasLeadingZeros(new Uint32Array([0x00003fff, 0, 0, 0, 0, 0, 0, 0]), 18)).toBe(true)
    expect(hasLeadingZeros(new Uint32Array([0x00004000, 0, 0, 0, 0, 0, 0, 0]), 18)).toBe(false)
    expect(hasLeadingZeros(new Uint32Array([0, 0x7fffffff, 0, 0, 0, 0, 0, 0]), 33)).toBe(true)
    expect(hasLeadingZeros(new Uint32Array([1, 0, 0, 0, 0, 0, 0, 0]), 0)).toBe(true)
  })

  it('找到的 nonce 满足难度（低难度，测试跑得快）', async () => {
    const challenge = 'v1.1795400000.10.abc.sig'
    const nonce = await solve(challenge, 10, undefined, 500)
    const hash = createHash('sha256').update(`${challenge}:${nonce}`, 'ascii').digest()
    expect(hash[0]).toBe(0)
    expect(hash[1]! >> 6).toBe(0)
    expect(hasLeadingZeros(sha256Words(`${challenge}:${nonce}`), 10)).toBe(true)
  })
})
