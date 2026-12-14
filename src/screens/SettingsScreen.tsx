import React, { useEffect, useState } from 'react'
import { LogsPanel } from './LogsPanel'
import { VoicePanel } from './VoicePanel'
import { DEFAULT_FISH_VOICE, getFishVoice } from '../voice/voice'
import { Alert, AppState, BackHandler, Platform, ScrollView, StyleSheet, Text, View } from 'react-native'
import AsyncStorage from '@react-native-async-storage/async-storage'
import { canDrawOverlays, getOverlaySize, hasUsageAccess, isTouchThrough, isWalk, setOverlaySize, setWalk, openOverlaySettings, openUsageSettings, overlaySupported, setTouchThrough, stopEars, stopOverlay } from '../../modules/capri-apps'
import { ExpoSpeechRecognitionModule } from 'expo-speech-recognition'
import { useSettings } from '../store/settings'
import { LANG_NAMES, LANGS as LANG_LIST, useT, type Lang } from '../i18n'
import { cp, fonts } from '../theme'
import { CpBody, CpButton, CpFrame, CpInput, CpLabel, CpOption, PageHead } from '../ui/Cp'
import { Screen } from '../ui/Screen'
import { BrainForm } from './BrainForm'
import { HelpPanel } from './HelpPanel'
import { SupportersPanel } from './SupportersPanel'

const appJson = require('../../app.json') as { expo: { version: string } }

type Sub = 'main' | 'brain' | 'help' | 'supporters' | 'logs' | 'voice'

const LANGS: { code: Lang; label: string }[] = LANG_LIST.map((code) => ({ code, label: LANG_NAMES[code] }))

export function SettingsScreen({ onClose, onReset }: { onClose: () => void; onReset: () => void }): React.JSX.Element {
  const t = useT()
  const { settings, update, reset } = useSettings()
  const [sub, setSub] = useState<Sub>('main')
  const [name, setName] = useState(settings.name)
  // The permissions are granted in Android's settings: read them again when the user comes back
  const [perms, setPerms] = useState({ overlay: canDrawOverlays(), usage: hasUsageAccess() })
  useEffect(() => {
    if (!overlaySupported) return
    const sub = AppState.addEventListener('change', (s) => s === 'active' && setPerms({ overlay: canDrawOverlays(), usage: hasUsageAccess() }))
    return () => sub.remove()
  }, [])

  const [through, setThrough] = useState(isTouchThrough())
  const touch = (on: boolean): void => {
    setTouchThrough(on)
    setThrough(on)
  }

  const [walks, setWalks] = useState(isWalk())
  const walk = (on: boolean): void => {
    setWalk(on)
    setWalks(on)
  }
  const [scale, setScale] = useState(getOverlaySize())
  const resize = (v: number): void => {
    setOverlaySize(v)
    setScale(v)
  }

  const wakeOn = async (): Promise<void> => {
    const permission = await ExpoSpeechRecognitionModule.requestPermissionsAsync()
    if (permission.granted) update({ wake: true })
  }

  /** Capri off: no floating Capri, no listening, the app closes */
  const closeCapri = (): void => {
    stopEars()
    stopOverlay()
    setTimeout(() => {
      if (Platform.OS === 'android') BackHandler.exitApp()
      else onClose()
    }, 400)
  }

  const saveName = (): void => {
    const clean = name.trim().slice(0, 40)
    if (clean && clean !== settings.name) update({ name: clean })
  }

  const confirmReset = (): void => {
    Alert.alert(t('set_reset'), '', [
      { text: t('cancel'), style: 'cancel' },
      {
        text: t('set_reset'),
        style: 'destructive',
        onPress: () => {
          void (async () => {
            await AsyncStorage.removeItem('capri.greeted')
            await reset()
            onReset()
          })()
        }
      }
    ])
  }

  const back = (): void => {
    if (sub !== 'main') setSub('main')
    else {
      saveName()
      onClose()
    }
  }

  const fish = getFishVoice()
  const brainLabel = settings.brain === 'cloud' ? `${t('brain_useCloud')} · ${settings.cloud.model}` : t('set_brainNone')

  return (
    <Screen tag={sub === 'main' ? 'settings' : sub} onBack={back}>
      <ScrollView key={sub} contentContainerStyle={styles.page} keyboardShouldPersistTaps="handled">
        {sub === 'help' && (
          <>
            <PageHead index={6} tag={t('set_help')} title={t('help_title')} />
            <HelpPanel onTry={onClose} />
          </>
        )}

        {sub === 'supporters' && (
          <>
            <PageHead index={7} tag="ko-fi" title={t('sup_title')} />
            <SupportersPanel />
          </>
        )}

        {sub === 'voice' && (
          <>
            <PageHead index={1} tag={t('set_voice')} title={t('voice_title')} />
            <VoicePanel onSaved={() => setSub('main')} />
          </>
        )}

        {sub === 'logs' && (
          <>
            <PageHead index={8} tag="logs" title={t('logs_title')} />
            <LogsPanel />
          </>
        )}

        {sub === 'brain' && (
          <>
            <PageHead index={3} tag={t('set_brain')} title={t('setup_brainTitle')} sub={t('setup_brainSub')} />
            <BrainForm onSaved={() => setSub('main')} />
          </>
        )}

        {sub === 'main' && (
          <>
            <PageHead index={0} tag="config" title={t('set_title')} />

            <Section label={`01 // ${t('set_profile')}`}>
              <CpLabel>{t('set_name')}</CpLabel>
              <CpInput value={name} onChangeText={setName} onEndEditing={saveName} onSubmitEditing={saveName} returnKeyType="done" />
              <CpLabel style={{ marginTop: 6 }}>{t('set_lang')}</CpLabel>
              <View style={[styles.row, { flexWrap: 'wrap' }]}>
                {LANGS.map((l) => (
                  <View key={l.code} style={{ width: '48.5%' }}>
                    <CpOption title={l.label} active={settings.lang === l.code} onPress={() => update({ lang: l.code })} />
                  </View>
                ))}
              </View>
              <CpLabel style={{ marginTop: 6 }}>{t('set_voice')}</CpLabel>
              <View style={styles.row}>
                <View style={{ flex: 1 }}>
                  <CpOption title={t('set_voiceOn')} active={settings.voice} onPress={() => update({ voice: true })} />
                </View>
                <View style={{ flex: 1 }}>
                  <CpOption title={t('set_voiceOff')} active={!settings.voice} onPress={() => update({ voice: false })} />
                </View>
              </View>
              {settings.voice && (
                <CpOption
                  title={fish?.apiKey && fish.use ? `${t('voice_fish')}${fish.referenceId && fish.referenceId !== DEFAULT_FISH_VOICE ? '' : ' · Capri'}` : t('voice_edge')}
                  sub={t('voice_rowSub')}
                  onPress={() => setSub('voice')}
                  right={<Text style={styles.chev}>{'>'}</Text>}
                />
              )}
            </Section>

            {overlaySupported && (
              <Section label={`02 // ${t('set_overlay')}`}>
                <CpBody>{t('set_overlaySub')}</CpBody>
                <View style={styles.row}>
                  <View style={{ flex: 1 }}>
                    <CpOption
                      title={t('set_overlayOn')}
                      active={settings.overlay}
                      onPress={() => {
                        update({ overlay: true })
                        if (!perms.overlay) openOverlaySettings()
                      }}
                    />
                  </View>
                  <View style={{ flex: 1 }}>
                    <CpOption title={t('set_overlayOff')} active={!settings.overlay} onPress={() => update({ overlay: false })} />
                  </View>
                </View>
                <PermRow label={t('set_permOverlay')} granted={perms.overlay} onGrant={openOverlaySettings} grantedText={t('set_permGranted')} grantText={t('set_permGrant')} />
                <PermRow label={t('set_permUsage')} granted={perms.usage} onGrant={openUsageSettings} grantedText={t('set_permGranted')} grantText={t('set_permGrant')} />
                <Text style={styles.note}>{t('set_overlayNote')}</Text>
                <CpLabel style={{ marginTop: 6 }}>{t('set_touch')}</CpLabel>
                <View style={styles.row}>
                  <View style={{ flex: 1 }}>
                    <CpOption title={t('set_touchNormal')} active={!through} onPress={() => touch(false)} />
                  </View>
                  <View style={{ flex: 1 }}>
                    <CpOption title={t('set_touchThrough')} active={through} onPress={() => touch(true)} />
                  </View>
                </View>
                <CpLabel style={{ marginTop: 6 }}>{t('set_walk')}</CpLabel>
                <View style={styles.row}>
                  <View style={{ flex: 1 }}>
                    <CpOption title={t('set_walkOn')} active={walks} onPress={() => walk(true)} />
                  </View>
                  <View style={{ flex: 1 }}>
                    <CpOption title={t('set_walkOff')} active={!walks} onPress={() => walk(false)} />
                  </View>
                </View>
                <CpLabel style={{ marginTop: 6 }}>{t('set_size')}</CpLabel>
                <View style={styles.row}>
                  {([['XS', 0.7], ['S', 0.85], ['M', 1], ['L', 1.25], ['XL', 1.5]] as const).map(([label, v]) => (
                    <View key={label} style={{ flex: 1 }}>
                      <CpOption title={label} active={Math.abs(scale - v) < 0.01} onPress={() => resize(v)} />
                    </View>
                  ))}
                </View>
                <Text style={styles.note}>{t('set_sizeNote')}</Text>
                <CpLabel style={{ marginTop: 6 }}>{t('set_wake')}</CpLabel>
                <CpBody>{t('set_wakeSub')}</CpBody>
                <View style={styles.row}>
                  <View style={{ flex: 1 }}>
                    <CpOption title={t('set_wakeOn')} active={settings.wake} onPress={() => void wakeOn()} />
                  </View>
                  <View style={{ flex: 1 }}>
                    <CpOption title={t('set_wakeOff')} active={!settings.wake} onPress={() => update({ wake: false })} />
                  </View>
                </View>
              </Section>
            )}

            <Section label={`${overlaySupported ? '03' : '02'} // ${t('set_brain')}`}>
              <CpOption title={brainLabel} sub={t('setup_brainSub')} onPress={() => setSub('brain')} right={<Text style={styles.chev}>{'>'}</Text>} />
            </Section>

            <Section label={`${overlaySupported ? '04' : '03'} // ${t('set_help')}`}>
              <CpOption title={t('help_title')} sub={t('help_intro')} onPress={() => setSub('help')} right={<Text style={styles.chev}>{'>'}</Text>} />
              <CpOption title={t('set_supporters')} sub={t('sup_intro')} onPress={() => setSub('supporters')} right={<Text style={styles.chev}>{'>'}</Text>} />
              <CpOption title={t('logs_title')} sub={t('logs_sub')} onPress={() => setSub('logs')} right={<Text style={styles.chev}>{'>'}</Text>} />
            </Section>

            <Section label={`${overlaySupported ? '05' : '04'} // ${t('set_about')}`}>
              <CpBody>{t('set_aboutText', { version: appJson.expo.version })}</CpBody>
              <CpButton small ghost label={t('set_reset')} onPress={confirmReset} style={{ marginTop: 8 }} />
            </Section>

            <Section label={`// ${t('set_close')}`}>
              <CpBody>{t('set_closeSub')}</CpBody>
              <CpButton label={t('set_close')} onPress={closeCapri} />
            </Section>
          </>
        )}
      </ScrollView>
    </Screen>
  )
}

function PermRow({ label, granted, onGrant, grantedText, grantText }: { label: string; granted: boolean; onGrant: () => void; grantedText: string; grantText: string }): React.JSX.Element {
  return (
    <CpFrame tone={granted ? 'idle' : 'warn'} style={styles.perm}>
      <Text style={styles.permLabel}>{label}</Text>
      {granted ? <Text style={styles.permOk}>{grantedText}</Text> : <CpButton small label={grantText} onPress={onGrant} />}
    </CpFrame>
  )
}

function Section({ label, children }: { label: string; children: React.ReactNode }): React.JSX.Element {
  return (
    <View style={styles.section}>
      <CpLabel style={{ color: cp.red }}>{label}</CpLabel>
      <View style={{ gap: 8 }}>{children}</View>
    </View>
  )
}

const styles = StyleSheet.create({
  page: { padding: 24, paddingTop: 28, paddingBottom: 48 },
  section: { gap: 12, marginBottom: 28 },
  row: { flexDirection: 'row', gap: 8 },
  status: { paddingVertical: 12, paddingLeft: 18, paddingRight: 14, gap: 2 },
  statusTitle: { fontFamily: fonts.uiBold, fontSize: 17, letterSpacing: 1, textTransform: 'uppercase' },
  statusSub: { fontFamily: fonts.mono, fontSize: 11, letterSpacing: 1.6 },
  chev: { fontFamily: fonts.mono, color: cp.red, fontSize: 16 },
  perm: { flexDirection: 'row', alignItems: 'center', gap: 10, paddingVertical: 10, paddingHorizontal: 14 },
  permLabel: { flex: 1, fontFamily: fonts.uiMedium, fontSize: 15, color: cp.text },
  permOk: { fontFamily: fonts.mono, fontSize: 11, letterSpacing: 1.4, color: cp.cyan },
  note: { fontFamily: fonts.uiMedium, fontSize: 13, color: cp.muted, lineHeight: 17 }
})
