import { randomBytes } from 'node:crypto'

const titles = new Map([
  ['/link/family', 'Family invitation'],
  ['/link/member', 'Member wallet'],
  ['/link/pay', 'Payment request'],
  ['/link/approval', 'Payment approval request'],
])

export function serveAppLink(response, path) {
  const title = titles.get(path)
  if (!title) return false
  const kind = path.slice('/link/'.length)
  const nonce = randomBytes(18).toString('base64')
  response.writeHead(200, {
    'Content-Type': 'text/html; charset=utf-8',
    'Cache-Control': 'no-store',
    'Referrer-Policy': 'no-referrer',
    'X-Content-Type-Options': 'nosniff',
    'Content-Security-Policy': `default-src 'none'; img-src 'self'; style-src 'nonce-${nonce}'; script-src 'nonce-${nonce}'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'`,
  })
  response.end(`<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta name="theme-color" content="#f3f8ea">
  <title>${title} · Kinrill</title>
  <link rel="icon" href="/wallet-icon.webp" type="image/webp">
  <style nonce="${nonce}">
    * { box-sizing: border-box; }
    body { margin: 0; min-height: 100vh; display: grid; place-items: center; padding: 24px;
      color: #172a20; background: #f3f8ea; font: 1rem/1.5 system-ui, sans-serif; }
    main { width: min(100%, 28rem); background: white; border: 1px solid #ccd9c7;
      border-radius: 28px; padding: clamp(24px, 6vw, 40px); }
    h1 { font-size: 1.75rem; line-height: 1.2; margin: 20px 0 12px; }
    p { margin: 0 0 16px; }
    a { display: inline-flex; align-items: center; justify-content: center; min-height: 48px;
      border-radius: 999px; padding: 10px 24px; background: #204c38; color: white;
      font-weight: 600; text-decoration: none; margin-bottom: 16px; }
    a:focus-visible { outline: 3px solid #204c38; outline-offset: 4px; }
    [hidden] { display: none; }
  </style>
</head>
<body>
  <main>
    <img src="/wallet-icon.webp" width="48" height="48" alt="Kinrill">
    <h1>${title}</h1>
    <p id="details">Open this link on Android with Kinrill installed.</p>
    <a id="open-app" hidden>Open Kinrill</a>
    <p>To open the link manually, copy it into <strong>Open QR code</strong> in Kinrill.</p>
  </main>
  <script nonce="${nonce}">
    const button = document.getElementById('open-app')
    const details = document.getElementById('details')
    function updateLink() {
      const payload = location.hash.slice(1)
      const valid = /^[A-Za-z0-9%&=+_.~-]{1,1400}$/.test(payload)
      if (valid) button.href = 'kinrill://${kind}?' + payload
      else button.removeAttribute('href')
      button.hidden = !valid
      details.textContent = valid
        ? 'Open this link on Android with Kinrill installed.'
        : 'This link is incomplete. Ask the sender for a new link.'
    }
    addEventListener('hashchange', updateLink)
    updateLink()
  </script>
</body>
</html>`)
  return true
}
