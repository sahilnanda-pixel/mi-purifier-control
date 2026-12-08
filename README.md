# Mi Purifier Control

A native Jetpack Compose Android app to monitor and control compatible **Xiaomi Mi Air Purifiers** directly over your home Wi-Fi using the local **miIO / MIoT** UDP protocol (`54321`)—with **optional Xiaomi Cloud fallback** for remote control away from home.

## Screenshots

| Dashboard | Smart (`<50`) Curve Editor | Purifier & AQI Setup |
| :---: | :---: | :---: |
| <img width="240" alt="Dashboard (Dark)" src="docs/screenshots/dashboard_dark.png" /> | <img width="240" alt="Smart Curve Editor (Dark)" src="docs/screenshots/curve_editor_dark.png" /> | <img width="240" alt="Purifier & AQI Setup (Dark)" src="docs/screenshots/settings_dark.png" /> |
| <img width="240" alt="Dashboard (Light)" src="docs/screenshots/dashboard_light.png" /> | <img width="240" alt="Smart Curve Editor (Light)" src="docs/screenshots/curve_editor_light.png" /> | <img width="240" alt="Purifier & AQI Setup (Light)" src="docs/screenshots/settings_light.png" /> |

**2×1 Home Screen Widget:**

<img width="260" alt="Home Screen Widget" src="docs/screenshots/widget.png" />

## Features

- **Custom `Smart (<50)` Fan Curve (Default Mode)**
  - Active by default on new setups and automatically restored whenever powering the purifier back ON from the dashboard or home-screen widget.
  - Maps indoor PM2.5 across 6 color-coded bands (`0–12.0` Good, `12.1–35.4` Moderate, `35.5–55.4` Sensitive Groups, `55.5–150.4` Unhealthy, `150.5–250.4` Very Unhealthy, `250.5+` Hazardous).
  - Default Keep-`<50` curve ramps up aggressively (`1–3` → `4–10` → `11–14`), reaching Level `14` by `50.0 μg/m³`.
  - Editable Min/Max levels (`0–14`) per band with `±3 μg/m³` hysteresis, `30s` hold window, and immediate escalation when crossing `50 μg/m³`.
  - Optional `connectedDevice` foreground service (`SmartAutoService`) active only while `Smart (<50)` is running (home Wi-Fi-only by default, with an optional Xiaomi Cloud background toggle).
- **Direct Local Wi-Fi + Optional Xiaomi Cloud Control**
  - Prefers direct AES-128-CBC local UDP (`54321`) on home Wi-Fi with zero cloud latency.
  - Optional **Xiaomi Cloud** sign-in (QR code or phone browser login, storing `passToken` / `serviceToken` / `ssecurity` / `userId` / `deviceId` encrypted with **Android Keystore AES-256-GCM**) automatically fails over to encrypted `api.io.mi.com` MIoT calls when away on mobile data or external Wi-Fi—plus auto-fills your purifier's IP, 32-char token, and Cloud DID.
  - Power ON / OFF, `Smart (<50)`, `Mi Auto`, `Sleep`, `Manual` (`1 · Low`, `2 · Med`, `3 · High`), and `Fixed` custom level/RPM sliders (model-dependent).
  - Room PM2.5 (`μg/m³`), Temperature, Humidity, Filter Life %, Motor RPM, Display Brightness, Buzzer, and Child Lock controls.
  - Persists last-known purifier and outdoor state locally for instant startup without blank loading flashes.
- **Nearest Outdoor Air Quality Station (WAQI + Open-Meteo Fallback)**
  - Supports a personal free [WAQI token](https://aqicn.org/data-platform/token/) (`api.waqi.info`) via coarse location or city search, displaying the full station name, distance, outdoor PM2.5 (`μg/m³`, converted from WAQI's US EPA AQI sub-index), secondary AQI/category, and indoor-vs-outdoor ventilation advice.
  - Automatically falls back to keyless Open-Meteo air quality data when no WAQI token is set.
- **Compact 2×1 Home Screen Widget**
  - Shows Room PM2.5, fan level/mode, Outdoor PM2.5 + AQI, and a 1-tap Power button with adaptive Light/Dark tonal band styling.
- **Warm Mineral + Tonal Band Theme**
  - Light and Dark themes crafted around the 6 PM2.5 / AQI chart colors.

## Supported Purifiers

Works with Xiaomi Wi-Fi air purifiers using local **UDP port `54321` AES-128-CBC miIO** + **MIoT `get_properties` / `set_properties`**:

| Purifier Model | Model IDs | Status | Notes |
| --- | --- | --- | --- |
| **Mi Air Purifier 3H** | `zhimi.airpurifier.mb3` | **Verified on hardware** | Includes `siid=13, piid=9` realtime PM2.5 wakeup |
| **Mi Air Purifier 3 / variants** | `ma4`, `mb3a`, `zhimi.airp.mb3a`, `va1`, `vb2` | Mapped (`spec3And3H`, untested) | Derived from `python-miio` MIoT mappings |
| **Mi Air Purifier 3C** | `zhimi.airpurifier.mb4`, `zhimi.airp.mb4a` | Mapped (`spec3C`, untested) | RPM-based `Fixed` control; no Temp/Humidity/Manual levels |
| **Mi Air Purifier 4 / 4 Pro** | `mb5`, `mb5a`, `va2`, `vb4` | Mapped (`spec4Series`, untested) | Reversed LED brightness |
| **Mi Air Purifier 4 Lite** | `zhimi.airpurifier.rma1`, `zhimi.airp.rmb1` | Mapped (`spec4Lite`, untested) | Level-based `Fixed` control; no RPM/Manual levels |

> **Not supported yet:** Non-Xiaomi brands, older pre-MIoT Xiaomi purifiers (`1`, `2`, `2S`, legacy `Pro`), and Bluetooth/Matter-only models. PRs adding verified `siid`/`piid` mappings in [PurifierProfile.kt](app/src/main/kotlin/com/sahil/mipurifier/protocol/PurifierProfile.kt) are welcome!

## Setup (In-App Cloud Sign-In or Manual Local Token)

- **Recommended (In-App Sign-In):** Open **Settings → 1. Remote Control (Xiaomi Cloud)** → tap **Sign in with Xiaomi Account**, approve in your browser (or scan the QR code), and tap your purifier to auto-fill its IP, 32-char LAN token, and Cloud Device ID (`did`), then tap **Test & Save**.
- **Manual / Local-Only (macOS / Linux):**
  ```bash
  chmod +x tools/extract_token.sh
  ./tools/extract_token.sh
  ```
  *(On first run, `extract_token.sh` downloads Piotr Machowski's open-source [Xiaomi-cloud-tokens-extractor](https://github.com/PiotrMachowski/Xiaomi-cloud-tokens-extractor) into `tools/token_extractor/`.)*
- **Windows:** Download and run [Xiaomi-cloud-tokens-extractor](https://github.com/PiotrMachowski/Xiaomi-cloud-tokens-extractor).

1. Enter **`q`** for QR login (or follow the prompt).
2. Scan the QR code in the **Xiaomi Home** app (**Profile** → **Scan**).
3. Copy your purifier's local IP address and 32-char `TOKEN` into the **Settings** screen in this app, then tap **Test & Save**.

## Privacy & Security Design

- **No analytics or ads.** On home Wi-Fi, purifier commands stay local (`UDP 54321`).
- **Optional Xiaomi Cloud sessions:** Only if you choose to sign in for remote access are Xiaomi Cloud requests sent to `account.xiaomi.com` / `*.api.io.mi.com`. Your `passToken`, `ssecurity`, `serviceToken`, `userId`, and `deviceId` stay on-device encrypted with Android Keystore (`AES/GCM/NoPadding`).
- Approximate coordinates (`ACCESS_COARSE_LOCATION`) or manual city search queries are sent only when fetching outdoor AQI from `api.waqi.info` / `open-meteo.com`.

## Building & Testing

Requires Android SDK Platform 36 (`minSdk = 26`, `targetSdk = 36`) and **JDK 17**:

```bash
./gradlew testDebugUnitTest compileDebugAndroidTestKotlin lintDebug assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Contributing

Contributions are welcome—especially physical device tests and MIoT property mappings for `3C`, `4`, `4 Pro`, `4 Lite`, or legacy pre-MIoT adapters.

## License

MIT — see [LICENSE](LICENSE).
