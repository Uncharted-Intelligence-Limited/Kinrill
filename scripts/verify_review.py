#!/usr/bin/env python3
"""Check the exact Kinrill review APK and its read-only Devnet dependencies."""

import argparse
from functools import partial
import hashlib
import ipaddress
import json
import math
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
import time
from urllib.error import HTTPError, URLError
from urllib.parse import urlencode, urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener
import xml.etree.ElementTree as ET


PACKAGE = "com.uncharted.kinrill"
ANDROID = "{http://schemas.android.com/apk/res/android}"
PATHS = ("/link/family", "/link/member", "/link/pay", "/link/approval")
WALLET = re.compile(r"[1-9A-HJ-NP-Za-km-z]{32,44}")
PROBE_WALLET = "11111111111111111111111111111111"


class VerificationError(Exception):
    pass


class DeploymentVerificationError(VerificationError):
    def __init__(self, verified, failures):
        super().__init__("; ".join(f"{check}: {error}" for check, error in failures.items()))
        self.verified = verified
        self.failures = failures


def require(condition, message):
    if not condition:
        raise VerificationError(message)


def https_endpoint(url, name):
    parts = urlsplit(url or "")
    require(parts.scheme == "https" and parts.hostname and parts.username is None and
            not parts.query and not parts.fragment, f"The APK must contain an HTTPS {name} without credentials.")
    return parts


def loopback_endpoint(url):
    parts = urlsplit(url or "")
    require(parts.scheme == "http" and parts.hostname == "127.0.0.1" and parts.port is not None and
            1 <= parts.port <= 65535 and parts.username is None and not parts.path and not parts.query and not parts.fragment,
            "Build the debug APK with an API URL of http://127.0.0.1:PORT.")
    return parts


def inspect_manifest(xml, local_devnet=False):
    manifest = ET.fromstring(xml)
    require(manifest.get("package") == PACKAGE, f"The APK package must be {PACKAGE}.")
    app = manifest.find("application")
    require(app is not None and app.get(ANDROID + "testOnly") != "true", "Use an installable Kinrill APK.")
    metadata = {node.get(ANDROID + "name"): node.get(ANDROID + "value") for node in app.findall("meta-data")}
    api = metadata.get(PACKAGE + ".API_URL")
    identity = metadata.get(PACKAGE + ".IDENTITY_URL")
    if local_devnet:
        require(app.get(ANDROID + "debuggable") == "true" and app.get(ANDROID + "usesCleartextTraffic") == "true",
                "Use the debug APK with cleartext access to the local Devnet API.")
        loopback_endpoint(api)
    else:
        require(app.get(ANDROID + "debuggable") != "true", "Use the non-debuggable, installable review APK.")
        require(app.get(ANDROID + "usesCleartextTraffic") != "true", "The review APK must use normal HTTPS trust.")
        https_endpoint(api, "API URL")
    identity_url = https_endpoint(identity, "wallet identity URL")
    link_filters = [
        item for item in app.findall("./activity/intent-filter")
        if item.get(ANDROID + "autoVerify") == "true" and
        any(action.get(ANDROID + "name") == "android.intent.action.VIEW" for action in item.findall("action"))
    ]
    require(any(
        identity_url.hostname in {node.get(ANDROID + "host") for node in item.findall("data")} and
        "https" in {node.get(ANDROID + "scheme") for node in item.findall("data")} and
        set(PATHS) <= {node.get(ANDROID + "path") for node in item.findall("data")}
        for item in link_filters
    ), "The APK App Links filter must match its wallet identity host and all four link paths.")
    return {"package": PACKAGE, "version": manifest.get(ANDROID + "versionName"), "api": api, "identity": identity}


def inspect_apk(apk, sdk, local_devnet=False):
    require(apk.is_file(), f"APK file not found at {apk}.")
    tool_names = ("apkanalyzer.bat", "apksigner.bat") if os.name == "nt" else ("apkanalyzer", "apksigner")
    analyzers = sorted(sdk.glob(f"cmdline-tools/*/bin/{tool_names[0]}"))
    signers = sorted(sdk.glob(f"build-tools/*/{tool_names[1]}"),
                     key=lambda path: tuple(map(int, re.findall(r"\d+", path.parent.name))))
    require(analyzers and signers, "Install Android SDK Command-line Tools and Build-Tools, then set ANDROID_HOME.")
    analyzer = next((path for path in analyzers if path.parent.parent.name == "latest"), analyzers[-1])
    xml = subprocess.check_output([str(analyzer), "manifest", "print", str(apk)], text=True, timeout=30)
    report = inspect_manifest(xml, local_devnet)
    signing = subprocess.check_output([str(signers[-1]), "verify", "--print-certs", str(apk)], text=True, timeout=30)
    fingerprints = re.findall(r"certificate SHA-256 digest:\s*([0-9a-fA-F]{64})\b", signing)
    require(fingerprints, "Android Build-Tools verified the APK without reporting a SHA-256 signer.")
    report["signers"] = sorted({":".join(key[index:index + 2].upper() for index in range(0, 64, 2))
                                for key in fingerprints})
    report["apk_sha256"] = hashlib.sha256(apk.read_bytes()).hexdigest()
    return report


def public_host(url):
    host = urlsplit(url).hostname.rstrip(".")
    try:
        return ipaddress.ip_address(host).is_global
    except ValueError:
        return "." in host and not host.endswith((".example", ".test", ".invalid", ".localhost", ".local"))


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, _request, _file, _code, _message, _headers, _destination):
        return None


def read_endpoint(url, media_type):
    try:
        request = Request(url, headers={"User-Agent": "Kinrill-Review/1.0", "Accept": media_type})
        with build_opener(NoRedirect()).open(request, timeout=15) as response:
            require(response.status == 200, f"{url} returned HTTP {response.status}.")
            require(response.headers.get_content_type() == media_type, f"{url} did not serve {media_type}.")
            if urlsplit(url).path == "/.well-known/assetlinks.json":
                require(response.headers["Content-Type"] == "application/json",
                        "The wallet identity file must serve exactly application/json for Solana Mobile.")
            body = response.read(1_000_001)
            require(len(body) <= 1_000_000, f"{url} returned an unexpectedly large response.")
    except HTTPError as error:
        raise VerificationError(f"{url} returned HTTP {error.code}.") from error
    except URLError as error:
        raise VerificationError(f"{url} is unreachable ({error.reason}).") from error
    except TimeoutError as error:
        raise VerificationError(f"{url} did not respond before the timeout.") from error
    if media_type == "application/json":
        try:
            return json.loads(body)
        except (ValueError, UnicodeDecodeError) as error:
            raise VerificationError(f"{url} did not return valid JSON.") from error
    return body


def check_health(api_object):
    health = api_object("/health")
    require(health.get("service") == "kinrill" and health.get("network") == "devnet",
            "The backend is not reporting Kinrill Devnet.")
    return "verified"


def check_wallets(api_object, wallets):
    balances = []
    for address in wallets or (PROBE_WALLET,):
        funds = api_object("/api/wallet?" + urlencode({"address": address}))
        require(funds.get("address") == address and funds.get("cluster") == "solana:devnet" and
                all(re.fullmatch(r"\d{1,20}", str(funds.get(asset))) for asset in ("solLamports", "usdc")) and
                isinstance(funds.get("usdcFrozen"), bool), "The wallet endpoint did not confirm Devnet balances.")
        if wallets:
            balances.append({field: funds[field] for field in ("address", "solLamports", "usdc", "usdcFrozen")})
    return balances


def finite_number(value):
    return type(value) in (int, float) and math.isfinite(value)


def check_kamino(api_object, now, family):
    positions = api_object("/api/kamino/positions?" + urlencode({"family": family}))
    market, chain_time = positions.get("market"), positions.get("chainTime")
    require(isinstance(market, str) and WALLET.fullmatch(market) and type(chain_time) is int and
            now - 300_000 <= chain_time * 1000 <= now + 60_000,
            "The Kamino Devnet market could not be read at a current ledger time.")
    rates = [positions.get(field) for field in ("supplyApy", "borrowApy")]
    require(all(finite_number(rate) and rate >= 0 for rate in rates), "The Kamino savings and borrowing rates are unavailable.")
    liquidity = positions.get("vaultLiquidity")
    require(isinstance(liquidity, str) and re.fullmatch(r"\d{1,20}", liquidity) and int(liquidity) > 0,
            "The Kamino Devnet reserve has no available USDC liquidity for the borrowing demo.")
    prices = positions.get("oraclePrices")
    require(isinstance(prices, dict) and all(finite_number(prices.get(asset)) and prices[asset] > 0 for asset in ("SOL", "USDC")),
            "Kamino has no usable Devnet oracle prices for the borrowing demo.")
    return {field: positions[field] for field in ("market", "chainTime", "supplyApy", "borrowApy", "vaultLiquidity")}


def check_family(api_object, family):
    snapshot = api_object("/api/family?" + urlencode({"address": family}))
    administrators, threshold = snapshot.get("administrators"), snapshot.get("threshold")
    require(isinstance(administrators, list) and
            all(isinstance(wallet, str) and WALLET.fullmatch(wallet) for wallet in administrators) and
            type(threshold) is int and 1 <= threshold <= len(administrators),
            "The deployed Squads administrator and approval threshold data is unavailable.")
    limits, proposals = snapshot.get("limits"), snapshot.get("proposals")
    require(isinstance(limits, list) and isinstance(proposals, list) and
            all(isinstance(entry, dict) and isinstance(entry.get("address"), str) and WALLET.fullmatch(entry["address"])
                for entry in limits + proposals),
            "The deployed Squads allowances or proposals are unavailable.")
    return {"address": family, "administrators": len(administrators), "threshold": threshold,
            "allowances": len({entry["address"] for entry in limits}), "proposals": len(proposals)}


def check_family_activity(api_object, family):
    ledger = api_object("/api/activity?" + urlencode({"address": family}))
    rows = ledger.get("activity")
    require(isinstance(rows, list) and ledger.get("detailsIncomplete") is False and
            all(isinstance(row, dict) and row.get("detailsAvailable") is True for row in rows),
            "Confirmed family activity or its transaction details are unavailable.")
    return {"confirmed_rows_read": len(rows), "has_older_activity": ledger.get("nextCursor") is not None}


def check_family_budget(api_object, family):
    budget = api_object("/api/budget?" + urlencode({"address": family}))
    starts_at, spend = budget.get("startsAt"), budget.get("spend")
    require(type(starts_at) is int and starts_at > 0 and isinstance(spend, str) and re.fullmatch(r"\d{1,20}", spend),
            "Confirmed family spending is unavailable for the current budget period.")
    return {"starts_at": starts_at, "spent_usdc_base_units": spend}


def check_family_earnings(api_object, family):
    earnings = api_object("/api/kamino/earnings?" + urlencode({"family": family}))
    receipts, available = earnings.get("receipts"), earnings.get("available")
    require(earnings.get("complete") is True and isinstance(receipts, list) and
            isinstance(available, str) and re.fullmatch(r"\d{1,20}", available),
            "Confirmed Savings history or the amount available to share is unavailable.")
    return {"receipts_read": len(receipts), "shareable_usdc_base_units": available}


def check_quotes(api_object, now):
    quotes = api_object("/api/quotes")
    require(quotes.get("source") == "CoinGecko" and quotes.get("stale") is False and isinstance(quotes.get("quotes"), list),
            "CoinGecko spot prices are unavailable or stale.")
    assets = {quote["asset"] for quote in quotes["quotes"]
              if isinstance(quote, dict) and isinstance(quote.get("asset"), str) and
              finite_number(quote.get("usd")) and quote["usd"] > 0 and
              type(quote.get("updatedAt")) is int and now - 300_000 <= quote["updatedAt"] <= now + 60_000}
    require({"SOL", "SKR", "USDC"} <= assets, "The backend needs current SOL, SKR and USDC prices.")
    return sorted(assets)


def check_sol_history(api_object, now):
    history = api_object("/api/market/sol-history")
    samples = history.get("samples")
    drawdown = history.get("drawdown")
    require(history.get("source") == "CoinGecko" and history.get("stale") is False and history.get("days") == 30 and
            isinstance(samples, list) and len(samples) >= 2 and isinstance(drawdown, dict) and
            type(history.get("asOf")) is int and now - 6 * 3_600_000 <= history["asOf"] <= now + 60_000 and
            isinstance(drawdown.get("peak"), dict) and isinstance(drawdown.get("trough"), dict) and
            drawdown["peak"] in samples and drawdown["trough"] in samples and
            finite_number(drawdown.get("fraction")) and 0 <= drawdown["fraction"] < 1,
            "CoinGecko SOL price history or its drawdown data is unavailable.")
    return history["days"]


def check_reserve_liquidity(api_object, now):
    liquidity = api_object("/api/market/reserve-liquidity").get("markets")
    require(isinstance(liquidity, list), "Reserve liquidity did not return a market list.")
    reserve_assets = {market["asset"] for market in liquidity if isinstance(market, dict) and
                      isinstance(market.get("asset"), str) and market.get("source") in ("CoinGecko", "GeckoTerminal") and
                      "pool" in market and market.get("stale") is False and type(market.get("fetchedAt")) is int and
                      now - 300_000 <= market["fetchedAt"] <= now + 60_000}
    require(reserve_assets == {"SOL", "SKR"}, "SOL and SKR reserve liquidity checks are unavailable or stale.")
    return sorted(reserve_assets)


def check_app_links(apk, read):
    identity = urlsplit(apk["identity"])
    origin = f"{identity.scheme}://{identity.netloc}"
    statements = read(origin + "/.well-known/assetlinks.json", "application/json")
    require(isinstance(statements, list), "Digital Asset Links must be a JSON list.")
    linked = set()
    for statement in statements:
        if not isinstance(statement, dict):
            continue
        target = statement.get("target")
        if isinstance(target, dict) and target.get("namespace") == "android_app" and target.get("package_name") == apk["package"] and \
                isinstance(statement.get("relation"), list) and "delegate_permission/common.handle_all_urls" in statement["relation"] and \
                isinstance(target.get("sha256_cert_fingerprints"), list):
            linked.update(fingerprint.upper() for fingerprint in target["sha256_cert_fingerprints"] if isinstance(fingerprint, str))
    require(set(apk["signers"]) <= linked, "Digital Asset Links does not include the exact APK signer for this package.")
    icon = read(origin + "/wallet-icon.webp", "image/webp")
    require(icon.startswith(b"RIFF") and icon[8:12] == b"WEBP", "The wallet identity icon is not a WebP image.")
    for path in PATHS:
        html = read(origin + path, "text/html")
        require(b'id="open-app"' in html, f"The browser fallback at {path} is missing.")
    return "verified"


def check_services(apk, wallets=(), read=read_endpoint, now=None, family=None, device_devnet=False):
    now = int(time.time() * 1000) if now is None else now

    def api_object(path):
        document = read(apk["api"] + path, "application/json")
        require(isinstance(document, dict), f"{path} must return a JSON object.")
        return document

    checks = {
        "api": partial(check_health, api_object),
        "asset_links": partial(check_app_links, apk, read),
        "wallets": partial(check_wallets, api_object, wallets),
        "kamino": partial(check_kamino, api_object, now, family or PROBE_WALLET),
        "quotes": partial(check_quotes, api_object, now),
        "sol_history_days": partial(check_sol_history, api_object, now),
        "reserve_liquidity": partial(check_reserve_liquidity, api_object, now),
    }
    if device_devnet:
        def shared_plan():
            response = api_object("/api/budget/plan?" + urlencode({"address": PROBE_WALLET}))
            require("plan" in response, "Shared budget plan endpoint unavailable.")
            return "verified"
        checks.pop("wallets")
        checks.pop("kamino")
        checks["shared_budget_plan"] = shared_plan
    if family:
        checks.update({
            "family": partial(check_family, api_object, family),
            "family_activity": partial(check_family_activity, api_object, family),
            "family_budget": partial(check_family_budget, api_object, family),
            "family_earnings": partial(check_family_earnings, api_object, family),
        })
    verified, failures = {}, {}
    for name, check in checks.items():
        try:
            verified[name] = check()
        except VerificationError as error:
            failures[name] = str(error)
    if failures:
        raise DeploymentVerificationError(verified, failures)
    return verified


def adb_command(sdk, serial, *command):
    adb = sdk / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")
    require(adb.is_file(), "Install Android SDK Platform-Tools to check a connected device.")
    return subprocess.check_output([str(adb), "-s", serial, *command], text=True, timeout=15)


def adb_shell(sdk, serial, *command):
    return adb_command(sdk, serial, "shell", shlex.join(command))


def check_local_device_api(api, connections, shell):
    port = loopback_endpoint(api).port
    endpoint = f"tcp:{port}"
    require(any(line.split()[-2:] == [endpoint, endpoint] for line in connections.splitlines()),
            f"Forward the local API with adb reverse {endpoint} {endpoint} on the selected device.")
    # Keep netcat's stdin open long enough to read the loopback response.
    response = shell("sh", "-c", f"{{ printf 'GET /health HTTP/1.0\\r\\nHost: 127.0.0.1:{port}\\r\\n\\r\\n'; sleep 1; }} | "
                     f"toybox nc -w 5 127.0.0.1 {port}")
    headers, _, body = response.replace("\r\n", "\n").partition("\n\n")
    require(re.match(r"HTTP/1\.[01] 200\b", headers), "Android could not reach the local Kinrill API through ADB reverse.")
    try:
        health = json.loads(body)
    except ValueError as error:
        raise VerificationError("Android received an invalid response from the local Kinrill API.") from error
    require(isinstance(health, dict), "Android received an invalid response from the local Kinrill API.")
    return {"reverse_port": endpoint, "health": check_health(lambda _: health)}


def check_device(apk, shell):
    package = apk["package"]
    installed = shell("pm", "path", "--user", "current", package).strip().splitlines()
    require(len(installed) == 1 and installed[0].startswith("package:") and installed[0].endswith("/base.apk"),
            "Install the standalone review APK on the selected Android device.")
    digest = shell("sha256sum", installed[0].removeprefix("package:")).split()
    require(digest and digest[0] == apk["apk_sha256"], "The selected device is running a different APK.")

    identity = urlsplit(apk["identity"])
    status = shell("pm", "get-app-links", package)
    require(any(line.strip() == f"{identity.hostname}: verified" for line in status.splitlines()),
            f"Android has not verified {identity.hostname}. Check pm get-app-links after domain verification.")
    for path in PATHS:
        url = f"{identity.scheme}://{identity.netloc}{path}"
        # Match Android's normal VIEW dispatch, which only considers default handlers.
        resolution = shell("cmd", "package", "resolve-activity", "--brief", "--user", "current", "--query-flags", "65536",
                           "-a", "android.intent.action.VIEW", "-c", "android.intent.category.BROWSABLE", "-d", url)
        require(any(line.strip().startswith(package + "/") for line in resolution.splitlines()),
                f"Android does not open {path} directly in Kinrill for the current device user.")
    return {"installed_apk": "verified", "app_links": list(PATHS)}


def check_device_devnet(sdk, serial):
    # am instrument exits 0 even if the app crashes. Require both tests and no skipped fixtures.
    output = subprocess.check_output([
        str(sdk / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")),
        "-s", serial, "shell", "am", "instrument", "-w", "-e", "devnet", "true",
        "-e", "class", PACKAGE + ".DeviceDevnetTest",
        PACKAGE + ".test/androidx.test.runner.AndroidJUnitRunner",
    ], text=True, timeout=180)
    require("OK (2 tests)" in output and "DeviceDevnetTest:.." in output,
            "Device Devnet checks failed. Install the matching review test APK. " + output[:480])
    return {"rpc": "https://api.devnet.solana.com", "kinrill_api_during_chain_test": "offline.invalid",
            "family": "82jJLZirPEqVoJBxC2iJmSQHaYmKjDws62afukYLd9Ez",
            "verified": ["wallet", "family", "activity", "monthly_spending", "earnings", "positions",
                         "finalized_payment_and_revocation", "revoked_payment_refused", "allowance_simulation",
                         "blockhash_validity", "no_broadcast_method"]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--sdk-dir", type=Path, default=os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT"))
    parser.add_argument("--apk-only", action="store_true", help="Inspect the signed APK without checking its deployment.")
    parser.add_argument("--local-devnet", action="store_true", help="Check a loopback debug APK and its ADB reverse connection.")
    parser.add_argument("--device-devnet", action="store_true", help="Run direct Devnet checks against the installed signed APK and its matching test APK.")
    parser.add_argument("--wallet", action="append", default=[], help="Also read this wallet's balances through the deployed API.")
    parser.add_argument("--family", help="Also check a deployed Devnet Squads family's approvals, allowance and history reads.")
    parser.add_argument("--adb-serial", help="Check the exact APK and its App Links on this connected Android 12+ device.")
    args = parser.parse_args()
    try:
        require(args.sdk_dir is not None, "Set ANDROID_HOME or supply --sdk-dir.")
        require(all(WALLET.fullmatch(address) for address in args.wallet), "Use valid Solana wallet addresses.")
        require(args.family is None or WALLET.fullmatch(args.family), "Use a valid Solana Squads family address.")
        require(not (args.apk_only and (args.wallet or args.family or args.adb_serial)),
                "--wallet, --family and --adb-serial require deployment checks.")
        require(not args.local_devnet or args.apk_only or args.adb_serial,
                "Use --adb-serial to verify the local API connection on the selected device.")
        require(not args.device_devnet or (args.adb_serial and not args.local_devnet and not args.family and not args.wallet),
                "Use --device-devnet with --adb-serial alone for the on-device fixture.")
        apk = inspect_apk(args.apk, args.sdk_dir, args.local_devnet)
        if not args.apk_only:
            require((args.local_devnet or public_host(apk["api"])) and public_host(apk["identity"]),
                    "The APK must contain a public wallet identity and a public review API or a local Devnet API.")
            require(urlsplit(apk["identity"]).port in (None, 443), "Android App Links needs the HTTPS identity on port 443.")
        failures = {}
        services = {"status": "skipped; APK inspection only"}
        if not args.apk_only:
            try:
                services = check_services(apk, args.wallet, family=args.family, device_devnet=args.device_devnet)
            except DeploymentVerificationError as error:
                services = error.verified
                failures.update(error.failures)
        report = {"apk": apk, "deployment": services}
        if args.local_devnet:
            report["network_mode"] = "local_devnet"
        if not args.apk_only and not args.family and not args.device_devnet:
            report["family_acceptance"] = "untested (pass --family with a Devnet Squads address)"
        if args.adb_serial:
            device_shell = partial(adb_shell, args.sdk_dir, args.adb_serial)
            try:
                report["device_app_links"] = check_device(apk, device_shell)
            except (VerificationError, subprocess.SubprocessError) as error:
                failures["device_app_links"] = str(error)
            if args.device_devnet and "device_app_links" in report:
                report["network_mode"] = "device_devnet"
                try:
                    report["device_devnet"] = check_device_devnet(args.sdk_dir, args.adb_serial)
                except (VerificationError, subprocess.SubprocessError) as error:
                    failures["device_devnet"] = str(error)
            if args.local_devnet:
                try:
                    reverse = adb_command(args.sdk_dir, args.adb_serial, "reverse", "--list")
                    report["device_local_api"] = check_local_device_api(apk["api"], reverse, device_shell)
                except (VerificationError, subprocess.SubprocessError) as error:
                    failures["device_local_api"] = str(error)
        report["device_acceptance"] = "separate wallet connect and sign test"
        if failures:
            report["check_errors"] = failures
        print(json.dumps(report, indent=2))
        return 1 if failures else 0
    except (VerificationError, ValueError, OSError, ET.ParseError, ArithmeticError, subprocess.SubprocessError) as error:
        print(f"Review verification failed: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
