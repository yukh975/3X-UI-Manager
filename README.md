# 3X-UI Manager

[Website](https://3xui-manager.com/) · [User guide](https://3xui-manager.com/docs/) · [Version history](https://3xui-manager.com/changelog/)

Native mobile clients for managing [3x-ui](https://github.com/MHSanaei/3x-ui) panels over the REST API — dashboard, inbounds, clients (with QR sharing), nodes, and the Xray config, on the go. **Multi-instance: connect to several panels and switch between them from one app.**

> **Test 3X-UI Manager on Google Play**
>
> **Already installed an APK?** [Migration steps](#android)
>
> Already using 3X-UI Manager? We’d especially value your feedback. We need at least 12 testers to stay enrolled for 14 consecutive days. You can use a phone, tablet or Android TV.
>
> [Join the group](https://groups.google.com/g/3x-ui-manager-alpha) without an invitation, [enroll in the test](https://play.google.com/apps/testing/net.yukh.manager3xui) and [install the app from Google Play](https://play.google.com/store/apps/details?id=net.yukh.manager3xui). Use the same Google account for all three steps.
>
> [Tell us on GitHub](https://github.com/yukh975/3X-UI-Manager/discussions/17) what works well, what slows you down and which bugs you’ve noticed. Even small annoyances you’ve grown used to matter. Keep server addresses, tokens and client details private.

> ✅ **Compatible with 3x-ui panels up to v3.13.0.** The app speaks the panel's stable REST API, so a new panel release does **not** require a new app version — no need to wait for an app update when the panel bumps (the rare exceptions are noted in this app's release notes). Panel **3.13.0** is one: creating Shadowsocks inbounds and MASQUE support need app **v0.15.1** or newer.

This branch (`main`) holds the **Android** app (Kotlin + Jetpack Compose), built straight from the repository root.

![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg) ![Platform: Android 7+](https://img.shields.io/badge/Android-7%2B-3DDC84?logo=android&logoColor=white) ![Made with Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4)

🇷🇺 [Версия на русском](README.ru.md) · 🇨🇳 [中文版](README.zh.md) · 📖 [User manual](docs/3X-UI-MANAGER.en.md) · 📝 [Changelog](CHANGELOG.md)

---

## Download

### Android

**[Download signed APK 26.12.28.97](https://github.com/yukh975/3X-UI-Manager/releases/download/v26.12.28.97/3x-ui-manager-26.12.28.97.apk)**

Install directly without Google Play. If you already have the GitHub APK, install the update over it to keep your connections. Joining the Google Play test is optional.

[F-Droid](https://f-droid.org/packages/net.yukh.xui) · The F-Droid catalog updates separately after its own build and verification.

[Join the group](https://groups.google.com/g/3x-ui-manager-alpha) → [Enroll](https://play.google.com/apps/testing/net.yukh.manager3xui) → [Install from Google Play](https://play.google.com/store/apps/details?id=net.yukh.manager3xui)

### Already installed an APK?

Google signs the Google Play version. It has a different app ID from the old GitHub, GitLab or F-Droid build, so Android can show two identical icons. Connections do not transfer automatically.

1. Before you switch, save each panel’s name, full URL including the path, TLS settings and any custom subscription URL. Keep API tokens in a password manager. If a token is unavailable, create a new one in that panel.
2. To avoid a second icon, first make sure you can sign in to every panel again. Then uninstall the old copy (`net.yukh.xui`) once and install the Google Play version (`net.yukh.manager3xui`). Add your panels again.

Unsure about access or already seeing two icons? Keep the old copy for now. Tap Open in Google Play to launch the new one. Add and test every connection before removing the old copy. Future updates come through Google Play.

**iOS** — [unsigned IPA](https://github.com/yukh975/3X-UI-Manager/releases/download/v26.12.7.87/3x-ui-manager-26.12.7.87.ipa) for sideloading with AltStore or Sideloadly.

Requires a panel running **3x-ui v3.3.0 or newer** (API-token auth); tested through **v3.13.0** (see the compatibility note at the top).

---

## Documentation

A full user manual, written from this app's source — installing, connecting with
an API token, every screen, alerts, privacy, and troubleshooting.

| Manual | Language | Format |
| --- | --- | --- |
| **[3X-UI-MANAGER.en.md](docs/3X-UI-MANAGER.en.md)** · [PDF](docs/pdf/3X-UI-MANAGER.en.pdf) | 🇬🇧 English | Markdown + PDF |
| **[3X-UI-MANAGER.ru.md](docs/3X-UI-MANAGER.ru.md)** · [PDF](docs/pdf/3X-UI-MANAGER.ru.pdf) | 🇷🇺 Русский | Markdown + PDF |
| **[3X-UI-MANAGER.zh.md](docs/3X-UI-MANAGER.zh.md)** · [PDF](docs/pdf/3X-UI-MANAGER.zh.pdf) | 🇨🇳 中文 (Simplified) | Markdown + PDF |

---

## Repository layout

| Branch | What's there |
| --- | --- |
| **`main`** | The **Android** app (this branch). Gradle project at the repo root (`app/`, `build.gradle.kts`, …). |
| **`apple`** | The **Apple / iOS** app — a Kotlin Multiplatform + Compose-MP foundation. |

The 3X-UI panel **user manual** (RU canonical + EN) lives in its own repository, **3X-UI-Manual** — it's unrelated to the manager apps.

The upstream project lives at [MHSanaei/3x-ui](https://github.com/MHSanaei/3x-ui); a private **pure mirror** of it is kept separately as a read-only reference for diffing what changed on a panel upgrade. This repository is the management app only — it carries none of the panel's Go source.

---

## Features

### Connect
- **API token** (Bearer) only — paste a token from the panel. Requires panel **v3.3.0 or newer**.
- **Connect by QR code** scans a code or opens a QR image or JSON file. Verify the panel address before filling in the form and tap **Connect**. The code contains a working API token. Delete the file after use. A saved token cannot be revealed, copied or displayed as a QR code. Choose **Change token** to enter a new one or **Keep current token** to cancel. Changing the panel address requires a fresh entry.
- **Google Play.** Choose **About → Check for updates**. If an update is available, choose **Open in Google Play**. A TV without the store or a browser shows a QR code for the listing. By default checks run daily while the app is open. Choose hourly, weekly or manual checks instead if preferred. Hold the check button or OK on the remote to switch between public (Alpha and Production) and INTERNAL notices. The selection applies to this device only. Google Play determines which builds your account can install.
- **What's new** shows the installed version in Internal. For a newer Alpha or Production version, it loads the exact release notes from yukh.net and saves them for offline reading. **Version history** includes all bundled releases and works offline.
- **Self-signed TLS** toggle for panels with a self-signed certificate.
- **Subscription base URL** field (see [Subscriptions](#subscriptions)).
- The token is stored encrypted (`EncryptedSharedPreferences`, AES-256, key in the Android Keystore).
- **Multiple panels (profiles).** Save several panels and switch between them from the **⇄** button in the top bar — switch the active panel, add another, or remove one.

### Dashboard
- Live server status, polled every 3 s: **Xray** running/stopped + version, one-tap **Restart Xray** (confirmed).
- **CPU**, **Memory**, **Disk** with used/total; **Online** clients, **Net ↑/↓** per second, **TCP/UDP** connection counts, **load average**, **uptime**, public IP.
- Tap any metric card (CPU, Memory, Disk, Load, Net, Connections) → a **history chart** with an interval dropdown (real-time up to 5 h).
- **Traffic this month** — proxied (VPN) traffic for the current month, for the main panel's own inbounds (with the period start date).
- Tap **Online** → list of currently-connected clients, each with the inbound(s) they belong to (refreshes every 3 s).
- **3x-ui panel version** card at the bottom; if an update is available, an **Update** button (confirmed) triggers the panel self-update.
- **Geo databases** — re-download the panel's built-in geo rule files (`geoip.dat`, `geosite.dat`, and the RU/IR variants) individually; the panel restarts Xray after each update (confirmed first).

### Inbounds
- List with per-row **enable/disable** toggle, traffic usage vs quota, client counts.
- **Create / edit / delete** with a structured editor (no raw JSON needed for the common cases):
  - Basics: remark, port, listen IP, protocol, enabled.
  - Limits: traffic limit (GB), traffic reset schedule, expiry (date picker).
  - **Transport**: network (tcp/ws/grpc/httpupgrade/xhttp/kcp) with the relevant fields (ws/httpupgrade path+host, grpc service name).
  - **Security**: none / TLS (SNI) / Reality (dest, server names, short IDs, fingerprint, public/private key).
  - **Sniffing**: enable + destOverride checkboxes.
  - **Advanced (JSON)**: the protocol `settings` (decryption, fallbacks, …). The client list is **not** shown here — clients are managed on the Clients tab and are never touched when you save an inbound.

### Clients
- List with online presence dot, traffic, expiry, last-seen.
- **Search by email** — filter the list by typing part of a name/address.
- **Create / edit / delete** (email/name editable; rename supported): inbound membership (multi-select; attach/detach on save), traffic limit, IP limit, reset period, expiry, Telegram ID, group, comment.
- **Share sheet** (tap a client): a **Subscription** section (QR + link) and an expandable **Connections** section where each server link has its own QR + copy/share.

### Nodes
- Manage remote panels (multi-panel): online status, CPU/RAM/latency, inbound/client counts, **traffic this month** per node.
- **Add / edit / delete**: name, address, port, scheme, base path, API token, TLS verify mode, allow-private-address.

### Xray config (⋮ menu)
Structured editors over the panel's Xray config — each round-trips the **whole** config, preserving sibling and unknown keys. Field sets mirror the panel's own forms. (Needs panel **v3.3.0+**.)
- **Outbounds** — list (add / edit / delete / reorder) + per-protocol forms (vless, vmess, trojan, shadowsocks, socks, http, freedom, blackhole, wireguard) with transport + TLS/REALITY; **import from a `vless://` link**.
- **Routing** — rules (source / dest / inbound → outbound or balancer, reorderable) + routing strategy + route tester.
- **Balancers** — balancers (strategy / selector / fallback) + the Observatory probe settings they drive (own Save button).
- **DNS** — enable, DNS-level options, servers (bare string or full object), FakeDNS pools.
- **General / Logs** — log levels, routing strategy, outbound test URL, traffic-stats toggles.
- **Xray config (raw)** — the full config as JSON, a fallback for anything the forms don't cover (advanced xHTTP, hysteria, reverse, …).

### Backup / restore (⋮ menu)
- **Back up** the panel's whole database (settings, inbounds, clients **and** the Xray config) to a file via the system file picker, and **restore** the panel from one. Engine-agnostic — the panel saves SQLite as `x-ui.db` and PostgreSQL as `x-ui.dump`, and imports either back. Restore confirms first and restarts Xray (a brief connection drop). Works with an API token.

### Panel admin (⋮ menu)
- **Admin account** — change the panel login username + password (current credentials required to confirm).
- **API tokens** — list, create (the plaintext is shown once to copy), enable/disable, delete.
- **Restart panel** — restart the panel service (confirmed; the app reconnects after a few seconds).

### Other
- **App lock**: an optional 4–8 digit passcode (+ biometric unlock) in **Settings** (⋮ menu). It guards the **signed-in panel UI only** — re-locking when the app is backgrounded while connected and on launch when a saved session is restored. It is **not** asked on the Connect screen (signed out) or right after a fresh manual sign-in.
- **Language**: English (default), Russian, or Chinese, switchable in **Settings** (⋮ menu) — no restart needed.
- Confirmation dialog on every **save** and **delete** so nothing changes by accident.

---

## Authentication

The app authenticates with an **API token** (Bearer) only, and is designed for panel **v3.4.x and newer** (tested through **v3.13.0**). There is no login/password mode.

> **Panel v3.3.x users:** the current app version is optimised for **v3.4.x**. For panels on **v3.3.x**, use the last compatible release — **v0.3.23**.

On panel **v3.3.0** the whole management API moved under `/panel/api/*`, which a Bearer token authenticates (as the panel's first admin). So a token covers **everything the app does** — dashboard, inbounds, clients, nodes, the **Xray config editor**, **settings**, **subscription links** and **backup / restore**. A 3x-ui token is **full admin** (there are no read-only or scoped tokens), so guard it like the password.

Create a token in the panel under **Settings → Security → API Token**.

**Why a token (and not login):** a token **doesn't expire on a timer**, so it never drops you mid-session and never re-prompts 2FA — unlike a login session, which lasts `sessionMaxAge` (default **360 min / 6 h**) and then drops. Pre-v3.3.0 panels exposed settings and the Xray config only to a logged-in session, which is why login used to be supported; on v3.3.0+ a token reaches all of it, so the app is now token-only.

The one edge case: if a token is later **disabled or recreated** in the panel, its requests fail with `401`. The app then **returns you to the Connect screen** with a clear "your API token is no longer valid" message and your details pre-filled — re-enter a working token and reconnect. Rare in practice, since tokens don't time out.

---

## Subscriptions

A **subscription link** is one URL that hands a client app *all* of a user's configs and keeps them updated. In 3x-ui it isn't stored — it's built as:

```
<subscription server base>/<client subId>
```

The `subId` is unique per client (the app already has it), so each client gets its own link. The only shared part is the **subscription server base**, which is a panel setting.

- **Auto (panel v3.3.0+):** the app reads the base from the panel automatically over the token — so the subscription QR + link appear per client with no setup.
- **Manual override:** set the base **once** in the connect screen's **Subscription base URL** field when the auto-read doesn't fit — a **reverse proxy** in front of the subscription whose public URI differs from what the panel stores. Enter either:
  - your **reverse-proxy URI** (e.g. `https://sub.example.com/`), or
  - the panel's **Subscription URL** as shown in the panel.

  Then the app builds each client's link as `base + subId`.

**Where to find it in the panel:** *Settings → Subscription* — the enabled state, port, path and domain. The full base typically looks like `https://your-host:2096/sub/` (port/path are whatever you configured). If you use a reverse proxy in front of it, use that public URI instead.

---

## Contributors

- [@venti1112](https://github.com/venti1112) — Simplified Chinese translation of the app, the READMEs and the user manual ([#9](https://github.com/yukh975/3X-UI-Manager/pull/9), [#10](https://github.com/yukh975/3X-UI-Manager/pull/10))

---

© 2026 Yuriy Khachaturian ([yukh.net](https://yukh.net))
