import assert from 'node:assert/strict'
import { test } from 'node:test'
import { runInNewContext } from 'node:vm'
import { createApiServer } from '../api.mjs'
import { serveAppLink } from '../app-links.mjs'

test('wallet identity statements use the exact media type required by Solana Mobile', async () => {
  const fingerprint = Array(32).fill('AB').join(':')
  const server = createApiServer(null, { KINRILL_APP_CERT_FINGERPRINTS: fingerprint })
  const [route] = server.listeners('request')
  let body
  let headers
  await route({ method: 'GET', url: '/.well-known/assetlinks.json' }, {
    writeHead(code, values) {
      assert.equal(code, 200)
      headers = values
    },
    end(content) { body = content },
  })
  assert.equal(headers['Content-Type'], 'application/json')
  assert.deepEqual(JSON.parse(body), [{ relation: ['delegate_permission/common.handle_all_urls'], target: {
    namespace: 'android_app', package_name: 'com.uncharted.kinrill', sha256_cert_fingerprints: [fingerprint],
  } }])
})

test('browser fallback opens the matching app route with the original fragment', () => {
  for (const kind of ['family', 'member', 'pay', 'approval']) {
    let html
    let headers
    const response = {
      writeHead(code, values) {
        assert.equal(code, 200)
        headers = values
      },
      end(content) { html = content },
    }
    assert.equal(serveAppLink(response, '/link/' + kind), true)
    assert.equal(headers['Referrer-Policy'], 'no-referrer')
    assert.equal(headers['Cache-Control'], 'no-store')
    const [, nonce, script] = html.match(/<script nonce="([^"]+)">([\s\S]*?)<\/script>/)
    assert.ok(headers['Content-Security-Policy'].includes(`script-src 'nonce-${nonce}'`))

    const payload = kind === 'approval' ? 'payload=eyJhbW91bnQiOiIxIn0' : 'chain=solana%3Adevnet&address=abc'
    const button = { hidden: true, removeAttribute(name) { delete this[name] } }
    const details = {}
    const document = { getElementById: (id) => id === 'open-app' ? button : details }
    const location = { hash: '#' + payload }
    let onHashChange
    runInNewContext(script, {
      document,
      location,
      addEventListener(event, listener) {
        assert.equal(event, 'hashchange')
        onHashChange = listener
      },
    })
    assert.equal(button.href, `kinrill://${kind}?${payload}`)
    assert.equal(button.hidden, false)
    assert.ok(!html.includes(payload))

    for (const hash of ['', '#a=1#extra', '#javascript:alert(1)']) {
      location.hash = hash
      onHashChange()
      assert.equal(button.hidden, true)
      assert.equal(button.href, undefined)
      assert.match(details.textContent, /incomplete/)
    }
    location.hash = '#' + payload
    onHashChange()
    assert.equal(button.href, `kinrill://${kind}?${payload}`)
  }
  assert.equal(serveAppLink({}, '/link/other'), false)
  assert.equal(serveAppLink({}, '/api/budget'), false)
})
