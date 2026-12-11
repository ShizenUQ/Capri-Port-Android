import { Linking, Platform } from 'react-native'
import { ActivityAction, startActivityAsync } from 'expo-intent-launcher'
import { setAndroidAlarm, setAndroidTimer } from '../../modules/capri-apps'
import { openApp, playMusic, type MusicPlatform } from './apps'
import { tr, type Lang } from '../i18n'

/** Everything she can do with the phone */
export type Action =
  | { do: 'open_app'; app: string }
  | { do: 'play_music'; query: string; platform?: MusicPlatform }
  | { do: 'search'; query: string }
  | { do: 'open_url'; url: string }
  | { do: 'navigate'; place: string }
  | { do: 'call'; number: string }
  | { do: 'message'; text: string; to?: string; app?: 'sms' | 'whatsapp' }
  | { do: 'timer'; seconds: number; label?: string }
  | { do: 'alarm'; hour: number; minute: number; label?: string }
  | { do: 'settings'; panel?: 'wifi' | 'bluetooth' | 'display' | 'sound' | 'battery' | 'app' }

export interface ActionResult {
  ok: boolean
  /** What she says about it when the model didn't say anything better */
  line: string
}

const ANDROID_PANELS: Record<string, string> = {
  wifi: ActivityAction.WIFI_SETTINGS,
  bluetooth: ActivityAction.BLUETOOTH_SETTINGS,
  display: ActivityAction.DISPLAY_SETTINGS,
  sound: ActivityAction.SOUND_SETTINGS,
  battery: ActivityAction.BATTERY_SAVER_SETTINGS,
  app: ActivityAction.APPLICATION_DETAILS_SETTINGS
}

const digits = (s: string): string => s.replace(/[^\d+]/g, '')

async function tryOpen(url: string): Promise<boolean> {
  try {
    await Linking.openURL(url)
    return true
  } catch {
    return false
  }
}

export async function runPhoneAction(action: Action, lang: Lang): Promise<ActionResult> {
  const t = (key: Parameters<typeof tr>[1], vars?: Record<string, string | number>) => tr(lang, key, vars)
  try {
    switch (action.do) {
      case 'open_app': {
        const res = await openApp(action.app)
        if (!res.ok) return { ok: false, line: t('act_appMissing', { app: action.app }) }
        return { ok: true, line: res.web ? t('act_appWeb', { app: res.name }) : t('act_appOpened', { app: res.name }) }
      }
      case 'play_music': {
        const res = await playMusic(action.query, action.platform)
        return { ok: res.ok, line: action.query ? t('act_music', { query: action.query, platform: res.platform }) : t('act_musicOpen', { platform: res.platform }) }
      }
      case 'search':
        await Linking.openURL(`https://www.google.com/search?q=${encodeURIComponent(action.query)}`)
        return { ok: true, line: t('act_search', { query: action.query }) }
      case 'open_url': {
        const url = /^https?:\/\//i.test(action.url) ? action.url : `https://${action.url}`
        return { ok: await tryOpen(url), line: t('act_url') }
      }
      case 'navigate': {
        const q = encodeURIComponent(action.place)
        const url = Platform.OS === 'ios' ? `maps://?daddr=${q}` : `google.navigation:q=${q}`
        const ok = (await tryOpen(url)) || (await tryOpen(`https://www.google.com/maps/dir/?api=1&destination=${q}`))
        return { ok, line: t('act_navigate', { place: action.place }) }
      }
      case 'call': {
        const n = digits(action.number)
        if (!n) return { ok: false, line: t('act_noNumber') }
        return { ok: await tryOpen(`tel:${n}`), line: t('act_call', { number: n }) }
      }
      case 'message': {
        const text = encodeURIComponent(action.text || '')
        const to = digits(action.to || '')
        if (action.app === 'whatsapp') {
          const url = to ? `https://wa.me/${to.replace('+', '')}?text=${text}` : `whatsapp://send?text=${text}`
          return { ok: await tryOpen(url), line: t('act_whatsapp') }
        }
        const sep = Platform.OS === 'ios' ? '&' : '?'
        return { ok: await tryOpen(`sms:${to}${sep}body=${text}`), line: t('act_sms') }
      }
      case 'timer': {
        const secs = Math.max(1, Math.round(action.seconds))
        const human = secs >= 60 ? t('unit_min', { n: Math.round(secs / 6) / 10 }) : t('unit_sec', { n: secs })
        if (Platform.OS === 'android' && setAndroidTimer(secs, action.label)) return { ok: true, line: t('act_timer', { time: human }) }
        return { ok: false, line: t('act_timerIos') }
      }
      case 'alarm': {
        const hh = String(action.hour).padStart(2, '0')
        const mm = String(action.minute).padStart(2, '0')
        if (Platform.OS === 'android' && setAndroidAlarm(action.hour, action.minute, action.label)) return { ok: true, line: t('act_alarm', { time: `${hh}:${mm}` }) }
        return { ok: false, line: t('act_timerIos') }
      }
      case 'settings': {
        if (Platform.OS === 'android') {
          const panel = action.panel ? ANDROID_PANELS[action.panel] : ActivityAction.SETTINGS
          await startActivityAsync(panel || ActivityAction.SETTINGS, action.panel === 'app' ? { data: 'package:dev.capri.mobile.port' } : undefined)
        } else {
          await Linking.openSettings()
        }
        return { ok: true, line: t('act_settings') }
      }
    }
  } catch (err) {
    console.warn('[actions]', action.do, err)
  }
  return { ok: false, line: t('act_failed') }
}
