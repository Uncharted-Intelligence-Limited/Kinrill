import assert from 'node:assert/strict'
import { once } from 'node:events'
import { createServer } from 'node:http'
import { zstdCompressSync } from 'node:zlib'
import { address, getBase58Encoder, getTransactionDecoder } from '@solana/kit'
import { SYSVAR_CLOCK_PUBKEY, VersionedTransaction } from '@solana/web3.js'

const devnetGenesis = 'EtWTRABZaYq6iMfeYKouRu166VU2xqa1wcaWoxPkrZBG'
const decoder = getTransactionDecoder()
const base58 = getBase58Encoder()

export async function startDevnetSimulation(t, { programs, sourceUrl, blockedProgramScans = [] }) {
  const { Clock, LiteSVM, FailedTransactionMetadata } = await import('litesvm')
  const runtime = new LiteSVM().withSigverify(false)
  for (const { programId, path } of programs) runtime.addProgramFromFile(address(programId), path)

  // Only these source operations are allowed. This proxy has no submission methods.
  const readOnly = new Set(['getGenesisHash', 'getAccountInfo', 'getMultipleAccounts', 'getProgramAccounts'])
  async function publicRead(method, params = []) {
    assert.ok(readOnly.has(method), `Unexpected public Devnet operation: ${method}`)
    const response = await fetch(sourceUrl, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ jsonrpc: '2.0', id: 1, method, params }),
      signal: AbortSignal.timeout(20_000),
    })
    if (!response.ok) throw new Error(`Devnet ${method} returned HTTP ${response.status}`)
    const result = await response.json()
    if (result.error) throw new Error(`Devnet ${method}: ${result.error.message}`)
    return result.result
  }

  assert.equal(await publicRead('getGenesisHash'), devnetGenesis)
  const clock = SYSVAR_CLOCK_PUBKEY.toBase58()
  const { value: clockAccount } = await publicRead('getAccountInfo', [clock, { encoding: 'base64', commitment: 'confirmed' }])
  const clockData = Buffer.from(clockAccount.data[0], 'base64')
  const slot = clockData.readBigUInt64LE(0)
  const time = clockData.readBigInt64LE(32)
  const context = { slot: Number(slot) }
  runtime.setClock(new Clock(slot, clockData.readBigInt64LE(8), clockData.readBigUInt64LE(16), clockData.readBigUInt64LE(24), time))

  // Preserve absent accounts after a local close, and coalesce overlapping RPC reads.
  const known = new Set([clock])
  const inflight = new Map()
  const programLists = new Map()
  let lastSuccessfulState
  function remember(key, value) {
    known.add(key)
    const current = runtime.getAccount(address(key))
    if (!value || current.exists) return
    const data = Buffer.from(value.data[0], 'base64')
    runtime.setAccount({
      address: address(key), data, programAddress: address(value.owner), executable: value.executable,
      lamports: BigInt(value.lamports), space: BigInt(data.length),
    })
  }

  async function loadMissing(keys) {
    const missing = [...new Set(keys)].filter((key) => !known.has(key) && !runtime.getAccount(address(key)).exists)
    const outstanding = missing.filter((key) => !inflight.has(key))
    if (outstanding.length) {
      const load = publicRead('getMultipleAccounts', [outstanding, { encoding: 'base64', commitment: 'confirmed' }])
        .then(({ value }) => outstanding.forEach((key, index) => remember(key, value[index])))
        .finally(() => outstanding.forEach((key) => inflight.delete(key)))
      for (const key of outstanding) inflight.set(key, load)
    }
    await Promise.all(new Set(missing.map((key) => inflight.get(key))))
  }

  function encodeAccount(key, options = {}) {
    const account = runtime.getAccount(address(key))
    if (!account.exists || account.lamports === 0n) return null
    const buffer = Buffer.from(account.data)
    const data = options.dataSlice ? buffer.subarray(options.dataSlice.offset, options.dataSlice.offset + options.dataSlice.length) : buffer
    const encoding = options.encoding ?? 'base64'
    assert.ok(encoding === 'base64' || encoding === 'base64+zstd')
    const encoded = encoding === 'base64+zstd' ? zstdCompressSync(data) : data
    return {
      data: [encoded.toString('base64'), encoding], executable: account.executable, owner: account.programAddress,
      lamports: Number(account.lamports), rentEpoch: 0, space: buffer.length,
    }
  }

  async function dispatch(method, params) {
    switch (method) {
      case 'getGenesisHash': return devnetGenesis
      case 'getSlot': return Number(slot)
      case 'getBlockTime': return Number(time)
      case 'getLatestBlockhash': return { context, value: { blockhash: runtime.latestBlockhash(), lastValidBlockHeight: Number(slot) + 150 } }
      case 'getBlockHeight': return Number(slot)
      case 'getEpochInfo': return { absoluteSlot: Number(slot), blockHeight: Number(slot), epoch: 0, slotIndex: 0, slotsInEpoch: 432_000 }
      case 'getBalance': {
        await loadMissing([params[0]])
        return { context, value: Number(runtime.getAccount(address(params[0])).lamports ?? 0n) }
      }
      case 'getFeeForMessage': return { context, value: 5_000 }
      case 'getAccountInfo': {
        await loadMissing([params[0]])
        return { context, value: encodeAccount(params[0], params[1]) }
      }
      case 'getMultipleAccounts': {
        await loadMissing(params[0])
        return { context, value: params[0].map((key) => encodeAccount(key, params[1])) }
      }
      case 'getProgramAccounts': {
        const [program, options = {}] = params
        if (blockedProgramScans.includes(program)) throw new Error('Program scans are disabled for this program.')
        const cacheKey = JSON.stringify([program, options.filters ?? []])
        if (!programLists.has(cacheKey)) {
          programLists.set(cacheKey, publicRead('getProgramAccounts', [program, {
            encoding: 'base64', commitment: 'confirmed', filters: options.filters,
          }]).then((accounts) => accounts.map(({ pubkey, account }) => {
            remember(pubkey, account)
            return pubkey
          })))
        }
        const keys = new Set([...(await programLists.get(cacheKey)), ...known])
        const accounts = [...keys].flatMap((pubkey) => {
          const current = runtime.getAccount(address(pubkey))
          if (!current.exists || current.programAddress !== program || current.lamports === 0n) return []
          const bytes = Buffer.from(current.data)
          const matches = (options.filters ?? []).every((filter) => {
            if (filter.dataSize !== undefined) return bytes.length === filter.dataSize
            const { offset, encoding, bytes: target } = filter.memcmp
            const pattern = encoding === 'base64' ? Buffer.from(target, 'base64') : Buffer.from(base58.encode(target))
            return bytes.subarray(offset, offset + pattern.length).equals(pattern)
          })
          return matches ? [{ pubkey, account: encodeAccount(pubkey, options) }] : []
        })
        return options.withContext ? { context, value: accounts } : accounts
      }
      case 'simulateTransaction': {
        const [encoded, options] = params
        assert.equal(options.sigVerify, false)
        const wire = Buffer.from(encoded, 'base64')
        const tx = decoder.decode(wire)
        assert.ok(Object.values(tx.signatures).every((signature) => signature === null || signature.every((byte) => byte === 0)))
        const { message } = VersionedTransaction.deserialize(wire)
        assert.equal(message.addressTableLookups.length, 0, 'The acceptance fixture uses inline account addresses.')
        await loadMissing(message.staticAccountKeys.map((key) => key.toBase58()))
        const result = runtime.simulateTransaction(tx)
        const failed = result instanceof FailedTransactionMetadata
        lastSuccessfulState = failed ? undefined : result.postAccounts()
        return { context, value: {
          err: failed ? { InstructionError: [0, result.err().toString()] } : null,
          logs: result.meta().logs(),
          unitsConsumed: Number(result.meta().computeUnitsConsumed()),
        } }
      }
      default: throw new Error(`The local simulation does not support ${method}.`)
    }
  }

  const server = createServer(async (request, response) => {
    let id = null
    try {
      const chunks = []
      for await (const chunk of request) chunks.push(chunk)
      const input = JSON.parse(Buffer.concat(chunks).toString())
      id = input.id
      const result = await dispatch(input.method, input.params ?? [])
      response.setHeader('Content-Type', 'application/json')
      response.end(JSON.stringify({ id, jsonrpc: '2.0', result }))
    } catch (error) {
      response.setHeader('Content-Type', 'application/json')
      response.end(JSON.stringify({ id, jsonrpc: '2.0', error: { code: -32603, message: error.message } }))
    }
  })
  server.listen(0, '127.0.0.1')
  await once(server, 'listening')
  t.after(() => server.close())

  return {
    runtime,
    slot,
    url: `http://127.0.0.1:${server.address().port}`,
    adoptSimulation() {
      assert.ok(lastSuccessfulState, 'A successful unsigned simulation is required.')
      for (const account of lastSuccessfulState) {
        known.add(account.address)
        if (!account.executable) runtime.setAccount(account)
      }
      lastSuccessfulState = undefined
    },
  }
}
