import { http } from './http'

/** 场景包（PKG-01）：决定问卷类型、起始内容、额外的检查规则和专用页面，由后端注册。 */
export interface PackInfo {
  kind: string
  label: string
  summary: string
  features: string[]
  /** 这个包额外提供的问卷内页面，对应 router/navigation.ts 里带 page 的导航项。 */
  pages: string[]
}

export async function listPacks(): Promise<PackInfo[]> {
  const { data } = await http.get<PackInfo[]>('/packs')
  return data
}
