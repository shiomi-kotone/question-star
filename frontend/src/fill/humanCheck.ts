/**
 * 人机验证（SEC-02）：工作量证明的解题。题目由服务端签发（core/runtime/ProofOfWork），这里找一个 nonce，
 * 使 SHA-256(题目 + ":" + nonce) 的前 difficulty 位都是 0。题目和 nonce 只有 ASCII 字符。
 *
 * 用同步的 SHA-256：浏览器的 crypto.subtle 每次调用都要异步等待，算几十万次太慢。
 * 分批计算、每批之间让出主线程，填写页面不会卡住；填写者作答的同时就算完了。
 */

const K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5, 0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3,
  0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174, 0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967, 0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
  0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85, 0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3, 0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208,
  0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
])

const W = new Uint32Array(64)

/** ASCII 文字的 SHA-256，返回 8 个 32 位字。 */
export function sha256Words(text: string): Uint32Array {
  const length = text.length
  const blocks = ((length + 9 + 63) >> 6) << 4
  const words = new Uint32Array(blocks)
  for (let i = 0; i < length; i++) words[i >> 2]! |= (text.charCodeAt(i) & 0xff) << (24 - (i & 3) * 8)
  words[length >> 2]! |= 0x80 << (24 - (length & 3) * 8)
  words[blocks - 1] = length * 8
  const h = new Uint32Array([0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19])
  for (let block = 0; block < blocks; block += 16) {
    for (let t = 0; t < 16; t++) W[t] = words[block + t]!
    for (let t = 16; t < 64; t++) {
      const w15 = W[t - 15]!
      const w2 = W[t - 2]!
      const s0 = ((w15 >>> 7) | (w15 << 25)) ^ ((w15 >>> 18) | (w15 << 14)) ^ (w15 >>> 3)
      const s1 = ((w2 >>> 17) | (w2 << 15)) ^ ((w2 >>> 19) | (w2 << 13)) ^ (w2 >>> 10)
      W[t] = (W[t - 16]! + s0 + W[t - 7]! + s1) | 0
    }
    let a = h[0]!
    let b = h[1]!
    let c = h[2]!
    let d = h[3]!
    let e = h[4]!
    let f = h[5]!
    let g = h[6]!
    let k = h[7]!
    for (let t = 0; t < 64; t++) {
      const S1 = ((e >>> 6) | (e << 26)) ^ ((e >>> 11) | (e << 21)) ^ ((e >>> 25) | (e << 7))
      const ch = (e & f) ^ (~e & g)
      const temp1 = (k + S1 + ch + K[t]! + W[t]!) | 0
      const S0 = ((a >>> 2) | (a << 30)) ^ ((a >>> 13) | (a << 19)) ^ ((a >>> 22) | (a << 10))
      const maj = (a & b) ^ (a & c) ^ (b & c)
      const temp2 = (S0 + maj) | 0
      k = g
      g = f
      f = e
      e = (d + temp1) | 0
      d = c
      c = b
      b = a
      a = (temp1 + temp2) | 0
    }
    h[0] = (h[0]! + a) | 0
    h[1] = (h[1]! + b) | 0
    h[2] = (h[2]! + c) | 0
    h[3] = (h[3]! + d) | 0
    h[4] = (h[4]! + e) | 0
    h[5] = (h[5]! + f) | 0
    h[6] = (h[6]! + g) | 0
    h[7] = (h[7]! + k) | 0
  }
  return h
}

export function sha256Hex(text: string): string {
  return Array.from(sha256Words(text), (word) => (word >>> 0).toString(16).padStart(8, '0')).join('')
}

/** 哈希的前 difficulty 位是否都是 0（difficulty 不超过 32 时只看第一个字）。 */
export function hasLeadingZeros(words: Uint32Array, difficulty: number): boolean {
  let remaining = difficulty
  for (let i = 0; remaining > 0; i++) {
    const word = words[i]! >>> 0
    if (remaining >= 32) {
      if (word !== 0) return false
      remaining -= 32
    } else {
      return word >>> (32 - remaining) === 0
    }
  }
  return true
}

/** 分批找 nonce，每批之间让出主线程。signal 用于放弃（离开页面）。 */
export async function solve(challenge: string, difficulty: number, signal?: AbortSignal, batch = 20000): Promise<string> {
  for (let start = 0; ; start += batch) {
    for (let nonce = start; nonce < start + batch; nonce++) {
      if (hasLeadingZeros(sha256Words(`${challenge}:${nonce}`), difficulty)) return String(nonce)
    }
    if (signal?.aborted) throw new Error('人机验证已取消')
    await new Promise((resolve) => setTimeout(resolve, 0))
  }
}
