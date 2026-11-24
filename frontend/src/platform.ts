/**
 * 浏览器兼容（NFR-05）：只在安全上下文（HTTPS 或 localhost）里才有的接口，统一从这里调用，并给出后备做法。
 * 手机扫二维码打开 http://电脑的局域网地址:5173 时不是安全上下文，crypto.randomUUID 和 navigator.clipboard 都不存在，
 * 直接调用会让填写页开始不了作答、复制按钮全部失效。compat.spec.ts 检查业务代码没有绕过这里直接调用它们。
 *
 * 支持的浏览器：Chrome、Edge 111 以上，Safari（含 iOS）16.4 以上，Firefox 121 以上（见 docs/功能细化.md 第三十五节）。
 */

type RandomSource = { randomUUID?: () => string; getRandomValues<T extends ArrayBufferView>(array: T): T }

/** 随机的 v4 UUID。没有 crypto.randomUUID 时用 getRandomValues 拼，它在非安全上下文里也能用。 */
export function randomUUID(source: RandomSource = globalThis.crypto): string {
  if (typeof source.randomUUID === 'function') {
    try {
      return source.randomUUID()
    } catch {
      // 某些环境有这个函数但调用会抛错，走下面的后备做法。
    }
  }
  const bytes = source.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6]! & 0x0f) | 0x40
  bytes[8] = (bytes[8]! & 0x3f) | 0x80
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}

interface ClipboardHost {
  navigator?: { clipboard?: { writeText(text: string): Promise<void> } }
  isSecureContext?: boolean
  document?: Document
}

/**
 * 复制文字，成功时返回 true。优先用 Clipboard API；不可用（非安全上下文、浏览器不支持、用户拒绝）时
 * 退回到选中一个隐藏的文本框再执行 copy 命令。两种都不行时返回 false，由调用方提示手动复制。
 */
export async function copyText(text: string, host: ClipboardHost = globalThis as ClipboardHost): Promise<boolean> {
  const clipboard = host.isSecureContext === false ? undefined : host.navigator?.clipboard
  if (clipboard && typeof clipboard.writeText === 'function') {
    try {
      await clipboard.writeText(text)
      return true
    } catch {
      // 继续用后备做法。
    }
  }
  const doc = host.document
  if (!doc?.body || typeof doc.execCommand !== 'function') return false
  const area = doc.createElement('textarea')
  area.value = text
  area.setAttribute('readonly', '')
  area.style.position = 'fixed'
  area.style.top = '0'
  area.style.left = '0'
  area.style.opacity = '0'
  doc.body.appendChild(area)
  try {
    area.select()
    return doc.execCommand('copy')
  } catch {
    return false
  } finally {
    area.remove()
  }
}
