import type { ReactEvent } from '../../modules/capri-apps'
import { settingsNow, type Settings } from '../store/settings'
import { LANG_ENGLISH } from '../i18n'
import { CAPRI_STYLE } from './agent'
import { activeBrain, complete } from './llm'
import { memoryPrompt } from './memory'

/** She doesn't comment on everything: a gap between unprompted lines, and a chance per kind of moment */
const GAP_MIN: Record<Settings['chatter'], number> = { quiet: 15, normal: 6, chatty: 2.5 }
const MORE: Record<Settings['chatter'], number> = { quiet: 0.5, normal: 1, chatty: 1.6 }
const CHANCE: Record<string, number> = { game: 0.7, video: 0.25, scroll: 0.25, music: 0.3, chat: 0.1, other: 0.08 }

let lastAt = 0
const said: string[] = []

/** Her reactions to being touched: always written fresh by the AI, never skipped, never the same twice */
const TOUCH: Record<string, { what: string; timeout: number }> = {
  pet: { what: 'Your partner is petting your head with a finger on the phone screen. You are flustered, a bit annoyed and embarrassed, but not really angry.', timeout: 4000 },
  scared: { what: 'They keep going and going. You panic, loud and dramatic, glitching out.', timeout: 4000 },
  relief: { what: 'They finally stopped. You calm down, still shaken, a little sulky.', timeout: 5500 },
  drop: { what: 'They dragged you across the screen and put you down somewhere else.', timeout: 5500 }
}
const touchSaid: Record<string, string[]> = {}

async function touchLine(e: ReactEvent): Promise<string | null> {
  const s = settingsNow()
  const kind = TOUCH[e.event]
  const mine = (touchSaid[e.event] ||= [])
  const keep = (line: string): string => {
    mine.push(line)
    if (mine.length > 12) mine.shift()
    return line
  }
  if (activeBrain() === 'none') return e.fallback || null
  try {
    const ask = complete(
      [
        {
          role: 'system',
          content: `${CAPRI_STYLE}${memoryPrompt()}\n\nYou are speaking out loud from a floating overlay on your partner's phone. LANGUAGE: ${LANG_ENGLISH[s.lang]}. Never repeat yourself: every line is new, with a different wording, a different angle and a different joke.`
        },
        {
          role: 'user',
          content: `MOMENT (not a message from them): ${kind.what}\nLocal time: ${new Date().toLocaleString()}.\nLines you already said for this exact moment (never reuse their words or their idea): ${mine.join(' | ') || 'none'}\nReply with ONE JSON object {"say":"..."}: one short line, at most 12 words, in your own voice, reacting to exactly this.`
        }
      ],
      true
    )
    const raw = await Promise.race([ask, new Promise<string>((_, reject) => setTimeout(() => reject(new Error('slow')), kind.timeout))])
    const line = parseSay(raw)
    return line ? keep(line) : e.fallback || null
  } catch (err) {
    console.warn('[react] touch line fell back', err instanceof Error ? err.message : err)
    return e.fallback || null
  }
}

function describe(e: ReactEvent): string {
  if (e.event === 'long') return `They have been in ${e.app} (${e.kind}) for ${e.minutes} minutes straight.`
  if (e.event === 'idle') return 'Nothing has happened for a while. You feel like saying something small, or not.'
  return `They just opened ${e.app} (${e.kind}).`
}

function parseSay(raw: string): string {
  const start = raw.indexOf('{')
  const end = raw.lastIndexOf('}')
  if (start >= 0 && end > start) {
    try {
      const out = JSON.parse(raw.slice(start, end + 1)) as { say?: unknown }
      return typeof out.say === 'string' ? out.say.trim() : ''
    } catch {
      // fall through
    }
  }
  return ''
}

/** What she says about it, or null when it's not worth a word */
export async function reactTo(e: ReactEvent): Promise<string | null> {
  if (TOUCH[e.event]) return touchLine(e)
  const s = settingsNow()
  const now = Date.now()
  if (now - lastAt < GAP_MIN[s.chatter] * 60_000) return null
  const base = e.event === 'long' ? 1 : e.event === 'idle' ? 0.4 : (CHANCE[e.kind] ?? 0.08)
  if (Math.random() > Math.min(1, base * MORE[s.chatter])) return null

  const deliver = (line: string): string => {
    lastAt = Date.now()
    said.push(line)
    if (said.length > 8) said.shift()
    return line
  }
  if (activeBrain() === 'none') return e.fallback ? deliver(e.fallback) : null

  try {
    const ask = complete(
      [
        {
          role: 'system',
          content: `${CAPRI_STYLE}${memoryPrompt()}\n\nYou are speaking out loud from a floating overlay on your partner's phone. LANGUAGE: ${LANG_ENGLISH[s.lang]}.`
        },
        {
          role: 'user',
          content: `EVENT (not a message from them): ${describe(e)}\nLocal time: ${new Date().toLocaleString()}.\nLines you already said on your own lately (never reuse their wording): ${said.join(' | ') || 'none'}\nReply with ONE JSON object {"say":"..."}: one short line, at most 16 words, in your own voice. If it is not worth a comment, reply {"say":""}.`
        }
      ],
      true
    )
    const raw = await Promise.race([ask, new Promise<string>((_, reject) => setTimeout(() => reject(new Error('slow')), 15000))])
    const line = parseSay(raw)
    return line ? deliver(line) : null
  } catch (err) {
    console.warn('[react] using the ready-made line', err instanceof Error ? err.message : err)
    return e.fallback ? deliver(e.fallback) : null
  }
}
