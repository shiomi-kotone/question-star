import type { ScaleKind, ScaleUsage } from '@/api/scales'

export const usageLabels: Record<ScaleUsage, string> = {
  embed: '可以内置使用',
  reference_only: '只作数据参考',
  excluded: '暂不收录',
}

export const scaleKindLabels: Record<ScaleKind, string> = {
  instrument: '成熟量表',
  framework: '框架模板',
  scenario: '场景模板',
}

export const licenseLabels: Record<string, string> = {
  public_domain: '公有领域',
  free_unrestricted: '免费使用，无限制',
  terms_required: '需遵守使用条款',
  noncommercial_research: '仅限非商业研究',
  permission_required: '需要取得授权',
}

export const transcriptionLabels: Record<string, string> = {
  verified: '已核对',
  pending: '待核对',
  not_applicable: '不适用',
}
