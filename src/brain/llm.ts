import type { ChatTurn } from './types'
import { cloudKeyNow, settingsNow } from '../store/settings'
import { sleep } from '../../modules/capri-apps'

/** The cloud providers, all OpenAI-compatible */
export const CLOUD_PRESETS: { id: string; label: string; baseUrl: string }[] = [
  { id: 'openai', label: 'OpenAI', baseUrl: 'https://api.openai.com/v1' },
  { id: 'anthropic', label: 'Anthropic', baseUrl: 'https://api.anthropic.com/v1' },
  { id: 'google', label: 'Google Gemini', baseUrl: 'https://generativelanguage.googleapis.com/v1beta/openai' },
  { id: 'openrouter', label: 'OpenRouter', baseUrl: 'https://openrouter.ai/api/v1' },
  { id: 'groq', label: 'Groq', baseUrl: 'https://api.groq.com/openai/v1' },
  { id: 'mistral', label: 'Mistral', baseUrl: 'https://api.mistral.ai/v1' },
  { id: 'deepseek', label: 'DeepSeek', baseUrl: 'https://api.deepseek.com/v1' },
  { id: 'xai', label: 'xAI', baseUrl: 'https://api.x.ai/v1' },
  { id: 'together', label: 'Together AI', baseUrl: 'https://api.together.xyz/v1' },
  { id: 'custom', label: 'Custom', baseUrl: '' }
]

export type BrainError = 'no-brain' | 'auth' | 'quota' | 'model' | 'network' | 'other'

export class BrainFailure extends Error {
  constructor(public code: BrainError, detail?: string) {
    super(detail || code)
  }
}

const normalizeBase = (url: string): string => url.trim().replace(/\/+$/, '').replace(/\/chat\/completions$/, '')

function headers(key: string): Record<string, string> {
  const h: Record<string, string> = { 'Content-Type': 'application/json' }
  if (key) h.Authorization = `Bearer ${key}`
  return h
}

function errorFor(status: number): BrainError {
  if (status === 401 || status === 403) return 'auth'
  if (status === 402 || status === 429) return 'quota'
  if (status === 404 || status === 400) return 'model'
  return 'other'
}

async function cloudChat(messages: ChatTurn[], json: boolean): Promise<string> {
  const { cloud } = settingsNow()
  const key = await cloudKeyNow()
  const base = normalizeBase(cloud.baseUrl)
  if (!base || !cloud.model) throw new BrainFailure('no-brain')
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), 60000)
  try {
    const res = await fetch(`${base}/chat/completions`, {
      method: 'POST',
      headers: headers(key),
      signal: controller.signal,
      body: JSON.stringify({
        model: cloud.model,
        messages: messages.map((m) =>
          m.image
            ? { role: m.role, content: [{ type: 'text', text: m.content }, { type: 'image_url', image_url: { url: `data:image/jpeg;base64,${m.image}` } }] }
            : { role: m.role, content: m.content }
        ),
        temperature: 0.95,
        max_tokens: 500,
        ...(json ? { response_format: { type: 'json_object' } } : {}),
        // Gemini 2.5 Flash thinks before answering unless told not to: seconds saved on every reply
        ...(json && /gemini-2\.5-flash/.test(cloud.model) ? { reasoning_effort: 'none' } : {})
      })
    })
    if (!res.ok) {
      console.warn(`[brain] ${base} answered ${res.status} for model ${cloud.model}`, (await res.clone().text().catch(() => '')).slice(0, 300))
      // Some providers don't take response_format: once more without it
      if (json && res.status === 400) return cloudChat(messages, false)
      throw new BrainFailure(errorFor(res.status), `${res.status}`)
    }
    const data = (await res.json()) as { choices?: { message?: { content?: unknown } }[] }
    const content = data.choices?.[0]?.message?.content
    if (typeof content === 'string') return content
    if (Array.isArray(content)) return content.map((p: { text?: string }) => p?.text || '').join('')
    return ''
  } catch (err) {
    if (err instanceof BrainFailure) throw err
    throw new BrainFailure('network', String(err))
  } finally {
    clearTimeout(timer)
  }
}

export function activeBrain(): 'cloud' | 'none' {
  const s = settingsNow()
  return s.cloud.model && normalizeBase(s.cloud.baseUrl) ? 'cloud' : 'none'
}

/** Waits between tries when the provider fails on its end or the connection drops: usually it answers on the next one */
const RETRY_AFTER_MS = [1200, 3500]

export async function complete(messages: ChatTurn[], json = false): Promise<string> {
  if (activeBrain() === 'none') throw new BrainFailure('no-brain')
  for (let attempt = 0; ; attempt++) {
    try {
      return await cloudChat(messages, json)
    } catch (err) {
      const passing = err instanceof BrainFailure && (err.code === 'network' || /^(408|5\d\d)$/.test(err.message))
      if (!passing || attempt >= RETRY_AFTER_MS.length) throw err
      console.warn(`[brain] try ${attempt + 1} failed (${(err as Error).message}), trying again`)
      await sleep(RETRY_AFTER_MS[attempt])
    }
  }
}

export async function listCloudModels(baseUrl: string, key: string): Promise<string[]> {
  const base = normalizeBase(baseUrl)
  if (!base) return []
  const res = await fetch(`${base}/models`, { headers: headers(key) })
  if (!res.ok) throw new BrainFailure(errorFor(res.status))
  const data = (await res.json()) as { data?: { id?: string }[]; models?: { name?: string }[] }
  const ids = (data.data || []).map((m) => m.id || '').concat((data.models || []).map((m) => m.name || ''))
  return [...new Set(ids.filter(Boolean))].sort()
}

export async function testCloud(baseUrl: string, model: string, key: string): Promise<BrainError | null> {
  const base = normalizeBase(baseUrl)
  try {
    const res = await fetch(`${base}/chat/completions`, {
      method: 'POST',
      headers: headers(key),
      body: JSON.stringify({ model, messages: [{ role: 'user', content: 'ping' }], max_tokens: 5 })
    })
    return res.ok ? null : errorFor(res.status)
  } catch {
    return 'network'
  }
}
