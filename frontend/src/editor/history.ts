/** 撤销和重做（EDT-06）。存的是序列化后的快照，连续输入用 coalesceKey 合并成一步。 */
export class History {
  private past: string[] = []
  private future: string[] = []
  private lastKey: string | null = null
  private lastAt = 0

  constructor(
    private readonly limit = 100,
    private readonly coalesceMillis = 800,
    private readonly now: () => number = () => Date.now(),
  ) {}

  get canUndo(): boolean {
    return this.past.length > 0
  }

  get canRedo(): boolean {
    return this.future.length > 0
  }

  /** 在修改发生之前调用，before 是修改前的快照。 */
  record(before: string, coalesceKey: string | null = null): void {
    const time = this.now()
    const merged = coalesceKey !== null && coalesceKey === this.lastKey && time - this.lastAt < this.coalesceMillis
    this.lastKey = coalesceKey
    this.lastAt = time
    if (merged) return
    this.past.push(before)
    if (this.past.length > this.limit) this.past.shift()
    this.future = []
  }

  undo(current: string): string | null {
    const previous = this.past.pop()
    if (previous === undefined) return null
    this.future.push(current)
    this.lastKey = null
    return previous
  }

  redo(current: string): string | null {
    const next = this.future.pop()
    if (next === undefined) return null
    this.past.push(current)
    this.lastKey = null
    return next
  }
}
