import { onOverlayLine, onReact, onWake, overlaySay, overlayState } from '../../modules/capri-apps'
import { chatLog, loadChat, loadHistory, saveHistory } from '../store/chatLog'
import { settingsNow } from '../store/settings'
import { speakLine } from '../voice/voice'
import { handleUserText } from './agent'
import { reactTo } from './react'
import { lookNow } from './vision'

/**
 * The parts of Capri that must work while the app screen is closed (you're in Facebook and say "Capri"):
 * they are set up once, when the app's code loads, not when a screen is on, so they don't depend on it.
 */
let homeActive = false
let busy = false
const MAX_HISTORY = 16

/** The home screen answers by itself while it's open; this takes over when it isn't */
export const setHomeActive = (on: boolean): void => {
  homeActive = on
}

async function answer(heard: string): Promise<void> {
  const line = heard.trim()
  if (!line || busy) return
  busy = true
  try {
    await loadChat()
    chatLog.add('me', line)
    overlayState('think', 90_000)
    const history = await loadHistory()
    const screen = await lookNow().catch(() => undefined)
    const reply = await handleUserText(line, history, screen)
    saveHistory([...history, { role: 'user' as const, content: line }, { role: 'assistant' as const, content: reply.say }].slice(-MAX_HISTORY))
    if (!reply.say) {
      overlayState('rest')
      return
    }
    chatLog.add('her', reply.say)
    const s = settingsNow()
    if (s.voice) void speakLine(reply.say, reply.lang ?? s.lang, undefined, line)
    else overlayState('talk', Math.min(9000, 2500 + reply.say.length * 60), reply.say)
  } catch (err) {
    console.warn('[wake] could not answer', err instanceof Error ? err.message : err)
    overlayState('rest')
  } finally {
    busy = false
  }
}

onWake((heard) => {
  if (!homeActive) void answer(heard)
})

// What she says while floating, in her real voice
onOverlayLine((text) => {
  chatLog.add('her', text)
  const s = settingsNow()
  if (s.voice) void speakLine(text, s.lang)
})

// Her own reactions (petted, scared, put down): the brain writes the line, new each time
onReact((e) => {
  void reactTo(e).then((line) => {
    if (line) overlaySay(line)
  })
})
