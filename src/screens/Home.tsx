import React, { useCallback, useEffect, useRef, useState } from 'react'
import { ActivityIndicator, Animated, Easing, Platform, Pressable, ScrollView, StyleSheet, Text, useWindowDimensions, View, type ScrollViewInstance } from 'react-native'
import AsyncStorage from '@react-native-async-storage/async-storage'
import * as Haptics from 'expo-haptics'
import Svg, { Circle, Path, Rect } from 'react-native-svg'
import { handleUserText } from '../brain/agent'
import { lookNow } from '../brain/vision'
import { SeatedCapri, type SeatedHandle } from '../capri/SeatedCapri'

type CapriMood = 'standing' | 'talking' | 'thinking' | 'happy' | 'curious' | 'sleep' | 'working' | 'idle'
import { playSfx } from '../capri/sfx'
import type { ChatTurn } from '../brain/types'
import { onWake, overlayState, sleep, startEars, stopEars } from '../../modules/capri-apps'
import { LANG_LOCALES } from '../i18n'
import { useSettings } from '../store/settings'
import { useT, type Lang } from '../i18n'
import { onPending, takePending } from '../store/pendingPrompt'
import { chatLog, loadHistory, saveHistory, type LogLine } from '../store/chatLog'
import { cp, fonts } from '../theme'
import { CpFrame, CpInput, CpLabel } from '../ui/Cp'
import { Screen } from '../ui/Screen'
import { setHomeActive } from '../brain/background'
import { speakLine as speak, stopVoice as stopSpeaking } from '../voice/voice'
import { useMic } from '../voice/useMic'

const GREETED_ITEM = 'capri.greeted'
const MAX_HISTORY = 16

/** Her home on the phone: Capri, what she just said, the chat and the mic */
export function Home({ onSettings, onBrain }: { onSettings: () => void; onBrain: () => void }): React.JSX.Element {
  const t = useT()
  const { settings } = useSettings()
  const { width } = useWindowDimensions()

  const [mood, setMood] = useState<CapriMood>('standing')
  const [say, setSay] = useState('')
  const [log, setLog] = useState<LogLine[]>(chatLog.get())
  useEffect(() => {
    setLog(chatLog.get())
    return chatLog.subscribe(() => setLog(chatLog.get()))
  }, [])
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const history = useRef<ChatTurn[]>([])
  // What she remembers of the conversation survives the app being closed
  useEffect(() => {
    void loadHistory().then((saved) => {
      if (!history.current.length) history.current = saved.slice(-MAX_HISTORY)
    })
  }, [])
  const nextId = useRef(1)
  const logScroll = useRef<ScrollViewInstance>(null)
  const restMood = useRef<CapriMood>('standing')

  // Happy and curious are reactions (happy is a close-up clip, like on the desktop): she goes back to standing
  useEffect(() => {
    if (mood !== 'happy' && mood !== 'curious') return
    const id = setTimeout(() => setMood('standing'), mood === 'happy' ? 3500 : 5000)
    return () => clearTimeout(id)
  }, [mood])

  // Smaller than before: the chat below is the main thing now
  const capriSize = Math.min(width * 0.42, 170)
  const seat = useRef<SeatedHandle>(null)
  const [ledge, setLedge] = useState(0)
  const nameVar = settings.name ? `, ${settings.name}` : ''

  const addLog = (who: LogLine['who'], line: string): void => {
    chatLog.add(who, line)
  }

  /** She says a line: bubble, log, voice; she talks while the voice plays. Resolves when it's said */
  const sayLine = useCallback(
    (line: string, after: CapriMood = 'standing', lang?: Lang, prompt?: string): Promise<void> =>
      new Promise<void>((resolve) => {
        if (!line) return resolve()
        setSay(line)
        addLog('her', line)
        restMood.current = after
        // Her real voice, or the blip sound when the voice is off (never both)
        if (!settings.voice) playSfx('blip', 0.35)
        if (settings.voice) {
          setMood('talking')
          void speak(
            line,
            lang ?? settings.lang,
            () => {
              setMood(restMood.current)
              resolve()
            },
            prompt
          )
        } else {
          setMood(after)
          // Text only: the floating Capri still shows her face with the words for a while
          overlayState('talk', Math.min(9000, 2500 + line.length * 60), line)
          void sleep(Math.min(2500, 600 + line.length * 35)).then(resolve)
        }
      }),
    [settings.voice, settings.lang]
  )

  // The very first time she introduces herself; after that she says nothing when you come back
  useEffect(() => {
    setHomeActive(true)
    let cancelled = false
    void AsyncStorage.getItem(GREETED_ITEM).then((seen) => {
      if (cancelled || seen) return
      void sayLine(t('hello_first', { name: nameVar }), 'standing')
      void AsyncStorage.setItem(GREETED_ITEM, '1')
    })
    return () => {
      cancelled = true
      setHomeActive(false)
      stopSpeaking()
    }
  }, [])

  const send = async (raw: string, screen?: { image: string | null; blocked: boolean }): Promise<void> => {
    const line = raw.trim()
    if (!line || busy) return
    setText('')
    stopSpeaking()
    addLog('me', line)
    setBusy(true)
    setMood('thinking')
    // Left the app while she thinks: the floating Capri shows her eye
    overlayState('think', 90_000)
    try {
      const reply = await handleUserText(line, history.current, screen)
      history.current = [...history.current, { role: 'user' as const, content: line }, { role: 'assistant' as const, content: reply.say }].slice(-MAX_HISTORY)
      saveHistory(history.current)
      void sayLine(reply.say, reply.mood === 'sleep' ? 'sleep' : reply.mood === 'happy' ? 'happy' : reply.mood === 'curious' ? 'curious' : 'standing', reply.lang, line)
    } finally {
      setBusy(false)
    }
  }

  const mic = useMic(settings.lang, (heard) => void send(heard))

  // The mic button needs the microphone to itself: "Hey Capri" lets go of it meanwhile
  const wasListening = useRef(false)
  useEffect(() => {
    if (mic.listening) wasListening.current = true
    else if (wasListening.current) {
      wasListening.current = false
      if (settings.wake) startEars(LANG_LOCALES[settings.lang])
    }
  }, [mic.listening])

  // Said after "Hey Capri", from anywhere
  const sendRef = useRef(send)
  sendRef.current = send
  // With her eyes on, a picture of the screen goes with what you said: "what does this mean?" just works
  useEffect(() => onWake((heard) => void lookNow().then((screen) => sendRef.current(heard, screen), () => sendRef.current(heard))), [])

  // "Try" in Help: what it suggested is said as soon as the chat is back
  useEffect(() => {
    const run = (): void => {
      const text = takePending()
      if (text) setTimeout(() => void send(text), 400)
    }
    run()
    return onPending(run)
  }, [])

  useEffect(() => {
    if (mic.problem) void sayLine(t(mic.problem === 'denied' ? 'mic_denied' : 'mic_unavailable'), 'curious')
  }, [mic.problem])

  useEffect(() => {
    seat.current?.nudge()
  }, [log.length, busy, text])

  useEffect(() => {
    const id = setTimeout(() => logScroll.current?.scrollToEnd({ animated: true }), 60)
    return () => clearTimeout(id)
  }, [log.length, busy, mic.listening])

  return (
    <Screen
      tag="online"
      right={
        <View style={styles.barRight}>
          <Pressable onPress={onBrain} hitSlop={10} accessibilityLabel={t('brainTab_title')}>
            <BrainIcon />
          </Pressable>
          <Pressable onPress={onSettings} hitSlop={10} accessibilityLabel={t('set_title')}>
            <GearIcon />
          </Pressable>
        </View>
      }
    >
      <View style={{ flex: 1 }} onTouchStart={() => seat.current?.nudge()}>
      {/* The chat: her messages on the left in red, yours on the right in cyan */}
      <ScrollView ref={logScroll} style={styles.log} contentContainerStyle={[styles.chat, { paddingBottom: 8 + capriSize * 0.62 }]}>
        {log.length <= 1 && <Text style={styles.tip}>{t('tip_phone')}</Text>}
        {log.map((l) => (
          <View key={l.id} style={[styles.row, l.who === 'me' ? styles.rowMe : styles.rowHer]}>
            <CpFrame tone={l.who === 'me' ? 'user' : 'active'} cut={9} style={styles.msg}>
              <CpLabel style={{ color: l.who === 'me' ? cp.cyan : cp.redDim }}>{l.who === 'me' ? '// you' : '// capri'}</CpLabel>
              <Text style={[styles.msgText, l.who === 'me' && styles.msgTextMe]}>{l.text}</Text>
            </CpFrame>
          </View>
        ))}
        {mic.listening && (
          <View style={[styles.row, styles.rowMe]}>
            <CpFrame tone="user" cut={9} style={styles.msg}>
              <CpLabel style={{ color: cp.yellow }}>// mic</CpLabel>
              <Text style={[styles.msgText, { color: cp.muted }]}>{mic.partial || t('home_listening')}</Text>
            </CpFrame>
          </View>
        )}
        {busy && !mic.listening && (
          <View style={[styles.row, styles.rowHer]}>
            <CpFrame tone="idle" cut={9} style={styles.msg}>
              <CpLabel>// capri</CpLabel>
              <ActivityIndicator color={cp.red} size="small" style={{ alignSelf: 'flex-start', marginTop: 4 }} />
            </CpFrame>
          </View>
        )}
      </ScrollView>

      <View style={styles.inputRow} onLayout={(e) => setLedge(e.nativeEvent.layout.y + 8)}>
        <View style={{ flex: 1 }}>
          <CpInput
            value={text}
            onChangeText={setText}
            placeholder={mic.listening ? t('home_listening') : t('home_placeholder')}
            returnKeyType="send"
            onSubmitEditing={() => void send(text)}
            editable={!mic.listening}
            blurOnSubmit={false}
            // On a computer (the browser preview) the keyboard is the main way in: ready to type
            autoFocus={Platform.OS === 'web'}
          />
        </View>
        {text.trim() ? (
          <Pressable onPress={() => void send(text)} disabled={busy} style={({ pressed }) => ({ opacity: busy ? 0.4 : pressed ? 0.7 : 1 })}>
            <CpFrame tone="solid" cut={9} style={styles.roundBtn}>
              {busy ? <ActivityIndicator color="#140808" size="small" /> : <SendIcon />}
            </CpFrame>
          </Pressable>
        ) : (
          <MicButton
            listening={mic.listening}
            disabled={busy}
            label={t('home_hold')}
            onDown={() => {
              stopSpeaking()
              void Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Light)
              if (settings.wake) stopEars()
              void mic.start()
            }}
            onUp={mic.stop}
          />
        )}
      </View>
      <SeatedCapri ref={seat} size={capriSize} barLeft={20} ledgeY={ledge} talking={mood === 'talking'} sleepy={mood === 'sleep'} />
      </View>
    </Screen>
  )
}

function MicButton({ listening, disabled, label, onDown, onUp }: { listening: boolean; disabled: boolean; label: string; onDown: () => void; onUp: () => void }): React.JSX.Element {
  const pulse = useRef(new Animated.Value(0)).current
  useEffect(() => {
    if (!listening) {
      pulse.setValue(0)
      return
    }
    const loop = Animated.loop(Animated.timing(pulse, { toValue: 1, duration: 900, easing: Easing.out(Easing.quad), useNativeDriver: true }))
    loop.start()
    return () => loop.stop()
  }, [listening])
  return (
    <Pressable onPressIn={onDown} onPressOut={onUp} disabled={disabled} accessibilityLabel={label} style={{ opacity: disabled ? 0.4 : 1 }}>
      {listening && (
        <Animated.View
          pointerEvents="none"
          style={[
            styles.micRing,
            { opacity: pulse.interpolate({ inputRange: [0, 1], outputRange: [0.7, 0] }), transform: [{ scale: pulse.interpolate({ inputRange: [0, 1], outputRange: [1, 1.6] }) }] }
          ]}
        />
      )}
      <CpFrame tone={listening ? 'solid' : 'active'} cut={9} style={styles.roundBtn}>
        <MicIcon color={listening ? '#140808' : cp.red} />
      </CpFrame>
    </Pressable>
  )
}

/** Icons sit in a View: on the web a bare svg would be painted under the frame's absolute background */
function MicIcon({ color }: { color: string }): React.JSX.Element {
  return (
    <View>
      <Svg width={22} height={22} viewBox="0 0 24 24">
        <Rect x={9} y={3} width={6} height={11} rx={3} fill={color} />
        <Path d="M5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21M8.5 21h7" stroke={color} strokeWidth={2} fill="none" strokeLinecap="square" />
      </Svg>
    </View>
  )
}

function SendIcon(): React.JSX.Element {
  return (
    <View>
      <Svg width={20} height={20} viewBox="0 0 24 24">
        <Path d="M3 4l18 8-18 8 3-8-3-8zM6 12h8" stroke="#140808" strokeWidth={2.2} fill="none" strokeLinejoin="miter" />
      </Svg>
    </View>
  )
}

/** Same line style as the gear */
function BrainIcon(): React.JSX.Element {
  return (
    <Svg width={22} height={22} viewBox="0 0 24 24">
      <Path d="M9 4a3 3 0 0 0-3 3 3 3 0 0 0-2 5 3 3 0 0 0 2 5 3 3 0 0 0 3 3 3 3 0 0 0 3-2V6a3 3 0 0 0-3-2z" stroke={cp.red} strokeWidth={1.5} fill="none" />
      <Path d="M15 4a3 3 0 0 1 3 3 3 3 0 0 1 2 5 3 3 0 0 1-2 5 3 3 0 0 1-3 3 3 3 0 0 1-3-2V6a3 3 0 0 1 3-2z" stroke={cp.red} strokeWidth={1.5} fill="none" />
    </Svg>
  )
}

function GearIcon(): React.JSX.Element {
  return (
    <Svg width={22} height={22} viewBox="0 0 24 24">
      <Path
        d="M12 2.5l2 2.2 2.9-.6.9 2.8 2.8.9-.6 2.9 2.2 2-2.2 2 .6 2.9-2.8.9-.9 2.8-2.9-.6-2 2.2-2-2.2-2.9.6-.9-2.8-2.8-.9.6-2.9L1.8 12 4 10l-.6-2.9 2.8-.9.9-2.8 2.9.6z"
        stroke={cp.red}
        strokeWidth={1.5}
        fill="none"
      />
      <Circle cx={12} cy={12} r={3.2} stroke={cp.red} strokeWidth={1.5} fill="none" />
    </Svg>
  )
}

const styles = StyleSheet.create({
  barRight: { flexDirection: 'row', alignItems: 'center', gap: 14 },
  stage: { alignItems: 'center', paddingTop: 10, paddingHorizontal: 20, gap: 10 },
  bubble: { alignSelf: 'stretch', paddingVertical: 10, paddingLeft: 18, paddingRight: 14, gap: 4 },
  bubbleText: { fontFamily: fonts.ui, fontSize: 18, lineHeight: 23, color: cp.text },
  log: { flex: 1, marginTop: 6 },
  chat: { paddingHorizontal: 14, paddingVertical: 8, gap: 10 },
  row: { flexDirection: 'row' },
  rowHer: { justifyContent: 'flex-start', paddingRight: 44 },
  rowMe: { justifyContent: 'flex-end', paddingLeft: 44 },
  msg: { paddingVertical: 8, paddingHorizontal: 12, gap: 3, maxWidth: '100%' },
  msgImage: { width: '100%' },
  msgText: { fontFamily: fonts.ui, fontSize: 16, lineHeight: 21, color: cp.text },
  msgTextMe: { color: '#d7fbff' },
  tip: { fontFamily: fonts.mono, fontSize: 12, color: cp.redDim, letterSpacing: 0.6, textAlign: 'center', marginTop: 4 },
  logLine: { fontFamily: fonts.uiMedium, fontSize: 15, lineHeight: 19 },
  logMe: { color: cp.muted },
  logHer: { color: cp.redHi },
  logWho: { fontFamily: fonts.mono, fontSize: 12, color: cp.redDim },
  inputRow: { flexDirection: 'row', alignItems: 'center', gap: 10, paddingHorizontal: 20, paddingTop: 8, paddingBottom: 12 },
  roundBtn: { width: 52, height: 52, alignItems: 'center', justifyContent: 'center' },
  micRing: { position: 'absolute', left: 0, top: 0, width: 52, height: 52, borderWidth: 2, borderColor: cp.red },
})
