import React, { useEffect, useState } from 'react'
import { Alert, ScrollView, StyleSheet, Text, View } from 'react-native'
import { useSettings } from '../store/settings'
import { useT } from '../i18n'
import { addFact, clearMemory, loadMemory, memoryNow, removeFact, subscribeMemory, type Fact } from '../brain/memory'
import { cp, fonts } from '../theme'
import { CpBody, CpButton, CpFrame, CpInput, CpLabel, CpOption, PageHead } from '../ui/Cp'
import { Screen } from '../ui/Screen'

/** Her brain: what she remembers, and how talkative she is */
export function BrainScreen({ onClose }: { onClose: () => void }): React.JSX.Element {
  const t = useT()
  const { settings, update } = useSettings()
  const [facts, setFacts] = useState<Fact[]>(memoryNow())
  const [draft, setDraft] = useState('')

  useEffect(() => {
    void loadMemory()
    setFacts(memoryNow())
    return subscribeMemory(() => setFacts([...memoryNow()]))
  }, [])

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
          <CpLabel style={{ color: cp.red }}>{`01 // ${t('brainTab_chat')}`}</CpLabel>
          <CpOption title={t('brainTab_quiet')} sub={t('brainTab_quietSub')} active={settings.chatter === 'quiet'} onPress={() => update({ chatter: 'quiet' })} />
          <CpOption title={t('brainTab_normal')} sub={t('brainTab_normalSub')} active={settings.chatter === 'normal'} onPress={() => update({ chatter: 'normal' })} />
          <CpOption title={t('brainTab_chatty')} sub={t('brainTab_chattySub')} active={settings.chatter === 'chatty'} onPress={() => update({ chatter: 'chatty' })} />
        </View>

        <View style={styles.section}>
          <CpLabel style={{ color: cp.red }}>{`02 // ${t('brainTab_mem')}`}</CpLabel>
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
          {[...facts].reverse().map((f) => (
            <CpFrame key={f.id} style={styles.fact}>
              <Text style={styles.factText}>{f.text}</Text>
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
  factText: { flex: 1, fontFamily: fonts.uiMedium, fontSize: 15, color: cp.text }
})
