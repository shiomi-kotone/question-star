// 对应功能：EDT-16 编辑冲突提示
import { defineStore } from 'pinia'
import { computed, ref, shallowRef } from 'vue'
import type { ApiError } from '@/api/http'
import { checkDraft, getDraft, saveDraft } from '@/api/surveys'
import { History } from '@/editor/history'
import type { CheckReport, Diagnostic, Item, SurveyDefinition } from '@/protocol/survey'
import { allItems } from '@/editor/operations'

export type SaveState = 'saved' | 'dirty' | 'saving' | 'failed' | 'conflict'

const AUTOSAVE_DELAY = 800
const backupKey = (id: string) => `wenqu.editor.backup.${id}`

/** 编辑器状态：所有修改走 mutate，统一处理撤销、自动保存（EDT-06、EDT-07）和重新检查（EDT-10）。 */
export const useEditorStore = defineStore('editor', () => {
  const surveyId = ref<string | null>(null)
  const definition = ref<SurveyDefinition | null>(null)
  const revision = ref(0)
  const selectedItemId = ref<string | null>(null)
  const saveState = ref<SaveState>('saved')
  const saveError = ref<string | null>(null)
  const report = ref<CheckReport | null>(null)
  const checking = ref(false)
  const restoredBackup = ref(false)
  const history = shallowRef(new History())
  const canUndo = ref(false)
  const canRedo = ref(false)
  let timer: ReturnType<typeof setTimeout> | null = null
  let saving = false
  let pendingAfterSave = false

  const selectedItem = computed<Item | null>(() => {
    if (!definition.value || !selectedItemId.value) return null
    return allItems(definition.value).find((item) => item.id === selectedItemId.value) ?? null
  })

  const counts = computed(() => {
    const diagnostics = report.value?.diagnostics ?? []
    return {
      errors: diagnostics.filter((entry) => entry.severity === 'error').length,
      warnings: diagnostics.filter((entry) => entry.severity === 'warning').length,
      hints: diagnostics.filter((entry) => entry.severity === 'hint').length,
    }
  })

  function diagnosticsFor(itemId: string): Diagnostic[] {
    return (report.value?.diagnostics ?? []).filter((entry) => entry.location.kind === 'item' && entry.location.id === itemId)
  }

  function syncHistoryFlags() {
    canUndo.value = history.value.canUndo
    canRedo.value = history.value.canRedo
  }

  async function load(id: string) {
    cancelTimer()
    surveyId.value = id
    definition.value = null
    report.value = null
    selectedItemId.value = null
    saveState.value = 'saved'
    saveError.value = null
    restoredBackup.value = false
    history.value = new History()
    syncHistoryFlags()
    const draft = await getDraft(id)
    revision.value = draft.revision
    definition.value = draft.definition
    const backup = readBackup(id)
    if (backup && backup.revision === draft.revision) {
      definition.value = backup.definition
      restoredBackup.value = true
      saveState.value = 'dirty'
      schedule()
    } else {
      clearBackup(id)
      void runCheck()
    }
  }

  function readBackup(id: string): { revision: number; definition: SurveyDefinition } | null {
    try {
      const text = localStorage.getItem(backupKey(id))
      return text ? JSON.parse(text) : null
    } catch {
      return null
    }
  }

  function writeBackup() {
    if (!surveyId.value || !definition.value) return
    try {
      localStorage.setItem(backupKey(surveyId.value), JSON.stringify({ revision: revision.value, definition: definition.value }))
    } catch {
      // 本地存储满了时只影响兜底，不影响编辑。
    }
  }

  function clearBackup(id: string) {
    try {
      localStorage.removeItem(backupKey(id))
    } catch {
      // 同上。
    }
  }

  /** coalesceKey 相同的连续修改算一步撤销，比如连续输入题干。 */
  function mutate(recipe: (draft: SurveyDefinition) => void, coalesceKey: string | null = null) {
    if (!definition.value) return
    history.value.record(JSON.stringify(definition.value), coalesceKey)
    recipe(definition.value)
    syncHistoryFlags()
    markDirty()
  }

  function markDirty() {
    saveState.value = 'dirty'
    writeBackup()
    schedule()
  }

  function undo() {
    if (!definition.value) return
    const previous = history.value.undo(JSON.stringify(definition.value))
    if (previous === null) return
    definition.value = JSON.parse(previous)
    syncHistoryFlags()
    markDirty()
  }

  function redo() {
    if (!definition.value) return
    const next = history.value.redo(JSON.stringify(definition.value))
    if (next === null) return
    definition.value = JSON.parse(next)
    syncHistoryFlags()
    markDirty()
  }

  function schedule() {
    cancelTimer()
    timer = setTimeout(() => void save(), AUTOSAVE_DELAY)
  }

  function cancelTimer() {
    if (timer !== null) {
      clearTimeout(timer)
      timer = null
    }
  }

  async function save() {
    cancelTimer()
    if (!surveyId.value || !definition.value || saveState.value === 'conflict') return
    if (saving) {
      pendingAfterSave = true
      return
    }
    saving = true
    saveState.value = 'saving'
    const id = surveyId.value
    const snapshot = JSON.stringify(definition.value)
    try {
      const result = await saveDraft(id, revision.value, JSON.parse(snapshot))
      revision.value = result.revision
      saveError.value = null
      const unchanged = definition.value !== null && JSON.stringify(definition.value) === snapshot
      saveState.value = unchanged ? 'saved' : 'dirty'
      if (unchanged) {
        clearBackup(id)
        void runCheck()
      } else {
        writeBackup()
        schedule()
      }
    } catch (cause) {
      const error = cause as ApiError
      saveError.value = error.message
      saveState.value = error.code === 'DRAFT_CONFLICT' ? 'conflict' : 'failed'
      writeBackup()
    } finally {
      saving = false
      if (pendingAfterSave) {
        pendingAfterSave = false
        schedule()
      }
    }
  }

  async function runCheck() {
    if (!surveyId.value) return
    checking.value = true
    try {
      report.value = await checkDraft(surveyId.value)
    } finally {
      checking.value = false
    }
  }

  /** 发布前调用，确保检查的是最新内容。 */
  async function flush() {
    if (saveState.value === 'dirty' || saveState.value === 'failed') {
      await save()
    }
  }

  return {
    surveyId, definition, revision, selectedItemId, selectedItem, saveState, saveError, report, checking, counts,
    restoredBackup, canUndo, canRedo, diagnosticsFor, load, mutate, undo, redo, save, runCheck, flush,
  }
})
