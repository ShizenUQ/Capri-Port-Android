/**
 * Her voice:
 *  1. Fish Audio with the key and voice set in Settings > Voice (her real voice);
 *  2. or Edge's free voices;
 *  3. and the phone's own voice only if none of those can be reached.
 * A reply is made one sentence at a time, so she starts talking after the first one, and played by the
 * native player (CapriVoice.kt), which moves the floating Capri's mouth and types her speech box.
 */
import { File, Paths } from 'expo-file-system'
import * as Speech from 'expo-speech'
import * as SecureStore from '../lib/secureStore'
import { detectLang, LANG_LOCALES, type Lang } from '../i18n'
import { hasNativeApps, onVoiceDone, overlayState, voiceAdd, voiceBegin, voiceEnd, voiceStop } from '../../modules/capri-apps'
import { edgeSynthesize } from './edgeTts'
const FISH_ITEM = 'capri.voice.fish'

/** Capri's own voice on Fish Audio, the same default as Capri Desktop */
export const DEFAULT_FISH_VOICE = 'f6f9169f53244cbfb3bd8ce69bf2db10'
const DEFAULT_FISH_MODEL = 's2.1-pro-free'

/** Her Fish Audio voice */
export interface FishVoice {
  apiKey: string
  referenceId?: string
  model?: string
  latency?: string
  /** false: keep the key but speak with Edge */
  use: boolean
}

/** A natural female Edge voice per language */
const EDGE_DEFAULTS: Record<Lang, string> = {
  en: 'en-US-AriaNeural',
  es: 'es-AR-ElenaNeural',
  pt: 'pt-BR-FranciscaNeural',
  fr: 'fr-FR-DeniseNeural',
  de: 'de-DE-KatjaNeural',
  it: 'it-IT-ElsaNeural',
  ja: 'ja-JP-NanamiNeural',
  ko: 'ko-KR-SunHiNeural',
  ru: 'ru-RU-SvetlanaNeural',
  zh: 'zh-CN-XiaoxiaoNeural'
}

let fish: FishVoice | null = null
let playing: { id: number; done?: () => void } | null = null
let seq = 0

function finished(id: number): void {
  if (playing?.id !== id) return
  const cb = playing.done
  playing = null
  cb?.()
}
onVoiceDone(finished)

export async function loadVoice(): Promise<void> {
  try {
    const raw = await SecureStore.getItemAsync(FISH_ITEM)
    fish = raw ? (JSON.parse(raw) as FishVoice) : null
  } catch {
    fish = null
  }
}

async function storeFish(next: FishVoice | null): Promise<void> {
  fish = next
  if (next) await SecureStore.setItemAsync(FISH_ITEM, JSON.stringify(next))
  else await SecureStore.deleteItemAsync(FISH_ITEM)
}

export function getFishVoice(): FishVoice | null {
  return fish
}

/** Settings > Voice: what the user typed or chose. An empty key clears it */
export async function setFishVoice(next: { apiKey: string; referenceId?: string; use: boolean }): Promise<void> {
  const apiKey = next.apiKey.trim()
  if (!apiKey) return storeFish(null)
  const referenceId = next.referenceId?.trim() || undefined
  await storeFish({ ...(fish || {}), apiKey, referenceId, use: next.use })
}

/** What a voice engine shouldn't read out: emotion tags (except for Fish), markdown, emojis */
const ACRONYMS = new Set(['CPU', 'GPU', 'USB', 'RAM', 'SSD', 'API', 'NPC', 'FPS', 'MMO', 'RPG', 'LOL', 'OMG', 'HUD', 'GPS', 'SMS', 'PIN', 'VPN', 'WIFI', 'MLBB', 'CODM', 'PUBG'])

/** "KYAAA!!" is read letter by letter: as "Kyaaa" it's a shout; very long stretches of one letter are cut short */
function calmShouts(text: string): string {
  return text
    .replace(/\p{Lu}{3,}/gu, (w) => (ACRONYMS.has(w) ? w : w[0] + w.slice(1).toLowerCase()))
    .replace(/(\p{L})\1{4,}/giu, '$1$1$1$1')
}

function speakable(text: string, keepTags: boolean): string {
  let t = calmShouts(text)
  if (!keepTags) t = t.replace(/\[[a-zA-Z0-9_\s-]+\]/g, ' ')
  return t
    .replace(/[*#_~>|`]/g, '')
    .replace(/[\u{1F300}-\u{1FAFF}\u{2600}-\u{27BF}]/gu, '')
    .replace(/\s+/g, ' ')
    .trim()
}

async function viaFish(text: string, f: Pick<FishVoice, 'apiKey' | 'referenceId' | 'model' | 'latency'> | null = fish): Promise<Uint8Array> {
  if (!f?.apiKey) throw new Error('fish: no key')
  const res = await fetch('https://api.fish.audio/v1/tts', {
    method: 'POST',
    headers: { Authorization: `Bearer ${f.apiKey.replace(/^Bearer\s+/i, '')}`, 'Content-Type': 'application/json', model: f.model || DEFAULT_FISH_MODEL },
    body: JSON.stringify({ text, format: 'mp3', reference_id: f.referenceId || DEFAULT_FISH_VOICE, latency: f.latency || 'balanced' })
  })
  if (!res.ok) {
    const body = await res.text().catch(() => '')
    const hint = res.status === 401 || res.status === 403 ? ' (the key was rejected)' : res.status === 402 ? ' (no credit left)' : res.status === 404 ? ' (no voice with that ID)' : ''
    throw new Error(`Fish Audio HTTP ${res.status}${hint}${body ? `: ${body.replace(/\s+/g, ' ').slice(0, 120)}` : ''}`)
  }
  return new Uint8Array(await res.arrayBuffer())
}

/** Settings > Voice > Test: says the line with the voice in the form (saved or not) */
export async function testVoice(text: string, lang: Lang, engine: { fish?: { apiKey: string; referenceId?: string } }): Promise<{ ok: boolean; error?: string }> {
  const mySeq = cancel()
  try {
    const bytes = engine.fish
      ? await viaFish(text, { ...(fish || {}), apiKey: engine.fish.apiKey.trim(), referenceId: engine.fish.referenceId?.trim() || undefined })
      : await edgeSynthesize(text, edgeVoiceFor(lang))
    if (bytes.length <= 200) throw new Error('no audio')
    if (mySeq !== seq) return { ok: true }
    playing = { id: mySeq }
    voiceBegin(mySeq)
    voiceAdd(mySeq, await store(bytes, mySeq, 0), text)
    voiceEnd(mySeq)
    return { ok: true }
  } catch (err) {
    const error = err instanceof Error ? err.message : String(err)
    console.warn('[voice] test failed', error)
    return { ok: false, error }
  }
}

function edgeVoiceFor(lang: Lang): { voice: string; pitch?: string; rate?: string } {
  return { voice: EDGE_DEFAULTS[lang], pitch: '+28Hz', rate: '+25%' }
}

async function store(bytes: Uint8Array, id: number, part: number): Promise<string> {
  const file = new File(Paths.cache, `capri-voice-${id % 3}-${part}.mp3`)
  try {
    if (file.exists) file.delete()
  } catch {}
  await file.write(bytes)
  return file.uri
}

/** Sentences, short ones joined to the next so each request is worth making */
function sentences(text: string): string[] {
  const pieces = text.match(/[^.!?…。！？]+[.!?…。！？]*\s*/g) || [text]
  const out: string[] = []
  let held = ''
  for (const piece of pieces) {
    held += piece
    if (held.trim().length >= 24) {
      out.push(held.trim())
      held = ''
    }
  }
  if (held.trim()) {
    if (out.length) out[out.length - 1] += ` ${held.trim()}`
    else out.push(held.trim())
  }
  return out
}

/** Stops what's playing and returns the number of the new turn */
function cancel(): number {
  seq++
  const cb = playing?.done
  playing = null
  voiceStop()
  Speech.stop()
  cb?.()
  return seq
}

/**
 * Says a line with her voice. onDone runs when it ends (or right away if there was nothing to say).
 * prompt is what the user said, shown above her answer in the speech box.
 */
export async function speakLine(text: string, fallbackLang: Lang, onDone?: () => void, prompt?: string): Promise<void> {
  const mySeq = cancel()
  const lang = detectLang(text, fallbackLang)
  const useFish = !!fish?.apiKey && fish.use
  const parts = sentences(speakable(text, useFish)).filter((p) => speakable(p, false))
  if (!parts.length) return onDone?.()
  const say = async (part: string): Promise<Uint8Array | null> => {
    const attempts: (() => Promise<Uint8Array>)[] = []
    if (useFish) attempts.push(() => viaFish(part))
    attempts.push(() => edgeSynthesize(speakable(part, false), edgeVoiceFor(lang)))
    for (const attempt of attempts) {
      try {
        const bytes = await attempt()
        if (bytes.length > 200) return bytes
        console.warn('[voice] an engine gave no audio')
      } catch (err) {
        console.warn('[voice] an engine failed', err)
      }
    }
    return null
  }

  if (hasNativeApps) {
    playing = { id: mySeq, done: onDone }
    voiceBegin(mySeq, prompt)
    overlayState('rest')
    let added = 0
    for (let i = 0; i < parts.length; i++) {
      const bytes = await say(parts[i])
      if (mySeq !== seq) return
      if (!bytes) continue
      const uri = await store(bytes, mySeq, i)
      if (mySeq !== seq) return
      voiceAdd(mySeq, uri, speakable(parts[i], false))
      added++
    }
    if (added) return voiceEnd(mySeq)
    playing = null
    voiceStop()
  }
  // Last resort: the phone's own voice
  console.warn("[voice] using the phone's own voice")
  const done = (): void => {
    overlayState('rest')
    onDone?.()
  }
  overlayState('talk', 90_000)
  Speech.speak(speakable(text, false), { language: LANG_LOCALES[lang], pitch: 1.12, rate: 1.02, onDone: done, onStopped: done, onError: done })
}

export function stopVoice(): void {
  cancel()
  overlayState('rest')
}
