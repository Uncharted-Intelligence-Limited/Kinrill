// Install before loading the SDKs. The document has no network access. Android owns the
// endpoint, restricts RPC methods and returns the original JSON text (including u64s).
let port
let nextId = 0
const pending = new Map()
const localFetch = globalThis.fetch.bind(globalThis)
globalThis.fetch = async (url, init) => {
  if (typeof url === 'string' && url.startsWith('data:application/wasm;base64,')) return localFetch(url)
  if (url !== 'https://api.devnet.solana.com' || init?.method !== 'POST' || typeof init.body !== 'string') {
    throw new Error('Only Devnet RPC calls are allowed.')
  }
  init.signal?.throwIfAborted()
  const id = ++nextId
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject })
    port.postMessage(JSON.stringify({ rpc: id, body: init.body }))
  })
}

export function connect(invoke) {
  window.addEventListener('message', event => {
    if (port || event.data !== 'connect' || event.ports.length !== 1) return
    port = event.ports[0]
    port.onmessage = async ({ data }) => {
      const msg = JSON.parse(data)
      if (msg.rpc) {
        const waiting = pending.get(msg.rpc)
        pending.delete(msg.rpc)
        if (msg.error) waiting?.reject(new Error(msg.error))
        else waiting?.resolve(new Response(msg.body, { status: msg.status, headers: { 'Content-Type': 'application/json' } }))
        return
      }
      const { id, path, action } = msg
      try {
        const result = await invoke(path, action)
        port.postMessage(JSON.stringify({ id, result }, (_, value) => typeof value === 'bigint' ? String(value) : value))
      } catch (error) {
        port.postMessage(JSON.stringify({ id, error: error.message || 'Device Devnet request failed.' }))
      }
    }
    port.postMessage('{"ready":true}')
  }, { once: true })
}
