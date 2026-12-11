import unittest
from urllib.parse import urlencode

from verify_review import (
    PACKAGE, PATHS, PROBE_WALLET, DeploymentVerificationError, VerificationError, check_device, check_services, inspect_manifest, public_host,
)


API = "https://api.kinrill.example"
IDENTITY = "https://wallet.kinrill.example"
SIGNER = ":".join(["AB"] * 32)
NOW = 1_800_000_000_000
KAMINO_POSITIONS = API + "/api/kamino/positions?" + urlencode({"family": PROBE_WALLET})


def manifest(link_host="wallet.kinrill.example", application_flags=""):
    data = "".join(f'<data android:path="{path}"/>' for path in PATHS)
    return f"""
    <manifest xmlns:android="http://schemas.android.com/apk/res/android"
      package="{PACKAGE}" android:versionName="0.1.0">
      <application {application_flags}>
        <meta-data android:name="{PACKAGE}.API_URL" android:value="{API}"/>
        <meta-data android:name="{PACKAGE}.IDENTITY_URL" android:value="{IDENTITY}"/>
        <activity>
          <intent-filter android:autoVerify="true">
            <action android:name="android.intent.action.VIEW"/>
            <data android:scheme="https"/><data android:host="{link_host}"/>{data}
          </intent-filter>
        </activity>
      </application>
    </manifest>"""


class ReviewChecksTest(unittest.TestCase):
    def services(self):
        peak = {"at": NOW - 120_000, "usd": 110}
        trough = {"at": NOW - 60_000, "usd": 100}
        return {
            API + "/health": {"service": "kinrill", "network": "devnet"},
            API + "/api/wallet?" + urlencode({"address": PROBE_WALLET}): {
                "cluster": "solana:devnet", "address": PROBE_WALLET, "solLamports": "1", "usdc": "0", "usdcFrozen": False,
            },
            KAMINO_POSITIONS: {
                "market": "9VaMhQPqEjQSByvZfjYFP6iiJLZFKzXTE5MNK9bDg1dr", "chainTime": NOW // 1000,
                "vaultLiquidity": "15000000", "supplyApy": 0.03, "borrowApy": 0.062,
                "oraclePrices": {"SOL": 110, "USDC": 0.9999},
            },
            API + "/api/quotes": {
                "source": "CoinGecko", "stale": False,
                "quotes": [{"asset": asset, "usd": 1, "updatedAt": NOW} for asset in ("SOL", "SKR", "USDC")],
            },
            API + "/api/market/sol-history": {
                "source": "CoinGecko", "stale": False, "days": 30, "samples": [peak, trough], "asOf": trough["at"],
                "drawdown": {"peak": peak, "trough": trough, "fraction": 0.091},
            },
            API + "/api/market/reserve-liquidity": {"markets": [
                {"asset": asset, "source": "GeckoTerminal", "fetchedAt": NOW, "stale": False, "pool": None}
                for asset in ("SOL", "SKR")
            ]},
            IDENTITY + "/.well-known/assetlinks.json": [{
                "relation": ["delegate_permission/common.handle_all_urls"],
                "target": {"namespace": "android_app", "package_name": PACKAGE, "sha256_cert_fingerprints": [SIGNER.lower()]},
            }],
            IDENTITY + "/wallet-icon.webp": b"RIFF0000WEBP",
            **{IDENTITY + path: b'<a id="open-app">Open Kinrill</a>' for path in PATHS},
        }

    def check(self, sources):
        apk = {**inspect_manifest(manifest()), "signers": [SIGNER]}
        return check_services(apk, read=lambda url, _: sources[url], now=NOW)

    def test_reads_apk_hosts_and_rejects_a_wrong_link_host_or_debug_build(self):
        self.assertEqual(inspect_manifest(manifest())["identity"], IDENTITY)
        with self.assertRaisesRegex(VerificationError, "App Links filter"):
            inspect_manifest(manifest(link_host="other.kinrill.example"))
        with self.assertRaisesRegex(VerificationError, "non-debuggable"):
            inspect_manifest(manifest(application_flags='android:debuggable="true"'))
        for url in (API, IDENTITY, "https://127.0.0.1", "https://review.kinrill.test."):
            self.assertFalse(public_host(url))

    def test_checks_api_and_identity_on_the_hosts_packaged_in_the_apk(self):
        result = self.check(self.services())
        self.assertEqual(result["asset_links"], "verified")
        self.assertEqual(result["quotes"], ["SKR", "SOL", "USDC"])
        self.assertEqual(result["kamino"]["vaultLiquidity"], "15000000")

    def test_reports_other_checks_when_wallet_rpc_and_kamino_oracles_fail(self):
        sources = self.services()
        sources[KAMINO_POSITIONS]["oraclePrices"] = None
        apk = {**inspect_manifest(manifest()), "signers": [SIGNER]}

        def read(url, _):
            if url.startswith(API + "/api/wallet?"):
                raise VerificationError("The wallet request returned HTTP 422.")
            return sources[url]

        with self.assertRaises(DeploymentVerificationError) as result:
            check_services(apk, read=read, now=NOW)
        self.assertEqual(set(result.exception.failures), {"wallets", "kamino"})
        self.assertIn("oracle prices", result.exception.failures["kamino"])
        self.assertEqual(result.exception.verified["asset_links"], "verified")
        self.assertEqual(result.exception.verified["sol_history_days"], 30)

    def test_rejects_a_wrong_certificate_or_stale_market_data(self):
        sources = self.services()
        sources[IDENTITY + "/.well-known/assetlinks.json"][0]["target"]["sha256_cert_fingerprints"] = [":".join(["CD"] * 32)]
        with self.assertRaisesRegex(VerificationError, "exact APK signer"):
            self.check(sources)
        sources = self.services()
        sources[API + "/api/quotes"]["quotes"][0]["updatedAt"] = NOW - 300_001
        with self.assertRaisesRegex(VerificationError, "current SOL, SKR and USDC"):
            self.check(sources)

    def test_device_requires_the_exact_installed_apk_and_all_verified_routes(self):
        apk = {**inspect_manifest(manifest()), "apk_sha256": "a1" * 32}
        installed = "/data/app/kinrill/base.apk"
        resolve = ("cmd", "package", "resolve-activity", "--brief", "--user", "current", "--query-flags", "65536",
                   "-a", "android.intent.action.VIEW", "-c", "android.intent.category.BROWSABLE", "-d")
        status = ("pm", "get-app-links", PACKAGE)
        checksum = ("sha256sum", installed)
        outputs = {
            ("pm", "path", "--user", "current", PACKAGE): f"package:{installed}\n",
            status: "    Domain verification state:\n      wallet.kinrill.example: verified\n",
            checksum: f"{apk['apk_sha256']}  {installed}\n",
            **{(*resolve, IDENTITY + path): f"priority=0 isDefault=true\n{PACKAGE}/.MainActivity\n" for path in PATHS},
        }

        def shell(*command):
            return outputs[command]

        self.assertEqual(check_device(apk, shell)["app_links"], list(PATHS))
        outputs[(*resolve, IDENTITY + "/link/pay")] = "android/com.android.internal.app.ResolverActivity\n"
        with self.assertRaisesRegex(VerificationError, "/link/pay directly"):
            check_device(apk, shell)
        outputs[status] = "    Domain verification state:\n      wallet.kinrill.example: approved\n"
        with self.assertRaisesRegex(VerificationError, "has not verified"):
            check_device(apk, shell)
        outputs[checksum] = f"{'b2' * 32}  {installed}\n"
        with self.assertRaisesRegex(VerificationError, "different APK"):
            check_device(apk, shell)


if __name__ == "__main__":
    unittest.main()
