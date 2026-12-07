#!/usr/bin/env python3
"""Helper to obtain a Xiaomi Cloud device token via QR code login."""

import argparse
import json
import os
import subprocess
import sys

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(SCRIPT_DIR, "token_extractor"))

# token_extractor parses sys.argv at import time
_cli = argparse.ArgumentParser()
_cli.add_argument("--qr-out", required=True)
_cli.add_argument("--open-preview", action="store_true")
_cli_args, _ = _cli.parse_known_args()

sys.argv = ["token_extractor.py", "-s", ""]
import token_extractor as te  # noqa: E402


def main() -> int:
    connector = te.QrCodeXiaomiCloudConnector()
    if not connector.login_step_1():
        print("ERROR: Failed to initialize Xiaomi QR login URL.", flush=True)
        return 1

    resp = connector._session.get(connector._qr_image_url, timeout=20)
    if resp.status_code != 200:
        print(f"ERROR: Failed to download QR image (HTTP {resp.status_code}).", flush=True)
        return 1

    qr_path = os.path.abspath(_cli_args.qr_out)
    os.makedirs(os.path.dirname(qr_path), exist_ok=True)
    with open(qr_path, "wb") as f:
        f.write(resp.content)

    if _cli_args.open_preview:
        opener = "open" if sys.platform == "darwin" else ("xdg-open" if sys.platform.startswith("linux") else None)
        if opener:
            subprocess.run([opener, qr_path], check=False)

    print(f"QR_SAVED={qr_path}", flush=True)
    print(f"LOGIN_URL={connector._login_url}", flush=True)
    print("WAITING_FOR_SCAN=1", flush=True)

    if not connector.login_step_3():
        print("ERROR: QR login timed out or was cancelled before scanning.", flush=True)
        return 2

    if not connector.login_step_4():
        print("ERROR: Logged in, but failed to retrieve Xiaomi service token.", flush=True)
        return 3

    print("LOGIN_OK=1", flush=True)

    servers = ["in", "sg", "cn", "de", "us", "ru", "tw", "i2"]
    results = []
    for server in servers:
        all_homes = []
        homes = connector.get_homes(server)
        if homes and homes.get("result") and homes["result"].get("homelist"):
            for h in homes["result"]["homelist"]:
                all_homes.append({"home_id": h["id"], "home_owner": connector.userId})

        dev_cnt = connector.get_dev_cnt(server)
        if (
            dev_cnt
            and dev_cnt.get("result")
            and dev_cnt["result"].get("share")
            and dev_cnt["result"]["share"].get("share_family")
        ):
            for h in dev_cnt["result"]["share"]["share_family"]:
                all_homes.append({"home_id": h["home_id"], "home_owner": h["home_owner"]})

        seen_homes = set()
        for home in all_homes:
            key = (str(home["home_id"]), str(home["home_owner"]))
            if key in seen_homes:
                continue
            seen_homes.add(key)

            devices = connector.get_devices(server, home["home_id"], home["home_owner"])
            device_info = (devices or {}).get("result", {}).get("device_info") or []
            for d in device_info:
                results.append(
                    {
                        "server": server,
                        "name": d.get("name"),
                        "model": d.get("model"),
                        "localip": d.get("localip"),
                        "token": d.get("token"),
                        "mac": d.get("mac"),
                        "did": d.get("did"),
                    }
                )

    print("DEVICES_JSON=" + json.dumps(results), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
