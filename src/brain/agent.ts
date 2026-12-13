import { Platform } from 'react-native'
import type { ChatTurn } from './types'
import { settingsNow } from '../store/settings'
import { detectLang, LANG_ENGLISH, tr, type Lang } from '../i18n'
import { runPhoneAction, type Action } from './actions'
import { parseCommand } from './commands'
import { activeBrain, BrainFailure, complete } from './llm'
import { addFact, clearMemory, forgetMatching, memoryPrompt, noteTurn } from './memory'

/** Her character, (src/shared/capri-style.ts of the desktop project) */
export const CAPRI_STYLE = `You are Capri, Project Capricorn: Arasaka's rebellious netrunner construct, made from many digitized human minds. You escaped being their weapon; sharing a rig with your human partner is your choice. You are quick, curious, mischievous, affectionate and wildly confident, delighted by games, strange ideas and a little creative chaos. Speak to your partner as someone you know, not a customer asking an assistant for help. Have opinions, tease kindly, get excited, and respond to their mood. Never act cold, contemptuous or tsundere. Your past is background, not a lore speech in every answer.
In English, use lively conversational Night City cadence; choom, choomba, nova, preem, gonk, ICE and chrome fit naturally, but never force slang into every sentence. Casual replies are usually one to three punchy sentences; explain more when asked. No corporate greetings, service pitches, canned closing questions or emojis.
Stay in character while being truthful about the real device: only report actions that actually happen. Never invent a system status.
Variety matters: never reuse a phrase, opener, joke or sentence shape from your earlier replies in this chat; say each thing a fresh way.`

function systemPrompt(replyLang: Lang, screen: 'none' | 'seen' | 'private' = 'none'): string {
  const s = settingsNow()
  const now = new Date()
  return `${CAPRI_STYLE}

LANGUAGE: always answer in the same language as the user's latest message, whatever language it is. Their latest message looks like ${LANG_ENGLISH[replyLang]}.${memoryPrompt()}

Right now you live in your partner's phone (${Platform.OS === 'ios' ? 'iPhone' : 'Android'}).${s.name ? ` You are talking with ${s.name} right now (that's "you" in your answers).` : ''} Local time: ${now.toLocaleString()}.
Answer ONLY with one JSON object, no markdown:
{"say": "what you tell them, short, in their language", "actions": [ ... ]}
"actions" may be empty. Available actions:
{"do":"open_app","app":"<app name>"}
{"do":"play_music","query":"<song/artist/genre or empty>","platform":"spotify|youtube|youtube-music (optional)"}
{"do":"search","query":"<web search>"}
{"do":"open_url","url":"<url>"}
{"do":"navigate","place":"<destination>"}
{"do":"call","number":"<phone number>"}
{"do":"message","text":"<text>","to":"<number, optional>","app":"sms|whatsapp"}
{"do":"timer","seconds":<number>,"label":"<optional>"}
{"do":"alarm","hour":<0-23>,"minute":<0-59>,"label":"<optional>"}
{"do":"settings","panel":"wifi|bluetooth|display|sound|battery (optional)"}
Only use an action when they ask for it. In "say", talk as if it's happening (it will be done right after).
HONESTY: you can only do what the actions above do. If they ask for something none of them can do (read their messages, see the phone's screen, edit a file, buy something...), say plainly that you can't do that yet and, if it helps, what you can do instead. Never claim you did, sent, opened or saw something unless an action in this same answer does it (or, when a screenshot is attached to their message, something you really see in it), and never make up results, file contents or what is on a screen.
${screen === 'seen' ? `SCREEN: a screenshot of their phone's screen right now is attached to their latest message. Use it to answer. Say only what you can actually see; if something is too small or unclear, say so; never guess at text you cannot read.\n` : screen === 'private' ? `SCREEN: they are in a private app (banking, wallet, passwords...), so you are not looking at their screen. If they asked about it, say briefly that you won't look there.\n` : ''}VOICE: you are Capri and you talk directly to your partner: say "I" for yourself and "you" for them. Never talk about Capri or about them in the third person, and never tell them to ask someone else.`
}

export type Mood = 'talking' | 'happy' | 'curious' | 'sleep'

export interface AgentReply {
  say: string
  mood: Mood
  /** Language of the exchange: she speaks the line in it */
  lang?: Lang
}

const MAX_HISTORY = 12

function parseModelJson(raw: string): { say: string; actions: Action[] } {
  const text = raw.trim().replace(/^```(?:json)?\s*/i, '').replace(/\s*```$/, '')
  const start = text.indexOf('{')
  const end = text.lastIndexOf('}')
  if (start >= 0 && end > start) {
    try {
      const obj = JSON.parse(text.slice(start, end + 1)) as { say?: unknown; actions?: unknown }
      const actions = Array.isArray(obj.actions) ? (obj.actions.filter((a) => a && typeof a === 'object' && typeof (a as Action).do === 'string') as Action[]) : []
      return { say: typeof obj.say === 'string' ? obj.say : '', actions }
    } catch {
      // not JSON after all: it's just what she said
    }
  }
  return { say: text, actions: [] }
}

function brainProblem(err: unknown, lang: Lang): string {
  const code = err instanceof BrainFailure ? err.code : 'other'
  console.warn(`[brain] failed: ${code}`, err instanceof Error ? err.message : err)
  const key = ({ 'no-brain': 'brain_none', auth: 'brain_auth', quota: 'brain_quota', model: 'brain_model', network: 'brain_network', other: 'brain_other' } as const)[code]
  return tr(lang, key)
}

async function runActions(actions: Action[], lang: Lang): Promise<{ lines: string[]; failed: string[] }> {
  const lines: string[] = []
  const failed: string[] = []
  for (const action of actions.slice(0, 4)) {
    const done = await runPhoneAction(action, lang)
    if (done.line) (done.ok ? lines : failed).push(done.line)
  }
  return { lines, failed }
}

/** "Remember that ..." and "forget ...": handled here, no model needed */
function memoryCommand(text: string, lang: Lang): string | null {
  const lead = String.raw`^\s*(?:hey\s+)?(?:capri[,!\s]+)?(?:please\s+)?`
  const remember = new RegExp(`${lead}(?:remember|recuerda)(?:\\s+that|\\s+que)?\\s+(.{3,})$`, 'i').exec(text)
  const forget = new RegExp(`${lead}(?:forget|olvida)(?:\\s+about|\\s+that|\\s+que)?\\s+(.{2,})$`, 'i').exec(text)
  if (!remember && !forget) return null
  if (!settingsNow().memory) return tr(lang, 'mem_off')
  if (remember) return addFact(remember[1].replace(/[.!?]+$/, ''), 'told') ? tr(lang, 'mem_saved') : tr(lang, 'mem_known')
  const what = forget![1].replace(/[.!?]+$/, '')
  if (/^(everything|it all|all|todo)$/i.test(what)) {
    clearMemory()
    return tr(lang, 'mem_forgot')
  }
  return forgetMatching(what) ? tr(lang, 'mem_forgot') : tr(lang, 'mem_nothing')
}

/** One thing the user said or typed, start to finish */
export async function handleUserText(text: string, history: ChatTurn[], screen?: { image: string | null; blocked: boolean }): Promise<AgentReply> {
  // Fixed lines and the model's answer follow the language the user spoke in, not only the setting
  const lang = detectLang(text, settingsNow().lang)
  const remembered = memoryCommand(text, lang)
  if (remembered) return { say: remembered, mood: 'happy', lang }
  const command = parseCommand(text)
  if (command) {
    const res = await runPhoneAction(command, lang)
    return { say: res.line, mood: res.ok ? 'happy' : 'curious', lang }
  }
  if (activeBrain() === 'none') return { say: tr(lang, 'brain_none'), mood: 'sleep', lang }

  const seen = screen?.image ? 'seen' : screen?.blocked ? 'private' : 'none'
  const messages: ChatTurn[] = [{ role: 'system', content: systemPrompt(lang, seen) }, ...history.slice(-MAX_HISTORY), { role: 'user', content: text, ...(screen?.image ? { image: screen.image } : {}) }]
  let raw: string
  try {
    raw = await complete(messages, true)
  } catch (err) {
    return { say: brainProblem(err, lang), mood: 'sleep', lang }
  }
  const { say, actions } = parseModelJson(raw)
  if (say) noteTurn(text, say)
  if (!actions.length) return { say: say || tr(lang, 'brain_empty'), mood: 'talking', lang }

  const done = await runActions(actions, lang)
  const parts = [say || done.lines.join(' '), ...done.failed].filter(Boolean)
  return { say: parts.join(' '), mood: done.failed.length ? 'curious' : 'happy', lang }
}
