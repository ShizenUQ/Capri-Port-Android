import AsyncStorage from '@react-native-async-storage/async-storage'
import type { ChatTurn } from '../brain/types'

// The chat shown on Home, kept outside the screen so lines she says while floating are in it too,
// and saved on the phone so it's still there when Android closes the app in the background
export interface LogLine {
  id: number
  who: 'me' | 'her'
  text: string
}

const MAX_LOG = 40
const ITEM = 'capri.chat.v1'
const HISTORY_ITEM = 'capri.history.v1'
let lines: LogLine[] = []
let nextId = 1
let timer: ReturnType<typeof setTimeout> | null = null
const subs = new Set<() => void>()

const save = (): void => {
  if (timer) clearTimeout(timer)
  timer = setTimeout(() => {
    AsyncStorage.setItem(ITEM, JSON.stringify(lines)).catch(() => {})
  }, 600)
}

export const chatLog = {
  get: (): LogLine[] => lines,
  add(who: LogLine['who'], text: string): void {
    if (!text) return
    lines = [...lines, { id: nextId++, who, text }].slice(-MAX_LOG)
    subs.forEach((f) => f())
    save()
  },
  subscribe(f: () => void): () => void {
    subs.add(f)
    return () => {
      subs.delete(f)
    }
  }
}

/** What was said before the app was closed */
export async function loadChat(): Promise<void> {
  try {
    const raw = await AsyncStorage.getItem(ITEM)
    if (!raw) return
    const saved = (JSON.parse(raw) as LogLine[]).filter((l) => l && typeof l.text === 'string' && (l.who === 'me' || l.who === 'her'))
    // Lines that came in while this was loading stay at the end
    const fresh = lines
    nextId = Math.max(nextId, ...saved.map((l) => l.id + 1), 1)
    lines = [...saved, ...fresh].slice(-MAX_LOG)
    subs.forEach((f) => f())
  } catch {
    // starts empty
  }
}

/** The last turns she remembers for the conversation */
export async function loadHistory(): Promise<ChatTurn[]> {
  try {
    const raw = await AsyncStorage.getItem(HISTORY_ITEM)
    return raw ? (JSON.parse(raw) as ChatTurn[]).filter((t) => t && typeof t.content === 'string') : []
  } catch {
    return []
  }
}

export function saveHistory(history: ChatTurn[]): void {
  AsyncStorage.setItem(HISTORY_ITEM, JSON.stringify(history.map((t) => ({ role: t.role, content: t.content })))).catch(() => {})
}
