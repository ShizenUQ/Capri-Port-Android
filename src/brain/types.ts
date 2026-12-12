export interface ChatTurn {
  role: 'system' | 'user' | 'assistant'
  content: string
  /** A screenshot (base64 JPEG) that goes with this message: the model must read images */
  image?: string
}
