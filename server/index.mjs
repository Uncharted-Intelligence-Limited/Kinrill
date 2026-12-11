import { readFile } from 'node:fs/promises'
import { createApiServer } from './api.mjs'

const port = Number(process.env.PORT ?? 47918)
const host = process.env.HOST ?? '127.0.0.1'
const walletIcon = await readFile(new URL('./wallet-icon.webp', import.meta.url))
const server = createApiServer(walletIcon)
if (process.env.KINRILL_APPROVAL_DB || process.env.FAMILYVAULT_APPROVAL_DB) {
  const { initializeApprovalStorage } = await import('./approval.mjs')
  initializeApprovalStorage()
}
server.listen(port, host, () => console.info(`Kinrill API listening on ${host}:${port}`))
