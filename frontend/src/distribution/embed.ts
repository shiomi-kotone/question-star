import { HEIGHT_MESSAGE } from '@/fill/embed'

/**
 * 网页嵌入代码（DST-15）。iframe 打开 ?embed=1 的填写页；勾了“自动高度”时附几行脚本，
 * 收到问卷页发来的高度就调整 iframe，只认这个问卷站点、这个 iframe 发来的消息。
 */
export interface EmbedOptions {
  origin: string
  code: string
  title: string
  height: number
  autoHeight: boolean
}

export const MIN_HEIGHT = 320
export const MAX_HEIGHT = 4000

export function embedUrl(origin: string, code: string): string {
  return `${origin}/f/${code}?embed=1`
}

function attribute(text: string): string {
  return text.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
}

export function embedSnippet(options: EmbedOptions): string {
  const id = `wenqu-${options.code}`
  const height = Math.min(Math.max(Math.round(options.height) || 720, MIN_HEIGHT), MAX_HEIGHT)
  const frame =
    `<iframe id="${id}" src="${attribute(embedUrl(options.origin, options.code))}" title="${attribute(options.title || '问卷')}"` +
    ` width="100%" height="${height}" style="border:0;max-width:100%" loading="lazy"></iframe>`
  if (!options.autoHeight) return frame
  const script = [
    '<script>',
    "window.addEventListener('message', function (event) {",
    `  if (event.origin !== ${JSON.stringify(options.origin)} || !event.data || event.data.type !== ${JSON.stringify(HEIGHT_MESSAGE)}) return;`,
    `  var frame = document.getElementById(${JSON.stringify(id)});`,
    "  if (frame && event.source === frame.contentWindow) frame.style.height = event.data.height + 'px';",
    '});',
    '</' + 'script>',
  ].join('\n')
  return `${frame}\n${script}`
}
