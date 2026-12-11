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


def require(condition, message):
    if not condition:
        raise VerificationError(message)


def https_endpoint(url, name):
    parts = urlsplit(url or "")
    require(parts.scheme == "https" and parts.hostname and parts.username is None and
            not parts.query and not parts.fragment, f"The APK must contain an HTTPS {name} without credentials.")
    return parts


def inspect_manifest(xml):
    manifest = ET.fromstring(xml)
    require(manifest.get("package") == PACKAGE, f"The APK package must be {PACKAGE}.")
    app = manifest.find("application")
    require(app is not None and all(app.get(ANDROID + flag) != "true" for flag in ("debuggable", "testOnly")),
            "Use the non-debuggable, installable review APK.")
    require(app.get(ANDROID + "usesCleartextTraffic") != "true", "The review APK must use normal HTTPS trust.")
    metadata = {node.get(ANDROID + "name"): node.get(ANDROID + "value") for node in app.findall("meta-data")}
    api = metadata.get(PACKAGE + ".API_URL")
    identity = metadata.get(PACKAGE + ".IDENTITY_URL")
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


def inspect_apk(apk, sdk):
    require(apk.is_file(), f"APK file not found at {apk}.")
    tool_names = ("apkanalyzer.bat", "apksigner.bat") if os.name == "nt" else ("apkanalyzer", "apksigner")
    analyzers = sorted(sdk.glob(f"cmdline-tools/*/bin/{tool_names[0]}"))
    signers = sorted(sdk.glob(f"build-tools/*/{tool_names[1]}"),
                     key=lambda path: tuple(map(int, re.findall(r"\d+", path.parent.name))))
    require(analyzers and signers, "Install Android SDK Command-line Tools and Build-Tools, then set ANDROID_HOME.")
    analyzer = next((path for path in analyzers if path.parent.parent.name == "latest"), analyzers[-1])
    xml = subprocess.check_output([str(analyzer), "manifest", "print", str(apk)], text=True, timeout=30)
    report = inspect_manifest(xml)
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


def read_https(url, media_type):
    try:
        request = Request(url, headers={"User-Agent": "Kinrill-Review/1.0", "Accept": media_type})
        with build_opener(NoRedirect()).open(request, timeout=15) as response:
            require(response.status == 200, f"{url} returned HTTP {response.status}.")
            require(response.headers.get_content_type() == media_type, f"{url} did not serve {media_type}.")
            body = response.read(1_000_001)
            require(len(body) <= 1_000_000, f"{url} returned an unexpectedly large response.")
    except HTTPError as error:
        raise VerificationError(f"{url} returned HTTP {error.code}.") from error
    except URLError as error:
        raise VerificationError(f"{url} is unreachable over trusted HTTPS ({error.reason}).") from error
    if media_type == "application/json":
        try:
            return json.loads(body)
        except (ValueError, UnicodeDecodeError) as error:
            raise VerificationError(f"{url} did not return valid JSON.") from error
    return body


def check_services(apk, wallets=(), read=read_https, now=None):
    api = apk["api"]
    identity = urlsplit(apk["identity"])
    origin = f"{identity.scheme}://{identity.netloc}"
    now = int(time.time() * 1000) if now is None else now

    def api_object(path):
        document = read(api + path, "application/json")
        require(isinstance(document, dict), f"{path} must return a JSON object.")
        return document

    health = api_object("/health")
    require(health.get("service") == "kinrill" and health.get("network") == "devnet",
            "The backend is not reporting Kinrill Devnet.")

    addresses = wallets or (PROBE_WALLET,)
    balances = []
    for address in addresses:
        funds = api_object("/api/wallet?" + urlencode({"address": address}))
        require(funds.get("address") == address and funds.get("cluster") == "solana:devnet" and
                all(re.fullmatch(r"\d{1,20}", str(funds.get(asset))) for asset in ("solLamports", "usdc")) and
                isinstance(funds.get("usdcFrozen"), bool), "The wallet endpoint did not confirm Devnet balances.")
        if wallets:
            balances.append({field: funds[field] for field in ("address", "solLamports", "usdc", "usdcFrozen")})

    quotes = api_object("/api/quotes")
    require(quotes.get("source") == "CoinGecko" and quotes.get("stale") is False and isinstance(quotes.get("quotes"), list),
            "CoinGecko spot prices are unavailable or stale.")
    assets = {quote["asset"] for quote in quotes["quotes"]
              if isinstance(quote, dict) and isinstance(quote.get("asset"), str) and
              type(quote.get("usd")) in (int, float) and math.isfinite(quote["usd"]) and quote["usd"] > 0 and
              type(quote.get("updatedAt")) is int and now - 300_000 <= quote["updatedAt"] <= now + 60_000}
    require({"SOL", "SKR", "USDC"} <= assets, "The backend needs current SOL, SKR and USDC prices.")
    history = api_object("/api/market/sol-history")
    samples = history.get("samples")
    drawdown = history.get("drawdown")
    require(history.get("source") == "CoinGecko" and history.get("stale") is False and history.get("days") == 30 and
            isinstance(samples, list) and len(samples) >= 2 and isinstance(drawdown, dict) and
            type(history.get("asOf")) is int and now - 6 * 3_600_000 <= history["asOf"] <= now + 60_000 and
            isinstance(drawdown.get("peak"), dict) and isinstance(drawdown.get("trough"), dict) and
            drawdown["peak"] in samples and drawdown["trough"] in samples and
            type(drawdown.get("fraction")) in (int, float) and 0 <= drawdown["fraction"] < 1,
            "CoinGecko SOL price history or its drawdown data is unavailable.")
    liquidity = api_object("/api/market/reserve-liquidity").get("markets")
    require(isinstance(liquidity, list), "Reserve liquidity did not return a market list.")
    reserve_assets = {market["asset"] for market in liquidity if isinstance(market, dict) and
                      isinstance(market.get("asset"), str) and market.get("source") in ("CoinGecko", "GeckoTerminal") and
                      "pool" in market and market.get("stale") is False and type(market.get("fetchedAt")) is int and
                      now - 300_000 <= market["fetchedAt"] <= now + 60_000}
    require(reserve_assets == {"SOL", "SKR"}, "SOL and SKR reserve liquidity checks are unavailable or stale.")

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
    return {"api": "verified", "asset_links": "verified", "quotes": sorted(assets), "sol_history_days": 30,
            "reserve_liquidity": sorted(reserve_assets), "wallets": balances}


def adb_shell(sdk, serial, *command):
    adb = sdk / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")
    require(adb.is_file(), "Install Android SDK Platform-Tools to check a connected device.")
    return subprocess.check_output([str(adb), "-s", serial, "shell", shlex.join(command)], text=True, timeout=15)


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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--sdk-dir", type=Path, default=os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT"))
    parser.add_argument("--apk-only", action="store_true", help="Inspect the signed APK without checking its deployment.")
    parser.add_argument("--wallet", action="append", default=[], help="Also read this wallet's balances through the deployed API.")
    parser.add_argument("--adb-serial", help="Check the exact APK and its App Links on this connected Android 12+ device.")
    args = parser.parse_args()
    try:
        require(args.sdk_dir is not None, "Set ANDROID_HOME or supply --sdk-dir.")
        require(all(WALLET.fullmatch(address) for address in args.wallet), "Use valid Solana wallet addresses.")
        require(not (args.apk_only and (args.wallet or args.adb_serial)), "--wallet and --adb-serial require deployment checks.")
        apk = inspect_apk(args.apk, args.sdk_dir)
        if not args.apk_only:
            require(public_host(apk["api"]) and public_host(apk["identity"]), "The APK still points to a local or placeholder host.")
            require(urlsplit(apk["identity"]).port in (None, 443), "Android App Links needs the HTTPS identity on port 443.")
        services = {"status": "skipped; APK inspection only"} if args.apk_only else check_services(apk, args.wallet)
        report = {"apk": apk, "deployment": services}
        if args.adb_serial:
            report["device_app_links"] = check_device(apk, partial(adb_shell, args.sdk_dir, args.adb_serial))
        report["device_acceptance"] = "separate wallet connect and sign test"
        print(json.dumps(report, indent=2))
        return 0
    except (VerificationError, ValueError, OSError, ET.ParseError, ArithmeticError, subprocess.SubprocessError) as error:
        print(f"Review verification failed: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
