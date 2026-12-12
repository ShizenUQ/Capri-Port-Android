import { Platform } from 'react-native'
import { requireOptionalNativeModule } from 'expo-modules-core'

export interface LaunchableApp {
  label: string
  packageName: string
}

interface CapriAppsNative {
  listLaunchableApps(): Promise<LaunchableApp[]>
  openApp(packageName: string): boolean
  isInstalled(packageName: string): boolean
  setTimer(seconds: number, label: string | null): boolean
  setAlarm(hour: number, minutes: number, label: string | null): boolean
  playFromSearch(query: string, packageName: string): boolean
  canDrawOverlays(): boolean
  hasUsageAccess(): boolean
  openOverlaySettings(): boolean
  openUsageSettings(): boolean
  startOverlay(lang: string, name: string, voice: boolean, visible: boolean, lines: string): boolean
  stopOverlay(): void
  setOverlayVisible(visible: boolean): boolean
  overlaySay(line: string): void
  voiceBegin(id: number, prompt: string | null): void
  voiceAdd(id: number, uri: string, text: string): void
  voiceEnd(id: number): void
  voiceStop(): void
  isTouchThrough(): boolean
  setTouchThrough(on: boolean): void
  startEars(locale: string): boolean
  stopEars(): void
  overlayState(state: string, text: string | null, maxMs: number): void
  sleep(ms: number): Promise<void>
  addListener?(event: 'onOverlayLine' | 'onVoiceDone' | 'onWake' | 'onReact', cb: (e: any) => void): { remove(): void }
}

/** Android only. Missing on iOS, on the web and in Expo Go: every call then answers "can't" */
const native = Platform.OS === 'android' ? requireOptionalNativeModule<CapriAppsNative>('CapriApps') : null

export const hasNativeApps = !!native

export async function listLaunchableApps(): Promise<LaunchableApp[]> {
  if (!native) return []
  try {
    return await native.listLaunchableApps()
  } catch {
    return []
  }
}

export function openAndroidApp(packageName: string): boolean {
  try {
    return native?.openApp(packageName) ?? false
  } catch {
    return false
  }
}

export function isAndroidAppInstalled(packageName: string): boolean {
  try {
    return native?.isInstalled(packageName) ?? false
  } catch {
    return false
  }
}

export function setAndroidTimer(seconds: number, label?: string): boolean {
  try {
    return native?.setTimer(Math.round(seconds), label ?? null) ?? false
  } catch {
    return false
  }
}

export function setAndroidAlarm(hour: number, minutes: number, label?: string): boolean {
  try {
    return native?.setAlarm(hour, minutes, label ?? null) ?? false
  } catch {
    return false
  }
}

/** Asks a music app (by package) to play the best match for the query: false if it can't */
export function playFromSearch(query: string, packageName: string): boolean {
  try {
    return native?.playFromSearch(query, packageName) ?? false
  } catch {
    return false
  }
}

// ---------- Capri floating over other apps ----------

const safe = <T>(fn: () => T, fallback: T): T => {
  try {
    return fn()
  } catch {
    return fallback
  }
}

/** Only Android can draw her over other apps */
export const overlaySupported = !!native

export const canDrawOverlays = (): boolean => safe(() => native?.canDrawOverlays() ?? false, false)
export const hasUsageAccess = (): boolean => safe(() => native?.hasUsageAccess() ?? false, false)
export const openOverlaySettings = (): boolean => safe(() => native?.openOverlaySettings() ?? false, false)
export const openUsageSettings = (): boolean => safe(() => native?.openUsageSettings() ?? false, false)
/** Lines she says while floating, in the user's language (see CapriReactions.kt for the shape) */
export interface OverlayLines {
  open: Record<'scroll' | 'video' | 'chat' | 'music' | 'game' | 'other', string[]>
  long: string[]
  idle: string[]
  hello: string[]
  channel: string
  notifTitle: string
  notifText: string
  hide: string
  sit: string[]
  pet: string[]
  scared: string[]
  relief: string[]
  drop: string[]
  touchOn: string
  touchOff: string
  earsText: string
  earsStop: string
}

export const startOverlay = (lang: string, name: string, voice: boolean, visible: boolean, lines: OverlayLines): boolean =>
  safe(() => native?.startOverlay(lang, name, voice, visible, JSON.stringify(lines)) ?? false, false)

/** The floating Capri said something: speak it with her voice */
export function onOverlayLine(cb: (text: string) => void): () => void {
  const sub = safe(() => native?.addListener?.('onOverlayLine', (e) => cb(e.text)), undefined)
  return () => sub?.remove()
}
export const stopOverlay = (): void => safe(() => native?.stopOverlay(), undefined)
export const setOverlayVisible = (visible: boolean): boolean => safe(() => native?.setOverlayVisible(visible) ?? false, false)
/** Something she could comment on (an app opened, a long session, a quiet while): the app decides and writes the line */
export interface ReactEvent {
  event: 'open' | 'long' | 'idle'
  app: string
  kind: string
  minutes: number
  fallback: string
}
export function onReact(cb: (e: ReactEvent) => void): () => void {
  const sub = safe(() => native?.addListener?.('onReact', (e) => cb(e as ReactEvent)), undefined)
  return () => sub?.remove()
}

export const overlaySay = (line: string): void => safe(() => native?.overlaySay(line), undefined)

/** Her eye while she thinks, her framed face while she talks. She goes back to normal after maxMs at the latest */
export type OverlayState = 'rest' | 'think' | 'talk'
export const overlayState = (state: OverlayState, maxMs = 60_000, text?: string): void => safe(() => native?.overlayState(state, text ?? null, Math.round(maxMs)), undefined)

/** A wait that also ends while the app is in the background */
export const sleep = (ms: number): Promise<void> => (native ? native.sleep(Math.round(ms)) : new Promise((done) => setTimeout(done, ms)))

// ---------- her voice, played natively so it goes on in the background ----------
export const voiceBegin = (id: number, prompt?: string): void => safe(() => native?.voiceBegin(id, prompt ?? null), undefined)
export const voiceAdd = (id: number, uri: string, text: string): void => safe(() => native?.voiceAdd(id, uri, text), undefined)
export const voiceEnd = (id: number): void => safe(() => native?.voiceEnd(id), undefined)
export const voiceStop = (): void => safe(() => native?.voiceStop(), undefined)
export function onVoiceDone(cb: (id: number) => void): () => void {
  const sub = safe(() => native?.addListener?.('onVoiceDone', (e) => cb(e.id)), undefined)
  return () => sub?.remove()
}

// ---------- touch and "Hey Capri" ----------
export const isTouchThrough = (): boolean => safe(() => native?.isTouchThrough() ?? false, false)
export const setTouchThrough = (on: boolean): void => safe(() => native?.setTouchThrough(on), undefined)
export const startEars = (locale: string): boolean => safe(() => native?.startEars(locale) ?? false, false)
export const stopEars = (): void => safe(() => native?.stopEars(), undefined)
export function onWake(cb: (text: string) => void): () => void {
  const sub = safe(() => native?.addListener?.('onWake', (e) => cb(e.text)), undefined)
  return () => sub?.remove()
}
