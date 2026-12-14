import React, { forwardRef, useCallback, useEffect, useImperativeHandle, useRef, useState } from 'react'
import { Pressable, StyleSheet, View } from 'react-native'
import { Image } from 'expo-image'

/**
 * Capri on the chat bar, from the first port's own clips (strips cut into animated frames, same frames and rates):
 * she sits on the bar, lies down when nothing happens for a while and sleeps later, and a poke or a message wakes her.
 * Where she sits comes from its capri.js: hip on the ledge (SitX .30, SitY .79), lying hip .582, her fits in the square.
 */
const CLIPS = {
  perch_loop: { src: require('../../assets/capri/seat/perch_loop.webp'), fit: 'perch', ms: 6000 },
  perch_talk: { src: require('../../assets/capri/seat/perch_talk.webp'), fit: 'perch', ms: 2000 },
  perch_poke: { src: require('../../assets/capri/seat/perch_poke.webp'), fit: 'perch', ms: 800 },
  perch_glitch: { src: require('../../assets/capri/seat/perch_glitch.webp'), fit: 'perch', ms: 667 },
  lie_loop: { src: require('../../assets/capri/seat/lie_loop.webp'), fit: 'lie', ms: 6000 },
  lie_talk: { src: require('../../assets/capri/seat/lie_talk.webp'), fit: 'lie', ms: 2000 },
  lie_sleep: { src: require('../../assets/capri/seat/lie_sleep.webp'), fit: 'lie', ms: 2000 },
  lie_glitch: { src: require('../../assets/capri/seat/lie_glitch.webp'), fit: 'wide', ms: 667 }
} as const
type Clip = keyof typeof CLIPS

// Where each clip sits in her square (app.css .sprite[data-fit]), as shares of her size
const FIT = {
  perch: { left: 0.0573, top: 0.09375, w: 0.75, h: 1 },
  lie: { left: 0.08828, top: 0.47488, w: 0.82344, h: 0.55339 },
  wide: { left: 0.01302, top: 0.47488, w: 0.97396, h: 0.55339 }
}

const SIT_X = 0.3
const SIT_Y = 0.79
const LIE_X = 0.5 + (0.806 - 0.5) * 0.85
const LIE_BACK = 0.672
const PERCH_HIP = 0.302
const LIE_HIP = 0.582
const LIE_AFTER = 25_000
const SLEEP_AFTER = 85_000

export interface SeatedHandle {
  /** Something happened: she wakes if she was resting */
  nudge: () => void
}

interface Props {
  size: number
  /** Left end of the bar she sits on, and its top edge */
  barLeft: number
  ledgeY: number
  talking: boolean
  /** She was told to sleep */
  sleepy: boolean
}

export const SeatedCapri = forwardRef<SeatedHandle, Props>(function SeatedCapri({ size: s, barLeft, ledgeY, talking, sleepy }, ref) {
  const [pose, setPose] = useState<'perch' | 'lie'>('perch')
  const [asleep, setAsleep] = useState(false)
  const [moving, setMoving] = useState<Clip | null>(null)
  const last = useRef(Date.now())
  const poseRef = useRef(pose)
  poseRef.current = pose
  const movingRef = useRef(moving)
  movingRef.current = moving
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null)

  const play = useCallback((clip: Clip, then: () => void) => {
    setMoving(clip)
    if (timer.current) clearTimeout(timer.current)
    timer.current = setTimeout(() => {
      timer.current = null
      setMoving(null)
      then()
    }, CLIPS[clip].ms)
  }, [])

  const lieDown = useCallback(() => {
    if (poseRef.current !== 'perch' || movingRef.current) return
    play('perch_glitch', () => setPose('lie'))
  }, [play])

  const sitUp = useCallback(() => {
    setAsleep(false)
    if (poseRef.current !== 'lie' || movingRef.current) return
    play('lie_glitch', () => setPose('perch'))
  }, [play])

  const nudge = useCallback(() => {
    last.current = Date.now()
    if (poseRef.current === 'lie') sitUp()
    else setAsleep(false)
  }, [sitUp])
  useImperativeHandle(ref, () => ({ nudge }), [nudge])

  // After a while with nothing going on she lies down, and later she sleeps
  useEffect(() => {
    const id = setInterval(() => {
      if (movingRef.current || talking) return
      const idle = Date.now() - last.current
      if (poseRef.current === 'perch' && idle > LIE_AFTER) lieDown()
      else if (poseRef.current === 'lie' && idle > SLEEP_AFTER) setAsleep(true)
    }, 1000)
    return () => clearInterval(id)
  }, [talking, lieDown])

  // She was told to sleep
  useEffect(() => {
    if (!sleepy) return
    if (poseRef.current === 'perch') lieDown()
    setAsleep(true)
  }, [sleepy, lieDown])

  // Talking wakes her
  useEffect(() => {
    if (talking) nudge()
  }, [talking, nudge])

  useEffect(() => () => {
    if (timer.current) clearTimeout(timer.current)
  }, [])

  const poke = (): void => {
    last.current = Date.now()
    if (poseRef.current === 'lie') sitUp()
    else if (!movingRef.current) play('perch_poke', () => undefined)
  }

  const clip: Clip =
    moving ?? (pose === 'lie' ? (talking ? 'lie_talk' : asleep ? 'lie_sleep' : 'lie_loop') : talking ? 'perch_talk' : 'perch_loop')
  const fit = FIT[CLIPS[clip].fit]

  // Her square: hip on the bar's top edge (capri.js seatedAt)
  const dockLeft = barLeft
  let left: number
  if (pose === 'lie') {
    const hip = Math.max(dockLeft + LIE_HIP * s - 4, LIE_BACK * s + 1)
    left = hip - LIE_X * s
  } else {
    left = dockLeft + PERCH_HIP * s - SIT_X * s
  }
  const top = ledgeY - SIT_Y * s

  if (ledgeY <= 0) return <View />
  return (
    // Her legs hang past the bar's edge: only what is above it shows
    <View pointerEvents="box-none" style={[styles.clip, { height: ledgeY }]}>
      <Pressable
        onPress={poke}
        style={{ position: 'absolute', left: left + fit.left * s, top: top + fit.top * s, width: fit.w * s, height: fit.h * s }}
      >
        <Image source={CLIPS[clip].src} style={StyleSheet.absoluteFill} contentFit="fill" transition={0} />
      </Pressable>
    </View>
  )
})

const styles = StyleSheet.create({
  clip: { position: 'absolute', left: 0, right: 0, top: 0, overflow: 'hidden' }
})
