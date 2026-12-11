import assert from 'node:assert/strict'
import { once } from 'node:events'
import { createServer } from 'node:http'
import test from 'node:test'
import { PublicKey } from '@solana/web3.js'

test('retries an interrupted Devnet read once and preserves RPC decisions', async (t) => {
  const calls = []
  const interrupted = new Set(['getProgramAccounts', 'getSignaturesForAddress', 'getTransaction', 'getMultipleAccounts', 'getBlock'])
  const results = {
    getProgramAccounts: [],
    getSignaturesForAddress: [],
    getTransaction: null,
    getMultipleAccounts: { context: { slot: 100 }, value: [null] },
    getBlock: null,
  }
  const server = createServer(async (request, response) => {
    let body = ''
    for await (const chunk of request) body += chunk
    const payload = JSON.parse(body)
    const entries = Array.isArray(payload) ? payload : [payload]
    const method = entries[0].method
    calls.push(entries.map((entry) => entry.method))
    if (interrupted.delete(method) || ['getBalance', 'sendTransaction'].includes(method)) {
      request.socket.destroy()
      return
    }
    const replies = entries.map(({ id }) => method === 'getEpochInfo'
      ? { id, jsonrpc: '2.0', error: { code: -32601, message: 'Method unavailable' } }
      : { id, jsonrpc: '2.0', result: results[method] })
    response.setHeader('Content-Type', 'application/json')
    response.end(JSON.stringify(Array.isArray(payload) ? replies : replies[0]))
  })
  t.after(() => {
    server.closeAllConnections()
    return new Promise((resolve) => server.close(resolve))
  })
  server.listen(0, '127.0.0.1')
  await once(server, 'listening')

  const endpoint = `http://127.0.0.1:${server.address().port}`
  const formerEndpoint = process.env.SOLANA_RPC_URL
  process.env.SOLANA_RPC_URL = endpoint
  t.after(() => {
    if (formerEndpoint === undefined) delete process.env.SOLANA_RPC_URL
    else process.env.SOLANA_RPC_URL = formerEndpoint
  })
  const { connection } = await import('../chain/transactions.ts')
  const { readRpc } = await import('../chain/rpc-transport.ts')
  assert.equal(connection.rpcEndpoint, endpoint)

  const wallet = PublicKey.default
  assert.deepEqual(await connection.getProgramAccounts(wallet), [])
  assert.deepEqual(await connection.getSignaturesForAddress(wallet, { limit: 1 }), [])
  assert.deepEqual(await connection.getParsedTransactions(['1'.repeat(64), '2'.repeat(64)]), [null, null])
  await assert.rejects(connection.getBalance(wallet), /fetch failed/)
  await assert.rejects(connection.getEpochInfo(), /Method unavailable/)
  await assert.rejects(connection._rpcRequest('sendTransaction', ['loopback-fixture']), /fetch failed/)

  const account = wallet.toBase58()
  const multiple = await readRpc.getMultipleAccounts([account], { encoding: 'base64' }).send()
  assert.deepEqual(multiple.value, [null])
  assert.equal(await readRpc.getBlock(100n, { transactionDetails: 'signatures' }).send(), null)
  const abortSignal = AbortSignal.abort(new Error('Read cancelled'))
  await assert.rejects(readRpc.getAccountInfo(account).send({ abortSignal }), /Read cancelled/)
  assert.deepEqual(calls, [
    ['getProgramAccounts'], ['getProgramAccounts'],
    ['getSignaturesForAddress'], ['getSignaturesForAddress'],
    ['getTransaction', 'getTransaction'], ['getTransaction', 'getTransaction'],
    ['getBalance'], ['getBalance'], ['getEpochInfo'], ['sendTransaction'],
    ['getMultipleAccounts'], ['getMultipleAccounts'], ['getBlock'], ['getBlock'],
  ])
})
