import { computed, onMounted, ref, shallowRef } from 'vue'
import { aiBlockReason, getAiStatus, type AiStatus } from '@/api/ai'
import type { ApiError } from '@/api/http'

/** 查询失败时只让 AI 按钮不可用，不影响页面其他功能（NFR-09）。 */
export function useAiStatus() {
  const status = shallowRef<AiStatus | null>(null)
  const loading = ref(true)
  const failure = ref('')

  const reason = computed(() => (loading.value ? '正在检查 AI 状态' : failure.value || aiBlockReason(status.value)))
  const ready = computed(() => reason.value === '')

  onMounted(async () => {
    try {
      status.value = await getAiStatus()
    } catch (cause) {
      failure.value = (cause as ApiError).message
    } finally {
      loading.value = false
    }
  })

  return { status, reason, ready }
}
