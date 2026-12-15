import type { Component } from 'vue'
import { markRaw } from 'vue'
import ActivitySlide from './slides/ActivitySlide.vue'
import AiSlide from './slides/AiSlide.vue'
import ArchitectureSlide from './slides/ArchitectureSlide.vue'
import ClassObjectSlide from './slides/ClassObjectSlide.vue'
import ConsistencySlide from './slides/ConsistencySlide.vue'
import CoverSlide from './slides/CoverSlide.vue'
import DemoSlide from './slides/DemoSlide.vue'
import InteractionSlide from './slides/InteractionSlide.vue'
import IntroSlide from './slides/IntroSlide.vue'
import RoadmapSlide from './slides/RoadmapSlide.vue'
import SequenceBackupSlide from './slides/SequenceBackupSlide.vue'
import StateBackupSlide from './slides/StateBackupSlide.vue'
import StateSlide from './slides/StateSlide.vue'
import ThanksSlide from './slides/ThanksSlide.vue'
import UseCaseBackupSlide from './slides/UseCaseBackupSlide.vue'
import UseCaseSlide from './slides/UseCaseSlide.vue'

/**
 * 幻灯片清单。顺序沿用七份实验报告：需求 → 结构 → 行为 → 架构，再讲 AI、模型和代码的对应，最后演示系统。
 * 答辩共 7 分钟（含系统演示），之后 3 分钟提问。seconds 是每页的目标时长，正文合计约 4 分半，演示约 2 分半。
 */
export interface SlideDef {
  id: string
  /** 页面标题，也用于总览和讲稿窗口。 */
  title: string
  /** 标题上方的小字，标出属于哪个实验。 */
  kicker?: string
  /** 不带标题栏的整页（封面、致谢）。 */
  bare?: boolean
  steps?: number
  seconds?: number
  /** 讲稿，一段一行。 */
  notes: string[]
  component: Component
  props?: Record<string, unknown>
}

const main: SlideDef[] = [
  {
    id: 'cover',
    title: '问渠：面向研究的问卷系统',
    bare: true,
    seconds: 10,
    component: CoverSlide,
    notes: ['各位老师好，我的项目叫“问渠”，是一个面向研究的问卷系统。今天主要汇报这个系统的 UML 建模过程。'],
  },
  {
    id: 'intro',
    title: '问渠要解决的问题',
    kicker: '项目背景',
    seconds: 25,
    component: IntroSlide,
    notes: [
      '问渠面向做研究的学生和课题组：把研究问题做成问卷，收集答卷，再做出能追溯的分析。',
      '建模时我抓住了一个核心问题：问卷会不断改版，但每份答卷都要一直对应作答时的那个版本，否则分析就会张冠李戴。',
      '后面七个实验的图，都是从不同角度把这件事讲清楚。',
    ],
  },
  {
    id: 'roadmap',
    title: '建模路线',
    kicker: '七个实验',
    seconds: 15,
    component: RoadmapSlide,
    notes: [
      '七个实验分成四层：用例图描述需求，类图和对象图描述结构，序列、协作、状态、活动图描述行为，包图、构件图、部署图描述架构。',
      '为了前后能对上，我选了两个用例贯穿始终：UC04 发布问卷和 UC09 校验并提交答卷。',
    ],
  },
  {
    id: 'usecase',
    title: '用例图',
    kicker: '实验一 · 需求',
    seconds: 35,
    component: UseCaseSlide,
    notes: [
      '参与者有研究者和填写者，外部的模型服务只参与 AI 辅助起草。',
      '重点看三条关系。发布包含编译检查，因为每次发布都必须重新编译；确认发布风险扩展发布，只有存在未确认的警告或破坏性改动时才发生；提交答卷包含重放路径，服务端要按问卷逻辑自己走一遍，不能只信客户端。',
    ],
  },
  {
    id: 'class-object',
    title: '类图和对象图',
    kicker: '实验二 · 结构',
    steps: 3,
    seconds: 45,
    component: ClassObjectSlide,
    notes: [
      '类图里有四个持久化实体：问卷、版本、投放、答卷，以及负责发布和填答的两个服务。',
      '关键是问卷有两个版本指针，一个指向草稿，一个指向当前发布的快照；答卷则在开始作答时记下自己用的版本。',
      '（翻页，对象图）举个例子：问卷 s1 已经发布第一版，答卷 r1 开始作答时绑定了 v1。',
      '（翻页）现在研究者发布第二版：问卷的发布指针移到 v2，但这份答卷仍然指向 v1。更新发布指针和修改历史答卷是两件不同的事。',
    ],
  },
  {
    id: 'interaction',
    title: '序列图和协作图',
    kicker: '实验三、四 · 行为',
    seconds: 35,
    component: InteractionSlide,
    notes: [
      '发布问卷：服务先锁定问卷、读取草稿，交给编译器检查；如果问卷已经发布过，再读取当前发布版本，对比有没有破坏性改动。没有错误，警告和破坏性改动也都确认过，才写入快照并更新发布指针。',
      '提交答卷：服务锁定答卷，按答卷绑定的版本读取快照，重放路径、校验答案，通过后才写入。',
      '协作图和序列图是同一组调用消息，编号也一样；序列图看先后顺序，协作图看对象之间的连接，协作图不画返回消息。',
    ],
  },
  {
    id: 'state',
    title: '状态图',
    kicker: '实验五 · 行为',
    seconds: 25,
    component: StateSlide,
    notes: [
      '问卷从草稿发布后进入收集中，可以暂停、结束、归档。一个细节：再次发布时状态不变，但会生成新的版本快照。',
      '答卷从进行中提交后，按质量和规则分成已提交、可疑、已放弃，之后还可能被标记无效或凭回执撤回。',
    ],
  },
  {
    id: 'activity',
    title: '活动图',
    kicker: '实验六 · 行为',
    seconds: 15,
    component: ActivitySlide,
    notes: ['活动图用三条泳道把研究者、系统和填写者串起来。两处判断分别是发布条件和提交校验：发布时有错误，或者警告、破坏性改动还没确认，就退回去改或确认；提交时可修正的问题改完再交。两条回边都先进合并节点，再回到原来的动作。'],
  },
  {
    id: 'architecture',
    title: '包图、构件图和部署图',
    kicker: '实验七 · 架构',
    seconds: 25,
    component: ArchitectureSlide,
    notes: [
      '包图按职责分成前端页面、问卷管理、填答服务和规则核心四个包，持久层用的是外部库 MyBatis-Plus，Mapper 接口放在问卷管理包里，所以填答包也依赖问卷管理包。规则核心不依赖框架，有测试检查。',
      '部署在本机：浏览器访问 Vite 的 5173 端口，接口转发到后端 8088，后端再连 MySQL 3307。',
    ],
  },
  {
    id: 'ai',
    title: 'AI 在系统里的位置',
    kicker: '课程要求 · AI',
    seconds: 20,
    component: AiSlide,
    notes: [
      'AI 只做建议。生成的问卷要先过协议校验和编译检查，不通过就把错误交回模型修改，最多修改两次，也就是最多生成三次；最后由用户确认才保存。',
      '模型不可用时，设计、发布、填答、分析都照常运行。',
    ],
  },
  {
    id: 'consistency',
    title: '模型和代码保持一致',
    kicker: '模型与实现',
    seconds: 15,
    component: ConsistencySlide,
    notes: ['每张图都标出了依据的代码。类图还有一个自动测试，把文档里的类图和代码、数据库表对照，不一致就会失败，所以文档里的类图不会和代码脱节；幻灯片上的图是照着文档和代码画的，这个测试不直接检查幻灯片。'],
  },
  {
    id: 'demo',
    title: '系统演示',
    kicker: '演示',
    seconds: 150,
    component: DemoSlide,
    notes: [
      '下面在系统里把对象图那件事走一遍。',
      '先打开演示问卷，它现在发布的是第一版；用投放链接开始作答，这份答卷就绑定了第一版。',
      '回到编辑页改一道题，发布第二版；再回到填写页把刚才那份答卷提交。',
      '最后打开答卷详情：它仍然属于第一版，和第 5 页对象图里的 r1 一样。',
    ],
  },
  {
    id: 'thanks',
    title: '谢谢',
    bare: true,
    component: ThanksSlide,
    notes: ['汇报到这里，请老师批评指正。提问时可以按 G 打开总览，直接跳到备用页。'],
  },
]

const backup: SlideDef[] = [
  {
    id: 'backup-publish',
    title: '发布问卷的完整序列图',
    kicker: '备用 · 实验三',
    component: SequenceBackupSlide,
    props: { which: 'publish' },
    notes: [
      '老师问到发布细节时用。三个分支：正常发布；A 有编译错误，返回诊断不写入；B 警告或破坏性改动未确认，要求确认后重提。',
      '破坏性改动是编译之后再读取当前发布版本比较出来的，图里没有单独画这次读取；有破坏性改动时，新旧版本的答卷要分开统计，所以必须确认。',
    ],
  },
  {
    id: 'backup-submit',
    title: '提交答卷的完整序列图',
    kicker: '备用 · 实验三',
    component: SequenceBackupSlide,
    props: { which: 'submit' },
    notes: [
      '老师问到校验细节时用。服务端按答卷绑定的快照重放路径，客户端报上来的路径和它不一致就返回 LOGIC_MISMATCH，不写入。',
      '答案校验未通过时逐题返回问题，填写页把问题标在对应的题下面。重复提交已处理的会话会返回第一次的结果。',
    ],
  },
  {
    id: 'backup-usecase',
    title: '用例编号对照',
    kicker: '备用 · 实验一',
    component: UseCaseBackupSlide,
    notes: ['老师问到用例编号或系统范围时用。实验报告只画主线的 11 个用例，系统文档里共有 23 个。'],
  },
  {
    id: 'backup-state',
    title: '状态转换的依据',
    kicker: '备用 · 实验五',
    component: StateBackupSlide,
    notes: ['老师问到某个状态转换时用。问卷的转换表直接对应 SurveyLifecycle 里的 TRANSITIONS，答卷的转换分散在三个服务里。'],
  },
]

export const slides: SlideDef[] = [...main, ...backup].map((slide) => ({ ...slide, component: markRaw(slide.component) }))
export const mainCount = main.length
export const plannedSeconds = main.reduce((sum, slide) => sum + (slide.seconds ?? 0), 0)
