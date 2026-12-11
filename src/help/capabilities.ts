/**
 * Everything Capri can do on the phone, for the Help screen: a title, how to ask for it ({say} is the
 * example phrase) and the example itself, in each of her languages. Like Capri Desktop's catalog
 * (src/shared/capabilities.ts there), with the phone's own features.
 */
import type { Lang } from '../langs'

export type HelpCategory = 'talk' | 'phone' | 'floating' | 'app'

export interface HelpItem {
  id: string
  category: HelpCategory
  /** Android only */
  android?: boolean
  /** The example phrase per language (none: it's a setting, not something you say) */
  say?: Record<Lang, string>
  /** [title, how to use it] per language */
  text: Record<Lang, [string, string]>
}

export const HELP_CATEGORIES: Record<HelpCategory, Record<Lang, string>> = {
  talk: { en: 'Talking', es: 'Hablar', pt: 'Conversar', fr: 'Parler', de: 'Sprechen', it: 'Parlare', ja: '会話', ko: '대화', ru: 'Разговор', zh: '对话' },
  phone: { en: 'Your phone', es: 'Tu celu', pt: 'Seu celular', fr: 'Ton téléphone', de: 'Dein Handy', it: 'Il tuo telefono', ja: 'スマホ', ko: '휴대폰', ru: 'Телефон', zh: '你的手机' },
  floating: { en: 'Floating Capri', es: 'Capri flotante', pt: 'Capri flutuante', fr: 'Capri flottante', de: 'Schwebende Capri', it: 'Capri fluttuante', ja: 'フローティング', ko: '떠다니는 Capri', ru: 'Парящая Capri', zh: '悬浮 Capri' },
  app: { en: 'The app', es: 'La app', pt: 'O app', fr: "L'appli", de: 'Die App', it: "L'app", ja: 'アプリ', ko: '앱', ru: 'Приложение', zh: '应用' }
}

export const HELP_ITEMS: HelpItem[] = [
  {
    id: 'chat',
    category: 'talk',
    say: { en: 'how are you?', es: '¿cómo estás?', pt: 'como você está?', fr: 'ça va ?', de: 'wie geht’s dir?', it: 'come stai?', ja: '元気？', ko: '잘 지내?', ru: 'как дела?', zh: '你好吗？' },
    text: {
      en: ['Talk to me', 'Type or hold the mic and say {say}. Talk in any language: I answer in the one you use.'],
      es: ['Hablarme', 'Escribime o mantené el micrófono y decime {say}. Hablame en cualquier idioma: te contesto en el que uses.'],
      pt: ['Falar comigo', 'Escreva ou segure o microfone e diga {say}. Fale em qualquer idioma: eu respondo no mesmo.'],
      fr: ['Me parler', 'Écris ou maintiens le micro et dis {say}. Parle dans n’importe quelle langue : je réponds dans la tienne.'],
      de: ['Mit mir reden', 'Schreib oder halt das Mikro und sag {say}. Sprich in jeder Sprache: Ich antworte in deiner.'],
      it: ['Parlami', 'Scrivi o tieni premuto il microfono e dimmi {say}. Parla in qualsiasi lingua: rispondo nella tua.'],
      ja: ['話しかける', '文字を打つか、マイクを長押しして{say}と言ってね。どの言語でもOK、同じ言語で答えるよ。'],
      ko: ['말 걸기', '입력하거나 마이크를 길게 누르고 {say}라고 말해 봐. 어떤 언어든 돼, 같은 언어로 대답할게.'],
      ru: ['Поговорить', 'Напиши или удерживай микрофон и скажи {say}. Говори на любом языке: я отвечу на твоём.'],
      zh: ['和我聊天', '打字或按住麦克风说{say}。用任何语言都行，我会用同样的语言回答。']
    }
  },
  {
    id: 'open-app',
    category: 'phone',
    say: { en: 'open WhatsApp', es: 'abrí WhatsApp', pt: 'abre o WhatsApp', fr: 'ouvre WhatsApp', de: 'öffne WhatsApp', it: 'apri WhatsApp', ja: 'WhatsAppを開いて', ko: 'WhatsApp 열어', ru: 'открой WhatsApp', zh: '打开 WhatsApp' },
    text: {
      en: ['Open apps', 'Say {say} with any app you have installed. If it isn’t there, I open it on the web.'],
      es: ['Abrir apps', 'Decime {say} con cualquier app que tengas. Si no está instalada, te la abro en la web.'],
      pt: ['Abrir apps', 'Diga {say} com qualquer app instalado. Se não estiver, abro na web.'],
      fr: ['Ouvrir des applis', 'Dis {say} avec n’importe quelle appli installée. Si elle n’y est pas, je l’ouvre sur le web.'],
      de: ['Apps öffnen', 'Sag {say} mit jeder installierten App. Ist sie nicht da, öffne ich sie im Web.'],
      it: ['Aprire app', 'Dimmi {say} con qualsiasi app installata. Se non c’è, la apro sul web.'],
      ja: ['アプリを開く', '入っているアプリなら{say}みたいに言ってね。なければWebで開くよ。'],
      ko: ['앱 열기', '설치된 앱이면 {say}처럼 말해 줘. 없으면 웹으로 열게.'],
      ru: ['Открыть приложение', 'Скажи {say} с любым установленным приложением. Если его нет, открою в браузере.'],
      zh: ['打开应用', '对任何已安装的应用说{say}。没有的话我会在网页上打开。']
    }
  },
  {
    id: 'music',
    category: 'phone',
    say: { en: 'play some synthwave', es: 'poné algo de synthwave', pt: 'toca um synthwave', fr: 'mets de la synthwave', de: 'spiel etwas Synthwave', it: 'metti un po’ di synthwave', ja: 'シンセウェーブをかけて', ko: '신스웨이브 틀어 줘', ru: 'включи синтвейв', zh: '放点合成波' },
    text: {
      en: ['Music', 'Say {say}, or name a song or artist. Add "on Spotify" or "on YouTube" to pick where.'],
      es: ['Música', 'Decime {say}, o un tema o artista. Agregá "en Spotify" o "en YouTube" para elegir dónde.'],
      pt: ['Música', 'Diga {say}, ou uma música ou artista. Acrescente "no Spotify" ou "no YouTube" para escolher onde.'],
      fr: ['Musique', 'Dis {say}, ou un titre ou un artiste. Ajoute « sur Spotify » ou « sur YouTube » pour choisir où.'],
      de: ['Musik', 'Sag {say} oder nenn einen Song oder Künstler. Mit „auf Spotify“ oder „auf YouTube“ wählst du, wo.'],
      it: ['Musica', 'Dimmi {say}, o una canzone o un artista. Aggiungi "su Spotify" o "su YouTube" per scegliere dove.'],
      ja: ['音楽', '{say}と言うか、曲名やアーティスト名を言ってね。「Spotifyで」「YouTubeで」で場所も選べるよ。'],
      ko: ['음악', '{say}라고 하거나 노래나 가수 이름을 말해 줘. "Spotify에서", "YouTube에서"로 어디서 틀지 고를 수 있어.'],
      ru: ['Музыка', 'Скажи {say} или назови песню или исполнителя. Добавь «в Spotify» или «на YouTube», чтобы выбрать где.'],
      zh: ['音乐', '说{say}，或者说歌名、歌手。加上“在 Spotify 上”或“在 YouTube 上”来选平台。']
    }
  },
  {
    id: 'timer',
    category: 'phone',
    android: true,
    say: { en: 'timer for 10 minutes', es: 'timer de 10 minutos', pt: 'timer de 10 minutos', fr: 'minuteur de 10 minutes', de: 'Timer für 10 Minuten', it: 'timer di 10 minuti', ja: '10分のタイマー', ko: '10분 타이머', ru: 'таймер на 10 минут', zh: '定时10分钟' },
    text: {
      en: ['Timers and alarms', 'Say {say} or "set an alarm for 7:30". They go to your clock app.'],
      es: ['Timers y alarmas', 'Decime {say} o "poneme una alarma a las 7:30". Quedan en la app del reloj.'],
      pt: ['Timers e alarmes', 'Diga {say} ou "alarme às 7:30". Ficam no app do relógio.'],
      fr: ['Minuteurs et alarmes', 'Dis {say} ou « alarme à 7 h 30 ». Ils vont dans l’appli Horloge.'],
      de: ['Timer und Wecker', 'Sag {say} oder „Wecker um 7:30“. Sie landen in der Uhr-App.'],
      it: ['Timer e sveglie', 'Dimmi {say} o "sveglia alle 7:30". Finiscono nell’app Orologio.'],
      ja: ['タイマーとアラーム', '{say}や「7時30分にアラーム」と言ってね。時計アプリに入るよ。'],
      ko: ['타이머와 알람', '{say}나 "7시 30분에 알람"이라고 말해 줘. 시계 앱에 들어가.'],
      ru: ['Таймеры и будильники', 'Скажи {say} или «будильник на 7:30». Они попадут в приложение Часы.'],
      zh: ['定时器和闹钟', '说{say}或“7点30分的闹钟”。会设在时钟应用里。']
    }
  },
  {
    id: 'search',
    category: 'phone',
    say: { en: 'search how to make pizza', es: 'buscá cómo hacer pizza', pt: 'pesquisa como fazer pizza', fr: 'cherche comment faire une pizza', de: 'such wie man Pizza macht', it: 'cerca come fare la pizza', ja: 'ピザの作り方を検索して', ko: '피자 만드는 법 검색해 줘', ru: 'найди как сделать пиццу', zh: '搜索怎么做披萨' },
    text: {
      en: ['Search, maps and calls', 'Say {say}, "take me to the airport" or "call" and a number.'],
      es: ['Buscar, mapas y llamadas', 'Decime {say}, "llevame al aeropuerto" o "llamá" y un número.'],
      pt: ['Busca, mapas e ligações', 'Diga {say}, "me leva ao aeroporto" ou "liga" e um número.'],
      fr: ['Recherche, cartes et appels', 'Dis {say}, « emmène-moi à l’aéroport » ou « appelle » et un numéro.'],
      de: ['Suche, Karten und Anrufe', 'Sag {say}, „bring mich zum Flughafen“ oder „ruf an“ und eine Nummer.'],
      it: ['Ricerca, mappe e chiamate', 'Dimmi {say}, "portami all’aeroporto" o "chiama" e un numero.'],
      ja: ['検索・地図・電話', '{say}、「空港まで案内して」、または「電話して」と番号を言ってね。'],
      ko: ['검색, 지도, 전화', '{say}, "공항까지 길 알려 줘", 또는 "전화해"와 번호를 말해 줘.'],
      ru: ['Поиск, карты и звонки', 'Скажи {say}, «отвези меня в аэропорт» или «позвони» и номер.'],
      zh: ['搜索、地图和电话', '说{say}、“带我去机场”，或者“打电话”加号码。']
    }
  },
  {
    id: 'floating',
    category: 'floating',
    android: true,
    text: {
      en: ["Floating Capri", "Settings > Floating Capri. Drag her anywhere, hold her to pet her (not too long). Her notification can let touches go through her."],
      es: ["Capri flotante", "Ajustes > Capri flotante. Arrastrala, mantenela apretada para acariciarla (no demasiado). Su notificación puede hacer que los toques la atraviesen."],
      pt: ["Floating Capri", "Settings > Floating Capri. Drag her anywhere, hold her to pet her (not too long). Her notification can let touches go through her."],
      fr: ["Floating Capri", "Settings > Floating Capri. Drag her anywhere, hold her to pet her (not too long). Her notification can let touches go through her."],
      de: ["Floating Capri", "Settings > Floating Capri. Drag her anywhere, hold her to pet her (not too long). Her notification can let touches go through her."],
      it: ["Floating Capri", "Settings > Floating Capri. Drag her anywhere, hold her to pet her (not too long). Her notification can let touches go through her."],
      ja: ["Floating Capri", "Settings > Floating Capri. Drag her anywhere, hold her to pet her (not too long). Her notification can let touches go through her."],
      ko: ["Floating Capri", "Settings > Floating Capri. Drag her anywhere, hold her to pet her (not too long). Her notification can let touches go through her."],
      ru: ["Floating Capri", "Settings > Floating Capri. Drag her anywhere, hold her to pet her (not too long). Her notification can let touches go through her."],
      zh: ["Floating Capri", "Settings > Floating Capri. Drag her anywhere, hold her to pet her (not too long). Her notification can let touches go through her."]
    }
  },
  {
    id: 'wake',
    category: 'floating',
    android: true,
    text: {
      en: ["Hey Capri", "Turn it on in Settings > Floating Capri. Say \"Hey Capri\", wait for her eye, then talk. English wake words."],
      es: ["Hey Capri", "Activalo en Ajustes > Capri flotante. Decí \"Hey Capri\", esperá su ojo y hablá."],
      pt: ["Hey Capri", "Turn it on in Settings > Floating Capri. Say \"Hey Capri\", wait for her eye, then talk. English wake words."],
      fr: ["Hey Capri", "Turn it on in Settings > Floating Capri. Say \"Hey Capri\", wait for her eye, then talk. English wake words."],
      de: ["Hey Capri", "Turn it on in Settings > Floating Capri. Say \"Hey Capri\", wait for her eye, then talk. English wake words."],
      it: ["Hey Capri", "Turn it on in Settings > Floating Capri. Say \"Hey Capri\", wait for her eye, then talk. English wake words."],
      ja: ["Hey Capri", "Turn it on in Settings > Floating Capri. Say \"Hey Capri\", wait for her eye, then talk. English wake words."],
      ko: ["Hey Capri", "Turn it on in Settings > Floating Capri. Say \"Hey Capri\", wait for her eye, then talk. English wake words."],
      ru: ["Hey Capri", "Turn it on in Settings > Floating Capri. Say \"Hey Capri\", wait for her eye, then talk. English wake words."],
      zh: ["Hey Capri", "Turn it on in Settings > Floating Capri. Say \"Hey Capri\", wait for her eye, then talk. English wake words."]
    }
  },
  {
    id: 'brain',
    category: 'app',
    android: true,
    text: {
      en: ["Her brain", "Settings > Brain: an AI key. Google Gemini has a free tier."],
      es: ["Su cerebro", "Ajustes > Cerebro: una clave de IA. Google Gemini tiene un nivel gratis."],
      pt: ["Her brain", "Settings > Brain: an AI key. Google Gemini has a free tier."],
      fr: ["Her brain", "Settings > Brain: an AI key. Google Gemini has a free tier."],
      de: ["Her brain", "Settings > Brain: an AI key. Google Gemini has a free tier."],
      it: ["Her brain", "Settings > Brain: an AI key. Google Gemini has a free tier."],
      ja: ["Her brain", "Settings > Brain: an AI key. Google Gemini has a free tier."],
      ko: ["Her brain", "Settings > Brain: an AI key. Google Gemini has a free tier."],
      ru: ["Her brain", "Settings > Brain: an AI key. Google Gemini has a free tier."],
      zh: ["Her brain", "Settings > Brain: an AI key. Google Gemini has a free tier."]
    }
  },
  {
    id: 'voice',
    category: 'app',
    android: true,
    text: {
      en: ["Her voice", "Settings > Her voice: Fish Audio with your key, or the free Edge voice."],
      es: ["Su voz", "Ajustes > Voz: Fish Audio con tu clave, o la voz gratis de Edge."],
      pt: ["Her voice", "Settings > Her voice: Fish Audio with your key, or the free Edge voice."],
      fr: ["Her voice", "Settings > Her voice: Fish Audio with your key, or the free Edge voice."],
      de: ["Her voice", "Settings > Her voice: Fish Audio with your key, or the free Edge voice."],
      it: ["Her voice", "Settings > Her voice: Fish Audio with your key, or the free Edge voice."],
      ja: ["Her voice", "Settings > Her voice: Fish Audio with your key, or the free Edge voice."],
      ko: ["Her voice", "Settings > Her voice: Fish Audio with your key, or the free Edge voice."],
      ru: ["Her voice", "Settings > Her voice: Fish Audio with your key, or the free Edge voice."],
      zh: ["Her voice", "Settings > Her voice: Fish Audio with your key, or the free Edge voice."]
    }
  }
]
