/** 可复现包（RPT-10）里会核对什么，给按钮旁边的说明用。和后端 ReproducibleChecks 的核对种类对应。 */
export interface PackageSelection {
  questions: number
  crosstab: { row: string; column: string } | null
  comparison: { group: string; outcome: string } | null
  /** 相关分析的变量个数，0 表示没算过。 */
  correlation: number
}

export function packageContents(selection: PackageSelection): string[] {
  const lines = [`分题统计：${selection.questions} 题的计数、均值和标准差`]
  lines.push(selection.crosstab ? `交叉分析：${selection.crosstab.row} × ${selection.crosstab.column} 的卡方检验` : '交叉分析：没有选，在上面选好后会一起打包')
  lines.push(selection.comparison ? `组间比较：按${selection.comparison.group}比较${selection.comparison.outcome}` : '组间比较：没有选')
  if (selection.correlation >= 2) {
    const pairs = (selection.correlation * (selection.correlation - 1)) / 2
    lines.push(`相关分析：${selection.correlation} 个变量、${pairs} 对相关和 Holm 校正`)
  } else {
    lines.push('相关分析：没有算过')
  }
  return lines
}
