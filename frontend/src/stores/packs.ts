import { defineStore } from 'pinia'
import { ref } from 'vue'
import type { ApiError } from '@/api/http'
import { listPacks, type PackInfo } from '@/api/packs'

/** 后端注册的场景包。整个应用只取一次；失败后下次调用 ensure 会重试。 */
export const usePackStore = defineStore('packs', () => {
  const packs = ref<PackInfo[] | null>(null)
  const failure = ref('')
  let pending: Promise<void> | null = null

  function ensure(): Promise<void> {
    if (packs.value) return Promise.resolve()
    pending ??= listPacks()
      .then((list) => {
        packs.value = list
        failure.value = ''
      })
      .catch((cause) => {
        failure.value = (cause as ApiError).message
      })
      .finally(() => {
        pending = null
      })
    return pending
  }

  function find(kind: string | null | undefined): PackInfo | undefined {
    return packs.value?.find((pack) => pack.kind === kind)
  }

  /** 列表里显示的类型名。还没取到时返回空串，取到了但没注册（比如包被移除）时显示原始类型。 */
  function label(kind: string): string {
    if (!packs.value) return ''
    return find(kind)?.label ?? kind
  }

  /** 这个类型有没有某个专用页面。没注册的类型按普通调查处理，和后端编译时的回退一致。 */
  function pagesOf(kind: string | null | undefined): string[] {
    return (find(kind) ?? find('survey'))?.pages ?? []
  }

  return { packs, failure, ensure, find, label, pagesOf }
})
