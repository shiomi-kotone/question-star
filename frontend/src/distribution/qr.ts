import qrcode from 'qrcode-generator'

/**
 * 填写链接的二维码（DST-03）。在浏览器里生成，不调后端、不引外部脚本。
 * 纠错等级用 M：链接短，M 够用，码也不会太密。
 */
export function qrMatrix(text: string): boolean[][] {
  const code = qrcode(0, 'M')
  code.addData(text, 'Byte')
  code.make()
  const size = code.getModuleCount()
  return Array.from({ length: size }, (_, row) => Array.from({ length: size }, (_, col) => code.isDark(row, col)))
}

/** 相对亮度（WCAG 定义），用来判断两个颜色哪个更深。只认 #rgb 和 #rrggbb。 */
export function luminance(hex: string): number | null {
  const match = /^#?([0-9a-f]{3}|[0-9a-f]{6})$/i.exec(hex.trim())
  if (!match) return null
  const digits = match[1].length === 3 ? [...match[1]].map((c) => c + c).join('') : match[1]
  const channel = (offset: number) => {
    const value = parseInt(digits.slice(offset, offset + 2), 16) / 255
    return value <= 0.03928 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4
  }
  return 0.2126 * channel(0) + 0.7152 * channel(2) + 0.0722 * channel(4)
}

/**
 * 二维码必须深色模块、浅色底，反色的码很多扫码器认不出。颜色取自 tokens.css 的墨色和纸面色，
 * 深色主题下两者亮暗互换，所以按亮度排一下：深的画模块，浅的作底。
 */
export function qrColors(ink: string, paper: string): { dark: string; light: string } {
  const a = luminance(ink)
  const b = luminance(paper)
  if (a === null || b === null || a <= b) return { dark: ink, light: paper }
  return { dark: paper, light: ink }
}

/** 画到 canvas 上，四周留 4 个模块的静区（标准要求）。返回画布边长。 */
export function drawQr(canvas: HTMLCanvasElement, matrix: boolean[][], cell: number, colors: { dark: string; light: string }): number {
  const quiet = 4
  const size = (matrix.length + quiet * 2) * cell
  canvas.width = size
  canvas.height = size
  const context = canvas.getContext('2d')
  if (!context) return size
  context.fillStyle = colors.light
  context.fillRect(0, 0, size, size)
  context.fillStyle = colors.dark
  matrix.forEach((row, y) =>
    row.forEach((dark, x) => {
      if (dark) context.fillRect((x + quiet) * cell, (y + quiet) * cell, cell, cell)
    }),
  )
  return size
}

/** 下载的文件名：问卷名-链接名-短码.png，去掉文件名里不允许的字符。 */
export function qrFileName(surveyTitle: string, linkName: string, code: string): string {
  const clean = (text: string) => text.replace(/[\\/:*?"<>|\s]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 40)
  return [clean(surveyTitle), clean(linkName), code].filter(Boolean).join('-') + '.png'
}
