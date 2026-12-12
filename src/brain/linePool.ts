import AsyncStorage from '@react-native-async-storage/async-storage'
import { LANG_ENGLISH, tr, type Lang } from '../i18n'
import { settingsNow } from '../store/settings'
import { CAPRI_STYLE } from './agent'
import { activeBrain, complete } from './llm'

/**
 * Lines she says on the spot (petted, scared, put down...) can't wait for the AI, so the AI writes a fresh
 * batch in advance. They're kept on the phone and mixed with the ready-made ones, so she doesn't loop.
 */
export const POOL_CATS = ['pet', 'scared', 'relief', 'drop', 'sit'] as const
type Cat = (typeof POOL_CATS)[number]

const ITEM = 'capri.pool.v1'
const EVERY_MS = 10 * 60 * 60 * 1000

interface Pool {
  lang: string
  at: number
  lines: Partial<Record<Cat, string[]>>
}

let pool: Pool | null = null

export async function loadPool(): Promise<void> {
  try {
    const raw = await AsyncStorage.getItem(ITEM)
    if (raw) pool = JSON.parse(raw) as Pool
  } catch {
    pool = null
  }
}

/** Fresh lines for this language, or none */
export function pooled(lang: Lang, cat: Cat): string[] {
  return pool && pool.lang === lang ? pool.lines[cat] || [] : []
}

const original = (lang: Lang, cat: Cat): string[] => tr(lang, `ov_${cat}` as const).split('|').map((l) => l.trim()).filter(Boolean)

/** Asks for a new batch when the last one is old (or in another language) */
export async function refreshPool(): Promise<void> {
  const lang = settingsNow().lang
  if (activeBrain() === 'none') return
  if (pool && pool.lang === lang && Date.now() - pool.at < EVERY_MS) return
  try {
    const examples = POOL_CATS.map((c) => `${c}: ${original(lang, c).join(' | ')}`).join('\n')
    const raw = await complete(
      [
        {
          role: 'system',
          content: `${CAPRI_STYLE}\n\nYou are writing short lines you will say out loud later, in ${LANG_ENGLISH[lang]}. Keep your voice and attitude; never copy the examples, say new things.`
        },
        {
          role: 'user',
          content: `Write 7 NEW lines for each situation, each under 14 words:\npet = your partner is petting your head and you're flustered and annoyed\nscared = they keep going and you panic, loud and dramatic\nrelief = they stopped and you calm down, still shaken\ndrop = they dragged you across the screen and put you down somewhere\nsit = you're sitting around watching their phone, relaxed\nExamples of the style:\n${examples}\nUse {name} for their name only in a few of them. Reply ONLY with JSON: {"pet":[],"scared":[],"relief":[],"drop":[],"sit":[]}`
        }
      ],
      true
    )
    const start = raw.indexOf('{')
    const end = raw.lastIndexOf('}')
    if (start < 0 || end <= start) return
    const out = JSON.parse(raw.slice(start, end + 1)) as Record<string, unknown>
    const lines: Partial<Record<Cat, string[]>> = {}
    for (const c of POOL_CATS) {
      const arr = out[c]
      if (Array.isArray(arr)) lines[c] = arr.filter((l): l is string => typeof l === 'string' && l.length > 3 && l.length < 160 && !l.includes('|')).slice(0, 8)
    }
    pool = { lang, at: Date.now(), lines }
    await AsyncStorage.setItem(ITEM, JSON.stringify(pool))
  } catch (err) {
    console.warn('[pool] could not refresh', err instanceof Error ? err.message : err)
  }
}
