import React, { useEffect, useState } from 'react'
import { Alert, ScrollView, StyleSheet, Text, View } from 'react-native'
import { eyesPaused, eyesRunning, hasUsageAccess, onEyesState, openUsageSettings, requestCapture, stopEyes } from '../../modules/capri-apps'
import { looksToday, subscribeLooks } from '../brain/vision'
import { useSettings } from '../store/settings'
import { useT } from '../i18n'
import { addFact, clearMemory, loadMemory, memoryNow, MEMORY_MAX, removeFact, subscribeMemory, type Fact } from '../brain/memory'
import { cp, fonts } from '../theme'
import { CpBody, CpButton, CpFrame, CpInput, CpLabel, CpOption, PageHead } from '../ui/Cp'
import { Screen } from '../ui/Screen'

/** Her brain: what she remembers, and how talkative she is */
const SOURCE = {
  told: 'brainTab_srcTold',
  learned: 'brainTab_srcLearned',
  seen: 'brainTab_srcSeen',
  added: 'brainTab_srcAdded',
  old: 'brainTab_srcOld'
} as const

const when = (at: number): string => {
  const d = new Date(at)
  const p = (n: number): string => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

export function BrainScreen({ onClose }: { onClose: () => void }): React.JSX.Element {
  const t = useT()
  const { settings, update } = useSettings()
  const [facts, setFacts] = useState<Fact[]>(memoryNow())
  const [draft, setDraft] = useState('')
  const [eyes, setEyes] = useState({ running: eyesRunning(), paused: eyesPaused() })
  const [looks, setLooks] = useState(looksToday())
  const [skipDraft, setSkipDraft] = useState('')
  const [usage, setUsage] = useState(hasUsageAccess())

  useEffect(() => {
    void loadMemory()
    setFacts(memoryNow())
    const offMem = subscribeMemory(() => setFacts([...memoryNow()]))
    const offEyes = onEyesState((e) => setEyes(e))
    const offLooks = subscribeLooks(() => setLooks(looksToday()))
    const timer = setInterval(() => setUsage(hasUsageAccess()), 2000)
    return () => {
      offMem()
      offEyes()
      offLooks()
      clearInterval(timer)
    }
  }, [])

  const startEyes = async (): Promise<void> => {
    const ok = await requestCapture(t('vis_notifTitle'), t('vis_notifText'), t('vis_pause'), t('vis_stopNotif'))
    setEyes({ running: ok || eyesRunning(), paused: false })
    if (!ok && !eyesRunning()) Alert.alert(t('vis_denied'))
  }

  const addSkip = (): void => {
    const word = skipDraft.trim().toLowerCase()
    if (word.length < 3 || settings.eyesSkip.includes(word)) return
    update({ eyesSkip: [...settings.eyesSkip, word] })
    setSkipDraft('')
  }

  const add = (): void => {
    if (addFact(draft)) setDraft('')
  }

  const confirmClear = (): void => {
    Alert.alert(t('brainTab_clear'), t('brainTab_clearAsk'), [
      { text: t('cancel'), style: 'cancel' },
      { text: t('brainTab_clear'), style: 'destructive', onPress: clearMemory }
    ])
  }

  return (
    <Screen tag="brain" onBack={onClose}>
      <ScrollView contentContainerStyle={styles.page} keyboardShouldPersistTaps="handled">
        <PageHead index={0} tag="brain" title={t('brainTab_title')} sub={t('brainTab_sub')} />

        <View style={styles.section}>
          <CpLabel style={{ color: cp.red }}>{`01 // ${t("brainTab_chat")}`}</CpLabel>
          <CpOption title={t('brainTab_quiet')} sub={t('brainTab_quietSub')} active={settings.chatter === 'quiet'} onPress={() => update({ chatter: 'quiet' })} />
          <CpOption title={t('brainTab_normal')} sub={t('brainTab_normalSub')} active={settings.chatter === 'normal'} onPress={() => update({ chatter: 'normal' })} />
          <CpOption title={t('brainTab_chatty')} sub={t('brainTab_chattySub')} active={settings.chatter === 'chatty'} onPress={() => update({ chatter: 'chatty' })} />
        </View>

        <View style={styles.section}>
          <CpLabel style={{ color: cp.red }}>{t('vis_sec')}</CpLabel>
          <CpBody style={styles.note}>{t('vis_sub')}</CpBody>
          <CpFrame tone={eyes.running ? 'active' : 'idle'} style={styles.fact}>
            <Text style={styles.factText}>{eyes.running ? (eyes.paused ? t('vis_paused') : t('vis_on')) : t('vis_off')}</Text>
            {eyes.running ? <CpButton small ghost label={t('vis_stop')} onPress={stopEyes} /> : <CpButton small label={t('vis_start')} onPress={() => void startEyes()} />}
          </CpFrame>
          {!usage && (
            <CpFrame tone="warn" style={styles.fact}>
              <Text style={styles.factText}>{t('vis_usage')}</Text>
              <CpButton small label={t('vis_usageBtn')} onPress={openUsageSettings} />
            </CpFrame>
          )}
          <CpLabel>{t('vis_mode')}</CpLabel>
          <CpOption title={t('vis_ask')} sub={t('vis_askSub')} active={settings.vision === 'ask'} onPress={() => update({ vision: 'ask' })} />
          <CpOption title={t('vis_watch')} sub={t('vis_watchSub')} active={settings.vision === 'watch'} onPress={() => update({ vision: 'watch' })} />
          {settings.vision === 'watch' && (
            <>
              <CpLabel>{t('vis_every')}</CpLabel>
              <View style={styles.row}>
                {([3, 5, 10] as const).map((n) => (
                  <View key={n} style={{ flex: 1 }}>
                    <CpOption title={t('vis_secs', { n })} active={settings.watchEvery === n} onPress={() => update({ watchEvery: n })} />
                  </View>
                ))}
              </View>
              <CpBody style={styles.note}>{t('vis_looks', { n: looks, cap: settings.lookCap })}</CpBody>
            </>
          )}
          <CpLabel>{t('vis_skip')}</CpLabel>
          <CpBody style={styles.note}>{t('vis_skipNote')}</CpBody>
          <CpInput value={skipDraft} onChangeText={setSkipDraft} onSubmitEditing={addSkip} placeholder={t('vis_skipPh')} autoCapitalize="none" returnKeyType="done" />
          <CpButton small label={t('vis_skipAdd')} onPress={addSkip} disabled={skipDraft.trim().length < 3} />
          {settings.eyesSkip.map((w) => (
            <CpFrame key={w} style={styles.fact}>
              <Text style={styles.factText}>{w}</Text>
              <CpButton small ghost label={t('brainTab_forget')} onPress={() => update({ eyesSkip: settings.eyesSkip.filter((x) => x !== w) })} />
            </CpFrame>
          ))}
          <CpBody style={styles.note}>{t('vis_note')}</CpBody>
        </View>

        <View style={styles.section}>
          <CpLabel style={{ color: cp.red }}>{`03 // ${t("brainTab_mem")}`}</CpLabel>
          <View style={styles.row}>
            <View style={{ flex: 1 }}>
              <CpOption title={t('brainTab_memOn')} active={settings.memory} onPress={() => update({ memory: true })} />
            </View>
            <View style={{ flex: 1 }}>
              <CpOption title={t('brainTab_memOff')} active={!settings.memory} onPress={() => update({ memory: false })} />
            </View>
          </View>
          <CpBody style={styles.note}>{t('brainTab_memNote')}</CpBody>
          <CpInput value={draft} onChangeText={setDraft} onSubmitEditing={add} placeholder={t('brainTab_addPh')} returnKeyType="done" />
          <CpButton small label={t('brainTab_add')} onPress={add} disabled={draft.trim().length < 3} />
          {facts.length === 0 && <CpBody style={styles.note}>{t('brainTab_empty')}</CpBody>}
          {facts.length > 0 && (
            <CpBody style={styles.note}>
              {t('brainTab_count').replace('{n}', String(facts.length)).replace('{max}', String(MEMORY_MAX))}
              {' · '}
              {t('brainTab_last').replace('{when}', when(facts[facts.length - 1].at))}
            </CpBody>
          )}
          {[...facts].reverse().map((f) => (
            <CpFrame key={f.id} style={styles.fact}>
              <View style={{ flex: 1 }}>
                <Text style={styles.factText}>{f.text}</Text>
                <Text style={styles.factMeta}>{`${t(SOURCE[f.src ?? 'old'])} · ${when(f.at)}`}</Text>
              </View>
              <CpButton small ghost label={t('brainTab_forget')} onPress={() => removeFact(f.id)} />
            </CpFrame>
          ))}
          {facts.length > 0 && <CpButton small ghost label={t('brainTab_clear')} onPress={confirmClear} />}
        </View>
      </ScrollView>
    </Screen>
  )
}

const styles = StyleSheet.create({
  page: { padding: 24, paddingTop: 28, paddingBottom: 48 },
  section: { gap: 10, marginBottom: 28 },
  row: { flexDirection: 'row', gap: 8 },
  note: { fontFamily: fonts.uiMedium, fontSize: 13, color: cp.muted, lineHeight: 17 },
  fact: { flexDirection: 'row', alignItems: 'center', gap: 10, paddingVertical: 10, paddingHorizontal: 14 },
  factText: { fontFamily: fonts.uiMedium, fontSize: 15, color: cp.text },
  factMeta: { fontFamily: fonts.uiMedium, fontSize: 11, color: cp.muted, marginTop: 2 }
})
