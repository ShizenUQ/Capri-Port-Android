import AsyncStorage from '@react-native-async-storage/async-storage'
import { eyesGrab, eyesPaused, eyesRunning, eyesSkip, eyesUnwatch, eyesWatch, frontApp, onEyes, onEyesState, overlaySay, type EyesTick } from '../../modules/capri-apps'
import { LANG_ENGLISH, tr } from '../i18n'
import { settingsNow } from '../store/settings'
import { CAPRI_STYLE } from './agent'
import { BrainFailure, activeBrain, complete } from './llm'
import { addFact, memoryPrompt } from './memory'

/** A picture for a question she was just asked ("Hey Capri, what is this?"), or why there isn't one */
export async function lookNow(): Promise<{ image: string | null; blocked: boolean }> {
  if (!eyesRunning() || eyesPaused() || activeBrain() === 'none') return { image: null, blocked: false }
  if (frontApp().private) return { image: null, blocked: true }
  const image = await eyesGrab(768, 65)
  if (image) countLook()
  return { image, blocked: false }
}

// ---------- how many pictures she used today ----------

const dayKey = (): string => `capri.looks.${new Date().toISOString().slice(0, 10)}`
let looks = 0
let looksDay = ''
const looksSubs = new Set<() => void>()

export const looksToday = (): number => (looksDay === dayKey() ? looks : 0)
export function subscribeLooks(cb: () => void): () => void {
  looksSubs.add(cb)
  return () => {
    looksSubs.delete(cb)
  }
}

function countLook(): void {
  const key = dayKey()
  if (looksDay !== key) {
    looksDay = key
    looks = 0
  }
  looks++
  looksSubs.forEach((f) => f())
  AsyncStorage.setItem(key, String(looks)).catch(() => {})
}

async function loadLooks(): Promise<void> {
  const key = dayKey()
  try {
    looks = Number((await AsyncStorage.getItem(key)) || 0) || 0
    looksDay = key
    looksSubs.forEach((f) => f())
  } catch {
    // starts from zero
  }
}

// ---------- watch mode ----------

const GAP_MS = { quiet: 90_000, normal: 35_000, chatty: 15_000 }
const HEARTBEAT_S = 25

interface Notes {
  pkg: string
  text: string
  at: number
}

let notes: Notes | null = null
let busy = false
let lastCall = 0
let lastSpoke = 0
let capSaid = false
let noModelSaid = false
const spoken: string[] = []

function parse(raw: string): { notes: string; importance: number; say: string; remember: string } | null {
  const start = raw.indexOf('{')
  const end = raw.lastIndexOf('}')
  if (start < 0 || end <= start) return null
  try {
    const o = JSON.parse(raw.slice(start, end + 1)) as Record<string, unknown>
    return {
      notes: typeof o.notes === 'string' ? o.notes.slice(0, 400) : '',
      importance: Number(o.importance) || 0,
      say: typeof o.say === 'string' ? o.say.trim() : '',
      remember: typeof o.remember === 'string' ? o.remember.trim() : ''
    }
  } catch {
    return null
  }
}

async function look(e: EyesTick): Promise<void> {
  const s = settingsNow()
  if (looksToday() >= s.lookCap) {
    if (!capSaid) {
      capSaid = true
      overlaySay(tr(s.lang, 'vis_capHit'))
    }
    return
  }
  const image = await eyesGrab(768, 60)
  if (!image) return
  countLook()
  lastCall = Date.now()
  // New app, or a long gap: new notes
  if (!notes || notes.pkg !== e.pkg || Date.now() - notes.at > 10 * 60_000) notes = { pkg: e.pkg, text: '', at: Date.now() }
  try {
    const raw = await complete(
      [
        {
          role: 'system',
          content: `${CAPRI_STYLE}${memoryPrompt()}\n\nYou are riding along on your partner's phone and you can see its screen now and then. LANGUAGE: ${LANG_ENGLISH[s.lang]}. You only react to what you can truly see in the picture; never guess at text you can't read.`
        },
        {
          role: 'user',
          image,
          content: `App in front: ${e.app}. Local time: ${new Date().toLocaleTimeString()}.\nYour notes on this session so far: ${notes.text || 'none yet'}\nLines you said lately (never reuse their wording): ${spoken.join(' | ') || 'none'}\nLook at the screenshot and reply ONLY with JSON {"notes":"","importance":0,"say":"","remember":""}:\n- notes: your updated running notes, facts only, under 300 characters (what app or game, score or state, what just happened, anything to know later).\n- importance: 0 to 10. 0-3 nothing happening, 4-6 mildly interesting, 7-10 a big moment (a win or loss banner, a kill streak like Savage, a boss, danger, an error, something your partner would love you to react to).\n- say: ONLY if importance is 7 or more: one short line in your own voice reacting to what you actually see, at most 16 words, never a dry description of the screen. Otherwise "".\n- remember: a lasting fact about your partner worth keeping (for example a rank reached), or "".`
        }
      ],
      true
    )
    const out = parse(raw)
    if (!out) return
    if (out.notes) notes = { pkg: e.pkg, text: out.notes, at: Date.now() }
    if (out.remember && s.memory) addFact(out.remember, 'seen')
    const now = Date.now()
    if (out.say && out.importance >= 7 && now - lastSpoke > GAP_MS[s.chatter]) {
      lastSpoke = now
      spoken.push(out.say)
      if (spoken.length > 6) spoken.shift()
      overlaySay(out.say)
    }
  } catch (err) {
    if (err instanceof BrainFailure && err.code === 'model' && !noModelSaid) {
      // The chosen model doesn't take pictures
      noModelSaid = true
      overlaySay(tr(s.lang, 'vis_noModel'))
    } else {
      console.warn('[vision] look failed', err instanceof Error ? err.message : err)
    }
  }
}

function onTick(e: EyesTick): void {
  const s = settingsNow()
  if (s.vision !== 'watch' || busy || noModelSaid || activeBrain() === 'none') return
  const since = Date.now() - lastCall
  // A big change is looked at soon; a smaller one a bit later; a quiet screen only on the slow timer
  const worth = e.due || (e.diff > 0.3 && since > 6000) || (e.diff > 0.08 && since > 15000)
  if (!worth) return
  busy = true
  void look(e).finally(() => {
    busy = false
  })
}

/** Starts and stops the cheap looks as the mode and the eyes change */
export function startVision(): () => void {
  void loadLooks()
  let wasWatching = false
  let every = 0
  const sync = (): void => {
    const s = settingsNow()
    eyesSkip(s.eyesSkip)
    const watching = eyesRunning() && s.vision === 'watch'
    if (watching) {
      // Only when it changed: starting the native timer again would push the next look back
      if (!wasWatching || every !== s.watchEvery) eyesWatch(s.watchEvery, HEARTBEAT_S)
      if (!wasWatching) {
        capSaid = false
        noModelSaid = false
      }
      every = s.watchEvery
    } else if (wasWatching) {
      eyesUnwatch()
    }
    wasWatching = watching
  }
  sync()
  const offTick = onEyes(onTick)
  const offState = onEyesState(sync)
  // Settings change from the Brain tab: look again now and then
  const timer = setInterval(sync, 4000)
  return () => {
    offTick()
    offState()
    clearInterval(timer)
    eyesUnwatch()
  }
}
