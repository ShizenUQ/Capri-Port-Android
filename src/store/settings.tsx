import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react'
import AsyncStorage from '@react-native-async-storage/async-storage'
import * as SecureStore from '../lib/secureStore'
import { getLocales } from 'expo-localization'
import { isLang, type Lang } from '../langs'

/** Where her thinking happens when the phone talks to her */
export type BrainMode = 'cloud' | 'none'

export interface CloudBrain {
  preset: string
  baseUrl: string
  model: string
}

export interface Settings {
  setupDone: boolean
  name: string
  lang: Lang
  voice: boolean
  /** Android: she floats over other apps once the app is left */
  overlay: boolean
  /** Android: listens for "Hey Capri" */
  wake: boolean
  brain: BrainMode
  cloud: CloudBrain
  /** She keeps notes about her partner */
  memory: boolean
  /** How often she speaks on her own */
  chatter: 'quiet' | 'normal' | 'chatty'
  /** Her eyes: only when spoken to, or also looking by herself */
  vision: 'ask' | 'watch'
  /** Seconds between cheap looks in watch mode */
  watchEvery: 3 | 5 | 10
  /** Most pictures sent per day in watch mode */
  lookCap: number
  /** Words of package names she never looks at */
  eyesSkip: string[]
}

const SETTINGS_ITEM = 'capri.settings.v1'
const KEY_ITEM = 'capri.cloud.key'

function defaultLang(): Lang {
  const code = getLocales()[0]?.languageCode || 'en'
  return isLang(code) ? code : 'en'
}

const DEFAULTS: Settings = {
  setupDone: false,
  name: '',
  lang: defaultLang(),
  voice: true,
  overlay: false,
  wake: false,
  brain: 'none',
  memory: true,
  chatter: 'normal',
  vision: 'ask',
  watchEvery: 5,
  lookCap: 600,
  eyesSkip: [],
  cloud: { preset: 'google', baseUrl: 'https://generativelanguage.googleapis.com/v1beta/openai', model: '' }
}

interface SettingsCtx {
  settings: Settings
  loaded: boolean
  update: (patch: Partial<Settings>) => void
  getKey: () => Promise<string>
  setKey: (key: string) => Promise<void>
  reset: () => Promise<void>
}

const Ctx = createContext<SettingsCtx | null>(null)

/** Cached outside React too, so the agent can read the current values without a hook */
let current: Settings = DEFAULTS
export const settingsNow = (): Settings => current
export const cloudKeyNow = (): Promise<string> => SecureStore.getItemAsync(KEY_ITEM).then((k) => k || '')

export function SettingsProvider({ children }: { children: React.ReactNode }): React.JSX.Element {
  const [settings, setSettings] = useState<Settings>(DEFAULTS)
  const [loaded, setLoaded] = useState(false)

  useEffect(() => {
    AsyncStorage.getItem(SETTINGS_ITEM)
      .then((raw) => {
        if (raw) {
          const saved = JSON.parse(raw) as Partial<Settings>
          const next = { ...DEFAULTS, ...saved, lang: isLang(saved.lang) ? saved.lang : DEFAULTS.lang, cloud: { ...DEFAULTS.cloud, ...(saved.cloud || {}) } }
          current = next
          setSettings(next)
        }
      })
      .catch(() => {})
      .finally(() => setLoaded(true))
  }, [])

  const update = useCallback((patch: Partial<Settings>) => {
    setSettings((prev) => {
      const next = { ...prev, ...patch }
      current = next
      AsyncStorage.setItem(SETTINGS_ITEM, JSON.stringify(next)).catch(() => {})
      return next
    })
  }, [])

  const value = useMemo<SettingsCtx>(
    () => ({
      settings,
      loaded,
      update,
      getKey: cloudKeyNow,
      setKey: async (key: string) => {
        if (key) await SecureStore.setItemAsync(KEY_ITEM, key)
        else await SecureStore.deleteItemAsync(KEY_ITEM)
      },
      reset: async () => {
        await AsyncStorage.removeItem(SETTINGS_ITEM)
        await SecureStore.deleteItemAsync(KEY_ITEM)
        current = DEFAULTS
        setSettings(DEFAULTS)
      }
    }),
    [settings, loaded, update]
  )

  return <Ctx.Provider value={value}>{children}</Ctx.Provider>
}

export function useSettings(): SettingsCtx {
  const ctx = useContext(Ctx)
  if (!ctx) throw new Error('useSettings outside SettingsProvider')
  return ctx
}
