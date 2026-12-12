// The chat shown on Home, kept outside the screen so lines she says while floating are in it too
export interface LogLine {
  id: number
  who: 'me' | 'her'
  text: string
}

const MAX_LOG = 40
let lines: LogLine[] = []
let nextId = 1
const subs = new Set<() => void>()

export const chatLog = {
  get: (): LogLine[] => lines,
  add(who: LogLine['who'], text: string): void {
    if (!text) return
    lines = [...lines, { id: nextId++, who, text }].slice(-MAX_LOG)
    subs.forEach((f) => f())
  },
  subscribe(f: () => void): () => void {
    subs.add(f)
    return () => {
      subs.delete(f)
    }
  },
}
