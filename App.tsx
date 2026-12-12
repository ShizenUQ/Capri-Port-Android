import React, { useEffect, useState } from 'react'
import { AppState, Platform, View } from 'react-native'
import { StatusBar } from 'expo-status-bar'
import * as SplashScreen from 'expo-splash-screen'
import { SafeAreaProvider } from 'react-native-safe-area-context'
import { KeyboardProvider } from 'react-native-keyboard-controller'
import { useFonts } from 'expo-font'
import { Rajdhani_500Medium, Rajdhani_600SemiBold, Rajdhani_700Bold } from '@expo-google-fonts/rajdhani'
import { ShareTechMono_400Regular } from '@expo-google-fonts/share-tech-mono'
import { chatLog, loadChat } from './src/store/chatLog'
import { reactTo } from './src/brain/react'
import { loadMemory } from './src/brain/memory'
import { loadPool, refreshPool } from './src/brain/linePool'
import { startVision } from './src/brain/vision'
import { BrainScreen } from './src/screens/BrainScreen'
import { canDrawOverlays, onOverlayLine, onReact, overlaySay, overlaySupported, startEars, startOverlay, stopEars, stopOverlay } from './modules/capri-apps'
import { loadVoice, speakLine } from './src/voice/voice'
import { ExpoSpeechRecognitionModule } from 'expo-speech-recognition'
import { LANG_LOCALES } from './src/i18n'
import { overlayLines } from './src/capri/overlayLines'
import { settingsNow, SettingsProvider, useSettings } from './src/store/settings'
import { Boot } from './src/screens/Boot'
import { Home } from './src/screens/Home'
import { SettingsScreen } from './src/screens/SettingsScreen'
import { Setup } from './src/screens/Setup'
import { cp } from './src/theme'

void SplashScreen.preventAutoHideAsync().catch(() => undefined)

type Page = 'boot' | 'setup' | 'home' | 'settings' | 'brain'

function Root(): React.JSX.Element {
  const { settings, loaded } = useSettings()
  const [voiceReady, setVoiceReady] = useState(false)
  const [page, setPage] = useState<Page>('boot')
  const [booted, setBooted] = useState(false)

  useEffect(() => {
    void loadVoice().finally(() => setVoiceReady(true))
    void loadMemory()
    void loadPool()
    void loadChat()
  }, [])

  const ready = loaded && voiceReady
  useEffect(() => {
    if (ready) void SplashScreen.hideAsync().catch(() => undefined)
  }, [ready])

  // Floating Capri (Android): hidden while the app is open, over everything once it's left
  useEffect(() => {
    if (!overlaySupported || !ready) return
    const sync = (state: string): void => {
      if (!settings.overlay || !settings.setupDone || !canDrawOverlays()) {
        stopOverlay()
        return
      }
      startOverlay(settings.lang, settings.name, settings.voice, state !== 'active', overlayLines(settings.lang))
    }
    sync(AppState.currentState ?? 'active')
    const sub = AppState.addEventListener('change', sync)
    // What she says while floating, in her real voice
    const offLine = onOverlayLine((text) => {
      chatLog.add('her', text)
      if (settingsNow().voice) void speakLine(text, settings.lang)
    })
    // Something she could comment on: the brain decides if it's worth it and writes the line
    const offReact = onReact((e) => {
      void reactTo(e).then((line) => {
        if (line) overlaySay(line)
      })
    })
    return () => {
      sub.remove()
      offLine()
      offReact()
    }
  }, [ready, settings.overlay, settings.setupDone, settings.lang, settings.name, settings.voice])

  // "Hey Capri": Android only lets listening start while the app is on screen; it then goes on behind
  useEffect(() => {
    if (!overlaySupported || !ready) return
    if (!settings.wake || !settings.setupDone) {
      stopEars()
      return
    }
    const listen = (state: string): void => {
      if (state !== 'active') return
      void ExpoSpeechRecognitionModule.getPermissionsAsync().then((p) => {
        if (p.granted) startEars(LANG_LOCALES[settings.lang])
      })
    }
    listen(AppState.currentState ?? 'active')
    const sub = AppState.addEventListener('change', listen)
    return () => sub.remove()
  }, [ready, settings.wake, settings.setupDone, settings.lang])

  useEffect(() => {
    if (booted && ready && page === 'boot') setPage(settings.setupDone ? 'home' : 'setup')
  }, [booted, ready, page, settings.setupDone])

  // Her eyes: watch mode's cheap looks
  useEffect(() => {
    if (!ready || !overlaySupported) return
    return startVision()
  }, [ready])

  // A fresh batch of the lines she says on the spot (petted, put down...), written ahead by the AI
  useEffect(() => {
    if (ready && settings.setupDone) void loadPool().then(refreshPool)
  }, [ready, settings.setupDone, settings.lang, settings.cloud.model])

  if (!ready) return <View style={{ flex: 1, backgroundColor: cp.bg }} />
  if (page === 'boot') return <Boot onDone={() => setBooted(true)} />
  if (page === 'setup')
    return (
      <Setup onDone={() => setPage('home')} />
    )
  // The chat stays mounted under Settings: going there and back keeps the conversation
  return (
    <View style={{ flex: 1 }}>
      <Home onSettings={() => setPage('settings')} onBrain={() => setPage('brain')} />
      {page === 'brain' && (
        <View style={{ position: 'absolute', top: 0, left: 0, right: 0, bottom: 0, backgroundColor: cp.bg }}>
          <BrainScreen onClose={() => setPage('home')} />
        </View>
      )}
      {page === 'settings' && (
        <View style={{ position: 'absolute', top: 0, left: 0, right: 0, bottom: 0, backgroundColor: cp.bg }}>
          <SettingsScreen onClose={() => setPage('home')} onReset={() => setPage('setup')} />
        </View>
      )}
    </View>
  )
}

export default function App(): React.JSX.Element | null {
  const [fontsLoaded] = useFonts({ Rajdhani_500Medium, Rajdhani_600SemiBold, Rajdhani_700Bold, ShareTechMono_400Regular })
  if (!fontsLoaded) return null
  const app = (
    <SafeAreaProvider style={{ backgroundColor: cp.bg }}>
      <StatusBar style="light" />
      <SettingsProvider>
        <Root />
      </SettingsProvider>
    </SafeAreaProvider>
  )
  if (Platform.OS !== 'web') return <KeyboardProvider>{app}</KeyboardProvider>
  // Browser preview: the app in a phone-sized frame
  return (
    <View style={{ flex: 1, backgroundColor: '#050304', alignItems: 'center', justifyContent: 'center' }}>
      <View style={{ width: 400, height: '100%', maxHeight: 860, borderWidth: 1, borderColor: cp.redLine, overflow: 'hidden' }}>{app}</View>
    </View>
  )
}
