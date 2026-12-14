import type { Action } from './actions'
import type { MusicPlatform } from './apps'

/**
 * Commands understood without asking any model, in Spanish and English: quick, free, and they work
 * with no brain set up. Anything not matched here goes to the model.
 */

const LEAD = /^(?:(?:che|ey|hey|oye|oi|capri|dale|bueno|porfa|please|por favor)[\s,!.]+)+/i
const TAIL = /[\s,]*(?:por favor|porfa|please|plis|pls)[\s.!?]*$/i

function clean(text: string): string {
  return text.replace(LEAD, '').replace(TAIL, '').replace(/[.!?¡¿]+$/g, '').trim()
}

const NUM_WORDS: Record<string, number> = {
  un: 1, una: 1, uno: 1, one: 1, a: 1, an: 1, dos: 2, two: 2, tres: 3, three: 3, cuatro: 4, four: 4, cinco: 5, five: 5,
  seis: 6, six: 6, siete: 7, seven: 7, ocho: 8, eight: 8, nueve: 9, nine: 9, diez: 10, ten: 10, quince: 15, fifteen: 15,
  veinte: 20, twenty: 20, treinta: 30, thirty: 30, media: 0.5, half: 0.5
}

function toNumber(s: string): number | null {
  const n = Number(s.replace(',', '.'))
  if (!Number.isNaN(n)) return n
  return NUM_WORDS[s.toLowerCase()] ?? null
}

function unitSeconds(unit: string): number {
  const u = unit.toLowerCase()
  if (/^h|^hora/.test(u)) return 3600
  if (/^m/.test(u)) return 60
  return 1
}

const MUSIC_PLATFORM: [RegExp, MusicPlatform][] = [
  [/\s+(?:en|on|in)\s+youtube\s*music$/i, 'youtube-music'],
  [/\s+(?:en|on|in)\s+spotify$/i, 'spotify'],
  [/\s+(?:en|on|in)\s+youtube$/i, 'youtube']
]

function timer(t: string): Action | null {
  const m =
    t.match(/\b(?:temporizador|timer|cron[oó]metro|cuenta regresiva|countdown)\b(?:\s+(?:de|for|of))?\s+(\d+(?:[.,]\d+)?|\w+)\s*(segundos?|segs?|s|minutos?|mins?|m|horas?|hs?|h|seconds?|secs?|minutes?|hours?)\b/i) ||
    t.match(/\b(?:avis[aá]me|recordame|remind me|av[ií]same)\s+(?:en|in)\s+(\d+(?:[.,]\d+)?|\w+)\s*(segundos?|minutos?|horas?|seconds?|minutes?|hours?|mins?|segs?)\b/i) ||
    t.match(/^(\d+(?:[.,]\d+)?|\w+)\s*(segundos?|minutos?|horas?|seconds?|minutes?|hours?|mins?)\s+(?:de\s+)?(?:temporizador|timer)$/i)
  if (!m) return null
  const n = toNumber(m[1])
  if (n === null || n <= 0) return null
  return { do: 'timer', seconds: n * unitSeconds(m[2]) }
}

function alarm(t: string): Action | null {
  const m = t.match(
    /\b(?:alarma|alarm|despertador|despert[aá]me|wake me(?: up)?)\b.*?\b(\d{1,2})(?:[:.h](\d{2}))?\s*(am|pm|a\.m\.|p\.m\.|de la ma[nñ]ana|de la tarde|de la noche|hs)?\b/i
  )
  if (!m) return null
  let hour = Number(m[1])
  const minute = m[2] ? Number(m[2]) : 0
  const suffix = (m[3] || '').toLowerCase()
  if (/pm|p\.m\.|tarde|noche/.test(suffix) && hour < 12) hour += 12
  if (/am|a\.m\.|ma[nñ]ana/.test(suffix) && hour === 12) hour = 0
  if (hour > 23 || minute > 59) return null
  return { do: 'alarm', hour, minute }
}

function music(t: string): Action | null {
  const m = t.match(
    /^(?:pon[eé](?:me|nos)?|pon(?:me)?|reproduc[ií](?:me)?|reproducir|tocame|toc[aá]|pas[aá](?:me)?|escuchar|quiero escuchar|play|put on)\s+(.*)$/i
  )
  if (!m) return null
  let rest = m[1].trim()
  // "poné una alarma", "poné el volumen": not music
  if (/\b(alarma|temporizador|timer|volumen|volume|recordatorio|alarm)\b/i.test(rest)) return null
  let platform: MusicPlatform | undefined
  for (const [re, p] of MUSIC_PLATFORM) {
    if (re.test(rest)) {
      platform = p
      rest = rest.replace(re, '')
    }
  }
  const bare = /^(?:(?:un poco de |algo de |some )?m[uú]sica|music|algo|something|un tema|una canci[oó]n|a song|some music)$/i
  if (bare.test(rest)) return { do: 'play_music', query: '', platform }
  rest = rest.replace(/^(?:m[uú]sica|music|canciones|songs|el tema|la canci[oó]n|the song|un tema|una canci[oó]n|a song)\s+(?:de|del|by|of)\s+/i, '')
  rest = rest.replace(/^(?:m[uú]sica|music)\s+/i, '')
  // "algo de synthwave", "some jazz": the genre is the search
  rest = rest.replace(/^(?:algo de|un poco de|some|a bit of|a little)\s+/i, '')
  return rest ? { do: 'play_music', query: rest, platform } : null
}

function openApp(t: string): Action | null {
  const m = t.match(
    /^(?:abr[ií](?:me|le|nos)?|abrir|open|launch|start|lanz[aá](?:me)?|inici[aá](?:me)?|ejecut[aá](?:me)?|entr[aá] a|and[aá] a|go to|ir a)\s+(?:(?:la\s+)?(?:app|aplicaci[oó]n)(?:\s+de)?\s+|el\s+|la\s+|los\s+|las\s+|the\s+|mi\s+|my\s+)?(.+)$/i
  )
  if (!m) return null
  const app = m[1].trim()
  if (/^https?:\/\/|\.\w{2,}(?:\/|$)/i.test(app)) return { do: 'open_url', url: app }
  return app ? { do: 'open_app', app } : null
}

function search(t: string): Action | null {
  const m = t.match(/^(?:busc[aá](?:me)?|buscar|googlea(?:me)?|google|search(?: for)?|look up)\s+(?:en google\s+)?(.+)$/i)
  return m ? { do: 'search', query: m[1].trim() } : null
}

function navigate(t: string): Action | null {
  const m = t.match(/^(?:llev[aá]me a|c[oó]mo llego a|navegar a|naveg[aá] a|ruta a|navigate to|take me to|directions to)\s+(.+)$/i)
  return m ? { do: 'navigate', place: m[1].trim() } : null
}

function call(t: string): Action | null {
  const m = t.match(/^(?:llam[aá](?:le)?(?: a)?|call|marc[aá](?:le)?(?: a)?)\s+([\d +()-]{5,})$/i)
  return m ? { do: 'call', number: m[1] } : null
}

/** A command understood without asking any model */
export function parseCommand(text: string): Action | null {
  const raw = clean(text)
  if (!raw) return null
  return timer(raw) || alarm(raw) || navigate(raw) || call(raw) || search(raw) || music(raw) || openApp(raw)
}
