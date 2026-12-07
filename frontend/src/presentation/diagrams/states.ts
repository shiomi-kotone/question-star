import type { Point } from './geometry'

export interface StateSpec {
  title: string
  width: number
  height: number
  initial: { at: Point; to: Point }
  states: { name: string; x: number; y: number; w: number; key?: boolean }[]
  transitions: { points: Point[]; label: string; at: Point; anchor?: 'start' | 'mid' | 'end'; key?: boolean }[]
}

/**
 * 实验五的两个状态机。
 * 问卷依据 core/survey/SurveyLifecycle.java 的 TRANSITIONS：收集中、已暂停、已结束三个状态下再次发布都保持原状态。
 * 答卷依据 FillService、ResponseService、ReceiptService：提交时按质量标记分成已提交或可疑，
 * 标记无效后恢复时按质量标记回到原类别，凭有效回执可撤回已提交、可疑和无效的答卷。
 */

const loop = (cx: number, y: number, below = false) =>
  below
    ? ([[cx - 30, y], [cx - 30, y + 28], [cx + 30, y + 28], [cx + 30, y]] as Point[])
    : ([[cx - 30, y], [cx - 30, y - 28], [cx + 30, y - 28], [cx + 30, y]] as Point[])

export const surveyStates: StateSpec = {
  title: '问卷状态图',
  width: 900,
  height: 500,
  initial: { at: [115, 40], to: [115, 90] },
  states: [
    { name: '草稿', x: 30, y: 90, w: 170 },
    { name: '收集中', x: 330, y: 90, w: 190, key: true },
    { name: '已暂停', x: 680, y: 90, w: 190 },
    { name: '已结束', x: 330, y: 380, w: 190 },
    { name: '已归档', x: 680, y: 380, w: 190 },
  ],
  transitions: [
    { points: [[200, 120], [330, 120]], label: '发布', at: [265, 108], key: true },
    { points: [[520, 108], [680, 108]], label: '暂停', at: [600, 96] },
    { points: [[680, 134], [520, 134]], label: '恢复', at: [600, 162] },
    { points: [[395, 150], [395, 380]], label: '结束', at: [383, 270], anchor: 'end' },
    { points: [[455, 380], [455, 150]], label: '重新开放', at: [467, 240], anchor: 'start' },
    { points: [[775, 150], [775, 300], [500, 300], [500, 380]], label: '结束', at: [640, 290] },
    { points: [[520, 398], [680, 398]], label: '归档', at: [600, 386] },
    { points: [[680, 424], [520, 424]], label: '取消归档', at: [600, 452] },
    { points: loop(425, 90), label: '再发布', at: [425, 54], key: true },
    { points: loop(775, 90), label: '再发布', at: [775, 54], key: true },
    { points: loop(425, 440, true), label: '再发布', at: [425, 492], key: true },
  ],
}

export const responseStates: StateSpec = {
  title: '答卷状态图',
  width: 900,
  height: 560,
  initial: { at: [450, 22], to: [450, 70] },
  states: [
    { name: '进行中', x: 355, y: 70, w: 190, key: true },
    { name: '已放弃', x: 700, y: 70, w: 170 },
    { name: '已提交', x: 40, y: 250, w: 180 },
    { name: '可疑', x: 680, y: 250, w: 180 },
    { name: '无效', x: 360, y: 360, w: 180 },
    { name: '已撤回', x: 360, y: 480, w: 180 },
  ],
  transitions: [
    { points: [[355, 88], [312, 88], [312, 50], [400, 50], [400, 70]], label: '暂存或校验未通过', at: [300, 44], anchor: 'end' },
    { points: [[545, 100], [700, 100]], label: '拒绝同意或配额筛除', at: [622, 58] },
    { points: [[400, 130], [170, 250]], label: '提交 [无质量标记]', at: [262, 176], anchor: 'end', key: true },
    { points: [[500, 130], [730, 250]], label: '提交 [有质量标记]', at: [638, 176], anchor: 'start', key: true },
    { points: [[220, 268], [320, 268], [320, 378], [360, 378]], label: '标记无效', at: [232, 258], anchor: 'start' },
    { points: [[360, 402], [280, 402], [280, 292], [220, 292]], label: '恢复 [无质量标记]', at: [352, 432], anchor: 'end' },
    { points: [[680, 268], [580, 268], [580, 378], [540, 378]], label: '标记无效', at: [668, 258], anchor: 'end' },
    { points: [[540, 402], [620, 402], [620, 292], [680, 292]], label: '恢复 [有质量标记]', at: [548, 432], anchor: 'start' },
    { points: [[450, 420], [450, 480]], label: '凭有效回执撤回', at: [462, 456], anchor: 'start' },
    { points: [[130, 310], [130, 510], [360, 510]], label: '凭有效回执撤回', at: [245, 500] },
    { points: [[770, 310], [770, 510], [540, 510]], label: '凭有效回执撤回', at: [655, 500] },
  ],
}
