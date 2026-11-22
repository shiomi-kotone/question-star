/** 彻底删除（MGT-16）的前端规则。确认方式和后端 PurgePolicy.confirmed 一致，前端只用来决定按钮能不能点。 */
export function confirmMatches(title: string, typed: string): boolean {
  return typed.trim() !== '' && typed.trim() === title.trim()
}
