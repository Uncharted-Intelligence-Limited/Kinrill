import unittest
from pathlib import Path
from email.message import Message
from unittest.mock import MagicMock, patch
from urllib.parse import urlencode

from verify_review import (
    PACKAGE, PATHS, PROBE_WALLET, DeploymentVerificationError, VerificationError, check_device, check_local_device_api,
    check_services, check_device_devnet, inspect_manifest, public_host, read_endpoint,
)


API = "https://api.kinrill.example"
IDENTITY = "https://wallet.kinrill.example"
SIGNER = ":".join(["AB"] * 32)
NOW = 1_800_000_000_000
KAMINO_POSITIONS = API + "/api/kamino/positions?" + urlencode({"family": PROBE_WALLET})
FAMILY = "C9PoR6R67AC8mB4SSa3zRSYCs8sy7FQizsUTe9ocHQdQ"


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

    def check(self, sources, *, family=None):
        apk = {**inspect_manifest(manifest()), "signers": [SIGNER]}
        return check_services(apk, read=lambda url, _: sources[url], now=NOW, family=family)

    @patch("verify_review.subprocess.check_output")
    def test_direct_checks_reject_crashes_and_ignored_instrumentation(self, run):
        for output in ("Process crashed.", "DeviceDevnetTest:I.\nOK (2 tests)", "FAILURES!!!"):
            run.return_value = output
            with self.assertRaises(VerificationError):
                check_device_devnet(Path("/sdk"), "emulator-5554")
        run.return_value = "DeviceDevnetTest:..\nOK (2 tests)"
        self.assertIn("finalized_payment_and_revocation", check_device_devnet(Path("/sdk"), "emulator-5554")["verified"])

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

    def test_device_services_do_not_probe_server_rpc(self):
        sources = self.services()
        del sources[KAMINO_POSITIONS], sources[API + "/api/wallet?" + urlencode({"address": PROBE_WALLET})]
        url = API + "/api/budget/plan?" + urlencode({"address": PROBE_WALLET})
        sources[url] = {"plan": None}
        apk = {**inspect_manifest(manifest()), "signers": [SIGNER]}
        result = check_services(apk, read=lambda url, _: sources[url], now=NOW, device_devnet=True)
        self.assertEqual(result["shared_budget_plan"], "verified")
        self.assertNotIn("wallets", result)
        self.assertNotIn("kamino", result)

    def test_local_devnet_requires_the_debug_manifest_and_exact_reverse_mapping(self):
        loopback = "http://127.0.0.1:47918"
        debug = manifest(application_flags='android:debuggable="true" android:usesCleartextTraffic="true"')
        xml = debug.replace(API, loopback)
        self.assertEqual(inspect_manifest(xml, local_devnet=True)["api"], loopback)
        for endpoint in ("http://127.0.0.1", "http://127.0.0.1:47918/private", "http://10.0.2.2:47918", API):
            with self.subTest(endpoint=endpoint), self.assertRaisesRegex(VerificationError, "127.0.0.1:PORT"):
                inspect_manifest(debug.replace(API, endpoint), local_devnet=True)
        with self.assertRaisesRegex(VerificationError, "debug APK"):
            inspect_manifest(manifest().replace(API, loopback), local_devnet=True)
        reverse = "host-16 tcp:47918 tcp:47918\n"
        health = 'HTTP/1.1 200 OK\r\n\r\n{"service":"kinrill","network":"devnet"}'
        self.assertEqual(check_local_device_api(loopback, reverse, lambda *_: health)["health"], "verified")
        with self.assertRaisesRegex(VerificationError, "Android could not reach"):
            check_local_device_api(loopback, reverse, lambda *_: "")
        with self.assertRaisesRegex(VerificationError, "adb reverse tcp:47918 tcp:47918"):
            check_local_device_api(loopback, "host-16 tcp:47918 tcp:47919\n", lambda *_: health)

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

    @patch("verify_review.build_opener")
    def test_wallet_identity_requires_an_exact_content_type(self, build_opener):
        response = MagicMock(status=200, headers=Message())
        response.read.return_value = b"[]"
        response.headers["Content-Type"] = "application/json; charset=utf-8"
        build_opener.return_value.open.return_value.__enter__.return_value = response
        url = IDENTITY + "/.well-known/assetlinks.json"
        with self.assertRaisesRegex(VerificationError, "exactly application/json"):
            read_endpoint(url, "application/json")
        response.headers.replace_header("Content-Type", "application/json")
        self.assertEqual(read_endpoint(url, "application/json"), [])

    def test_checks_the_supplied_family_and_reports_an_incomplete_ledger(self):
        sources = self.services()
        family_query = "?" + urlencode({"address": FAMILY})
        positions_url = API + "/api/kamino/positions?" + urlencode({"family": FAMILY})
        earnings_url = API + "/api/kamino/earnings?" + urlencode({"family": FAMILY})
        activity_url = API + "/api/activity" + family_query
        family_url = API + "/api/family" + family_query
        budget_url = API + "/api/budget" + family_query
        sources[positions_url] = sources.pop(KAMINO_POSITIONS)
        sources[family_url] = {
            "administrators": [PROBE_WALLET], "threshold": 1,
            "limits": [{"address": FAMILY}, {"address": FAMILY}], "proposals": [{"address": PROBE_WALLET}],
        }
        sources[activity_url] = {"activity": [{"detailsAvailable": True}], "detailsIncomplete": False, "nextCursor": "older"}
        sources[budget_url] = {"startsAt": NOW // 1000, "spend": "0"}
        sources[earnings_url] = {"complete": True, "available": "0", "receipts": []}
        result = self.check(sources, family=FAMILY)
        self.assertEqual(result["family"]["address"], FAMILY)
        self.assertEqual(result["family"]["allowances"], 1)
        self.assertEqual(result["family_activity"], {"confirmed_rows_read": 1, "has_older_activity": True})
        self.assertEqual(result["family_budget"]["spent_usdc_base_units"], "0")
        self.assertEqual(result["family_earnings"]["receipts_read"], 0)

        sources[activity_url]["detailsIncomplete"] = True
        sources[budget_url]["spend"] = None
        sources[earnings_url]["complete"] = False
        with self.assertRaises(DeploymentVerificationError) as failure:
            self.check(sources, family=FAMILY)
        self.assertEqual(set(failure.exception.failures), {"family_activity", "family_budget", "family_earnings"})
        self.assertEqual(failure.exception.verified["family"]["proposals"], 1)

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
