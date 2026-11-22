import { describe, expect, it } from 'vitest'
import { luminance, qrColors, qrFileName, qrMatrix } from './qr'

describe('qrMatrix', () => {
  const url = 'http://localhost:5173/f/abcd2345'
  const matrix = qrMatrix(url)

  it('边长符合 QR 版本规格（21 + 4 × (版本 − 1)）', () => {
    expect(matrix.length).toBe(matrix[0].length)
    expect((matrix.length - 21) % 4).toBe(0)
    // 32 个字节、纠错 M：版本 3 能装 42 字节，版本 2 只能装 26 字节，所以是版本 3，边长 29。
    expect(matrix.length).toBe(29)
  })

  it('三个角上有定位图案', () => {
    const n = matrix.length
    for (const [top, left] of [
      [0, 0],
      [0, n - 7],
      [n - 7, 0],
    ]) {
      // 7×7：外圈深、第二圈浅、中间 3×3 深。
      expect(matrix[top][left]).toBe(true)
      expect(matrix[top + 6][left + 6]).toBe(true)
      expect(matrix[top + 1][left + 1]).toBe(false)
      expect(matrix[top + 5][left + 5]).toBe(false)
      expect(matrix[top + 3][left + 3]).toBe(true)
      expect(matrix[top + 2][left + 4]).toBe(true)
    }
    // 定位图案外侧的分隔带是浅色。
    expect(matrix[7].slice(0, 8).every((dark) => !dark)).toBe(true)
  })

  it('同样的内容生成同样的码，不同内容不同', () => {
    expect(qrMatrix(url)).toEqual(matrix)
    expect(qrMatrix('http://localhost:5173/f/abcd2346')).not.toEqual(matrix)
  })
})

describe('qrColors', () => {
  it('按亮度区分深浅', () => {
    expect(luminance('#000000')).toBe(0)
    expect(luminance('#fff')).toBe(1)
    expect(luminance('不是颜色')).toBeNull()
  })

  it('浅色主题墨色画模块，深色主题两者对调，总是深色模块浅色底', () => {
    expect(qrColors('#191715', '#fdfcf8')).toEqual({ dark: '#191715', light: '#fdfcf8' })
    expect(qrColors('#f4f3f0', '#2c2a28')).toEqual({ dark: '#2c2a28', light: '#f4f3f0' })
  })
})

describe('qrFileName', () => {
  it('去掉文件名里不允许的字符', () => {
    expect(qrFileName('大学生 AI 使用/调查', '班级群', 'abcd2345')).toBe('大学生_AI_使用_调查-班级群-abcd2345.png')
    expect(qrFileName('', '', 'abcd2345')).toBe('abcd2345.png')
  })
})
