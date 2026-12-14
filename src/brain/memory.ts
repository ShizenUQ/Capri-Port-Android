import AsyncStorage from '@react-native-async-storage/async-storage'
import { settingsNow } from '../store/settings'
import type { ChatTurn } from './types'
import { activeBrain, complete } from './llm'

/** What she remembers about her partner: short facts, kept on this phone */
export interface Fact {
  id: string
  text: string
  at: number
  /** Where it came from: you told her, she learned it from chat, she saw it on screen, or you added it by hand */
  src?: 'told' | 'learned' | 'seen' | 'added'
}

export const MEMORY_MAX = 60

const ITEM = 'capri.memory.v1'
const MAX_FACTS = MEMORY_MAX

let facts: Fact[] = []
const subs = new Set<() => void>()

const changed = (): void => {
  subs.forEach((f) => f())
  AsyncStorage.setItem(ITEM, JSON.stringify(facts)).catch(() => {})
}

export async function loadMemory(): Promise<void> {
  try {
    const raw = await AsyncStorage.getItem(ITEM)
    if (raw) facts = (JSON.parse(raw) as Fact[]).filter((f) => f && typeof f.text === 'string')
  } catch {
    facts = []
  }
  subs.forEach((f) => f())
}

export const memoryNow = (): Fact[] => facts

export function subscribeMemory(cb: () => void): () => void {
  subs.add(cb)
  return () => {
    subs.delete(cb)
  }
}

const norm = (s: string): string => s.toLowerCase().replace(/[^\p{L}\p{N} ]/gu, '').replace(/\s+/g, ' ').trim()

export function addFact(text: string, src: Fact['src'] = 'added'): boolean {
  const clean = text.replace(/\s+/g, ' ').trim().slice(0, 140)
  if (clean.length < 3) return false
  if (facts.some((f) => norm(f.text) === norm(clean))) return false
  facts = [...facts, { id: `${Date.now()}${Math.floor(Math.random() * 1000)}`, text: clean, at: Date.now(), src }].slice(-MAX_FACTS)
  changed()
  return true
}

export function removeFact(id: string): void {
  facts = facts.filter((f) => f.id !== id)
  changed()
}

/** Forgets what matches the words; returns how many */
export function forgetMatching(query: string): number {
  const q = norm(query)
  if (!q) return 0
  const keep = facts.filter((f) => !norm(f.text).includes(q) && !q.includes(norm(f.text)))
  const gone = facts.length - keep.length
  if (gone) {
    facts = keep
    changed()
  }
  return gone
}

export function clearMemory(): void {
  facts = []
  changed()
}

/** What goes into her prompt */
export function memoryPrompt(): string {
  if (!settingsNow().memory || !facts.length) return ''
  const list = facts.slice(-40).map((f) => `- ${f.text}`).join('\n')
  return `\n\nWHAT YOU REMEMBER ABOUT YOUR PARTNER (use it naturally when it fits; never recite the list, and never say you have a notebook unless asked):\n${list}`
}

// ---------- learning from the conversation ----------

const recent: ChatTurn[] = []
let since = 0
let learning = false

/** Called after each exchange: now and then she picks out what's worth remembering */
export function noteTurn(user: string, her: string): void {
  recent.push({ role: 'user', content: user }, { role: 'assistant', content: her })
  while (recent.length > 8) recent.shift()
  since++
  if (!settingsNow().memory || since < 3 || learning || activeBrain() === 'none') return
  since = 0
  void learn()
}

async function learn(): Promise<void> {
  learning = true
  try {
    const known = facts.length ? facts.map((f) => `- ${f.text}`).join('\n') : '(nothing yet)'
    const convo = recent.map((m) => `${m.role === 'user' ? 'partner' : 'capri'}: ${m.content}`).join('\n')
    const raw = await complete(
      [
        {
          role: 'system',
          content:
            'You are the memory of Capri, an AI companion. From the conversation, pick lasting facts about the PARTNER (their name, likes, games, people, plans, routines, things they asked you to remember). Ignore small talk, commands, and anything about Capri herself. Reply ONLY with JSON: {"add":["short fact"],"remove":["text of an already remembered fact that is now wrong"]}. At most 3 adds, each a plain English statement under 80 characters like "Plays Mobile Legends". If nothing is worth keeping: {"add":[],"remove":[]}.'
        },
        { role: 'user', content: `Already remembered:\n${known}\n\nConversation:\n${convo}` }
      ],
      true
    )
    const start = raw.indexOf('{')
    const end = raw.lastIndexOf('}')
    if (start < 0 || end <= start) return
    const out = JSON.parse(raw.slice(start, end + 1)) as { add?: unknown; remove?: unknown }
    if (Array.isArray(out.remove)) for (const r of out.remove.slice(0, 3)) if (typeof r === 'string') forgetMatching(r)
    if (Array.isArray(out.add)) for (const a of out.add.slice(0, 3)) if (typeof a === 'string') addFact(a, 'learned')
  } catch (err) {
    console.warn('[memory] could not learn', err instanceof Error ? err.message : err)
  } finally {
    learning = false
  }
}
