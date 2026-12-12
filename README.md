# Kinrill

Kinrill is a native Android app for family spending allowances, savings and credit on Solana Devnet. The Android app uses Kotlin, Jetpack Compose and Material 3 Expressive 1.5.0. It starts from Solana Mobile’s official Kotlin Compose Minimal template.

## Screenshots

<img src="docs/screenshots/home-devnet.png" width="300" alt="Kinrill Devnet household dashboard with independent wallet connected">
<img src="docs/screenshots/family-allowance-funding.png" width="300" alt="Kinrill Family screen showing an allowance funding shortfall with simulated balances">
<img src="docs/screenshots/credit-history.png" width="300" alt="Kinrill credit screen showing the 30-day SOL drawdown with CoinGecko attribution">
<img src="docs/screenshots/reserve-conversion.png" width="300" alt="Kinrill reserve scenario showing how SOL and SKR price changes affect the amount needed to cover a USDC shortfall">

The Family and reserve scenario screenshots use example balances. The reserve scenario applies hypothetical price changes to CoinGecko quotes.

## V1 acceptance

V1 covers family spending with a single funding administrator and an independently connected member.

- Install the signed native Kotlin APK and exercise the Material 3 wallet, family, payment, and activity screens on two Android emulator profiles with Solana Mobile's Mock MWA Wallet. Verify that a signed extra-payment request reaches the administrator's inbox.
- On Solana Devnet through the local RPC setup, verify finalized family creation, Spending USDC funding, and a recurring member allowance. Complete a member-signed payment within the allowance and reconcile the recipient transfer, remaining allowance, and Activity receipt.
- Verify that Squads rejects an over-limit payment and an unapproved recipient in simulation. Finalize the administrator's revocation and verify that a subsequent member payment is refused.
- Verify that the Cloudflare deployment serves the Android App Links identity and fresh CoinGecko prices for SOL, SKR, and USDC. Publish the code and verify the GitHub build. Keep the signed test APK and the acceptance evidence with this release.

The original signed V1 transactions used a local API. In the 0.1.1 review APK, Android connects directly to `https://api.devnet.solana.com` for wallet balances, vaults, allowances, activity, spending, positions, transaction simulation and receipt checks. Reviewers can use these features without a local server, ADB forwarding or a Cloudflare RPC key. The [public Devnet endpoint](https://solana.com/developers/docs/references/clusters) has rate limits. The app limits concurrent calls and retries temporary failures with a shared cooldown.

The APK bundles the project's Solana SDK code at build time. It runs in a private Android System WebView with no remote pages or wallet access. Android sends only allowlisted JSON-RPC reads and simulations over HTTPS. Mobile Wallet Adapter handles signing and submission. Use an up-to-date Android System WebView.

Cloudflare serves wallet identity, App Links, market data and shared records. The app combines on-chain monthly spending with the saved plan from `GET /api/budget/plan`. Signed shared-plan changes, inbox authorization and payment requests with a reservation still need independent server-side checks against Devnet. These checks can fail if the Worker's RPC is throttled. Kamino transactions, two-administrator signing and physical-device acceptance remain outside V1.

## Run locally

Use Node.js 24 with npm on your PATH. Gradle installs the locked SDK dependencies in `app/build/kinrill/sdk` for Android builds. Start the local API for the default HTTP debug build. Both development and review modes use test assets on Devnet.

```sh
npm ci --prefix server
node --env-file-if-exists=.env server/index.mjs
```

Copy `.env.example` to `.env` if you are using a CoinGecko key or a different Devnet RPC. Use `COINGECKO_PLAN=pro` for an Analyst or Pro plan. The API binds to your local machine on port 47918 by default.

Install Android SDK Platform 37 and JDK 21. Build and install the debug APK on a connected Android emulator or device.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
node --test server/test/*.test.mjs
```

The emulator reaches the API at `http://10.0.2.2:47918`. Install an MWA-compatible wallet. Solana Mobile’s Fake Wallet supports emulator development. If no compatible wallet is installed, **Connect wallet** shows setup instructions and keeps the current invitation available.

For a two-wallet demo, open Wallet in Kinrill to copy the selected address and check its confirmed Devnet SOL and Circle USDC balances. Both wallets need test SOL for fees and account rent. The funding wallet also needs test USDC. The wallet dialog links to the Solana Foundation and Circle faucets. Select Solana Devnet and USDC on Circle's faucet. After receiving test funds, tap Refresh balances and repeat for the second wallet.

### Simulate Seeker wallet interactions

Solana Mobile’s [Mock MWA Wallet](https://github.com/solana-mobile/mock-mwa-wallet) runs as a separate Android app and shows device authentication and bottom-sheet approvals. With JDK 21 and Android SDK Platform 36 installed, build the pinned upstream revision and install it on a selected emulator.

```sh
adb devices -l
bash scripts/install_mock_wallet.sh emulator-5554
```

Set a screen PIN on the test emulator. Open **Mock MWA Wallet**, tap **Authenticate**, then open Kinrill and select **Connect wallet**. The wallet generates its test account on first connection. Run the same setup on a second emulator for an independent family member. Kinrill uses the same Mobile Wallet Adapter flow on both devices.

Two Android API 35 emulators connected to separate Mock MWA Wallet accounts using the signed Kinrill debug APK. On a local Squads fixture, the member loaded a 5 USDC allowance, reviewed a simulated 2.50 USDC payment, and hit the on-chain program's limit when simulating 6.50 USDC. The member then signed a 6.50 USDC payment request. The administrator signed permission to read the shared inbox and saw that exact request. Both messages used the official wallet's approval sheet and passed the Kinrill API's signature checks. The fixture uses synthetic balances, and the two signatures authorize messages only.

### Use the local API over Android Debug Bridge

Start the API on the development computer with `SOLANA_RPC_URL` set to a Devnet RPC. The app sends wallet balance, allowance, and activity requests through the local API. The same loopback address works on an emulator or a USB-connected Android device when ADB forwards the port.

```sh
adb -s SERIAL reverse tcp:47918 tcp:47918
./gradlew :app:assembleDebug -PkinrillApi=http://127.0.0.1:47918
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug build allows HTTP for this development setup. For a wallet that verifies app identity, also set `kinrillIdentity` to an HTTPS domain whose Digital Asset Links list the certificate used to sign the installed APK. The identity domain serves App Links and wallet verification separately from Devnet requests.

If the identity domain already lists your review certificate, set the review signing variables described below and build with `-PkinrillSignDebug=true`. This lets the loopback APK update an installation signed by the same review key and use its existing wallet identity.

```sh
./gradlew --no-configuration-cache :app:assembleDebug \
  -PkinrillApi=http://127.0.0.1:47918 \
  -PkinrillIdentity=https://your-kinrill-identity.example \
  -PkinrillSignDebug=true
```

Run the same read-only acceptance checks against a loopback build with a configured HTTPS identity. The report checks the installed APK and its Android App Links, and makes a request from the selected device through ADB port forwarding. Pass `--wallet` for each test wallet to read both balances.

```sh
python3 scripts/verify_review.py app/build/outputs/apk/debug/app-debug.apk \
  --local-devnet --adb-serial SERIAL --family SQUADS_ADDRESS
```

## Build an installable review APK

Use the HTTPS origin where the reviewer can reach the Kinrill API. The `review` variant uses Android's normal HTTPS trust and has debugging disabled. It uses the local Android debug signing key for development unless a dedicated review key is configured. App identity defaults to the API's origin. Set `kinrillIdentity` if the wallet identity files are hosted on a separate HTTPS origin.

```sh
./gradlew :app:assembleReview -PkinrillApi=https://your-kinrill-api.example
apksigner verify --print-certs app/build/outputs/apk/review/app-review.apk
```

For a distributed review build, keep the same review key for updates. When building locally with that key, supply `KINRILL_REVIEW_KEYSTORE` with the keystore path, `KINRILL_REVIEW_STORE_PASSWORD`, `KINRILL_REVIEW_KEY_ALIAS` and `KINRILL_REVIEW_KEY_PASSWORD` in the environment. Add `--no-configuration-cache` to the Gradle command for that build. The certificate's public SHA-256 fingerprint is also available from `keytool -list -v -keystore /path/to/review.keystore`.

Set `KINRILL_APP_CERT_FINGERPRINTS` in the backend environment to the SHA-256 certificate fingerprint of the exact APK. Use colon-separated bytes, with commas between fingerprints when serving more than one signed APK. The identity origin serves `/.well-known/assetlinks.json`, `/wallet-icon.webp`, and the four App Link routes under `/link/`. If the identity uses a separate HTTPS host, route those paths to the same backend from that host.

With a configured HTTPS identity, Android's share sheet sends tappable invitation and payment links. After Android verifies the identity domain, it opens those links directly in Kinrill. The browser fallback offers **Open Kinrill**, and the app can also paste a shared link via **Open QR code**. The shared payload is in the URL fragment, so the link endpoint only receives the route. Existing QR codes continue to open. Verify the exact installed APK's association with `adb shell pm verify-app-links --re-verify com.uncharted.kinrill` and `adb shell pm get-app-links com.uncharted.kinrill` using the public identity host.

### Cloudflare Workers

The review API and Android App Links use `https://kinrill-api.uncharted-intelligence.workers.dev`. The Worker uses a SQLite Durable Object for signed payment requests, proposal reservations, budgets, and earnings plans. The object name `devnet` keeps the same data across deployments. Local Node and Docker runs use their own SQLite files.

Install the backend dependencies and deploy to the Cloudflare account that owns the review Worker. On initial setup, provide the signing certificate as `KINRILL_APP_CERT_FINGERPRINTS`. Wrangler preserves existing dashboard variables and secrets during later deployments.

```sh
npm ci --prefix server
npx --yes wrangler@4.170.0 deploy --config server/wrangler.jsonc
```

For server-side membership and payment request checks, set `SOLANA_RPC_URL` to a Devnet endpoint that accepts traffic from Cloudflare. This setting only affects the server. Configure it and `COINGECKO_API_KEY` as Worker secrets. The CoinGecko plan defaults to `demo`. Set `COINGECKO_PLAN=pro` for a key served by the Pro API. Click **Deploy** after saving dashboard changes. The public Solana endpoint can block Cloudflare traffic, and unauthenticated market requests can exhaust a shared IP quota.

### Docker and HTTPS

For a self-hosted review, point the public hostname to the deployment server and allow TCP ports 80 and 443. Copy `.env.example` to `.env` on that server. Set `KINRILL_REVIEW_HOST` to the hostname used to build the APK and `KINRILL_APP_CERT_FINGERPRINTS` to the signing certificate fingerprint. The release check's `--apk-only` mode also prints the fingerprint in the format the server uses. The `.env` file stays on the server and supplies any market API credentials at runtime.

Run one API instance with the existing approval volume. Caddy obtains and renews the public HTTPS certificate. The API is reachable from Caddy on the Docker network.

```sh
docker volume create kinrill-approvals
docker compose -f compose.review.yml up --build -d --wait
```

Use the same command after updating the source or certificate fingerprints. The external `kinrill-approvals` volume also works with existing review deployments. Set `KINRILL_APPROVAL_VOLUME` if the server uses another existing volume name. Keep the Caddy volumes when updating the stack.

If the server already has an HTTPS proxy configured, the API can listen on its loopback address for that proxy.

```sh
docker build -t kinrill-api .
docker run -d --name kinrill-api --env-file .env -e HOST=0.0.0.0 -e PORT=47918 \
  -p 127.0.0.1:47918:47918 -v kinrill-approvals:/var/lib/kinrill kinrill-api
```

### Verify the deployed build

Run the device check against the exact APK intended for distribution. Use Python 3, Android SDK Command-line Tools and Build-Tools, and an isolated Android 12+ emulator. Install the matching instrumentation APK only on the test device. Instrumentation restarts Kinrill. Replace SERIAL with the emulator serial from `adb devices -l`.

```sh
./gradlew --no-configuration-cache -PkinrillTestReview=true \
  -PkinrillApi=https://kinrill-api.uncharted-intelligence.workers.dev \
  :app:assembleReview :app:assembleReviewAndroidTest
adb -s SERIAL install -r app/build/outputs/apk/review/app-review.apk
adb -s SERIAL install -r -t app/build/outputs/apk/androidTest/review/app-review-androidTest.apk
python3 scripts/verify_review.py app/build/outputs/apk/review/app-review.apk --device-devnet --adb-serial SERIAL
```

Wait for Android to verify App Links before running the Python command. It compares the installed APK hash with the file, checks the certificate, four App Links, market data and shared plan endpoint, and runs the direct Devnet tests. The chain test uses an unreachable Kinrill API origin. It reads the V1 family's finalized payment and revocation, checks the refusal of another payment, and simulates a fresh allowance without signing or broadcasting.

To separately audit server-proxied Devnet routes for a self-hosted API, omit `--device-devnet`.

```sh
python3 scripts/verify_review.py app/build/outputs/apk/review/app-review.apk --sdk-dir "$ANDROID_HOME"
```

The check reads the APK's package, signature, API URL and wallet identity from the built artifact. It verifies Devnet wallet reads, Kamino rates, oracle prices and USDC liquidity, CoinGecko market data, the identity icon, all four browser fallback routes and the published Digital Asset Links certificate. The JSON report keeps passing checks and lists failures under `check_errors`. Any failed check exits with status 1.

Use `--apk-only` for a build with a placeholder host. Pass `--wallet ADDRESS` twice to include the demo wallets' confirmed SOL and Circle test USDC balances. After installing the APK and waiting for Android to verify the domain, pass `--adb-serial SERIAL` from `adb devices -l` for an Android 12 or later device. The check compares the installed APK's SHA-256 with the local file and confirms all four HTTPS links open directly in Kinrill for the active Android user. Preserve the `kinrill-approvals` volume across Docker updates so an existing payment request retains its original proposal reservation.

Pass `--family ADDRESS` with the Devnet Squads multisig used for the demo. This adds read-only checks for allowances and proposals, confirmed activity and monthly spending, and Savings history. It also reads the selected family's Kamino positions. Without the flag the report marks family acceptance as untested.

Device acceptance uses the same APK. Check that Android reports the identity domain as verified, then open a family link, connect both wallets and complete the review and signing flow. Record the confirmed Devnet transaction signatures for the allowance payment and any savings and credit operations shown in the demo. Save the simulation result for the rejected over-limit payment.

A clean Android API 35 profile installed the signed review build, kept a pending invite through wallet setup and connected two Fake Wallet Devnet accounts. Account switching and cold restart preserved the selection. A second signed review build used a temporary public HTTPS endpoint. Android verified its domain, resolved all four HTTPS links to Kinrill and opened the family link. Kinrill fetched fresh quotes over that connection. A local Android build used Fake Wallet to sign a [finalized Devnet family creation](https://explorer.solana.com/tx/5fZWfPTmJYT3hZo2N4SG8VvHdrDaHvHDv4nEpqs1xCVv48iBbMWcS7s6sqU9jHm6o8ApskuBgG8QMxdpqLkFxuW9?cluster=devnet) and a [finalized 10 USDC deposit into Spending](https://explorer.solana.com/tx/1NfPySZohE7gDDa751xTdh596JcMD6P82H9c28NCe2ZCNRUstpY4uiK3tABJHYQ41cdvhDN6hFGD4KjhaZMAMiA?cluster=devnet).

The local Android build also signed a [finalized allowance of 5 USDC per 30 days](https://explorer.solana.com/tx/4LzYM4HHTDZ78bFPrMBxhpaaVDAia2ZgHWvtnqcvWNAMrVDsf7R837a4zkuf8oB5WZZh4oc7nKFd6yaVyNGsYiWL?cluster=devnet) for the second wallet, with the funding wallet as its sole approved recipient. Squads rejected 5.000001 USDC to that recipient with `SpendingLimitExceeded` and 2.50 USDC to an unapproved recipient with `InvalidDestination` in unsigned Devnet simulations.

The member signed a payment using the company-signed APK on the Android emulator through the local Devnet API. Spending decreased by 2.50 USDC, the approved recipient received 2.50 USDC, and the recurring allowance had 2.50 USDC left. The Activity receipt matched the live allowance account and the [finalized member payment](https://explorer.solana.com/tx/4hUDy3jt4TEooCUrJtALJqrqAVwT1VLRFwEwBELNv4ovWQMW9n6LDmfctvFdwpnuZ678yYt4BQfGgJeZ4Uyz9BjK?cluster=devnet).

The funding administrator used the same APK to revoke that allowance. At finalized commitment, the allowance account was closed. Kinrill refused to prepare a subsequent 1 USDC payment, and an independent unsigned Devnet simulation of the Squads payment failed with `AccountNotInitialized` on the revoked `spending_limit` account. Activity recorded the [finalized revocation](https://explorer.solana.com/tx/5eN1ScHQxu9ufRLjAiUrswVRfzvoab86dpMTREbn3jAkiTYrivsCkibCKnvzhQu3vz8SAPvuqzeZkfpMyYtVzyki?cluster=devnet).

## How Solana Mobile is used

Seeker Connect authorizes the external wallet through Mobile Wallet Adapter. Amounts use integer token units. The application displays the transaction intent, Devnet fee payer and network fee before opening the wallet for signing. If the Devnet simulation reports a different net SOL debit or a credit for the payer, the review shows it alongside the network fee. That balance change includes any account rent and SOL transfers in the simulation. The device and the API share Squads and Kamino SDK code for transaction preparation, simulation and Devnet genesis checks. User keys remain in their wallet.

Android decodes the prepared Solana message before displaying it and again before signing. It derives the program accounts locally using the Solana Mobile SDK and checks payment amounts, USDC mint, recipients, allowance settings, family vaults and Squads proposal identities. It verifies the Kamino action and obligation. For partial withdrawals, the API returns the reserve exchange rate from the snapshot it used to prepare the proposal. Android calculates the expected collateral shares from that rate and the requested amount and checks the result against the instruction. The amount received depends on the rate at execution.

Squads allocates separate spending, savings and credit vaults. A member allowance binds a wallet and recipient allowlist to Circle Devnet USDC. Family administrators create and revoke allowances. A 30-day allowance follows the Squads program’s period. Adding a co-administrator establishes a two-approval threshold. Members can sign a one-time payment request and share it using a QR code or Android’s share sheet. Vault actions that need a Squads proposal have distinct approval and execution steps. Confirmed transactions appear in Activity with links to Explorer.

**Sign and send** delivers the member’s signed request to the family inbox. In Family, a current administrator signs a one-hour read permission to open the shared inbox. Kinrill refreshes it when opening the Family tab and checks the wallet’s current Squads role for each read. Expired requests and requests with an established proposal leave the shared inbox. The original QR and share link remain available. Members can retry a failed delivery from their sent requests without signing again.

A member can select **Ask to use family credit** when requesting a payment. The wallet signature covers the preference and amount. If Spending is short, the administrator can review borrowing for the amount that Spending and existing Credit USDC cannot cover, or choose another funding source. Borrowing still requires a separate Squads proposal and administrator approval. The original payment request remains open until the family proposes its payment.

Editing an allowance starts from its current amount, period and recipients. Kinrill checks the original allowance address before preparing the replacement. When approved and executed, the replacement starts with the full configured amount.

When a wallet has several USDC allowances, **Revoke all for this wallet** reviews the current allowance accounts and removes them in one Squads proposal. If the reviewed set changes before preparation, refresh the family and review it again. Use the individual **Revoke** action for a shared allowance. Its review shows the wallets that lose access when the proposal executes.

Home and Family display the amount used and the next refill time from the Squads period and Devnet clock. Members can open the approved wallet list in Family and start a payment to a listed address. If more than one allowance covers that recipient, Kinrill selects a single allowance that can cover the whole amount and simulates the payment before wallet review.

Family administrators can compare the remaining on-chain allowances with liquid USDC in Spending. Allowances shared by multiple wallets count once. When the total exceeds the balance, Fund shortfall pre-fills a USDC deposit for review in the administrator’s wallet. The funding form shows the destination vault, and the API verifies the Squads family account before preparing a deposit. All allowances draw from the same balance, so spending by one member can reduce the funds available to others.

Administrators can move liquid USDC between Spending, Savings and Credit using Squads proposals. To supply funds from Spending, move them to Savings and execute the transfer before supplying them to Kamino. The proposing wallet covers rent if the receiving vault needs a USDC token account. Android verifies the source and destination vaults and amount before signing. These moves appear in Activity and do not use the household spending budget.

Manage administrators in Family to add or remove a wallet and review changes to the required approvals. Squads applies the current threshold to the change itself. When a removal leaves fewer administrators than the current threshold, the same proposal sets the threshold to the number of remaining administrators. Spending allowances have their own revoke action. Earlier proposals awaiting votes become stale when the configuration changes, while previously approved vault transfers can still be executed or cancelled.

Pending proposals show their Squads details, including allowance amounts, periods, wallets and approved recipients. The Android app includes the reviewed Squads transaction account hash when it requests an approval or execution. The API compares the hash with the account on Devnet before preparing the transaction. If full details are unavailable, open the proposal in Solana Explorer. Kinrill still supports rejection and cancellation through the existing approval rules.

Pending transfers show the native SOL or Circle USDC amount and the receiving address. For USDC, Kinrill verifies the receiving wallet from the associated account creation or the confirmed associated token account. When the recipient wallet cannot be established, the proposal displays its destination token account. These details also appear in the approval and execution reviews.

Invitation and payment links stay available while Android restores the wallet. Kinrill checks on-chain family access before it opens the relevant form. A new member can choose **Show wallet code** on the invitation and share it with the administrator. The reply opens the allowance form for that particular family and wallet. Once the administrator grants the allowance, the member can retry the original invitation. Switching wallets also rechecks pending invitations and approval requests.

Manage vaults in Family to switch between the vaults this wallet has opened or created. Kinrill checks the wallet's access before switching. Vault names are saved on this device for the connected wallet. Balances, spending plans, allowances and activity are shown for the selected vault.

For a shared trip or purchase, use a separate family vault. Settle the remaining Spending USDC among up to four recipients in one Squads proposal. Enter custom amounts, split the balance evenly, or use **Split by contributions** to suggest a proportional split down to a USDC base unit. That estimate uses verified direct USDC deposits into Spending as weights. Administrators can adjust the payout for earlier settlements or funds from other sources. The proposal uses the reviewed amounts and the family's existing approval threshold. The proposing wallet covers any required recipient USDC account rent. Withdraw any liquid SOL through a separate proposal. Once balances and positions are empty and allowances and pending proposals are cleared, archive the vault from Manage vaults. Archiving is reversible on this device and the Squads account remains on-chain.

Scanning a member’s signed payment request adds it to the administrator’s inbox for that family on the device. Plan funding shows the shortfall in Spending and how much liquid USDC can move from Savings or Credit. For the remaining gap, it estimates a redemption using the family’s supplied USDC and current Kamino liquidity, and shows how much the market can lend. Transfers, redemptions and borrowing use separate Squads reviews. The original signed request stays open throughout and leaves the inbox after its payment proposal is confirmed.

Members can reopen a signed request from **Sent requests** and share the same link until it expires. The status view checks finalized Squads state and distinguishes a proposal waiting for votes, an approved proposal awaiting execution, and a completed payment. A new payment proposal contains the signed request's unique hash. The API matches that hash, the transfer and the vault before reporting a result, so another proposal for the same amount and recipient cannot count as this request's payment. Reservations and verified results are available for 30 days after the share link expires. Older proposals without the request marker show that status is unavailable.

In **Sent requests**, the member can choose **Withdraw request** and sign a message with the wallet that sent it. Kinrill removes the request from the family inbox, invalidates the original link and displays the withdrawal in the member's sent history. If an administrator has already prepared a transaction, withdrawal becomes available after finalized expiry and verification that the request never created a Squads proposal. Submitted proposals continue through the family's Squads rules.

A current family administrator can also sign a **Decline request** message before the request creates a Squads proposal. A decline removes the request from the shared inbox and alerts, closes its original link, and shows the outcome in **Sent requests**. If an administrator has prepared a payment, Kinrill waits for finalized expiry and verifies that no proposal was submitted before accepting a decline.

Scan or paste a static Solana Pay transfer QR for Circle Devnet USDC to fill the recipient and any requested amount. Kinrill keeps the scanned values fixed and routes the payment through the family vault with its existing allowance or administrator approval rules. If the code has no amount, the payer enters it before review. When an allowance payment fails preparation, the member sees the reason with the original details and can turn the same payment into a signed request for an administrator. For checkout codes that need merchant reconciliation, use the merchant's supported wallet. Kinrill rejects reference, memo, redirect and hosted transaction requests.

Administrators have the family dashboard, Earn, Credit, Family and Activity. An allowance holder sees their allowance, a QR payment shortcut, payment requests and recent confirmed payments. The member activity view searches that wallet's recent transactions for receipts related to the selected family. Members can contribute USDC to the Credit vault without taking out or managing a loan. The account data on Devnet is public.

## How CoinGecko is used

Mainnet reference prices from CoinGecko drive the test portfolio estimate, monthly budget coverage and SOL price stress test. Each wallet can save a reference currency on this device and use it to see the local value of the portfolio or a member’s USDC allowance. The app labels saved quotes and reports missing prices for the selected currency. Allowances, monthly plans and payments are denominated in Devnet USDC. The API shares a price cache and keeps API keys in the server environment. Kamino market accounts and the protocol’s oracles govern borrowing and liquidation.

The household reserve scenario starts from vault balances when available. It also accepts example or manually entered SOL, SKR and USDC amounts. The SOL and SKR controls show how prices change estimated net assets, budget coverage and the amount of reserve assets that could cover the USDC gap. The conversion estimate uses liquid SOL and the entered hypothetical SKR balance. SOL collateral counts toward valuation only. Spendable USDC stays tied to the entered cash balance. The estimates use mainnet reference prices before fees and slippage.

The simulator also shows the largest direct USDC pool by liquidity among the top Solana pools returned for wrapped SOL and SKR. It displays each pool's total liquidity and 24-hour volume in USD, with a link to its mainnet pool. The backend caches each pool lookup separately. CoinGecko Demo and Pro keys both support authenticated pool data. Without a key, the API uses the public GeckoTerminal feed. Pool liquidity values include both assets, and swaps depend on trade size, pricing and fees. [CoinGecko Demo API reference](https://docs.coingecko.com/demo/reference/top-pools-contract-address)

Credit requests SOL’s 30-day CoinGecko price series through the backend. It calculates the largest observed peak-to-trough decline and lets the household apply that move to its position. The chart identifies the peak and trough. The borrowing screen also projects 30 days of interest using the current variable Kamino borrow APY and an unchanged balance. Before proposing a repayment, compare the outstanding debt with liquid USDC in Credit. A full repayment uses the amount owed at execution, including accrued interest. Pending Kamino proposals identify the asset and operation for reviewers.

For an existing loan, Credit shows Kamino’s reported LTV alongside the liquidation threshold when oracle prices are usable. The low-buffer warning matches the app’s collateral notification and starts at 85% of that threshold. **Test planned borrowing** lets an administrator change SOL collateral, total USDC debt and SOL price before posting funds. Start with the example figures or load the available CoinGecko prices and Kamino market settings. The results are a scenario, with estimated LTV, liquidation buffer and liquidation price. Borrowing availability still comes from Kamino.

## Devnet verification

The native debug APK builds with Compose’s Expressive theme. The app launches on an Android API 35 emulator and connects to Solana Mobile’s Fake Wallet on Devnet. The API reads public prices, verifies the Devnet genesis hash and queries the selected KLend market. It has generated unsigned KLend supply instructions against the selected Devnet market.

The off-chain payment request flow has been exercised with two Fake Wallet accounts. The member signed the request through Mobile Wallet Adapter and Kinrill rendered its QR code. Opening the code as a member prompted a wallet switch. The administrator's inbox showed the exact amount and recipient after verification. This check used a local family fixture with the production signature verifier, which also rejected an altered amount.

Devnet returned usable Pyth quotes for the configured SOL/USDC market. An unsigned simulation of both Kamino reserve refresh instructions accepted the quotes. The API checks the feeds against the market’s price age, confidence, TWAP, and usage settings before it exposes borrowing capacity. The lending setup requires SOL in the Savings vault for account rent and SOL in the Credit vault for account rent and collateral.

The separate administrator-approved payment request, Kamino deposit and redemption, borrowing and repayment paths still require wallet-driven transaction acceptance on Devnet. A signed payment request has one active prepared transaction at a time. After its blockhash expires at finalized commitment, a current administrator can take over when the API verifies that the earlier transaction never created a proposal for this request. If an unrelated Squads operation took the earlier index, the renewed transaction uses the next available index. Kinrill leaves the request blocked if the earlier proposal cannot be ruled out.

The optional chain tests execute the deployed Devnet Squads V4 program locally in LiteSVM. They use synthetic accounts and unsigned simulations. They cover the token and allowance debits, recipient restriction, day reset boundary, revocation, and two-administrator proposals. The payment preparation tests run the same program and verify that a rejected payment never reaches wallet signing.

On the Android API 35 emulator, a member with no family selected scanned a family invite from the virtual rear camera and opened the shared vault. The member then scanned a static Solana Pay QR and reviewed the exact recipient and 2.50 USDC amount. The local Squads program simulated the payment against a synthetic 10 USDC allowance, leaving 7.50 USDC in the simulation. The check stopped at the unsigned review.

In a first-time invitation check, an unapproved wallet generated its reply QR. An administrator with a different vault selected opened the reply and reviewed an 8.50 USDC allowance for the invited wallet in the original family. The local Squads program accepted the unsigned simulation for that family.

In a separate check against the same local Squads program, a 12.50 USDC payment was rejected and kept its original amount and recipient in the form. The member signed those same details as an off-chain request with Fake Wallet.

The two-minute Android walkthrough records both allowance checks, Fake Wallet authorization and request signing, and the member withdrawing the signed request. It also shows live CoinGecko data in the credit and reserve views. The walkthrough labels the placeholder app identity, unsigned payment simulation, and example balances.

```sh
kinrill_fixture_dir=$(mktemp -d)
NO_DNA=1 solana --url devnet program dump SQDS4ep65T869zMMBKyuUq6aD6EgTu8psMjkvj52pCf "$kinrill_fixture_dir/squads-v4.so"
KINRILL_SQUADS_PROGRAM="$kinrill_fixture_dir/squads-v4.so" node --test server/test/squads-svm.test.mjs
```

The optional Kamino test loads the deployed KLend and Farms programs alongside Squads V4. It reads public Devnet reserve and oracle accounts and creates a synthetic family in LiteSVM. It moves USDC from Spending to Savings, supplies it to Kamino, and tests partial and full redemptions. It then posts SOL collateral, borrows USDC, moves the proceeds to Spending and pays a recipient from a member wallet. The program rejects a second payment after the allowance runs out. The repayment uses liquid Savings USDC moved into Credit and a separate member contribution. The family then releases collateral in parts and in full. Each step uses the application's transaction preparation path and applies only the simulated local state. It requires a usable Devnet market with current oracle data and available borrow liquidity.

```sh
NO_DNA=1 solana --url devnet program dump KLend2g3cP87fffoy8q1mQqGKjrxjC8boSyAYavgmjD "$kinrill_fixture_dir/kamino-klend.so"
NO_DNA=1 solana --url devnet program dump FarmsPZpWu9i7Kky8tPN37rs2TpmMrAZrC7S7vJa91Hr "$kinrill_fixture_dir/kamino-farms.so"
KINRILL_SQUADS_PROGRAM="$kinrill_fixture_dir/squads-v4.so" \
  KINRILL_KAMINO_PROGRAM="$kinrill_fixture_dir/kamino-klend.so" \
  KINRILL_FARMS_PROGRAM="$kinrill_fixture_dir/kamino-farms.so" \
  node --test server/test/*.test.mjs
```

Android's unit tests feed the unsigned transactions accepted by those simulations to the same Kotlin verifier the app runs before wallet signing. To regenerate the Android fixture, add `KINRILL_WALLET_REVIEW_FIXTURE=app/src/test/resources/kamino-wallet-review.tsv` to the command above. Then run `./gradlew :app:testDebugUnitTest`.

After a wallet returns a transaction signature, Android saves it and keeps checking while Kinrill is in the foreground. Activity shows the submitting wallet its recent confirmed, failed or expired transactions even when the family ledger has not indexed them yet. When the ledger supplies details for the same signature, Activity shows that receipt. A confirmed proposal is identified separately from its eventual execution. An unseen signature is marked expired only after Devnet’s finalized block height passes its validity height.

Kinrill also records the reviewed message before handing it to the wallet. If the wallet session ends without a signature, Activity checks for that exact message in the fee payer's recent Devnet transactions. Kinrill blocks another wallet handoff for the same operation until recovery finds the receipt or completes a finalized search past the validity height. If the relevant history is unavailable or incomplete, the check remains pending.

An emulator check with a local receipt fixture confirmed that a delayed receipt updated on the fourteenth lookup, checks paused while Kinrill was in the background, and the confirmed and expired results survived a force-stop. Activity displayed one receipt after the fixture supplied the corresponding ledger entry.

With a saved handoff that had no wallet signature, the emulator blocked a second handoff for the same payment. Activity replaced it with a single confirmed receipt when the local fixture returned the matching signature. The recovery route also checked an expired synthetic message against public Devnet.

Activity reads confirmed instructions and USDC balance changes to label allowance payments, vault transfers and Kamino operations. Administrators can filter receipts by wallet or open **View allowance activity** to see records linked to a specific grant. The exact allowance account appears on payment receipts when Kinrill verifies the USDC transfer. Confirmed direct USDC deposits appear under the contributing wallet when its signed transfers match the exact vault credit. Older receipts can identify former members and other contributing wallets.

Choose **Load older activity** to continue through the selected family's available Devnet history. The API tracks each relevant account's position separately. Android adds receipts by transaction signature and keeps the current member filter. Available history depends on the RPC provider's retention.

Activity also records confirmed Squads executions that grant, update or revoke a spending allowance. Open the receipt to see the allowance account and transaction signature. A proposed change appears in the proposals list until it executes. If the original Squads configuration account has been closed or the RPC cannot read it, Activity shows a general settings update and retains the transaction link.

SOL receipts show vault funding, withdrawals and collateral movements in SOL. For Kamino collateral, Activity uses the wrapped SOL transfer executed by the reserve, so the amount on a release receipt is the received SOL. If the RPC cannot establish that transfer, the receipt retains its transaction link and leaves the amount blank.

Open a payment in Activity or Recent payments to see its Devnet transaction signature. Kinrill displays and shares the full recipient wallet and amount when it can match a successful Squads payment to the exact USDC transfer. The shared receipt includes a Solana Explorer link. This lets the recipient verify the payment even when their checkout does not reconcile Squads payments automatically.

For signed extra-payment requests, the server can match the request identifier to a retained reservation, executed proposal and transfer. Device-only Activity has no access to that database. It shows the vault payment without attributing it to the requester. Ordinary allowance receipts use on-chain data to identify the member, allowance and recipient.

Home totals confirmed USDC transfers from the Spending vault to external recipients for the current UTC calendar month. The budget excludes vault funding, transfers between the family's own vaults, and failed payments. The remaining funding gap subtracts both confirmed spending and the current liquid Spending balance from the plan. Kinrill shows spending as unavailable if the RPC cannot provide complete transaction details within its 500-signature window.

A family administrator can sign a shared monthly plan with their wallet. Other administrators see the plan when they open the same vault. Anyone with the Devnet vault address can read the amount. The API checks the signer against the current Squads membership and requires the version that was open when editing began. The plan affects the budget display and alerts. On-chain allowances are configured separately. Existing plans saved on a device remain available until an administrator saves a shared plan. The API stores shared plans and payment requests in the SQLite database configured by `KINRILL_APPROVAL_DB`. Budget alerts can notify once per month when confirmed payments reach the plan.

Reserve alerts use fresh CoinGecko prices to check whether net assets can cover one full month. A separate funding alert appears when estimated reserves can cover the remaining plan for the current month and the Spending vault needs more liquid USDC. It accounts for confirmed payments and clears when Spending is funded. Android checks these conditions periodically with WorkManager. Family vault alerts also notify the subscribed administrator about active proposals that need their vote. Tapping a notification opens the pending proposals, household budget, or Credit page for the vault. Kinrill rechecks that the wallet which enabled family alerts is still a Squads administrator, and clears notifications when access is revoked. A setting saved by an older app resumes the next time a verified administrator opens that vault on the device.

**Turn on request alerts** in Family signs a separate seven-day permission for Android to check pending request identifiers through WorkManager. The request alert opens that family’s inbox. The notification contains a generic message, while full request details still require the one-hour inbox permission. Android checks approximately every 15 minutes when system scheduling and connectivity allow. Resolving the pending requests, revoking the administrator, or turning off request alerts clears the notification.

The optional `FamilyAlertsInstrumentedTest` exercises WorkManager and Android system notifications with a loopback API on a dedicated emulator. For this test, build both debug APKs with `-PkinrillApi=http://127.0.0.1:47929`, allow notifications in the emulator, and pass `-e kinrillAlertVerification true` to the instrumentation runner. The test covers simultaneous alerts, stale quotes, notification deduplication, funding, month rollover and cancellation.

Earn matches the Savings vault’s USDC and collateral shares to its confirmed history. On redemption, it allocates principal in proportion to the shares redeemed. Prior realized losses and earnings already shared reduce how much the vault can share. The transfer goes through a Squads proposal and the API checks availability again before execution. If the RPC cannot establish the transaction order or account balances, the earnings estimate and sharing action are unavailable.

The earnings planner estimates the annual split between family spending and continued saving. It uses the supplied USDC and variable Kamino APY as starting assumptions when available. A current administrator can sign a shared percentage for each vault. Administrators see the same split across devices, and anyone with the Devnet vault address can read it. The API verifies the signer and the version that was open when editing started. Older values saved on a device are used until the first shared setting is saved or cleared. The next transfer suggestion applies the split to cumulative net realized earnings, subtracts confirmed shares, and caps the result at redeemed earnings still available in Savings. Administrators can edit the amount before review. Every transfer requires a separate Squads proposal and wallet approval.
