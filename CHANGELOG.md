# Changelog

What changed in each MjaHome release, newest first. Each release also has fuller notes in
[`docs/releases`](docs/releases) and on the [releases page](https://github.com/MrJeffAgency/mjahome/releases).

## Unreleased

## 1.4.2

- Fix RomM's database service (“mysql: not found”, exit 127): the 1.4.1 init script used the `mysql`/`mysqladmin` client names, which no longer exist in the MariaDB 11.4 image (only `mariadb`/`mariadb-admin`). The script now detects the client names that are present.
- Update the pinned apps that had fallen behind upstream: Audiobookshelf 2.39.0, Immich server v3.4.2, n8n 3.5.6, Fireshare 1.10.0-lite, Sonarr develop 5.0.0.3119, Stalwart 1.2.4 / stalwart-cli 2.0.1, filex 0.68.2, and RomM's MariaDB 11.4.14. RomM 5.5.2, Seerr, Prowlarr and Radarr were already current.
- Add a **PPSSPP** tile to the phone home screen: it opens the PPSSPP app (free or Gold) when installed on this phone, otherwise the official ppsspp.org download page. PPSSPP is a standalone Android app, so it is a launcher tile rather than a server module.

See the [1.4.2 release notes](docs/releases/v1.4.2.md).

## 1.4.1

- Fix RomM failing to start with “Host '127.0.0.1' is not allowed to connect to this MariaDB server”: its database service now runs an idempotent init script that ensures the `romm` database/user/grants on every start, so a half-initialized data directory (MariaDB entrypoint init interrupted under proot) repairs itself without losing data.

See the [1.4.1 release notes](docs/releases/v1.4.1.md).

## 1.4.0

- Add a **web gamepad** (`/gamepad`): open it on a second phone and its D-pad/buttons tap the touch controls of a game running on this phone (cast the phone screen to a TV to watch). The relay is an optional Accessibility service that stays off until enabled in Android settings, never reads screen content, and requires the dashboard login like every other route.

See the [1.4.0 release notes](docs/releases/v1.4.0.md).

## 1.3.3

- Movies & TV player now fills almost the whole TV screen (was capped at the 920px wide-dialog width) and gains a **Fullscreen** button in the player footer, translated in the page's five languages.

See the [1.3.3 release notes](docs/releases/v1.3.3.md).

## 1.3.2

- Movies & TV settings now accept TMDB's long v4 Read Access Token (sent as a Bearer header) as well as the short v3 API Key, so **Test key** passes with either credential from the TMDB API page.

See the [1.3.2 release notes](docs/releases/v1.3.2.md).

## 1.3.1

- Add a **Movies & TV** tile to the app's home screen, next to Files, so the library added in 1.3.0 is reachable from the app itself (and on a TV) without hunting through the dashboard sidebar.

See the [1.3.1 release notes](docs/releases/v1.3.1.md).

## 1.3.0

- Add a **Movies & TV** page (`/movies`) to the dashboard: scan up to 20 folders on the phone (up to 5,000 video files, episodes grouped into shows), or paste your own `Title | https://…` / M3U stream list. With a free TMDB API key — kept on the phone, never in the browser — titles are matched against TMDB and posters cached on the phone; nothing is scraped. Play in the page or hand a signed, 6-hour link to an external player such as VLC in the app, and playback position and watched state are remembered. The page's own copy is in English, Português (Brasil), Italiano, Deutsch and العربية.

See the [1.3.0 release notes](docs/releases/v1.3.0.md).

## 1.2.1

- Add an Android TV launcher entry and a 320×180 TV banner, so the app appears on a television's home screen. The build declares a touchscreen optional, and the same APK still installs on phones. Android 8.0 or newer is still required.

See the [1.2.1 release notes](docs/releases/v1.2.1.md).

## 1.2.0

- Added the **MJA AI Server** module, which installs MrJeffAgency's free AI proxy ([free-Ai-code](https://github.com/MrJeffAgency/free-Ai-code)) and serves its OpenAI-compatible API on port 8082 for coding agents and other apps. Its admin page accepts local connections only, so open it on this phone at `http://127.0.0.1:8082/admin` or through an SSH tunnel. The catalog pins a commit, because upstream has no PyPI package or releases.
- Refuse a module install before it starts when the phone lacks the space, naming how much is needed instead of failing part-way with "No space left on device". Home Assistant also no longer keeps a uv wheel cache, so a failed attempt doesn't make the next one run out of space sooner.
- Update the bundled Caddy to v2.11.9 and patch the Go libraries inside Caddy, cloudflared, Tailscale and the bundled SSH server for the December 2026 Go advisories, including go-jose and `golang.org/x/net`.

See the [1.2.0 release notes](docs/releases/v1.2.0.md).

## 1.1.0

- Add the n8n workflow automation and Audiobookshelf modules, both with no exposed first-run page.
- Add Battery guard (experimental): a smart plug keeps a plugged-in phone between two battery levels.
- Support Android 8.0 and 8.1, and add Traditional Chinese (Taiwan) to the phone app.
- Fix Java 21 and 25 failing to start on some Android 12 and 13 phones, so newer Paper versions run.
- Updating a module restarts only that module, keeps it installed throughout, and logs survive restarts and app updates.
- MjaHome Desktop on macOS translates PC shortcuts and presses real media keys.
- Renamed the app to **MjaHome** with the Android package `dev.mjahome` (previously `dev.homedroid`). Because the package changed, this installs as a new app; uninstall the old build after moving anything you need.
- Tailscale: per-app Serve and Funnel routes now persist across restarts and updates. Routes added by hand with `tailscale serve` are replaced on each apply, so set them in the Tailscale settings instead.
- Bookmark a single dashboard menu: hold (or right-click) a menu item and choose **Copy direct link**, then open `http://<phone>:8800/ai`, `/files`, `/deploys` and so on. A direct link shows just that page, with **Open dashboard** back to the full dashboard, and asks for the dashboard password as usual.
- Fix Jellyfin and other services appearing only intermittently on the network: MjaHome keeps
  the multicast lock while the server runs, so SSDP and mDNS discovery is no longer filtered.
- The home screen warns while the server runs and battery optimization may cut the connection with
  the screen off, and opens the allow-background-activity prompt.

See the [1.1.0 release notes](docs/releases/v1.1.0.md).

## 1.0.0

- First stable release: everything from the 0.9 betas.
- Minecraft: choose the Paper version, with the matching Java 17, 21 or 25 runtime, and accept the EULA from the module card.
- Fix Immich's Valkey crash-loop on ARM64 kernels with the copy-on-write bug.
- Fix Syncthing's web UI hanging on Android.
- Add Arabic to the phone app, Direct Share and module search.

See the [1.0.0 release notes](docs/releases/v1.0.0.md).

## 0.9.8.2 beta

- Direct Share sends a batch with one acceptance and can receive large files in Safari over HTTPS.
- Support Android 9 and add filex for share links, file requests and WebDAV.
- Add a Minecraft Java Edition 1.21.4 server with Paper for 64-bit phones.
- Repair Jellyfin artwork dependencies and first login for Radarr, Sonarr and Prowlarr.
- Keep Android responsive during server shutdown and restore Windows 10 Desktop startup.
- Show the total GitHub app downloads on the website.

See the [0.9.8.2 release notes](docs/releases/v0.9.8.2-beta.md).

## 0.9.8.1 beta

- **Direct Share:** browsers with the sharing page open can discover one another on the LAN
  and transfer files without a dashboard login. Plain HTTP works on a trusted LAN, with
  file data encrypted by WebRTC and a notice about device identity.

See the [0.9.8.1 release notes](docs/releases/v0.9.8.1-beta.md).

## 0.9.8 beta

- **Direct Share:** pair browsers with a one-time invitation and send files over an encrypted,
  direct WebRTC connection on the local network.
- **Modules:** the dashboard displays bundled app logos. Eclipse Mosquitto is available with a
  unique default password for MQTT clients. Requested in [#46](https://github.com/MrJeffAgency/mjahome/issues/46).
- **USB storage:** Files can probe known removable mount paths when Android prevents listing
  `/mnt/media_rw`. This follows up on [#42](https://github.com/MrJeffAgency/mjahome/issues/42).

See the [0.9.8 release notes](docs/releases/v0.9.8-beta.md).

## 0.9.7 beta

- **Apps and Modules:** Search by name or ID. The Android app library and web dashboard sort their
  lists alphabetically. Contributed in [#51](https://github.com/MrJeffAgency/mjahome/pull/51).
- **Temperature:** The dashboard and Dock mode skip battery charge gauges when selecting a CPU
  temperature. Contributed in [#49](https://github.com/MrJeffAgency/mjahome/pull/49).
- **USB storage:** MjaHome can discover readable drives that Android mounts under `/mnt/media_rw`
  without publishing an alias under `/storage`. Reported in [#42](https://github.com/MrJeffAgency/mjahome/issues/42).

See the [0.9.7 release notes](docs/releases/v0.9.7-beta.md).

## 0.9.6.9 beta

- **Web hosting:** Caddy defaults to the numeric loopback address `127.0.0.1:2019` for its
  admin API, so startup and reload work on Android devices that cannot resolve `localhost`.
  Existing Caddyfiles keep their contents, and any explicit admin setting still takes precedence.
  Reported in [#44](https://github.com/MrJeffAgency/mjahome/issues/44), with the fix started in
  [#45](https://github.com/MrJeffAgency/mjahome/pull/45).

See the [0.9.6.9 release notes](docs/releases/v0.9.6.9-beta.md).

## 0.9.6.8 beta

- **Vaultwarden:** a self-hosted Bitwarden-compatible password manager, loopback-only with a
  hashed admin token and a setup guide for HTTPS. Apps can declare `"openable": false`.
  By @juniormichieletto in [#39](https://github.com/MrJeffAgency/mjahome/pull/39).
- **Syncthing:** peer-to-peer folder sync with a generated web UI login and telemetry off.
  By @juniormichieletto in [#38](https://github.com/MrJeffAgency/mjahome/pull/38).
- **aria2:** a lightweight torrent client that Radarr, Sonarr and Prowlarr connect to.
  By @blackout314 in [#21](https://github.com/MrJeffAgency/mjahome/pull/21).
- **Cloudflare solver:** passes Cloudflare checks for Prowlarr with the phone's WebView, off by
  default and loopback-only. By @UjjwalBudha in [#36](https://github.com/MrJeffAgency/mjahome/pull/36).
- **Security:** the solver refuses every spelling of a local address and names that resolve to
  one; aria2's RPC listens on this phone only.
- **Website:** the language switcher sits in the top right on phones.

See the [0.9.6.8 release notes](docs/releases/v0.9.6.8-beta.md).

## 0.9.6.6 beta

- **Servers stop restarting in a loop on Android 11 and 12:** where Android's `setsid` forks and
  exits at once, MjaHome now waits with `setsid -w` and stops the real process group.
  Reported in [#31](https://github.com/MrJeffAgency/mjahome/issues/31), fixed in
  [#34](https://github.com/MrJeffAgency/mjahome/pull/34).
- **32-bit phones can install apps again:** on "TLS: server certificate not trusted", MjaHome
  adds the phone's trusted certificates to Alpine's and retries, then falls back to http (package
  signatures are still checked). Reported in [#28](https://github.com/MrJeffAgency/mjahome/issues/28).
- **USB drives show up in Files:** read-only drives and drives missing from Android's storage list
  are now found and labelled "USB drive". Reported in [#24](https://github.com/MrJeffAgency/mjahome/issues/24).
- **Website download links only move once a release is built:** no more "Page not found" while
  the APKs are building. Reported in [#33](https://github.com/MrJeffAgency/mjahome/issues/33).

See the [0.9.6.6 release notes](docs/releases/v0.9.6.6-beta.md).

## 0.9.6.5 beta

- **Local AI starts on Android 17:** every model crashed in a restart loop with
  `CANNOT LINK EXECUTABLE "/system/bin/setsid": cannot locate symbol "_ZNSt3__113__hash_memoryEPKvm"`,
  because the AI runtime's library path also reached Android's own `setsid`. It now reaches only
  llama.cpp. Reported in [#27](https://github.com/MrJeffAgency/mjahome/issues/27).
- **Deleting an app's library takes a typed confirmation:** removing an app or clearing its data
  with "Also delete everything in the library" ticked now shows the folder and every other app
  that uses it, and needs the word "delete" typed, in the Android app and the web dashboard. The
  server refuses the request without it. Prompted by
  [#25](https://github.com/MrJeffAgency/mjahome/issues/25).
- **MjaHome Desktop no longer freezes after Unpair:** Unpair deadlocked the companion, so its
  control page stopped updating and the webcam could not connect. The status page also no longer
  waits on camera settings while holding other locks.
- **The Windows 11 virtual camera works:** "MjaHome Camera" now appears to Windows apps and
  delivers 1280x720 at 30 fps in NV12, YUY2 or RGB32. Before, Windows could not activate it, and
  frames could not reach the Frame Server service that hosts it.
- **Dashboard switches are clear in single-colour themes:** off is an outlined track, on a filled
  one.

See the [0.9.6.5 release notes](docs/releases/v0.9.6.5-beta.md).

## 0.9.6.4 beta

- **Installed apps show whether an update is really available:** each app now shows Update
  (highlighted), Up to date or Checking..., or a notice when the check failed, in which case Update
  stays clickable. A new "Check for updates" button rechecks, and "Update all" updates only the
  outdated apps, one by one, within one restart. Works in both the web dashboard and the Android app.
  Contributed by [@juniormichieletto](https://github.com/juniormichieletto) in
  [#22](https://github.com/MrJeffAgency/mjahome/pull/22).
- **Tailscale now starts on the phones 0.9.6.2 missed:** on some Android 11+ phones Tailscale still
  crashed at startup with `netmon.New: route ip+net: netlinkrib: permission denied`. The fallback
  added in 0.9.6.2 asked Android to open the same kind of network socket that Android blocks, so it
  failed too. It now asks for the address list without that step, the way Android's own
  `getifaddrs` does. If the fallback ever fails, the Tailscale log now shows why instead of only
  the first error. Phones where Tailscale already worked are unaffected. Reported in
  [#17](https://github.com/MrJeffAgency/mjahome/issues/17) and
  [#20](https://github.com/MrJeffAgency/mjahome/issues/20); fix by
  [@juniormichieletto](https://github.com/juniormichieletto) in
  [#23](https://github.com/MrJeffAgency/mjahome/pull/23).
- **Rebuilding native binaries after a patch change** now starts from a clean copy of the cached
  source, so a changed patch no longer clashes with an older one.

See the [0.9.6.4 release notes](docs/releases/v0.9.6.4-beta.md).

## 0.9.6.2 beta

- **Tailscale starts on more phones:** on some Android 11+ phones (reported on Samsung One UI,
  Android 15) the Tailscale module crashed at startup with
  `netmon.New: route ip+net: netlinkrib: permission denied`, because Android blocks the call that
  lists network interfaces. Tailscale now falls back to a call Android still allows. Phones where
  it already worked are unaffected. Reported in
  [#17](https://github.com/MrJeffAgency/mjahome/issues/17).

See the [0.9.6.2 release notes](docs/releases/v0.9.6.2-beta.md).

## 0.9.6.1 beta

- **A calmer sidebar:** the heavy scrollbar on the slim Rail and the sidebar is gone. A soft
  fade on the cut-off edge and a small chevron now show that the menu scrolls.
- **Less empty space on big screens:** the Overview fills wide monitors (the Terminal theme's list
  style used to stop at 820 px), services flow into columns, vitals sit side by side, and content
  is centred instead of hugging the left edge.
- **Fixed:** a stray 1 px page scrollbar on short pages.

See the [0.9.6.1 release notes](docs/releases/v0.9.6.1-beta.md).

## 0.9.6 beta

- **Automated movies and TV:** Prowlarr, Radarr, Sonarr and Jellyseerr (now called Seerr) join
  the app library. Ask for a movie or show and the phone finds it, downloads it with
  qBittorrent and files it in Jellyfin. MjaHome wires the apps together, so there are no API
  keys to copy between them. Sonarr is version 5, Sonarr's test release, because version 4
  can't run on Android. Requested in
  [#15](https://github.com/MrJeffAgency/mjahome/issues/15).
- **Know what each module costs:** typical memory and CPU use on every module, in the
  dashboard, the phone app and [the module table in the README](README.md#how-much-memory-and-cpu-each-module-needs).
- **A tighter phone app:** a denser Overview that fits small phones and spreads out on
  tablets, one-row app actions, and less empty space throughout.
- **Fixed:** the web terminal, which didn't open in 0.9.5.
- **Security updates** for the Go libraries inside Caddy, cloudflared and Tailscale.

See the [0.9.6 release notes](docs/releases/v0.9.6-beta.md).

## 0.9.5 beta

- **A redesigned phone app:** Material 3, wallpaper colours on Android 12+, OLED black and
  burn-in protection. The app library and settings have been rebuilt too.
- **A dashboard you can arrange:** six layouts (sidebar, rail, top bar, split, focus and kiosk),
  13 themes, font choices, overview widgets and a Ctrl/Cmd+K command palette. Preferences live
  on the phone and follow you between browsers.
- **Dock mode:** five clock faces, live server tiles, a red night mode and OLED care. Works
  while charging or as Android’s screen saver. Four status widget sizes and a new clock widget.
- **MacroPads + MjaHome Desktop:** custom phone buttons for your computer, plus a wireless
  phone webcam. Linux, Windows and macOS companion downloads below.
- **Hosting from the dashboard:** add your own domain, keep dynamic DNS (DuckDNS or Cloudflare)
  updated, set firewall rules and read request logs. Go, PHP, Bun and Deno join Node.js, Python
  and static deployments. Upload ZIP/tar archives, trigger deploys from CI, run build pipelines
  and roll deployments across load-balanced cluster phones.
- **MCP and databases:** let AI assistants such as Claude, Cursor and VS Code manage the server
  over MCP, with write tools off until you allow them and an on-phone agent that asks before
  it changes anything. Browse SQLite databases with a schema diagram and a SQL console, or use
  the JSON document store.
- **Your own mail server:** install Stalwart from the app catalog and follow the guided setup
  in the dashboard. It lists the DNS records to copy, runs health checks and shows the settings
  for your mail apps. Many home internet providers block port 25, so you may need a relay.
- **Wi-Fi repeater:** the phone hosts a Wi-Fi Direct network and shares its connection through
  a built-in HTTP, SOCKS5 and PAC proxy. Join with a QR code. It is proxy-based, so apps that
  ignore proxy settings will not work.
- **Security and fixes:** PIN/biometric app lock, Keystore-encrypted secrets, DNS install fixes,
  configurable SSH port, a terminal that works with SSH off, and installed-app updates from
  the phone or dashboard.

- **Camera controls and a custom MacroPads look:** zoom, torch, focus, exposure, white balance
  and presets for the PC webcam; backgrounds, fonts and icons for the button deck.

See the [0.9.5 release notes](docs/releases/v0.9.5-beta.md).

## Older releases

- [0.9.4 beta](docs/releases/v0.9.4-beta.md)
- [0.9.3 beta](docs/releases/v0.9.3-beta.md)
- [0.9.2 beta](docs/releases/v0.9.2-beta.md)
- [0.9.1 beta](docs/releases/v0.9.1-beta.md)
- [0.9.0 beta](docs/releases/v0.9.0-beta.md)
- [0.8.5 beta](docs/releases/v0.8.5-beta.md)
- [0.8.4](docs/releases/v0.8.4.md)
- [0.8.3](docs/releases/v0.8.3.md)
- [0.8.1 beta](docs/releases/v0.8.1-beta.md)
- [0.4.1 beta](docs/releases/v0.4.1-beta.md)
