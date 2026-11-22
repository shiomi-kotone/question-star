import { http } from './http'

export interface Health {
  status: 'UP' | 'DEGRADED'
  database: {
    status: 'UP' | 'DOWN'
    version?: string
  }
}

export async function fetchHealth(): Promise<Health> {
  const { data } = await http.get<Health>('/health')
  return data
}
