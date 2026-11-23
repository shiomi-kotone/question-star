import type { Component } from 'vue'
import { hasInterviewText } from '@/fill/interview'
import type { Item } from '@/protocol/survey'
import { hasAllBlanks, hasAllRowPicks, hasAllRows, hasBoolean, hasNumber, hasOptionAnswer, hasText, isRankingDone, optionEntries } from './model'
import ChoicesSettings from './settings/ChoicesSettings.vue'
import ConsentSettings from './settings/ConsentSettings.vue'
import DateSettings from './settings/DateSettings.vue'
import InterviewSettings from './settings/InterviewSettings.vue'
import MatrixSettings from './settings/MatrixSettings.vue'
import NumberSettings from './settings/NumberSettings.vue'
import ScaleSettings from './settings/ScaleSettings.vue'
import TextSettings from './settings/TextSettings.vue'
import ChoiceWidget from './widgets/ChoiceWidget.vue'
import ConsentWidget from './widgets/ConsentWidget.vue'
import DateWidget from './widgets/DateWidget.vue'
import DropdownWidget from './widgets/DropdownWidget.vue'
import MatrixWidget from './widgets/MatrixWidget.vue'
import MatrixMultiWidget from './widgets/MatrixMultiWidget.vue'
import MultiBlankWidget from './widgets/MultiBlankWidget.vue'
import RankingWidget from './widgets/RankingWidget.vue'
import SliderWidget from './widgets/SliderWidget.vue'
import SliderSettings from './settings/SliderSettings.vue'
import MultiChoiceWidget from './widgets/MultiChoiceWidget.vue'
import NoteWidget from './widgets/NoteWidget.vue'
import NumberWidget from './widgets/NumberWidget.vue'
import RatingWidget from './widgets/RatingWidget.vue'
import ScaleWidget from './widgets/ScaleWidget.vue'
import InterviewWidget from './widgets/InterviewWidget.vue'
import TextWidget from './widgets/TextWidget.vue'
import YesNoWidget from './widgets/YesNoWidget.vue'

/** 题型的前端扩展点（EXT-02）。编辑画布和填写端用同一套 widget（EDT-04）。 */
export interface QuestionTypeDefinition {
  type: string
  label: string
  group: '选择' | '填写' | '量表' | '研究与 AI'
  answerable: boolean
  widget: Component
  settings?: Component
  create(): { title: string; required?: boolean; props?: Record<string, unknown> }
  isAnswered(value: unknown, item: Item): boolean
}

function threeChoices() {
  return [1, 2, 3].map((n) => ({ value: String(n), label: `选项 ${n}` }))
}

const MATRIX_COLUMNS = ['完全不符合', '比较不符合', '一般', '比较符合', '完全符合']

export const questionTypes: QuestionTypeDefinition[] = [
  {
    type: 'single_choice',
    label: '单选',
    group: '选择',
    answerable: true,
    widget: ChoiceWidget,
    settings: ChoicesSettings,
    create: () => ({ title: '单选题', required: true, props: { choices: threeChoices() } }),
    isAnswered: hasOptionAnswer,
  },
  {
    type: 'multiple_choice',
    label: '多选',
    group: '选择',
    answerable: true,
    widget: MultiChoiceWidget,
    settings: ChoicesSettings,
    create: () => ({ title: '多选题', required: true, props: { choices: threeChoices() } }),
    isAnswered: (value) => optionEntries(value).length > 0,
  },
  {
    type: 'dropdown',
    label: '下拉',
    group: '选择',
    answerable: true,
    widget: DropdownWidget,
    settings: ChoicesSettings,
    create: () => ({ title: '下拉题', required: true, props: { choices: threeChoices() } }),
    isAnswered: hasOptionAnswer,
  },
  {
    type: 'yes_no',
    label: '是否',
    group: '选择',
    answerable: true,
    widget: YesNoWidget,
    create: () => ({ title: '是否题', required: true, props: { yesLabel: '是', noLabel: '否' } }),
    isAnswered: hasBoolean,
  },
  {
    type: 'short_text',
    label: '单行文本',
    group: '填写',
    answerable: true,
    widget: TextWidget,
    settings: TextSettings,
    create: () => ({ title: '单行文本题', required: true, props: {} }),
    isAnswered: hasText,
  },
  {
    type: 'multi_line_text',
    label: '多行文本',
    group: '填写',
    answerable: true,
    widget: TextWidget,
    settings: TextSettings,
    create: () => ({ title: '多行文本题', required: true, props: {} }),
    isAnswered: hasText,
  },
  {
    type: 'number',
    label: '数字',
    group: '填写',
    answerable: true,
    widget: NumberWidget,
    settings: NumberSettings,
    create: () => ({ title: '数字题', required: true, props: {} }),
    isAnswered: hasNumber,
  },
  {
    type: 'date',
    label: '日期',
    group: '填写',
    answerable: true,
    widget: DateWidget,
    settings: DateSettings,
    create: () => ({ title: '日期题', required: true, props: { mode: 'date' } }),
    isAnswered: hasText,
  },
  {
    type: 'rating',
    label: '星级',
    group: '量表',
    answerable: true,
    widget: RatingWidget,
    settings: ScaleSettings,
    create: () => ({ title: '星级评分题', required: true, props: { max: 5 } }),
    isAnswered: hasNumber,
  },
  {
    type: 'nps',
    label: 'NPS',
    group: '量表',
    answerable: true,
    widget: ScaleWidget,
    settings: ScaleSettings,
    create: () => ({
      title: '你有多大可能向朋友推荐？',
      required: true,
      props: { minLabel: '完全不可能', maxLabel: '非常可能' },
    }),
    isAnswered: hasNumber,
  },
  {
    type: 'likert',
    label: '李克特',
    group: '量表',
    answerable: true,
    widget: ScaleWidget,
    settings: ScaleSettings,
    create: () => ({
      title: '李克特量表题',
      required: true,
      props: { levels: 5, minLabel: '完全不同意', maxLabel: '完全同意' },
    }),
    isAnswered: hasNumber,
  },
  {
    type: 'matrix_single',
    label: '矩阵',
    group: '量表',
    answerable: true,
    widget: MatrixWidget,
    settings: MatrixSettings,
    create: () => ({
      title: '请判断以下说法是否符合你的情况',
      required: true,
      props: {
        rows: [
          { value: 'a', label: '第 1 行' },
          { value: 'b', label: '第 2 行' },
        ],
        columns: MATRIX_COLUMNS.map((label, index) => ({ value: String(index + 1), label, score: index + 1 })),
      },
    }),
    isAnswered: hasAllRows,
  },
  {
    type: 'matrix_multiple',
    label: '矩阵多选',
    group: '量表',
    answerable: true,
    widget: MatrixMultiWidget,
    settings: MatrixSettings,
    create: () => ({
      title: '你在下面这些场景里用 AI 做什么？',
      required: true,
      props: {
        rows: [
          { value: 'a', label: '第 1 行' },
          { value: 'b', label: '第 2 行' },
        ],
        columns: [
          { value: '1', label: '列 1' },
          { value: '2', label: '列 2' },
          { value: '3', label: '列 3' },
        ],
      },
    }),
    isAnswered: hasAllRowPicks,
  },
  {
    type: 'slider',
    label: '滑块',
    group: '量表',
    answerable: true,
    widget: SliderWidget,
    settings: SliderSettings,
    create: () => ({ title: '滑块题', required: true, props: { min: 0, max: 100, step: 1, minLabel: '0', maxLabel: '100' } }),
    isAnswered: hasNumber,
  },
  {
    type: 'ranking',
    label: '排序',
    group: '选择',
    answerable: true,
    widget: RankingWidget,
    settings: ChoicesSettings,
    create: () => ({ title: '请按重要程度排序', required: true, props: { choices: [1, 2, 3].map((n) => ({ value: String(n), label: `选项 ${n}` })) } }),
    isAnswered: isRankingDone,
  },
  {
    type: 'multi_blank',
    label: '多项填空',
    group: '填写',
    answerable: true,
    widget: MultiBlankWidget,
    settings: MatrixSettings,
    create: () => ({
      title: '请填写以下信息',
      required: true,
      props: {
        rows: [
          { value: 'a', label: '第 1 空' },
          { value: 'b', label: '第 2 空' },
        ],
      },
    }),
    isAnswered: hasAllBlanks,
  },
  {
    type: 'consent',
    label: '知情同意',
    group: '研究与 AI',
    answerable: true,
    widget: ConsentWidget,
    settings: ConsentSettings,
    create: () => ({
      title: '我已阅读上述说明，并同意参与本次调查',
      required: true,
      props: { agreeLabel: '同意', declineLabel: '不同意' },
    }),
    isAnswered: hasBoolean,
  },
  {
    type: 'note',
    label: '说明文字',
    group: '研究与 AI',
    answerable: false,
    widget: NoteWidget,
    create: () => ({ title: '在这里写说明文字', props: {} }),
    isAnswered: () => false,
  },
  {
    type: 'ai.interview',
    label: 'AI 访谈',
    group: '研究与 AI',
    answerable: true,
    widget: InterviewWidget,
    settings: InterviewSettings,
    create: () => ({
      title: 'AI 访谈题',
      required: false,
      props: { goal: '了解填写者这样回答的具体原因', maxFollowUps: 2, fallback: 'plain_text' },
    }),
    isAnswered: hasInterviewText,
  },
]

const GROUP_ORDER: QuestionTypeDefinition['group'][] = ['选择', '填写', '量表', '研究与 AI']

export const questionGroups: Array<{ name: string; items: QuestionTypeDefinition[] }> = GROUP_ORDER.map((name) => ({
  name,
  items: questionTypes.filter((definition) => definition.group === name),
}))

export function findQuestionType(type: string): QuestionTypeDefinition | undefined {
  return questionTypes.find((definition) => definition.type === type)
}
