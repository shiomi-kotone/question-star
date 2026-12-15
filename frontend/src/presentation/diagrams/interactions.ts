/**
 * 实验三、四的交互数据。发布依据 SurveyService.publish(id, acknowledgeWarnings, acknowledgeBreaking)，
 * 提交依据 FillService.submit(sessionId, answers, path, …)。控制器和多个 Mapper 归并成“编辑页”“填写页”和“数据访问”。
 * 发布时编译之后还会读取当前发布版本来比较破坏性改动（问卷发布过才有），这次读取没有单独画成消息，写在页面步骤和讲稿里。
 * 序列图和协作图用同一组调用消息和同一套编号（1、1.1、1.1.x）；协作图不画返回消息，序列图的返回消息不编号。
 */

export interface Participant {
  name: string
  actor?: boolean
  mono?: boolean
  key?: boolean
}

export type SequenceRow =
  | { kind: 'message'; n: string; from: number; to: number; label: string; reply?: boolean; key?: boolean }
  | { kind: 'guard'; text: string }

export interface SequenceSpec {
  title: string
  participants: Participant[]
  rows: SequenceRow[]
  /** alt 框横跨的生命线（下标），默认从第二条到最后一条。 */
  fragmentSpan?: [number, number]
}

const msg = (n: string, from: number, to: number, label: string, extra: { reply?: boolean; key?: boolean } = {}): SequenceRow => ({
  kind: 'message',
  n,
  from,
  to,
  label,
  ...extra,
})
const guard = (text: string): SequenceRow => ({ kind: 'guard', text })

const publishPeople: Participant[] = [
  { name: '研究者', actor: true },
  { name: '编辑页' },
  { name: 'SurveyService', mono: true, key: true },
  { name: 'DraftCompiler', mono: true },
  { name: '数据访问' },
]

const submitPeople: Participant[] = [
  { name: '填写者', actor: true },
  { name: '填写页' },
  { name: 'FillService', mono: true, key: true },
  { name: '校验引擎' },
  { name: '数据访问' },
]

const publishHead = [
  msg('1', 0, 1, '确认发布'),
  msg('1.1', 1, 2, '发布请求'),
  msg('1.1.1', 2, 4, '锁定问卷、读取草稿'),
  msg('', 4, 2, '问卷和草稿', { reply: true }),
  msg('1.1.2', 2, 3, '编译草稿'),
]

const submitHead = [
  msg('1', 0, 1, '点击提交'),
  msg('1.1', 1, 2, '提交请求'),
  msg('1.1.1', 2, 4, '锁定答卷、读取绑定版本'),
  msg('', 4, 2, '进行中答卷和快照', { reply: true }),
  msg('1.1.2', 2, 3, '重放路径并校验'),
]

/** 正文页：发布成功的主流程。 */
export const publishSequence: SequenceSpec = {
  title: '发布问卷序列图',
  participants: publishPeople,
  rows: [
    ...publishHead,
    msg('', 3, 2, '校验通过', { reply: true }),
    msg('1.1.3', 2, 4, '写入快照、更新发布指针', { key: true }),
    msg('', 4, 2, '写入结果', { reply: true }),
    msg('', 2, 1, '返回问卷详情', { reply: true }),
    msg('', 1, 0, '显示发布版本', { reply: true }),
  ],
}

/** 正文页：提交成功的主流程。 */
export const submitSequence: SequenceSpec = {
  title: '提交答卷序列图',
  participants: submitPeople,
  rows: [
    ...submitHead,
    msg('', 3, 2, '结果有效', { reply: true }),
    msg('1.1.3', 2, 4, '保存答卷与状态', { key: true }),
    msg('', 4, 2, '写入结果', { reply: true }),
    msg('', 2, 1, '返回提交结果', { reply: true }),
    msg('', 1, 0, '显示结束页', { reply: true }),
  ],
}

/** 备用页：发布的完整序列图，三个分支对应主流程和报告里的备选过程 A、B。 */
export const publishFull: SequenceSpec = {
  title: '发布问卷的完整序列图',
  participants: publishPeople,
  fragmentSpan: [0, 4],
  rows: [
    ...publishHead,
    msg('', 3, 2, '诊断结果', { reply: true }),
    guard('无错误，警告和破坏性改动已确认'),
    msg('1.1.3', 2, 4, '写入快照、更新发布指针', { key: true }),
    msg('', 4, 2, '写入结果', { reply: true }),
    msg('', 2, 1, '返回问卷详情', { reply: true }),
    msg('', 1, 0, '显示发布版本', { reply: true }),
    guard('A：有编译错误'),
    msg('', 2, 1, '返回诊断，不写入', { reply: true }),
    msg('', 1, 0, '提示修改草稿', { reply: true }),
    guard('B：警告或破坏性改动未确认'),
    msg('', 2, 1, '要求确认发布风险', { reply: true }),
    msg('', 1, 0, '显示警告，确认后重提', { reply: true }),
  ],
}

/** 备用页：提交的完整序列图。 */
export const submitFull: SequenceSpec = {
  title: '提交答卷的完整序列图',
  participants: submitPeople,
  fragmentSpan: [0, 4],
  rows: [
    ...submitHead,
    msg('', 3, 2, '路径和校验结果', { reply: true }),
    guard('路径一致，答案有效，规则通过'),
    msg('1.1.3', 2, 4, '保存答卷与状态', { key: true }),
    msg('', 4, 2, '写入结果', { reply: true }),
    msg('', 2, 1, '返回提交结果', { reply: true }),
    msg('', 1, 0, '显示结束页', { reply: true }),
    guard('A：客户端路径与重放路径不一致'),
    msg('', 2, 1, 'LOGIC_MISMATCH，不写入', { reply: true }),
    msg('', 1, 0, '提示刷新后重试', { reply: true }),
    guard('B：答案校验未通过'),
    msg('', 2, 1, '逐题返回问题', { reply: true }),
    msg('', 1, 0, '标出要修改的题', { reply: true }),
  ],
}

/** 协作图：对象位置、链接和带编号的消息。 */
export interface CollaborationSpec {
  title: string
  actor: string
  page: string
  service: string
  left: string
  right: string
  messages: { n: string; label: string; key?: boolean }[]
}

export const publishCollaboration: CollaborationSpec = {
  title: '发布问卷协作图',
  actor: '研究者',
  page: '编辑页',
  service: 'SurveyService',
  left: 'DraftCompiler',
  right: '数据访问',
  messages: [
    { n: '1', label: '确认发布' },
    { n: '1.1', label: '发布请求' },
    { n: '1.1.1', label: '锁定问卷、读取草稿' },
    { n: '1.1.2', label: '编译草稿' },
    { n: '1.1.3', label: '[通过] 写入快照、更新发布指针', key: true },
  ],
}

export const submitCollaboration: CollaborationSpec = {
  title: '提交答卷协作图',
  actor: '填写者',
  page: '填写页',
  service: 'FillService',
  left: '校验引擎',
  right: '数据访问',
  messages: [
    { n: '1', label: '点击提交' },
    { n: '1.1', label: '提交请求' },
    { n: '1.1.1', label: '锁定答卷、读取绑定版本' },
    { n: '1.1.2', label: '重放路径并校验' },
    { n: '1.1.3', label: '[通过] 保存答卷与状态', key: true },
  ],
}
