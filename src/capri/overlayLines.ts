import type { OverlayLines } from '../../modules/capri-apps'
import { tr, type Lang } from '../i18n'
import { pooled } from '../brain/linePool'

/** The floating Capri's lines in the user's language (the native service only fills {app}, {name}, {min}) */
export function overlayLines(lang: Lang): OverlayLines {
  const list = (key: Parameters<typeof tr>[1]): string[] => tr(lang, key).split('|').map((l) => l.trim()).filter(Boolean)
  return {
    open: { scroll: list('ov_scroll'), video: list('ov_video'), chat: list('ov_chat'), music: list('ov_music'), game: list('ov_game'), other: list('ov_other') },
    long: list('ov_long'),
    idle: list('ov_idle'),
    hello: list('ov_hello'),
    channel: tr(lang, 'ov_channel'),
    notifTitle: tr(lang, 'ov_notifTitle'),
    notifText: tr(lang, 'ov_notifText'),
    hide: tr(lang, 'ov_hide'),
    sit: [...list('ov_sit'), ...pooled(lang, 'sit')],
    pet: [...list('ov_pet'), ...pooled(lang, 'pet')],
    scared: [...list('ov_scared'), ...pooled(lang, 'scared')],
    relief: [...list('ov_relief'), ...pooled(lang, 'relief')],
    drop: [...list('ov_drop'), ...pooled(lang, 'drop')],
    walkStop: tr(lang, 'ov_walkStop'),
    walkGo: tr(lang, 'ov_walkGo'),
    pout: tr(lang, 'ov_pout'),
    touchOn: tr(lang, 'ov_touchOn'),
    touchOff: tr(lang, 'ov_touchOff'),
    earsText: tr(lang, 'ov_earsText'),
    earsStop: tr(lang, 'ov_earsStop')
  }
}
