import React, { useMemo, useState } from 'react'
import { Platform, StyleSheet, Text, View } from 'react-native'
import { HELP_CATEGORIES, HELP_ITEMS, type HelpCategory } from '../help/capabilities'
import { askLater } from '../store/pendingPrompt'
import { useSettings } from '../store/settings'
import { useT } from '../i18n'
import { cp, fonts } from '../theme'
import { CpBody, CpButton, CpFrame, CpInput, CpLabel } from '../ui/Cp'

const ORDER: HelpCategory[] = ['talk', 'phone', 'floating', 'app']

const plain = (s: string): string =>
  s
    .toLowerCase()
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')

/** Everything she can do on the phone, from the help catalog */
export function HelpPanel({ onTry }: { onTry: () => void }): React.JSX.Element {
  const t = useT()
  const { settings } = useSettings()
  const lang = settings.lang
  const [query, setQuery] = useState('')

  const items = useMemo(() => {
    const q = plain(query.trim())
    return HELP_ITEMS.filter((item) => Platform.OS === 'android' || !item.android).filter((item) => {
      if (!q) return true
      const [title, how] = item.text[lang]
      return plain(`${title} ${how} ${item.say?.[lang] || ''}`).includes(q)
    })
  }, [query, lang])

  return (
    <View style={{ gap: 14 }}>
      <CpBody>{t('help_intro')}</CpBody>
      <CpInput value={query} onChangeText={setQuery} placeholder={t('help_search')} autoCorrect={false} />
      {items.length === 0 && <Text style={styles.none}>{t('help_none')}</Text>}
      {ORDER.map((cat) => {
        const inCat = items.filter((i) => i.category === cat)
        if (!inCat.length) return null
        return (
          <View key={cat} style={{ gap: 8 }}>
            <CpLabel style={{ color: cp.red }}>// {HELP_CATEGORIES[cat][lang]}</CpLabel>
            {inCat.map((item) => {
              const [title, how] = item.text[lang]
              const say = item.say?.[lang]
              const parts = how.split('{say}')
              return (
                <CpFrame key={item.id} tone="idle" style={styles.card}>
                  <Text style={styles.title}>{title}</Text>
                  <Text style={styles.how}>
                    {parts.map((part, i) => (
                      <Text key={i}>
                        {part}
                        {i < parts.length - 1 && <Text style={styles.say}>"{say}"</Text>}
                      </Text>
                    ))}
                  </Text>
                  {!!say && (
                    <CpButton
                      small
                      ghost
                      label={t('help_try')}
                      onPress={() => {
                        askLater(say)
                        onTry()
                      }}
                      style={{ alignSelf: 'flex-start', marginTop: 4 }}
                    />
                  )}
                </CpFrame>
              )
            })}
          </View>
        )
      })}
    </View>
  )
}

const styles = StyleSheet.create({
  card: { paddingVertical: 12, paddingHorizontal: 14, gap: 4 },
  title: { fontFamily: fonts.uiBold, fontSize: 16, letterSpacing: 0.8, color: cp.redHi, textTransform: 'uppercase' },
  how: { fontFamily: fonts.uiMedium, fontSize: 15, lineHeight: 20, color: cp.text },
  say: { fontFamily: fonts.ui, color: cp.cyan },
  none: { fontFamily: fonts.mono, fontSize: 12, color: cp.muted, textAlign: 'center', paddingVertical: 12 }
})
