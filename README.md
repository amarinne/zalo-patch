<div align="center">

<img src="assets/zalo-patch-icon.png" width="180" alt="Zalo Patch icon">

# Zalo Patch

</div>

## Features

<details>
<summary><b>Tweaks</b></summary>

| Tweak | |
| :--- | :--- |
| Tab bar | Hides Discovery and Newsfeed; keeps Groups in place. |
| Start in Messages | Opens Messages on launch. |
| Me rows | Hides QR Wallet, zCloud, zStyle, and zBusiness shortcuts. |
| Inbox cleanup | Hides Media Box, Business Box, Official Accounts, zStyle OA, and collapses zCloud banner. |
| Inbox chips | Adds conversation list filters (All, Chats, Groups, OA, Strangers). |
| Popups & UI nags | Suppresses update popups and in-app banners or prompts. |
| Expired files | Keeps on-device chat files accessible after Zalo marks them expired. |
| Media & voice | Sends original-quality photos, unlocks saving restricted media, and raises voice-note quality. |
| Emoji reactions | Adds full Unicode emoji picker to reaction bar. |
| Hide reaction row | Removes reaction bar from long-press message menu. |
| Recalled messages | Keeps recalled 1-on-1, group, and media messages. Server resync can still remove them. |
| Chat translation | Translates incoming and outgoing messages with Google or OpenAI-compatible AI API. |
| Native Mini Chat | Uses Zalo floating chat heads with keyboard layout fixes. |
| Privacy & status | Blocks read receipts, delivery receipts, and typing indicators; adds manual mark-as-read button and private online viewing. |
| Chat safety & limits | Confirms before calling, bypasses conversation protection, unlocks quick-message and multi-select limits. |
| Links | Opens links in default browser or app picker; adds Open with other app on long-tap. |
| Story views | Hides you from story viewer lists. |
| Registered clones | Separate settings for each registered clone in the same Android user. |
| Call recording | Records 1-on-1 calls to `.m4a`. |
| Recording notifications | Notifies when recording starts and saves. |
| Notifications | Blocks promo alerts, adds mark-as-read action, mutes `@All`, adds per-chat cooldown, enables Stranger Box alerts, and logs history. |
| Ad slots | Hides message, feed, story, and video ads. |
| Analytics & network | Disables telemetry, zeroes Advertising ID, blocks Crashlytics logs, and disables DNS-over-HTTPS. |
| Backup | Allows chat backups every 1, 3, 6, or 12 hours and removes Drive media age limits. |
| App-lock grace period | Extends passcode grace period up to 1 hour. |

</details>

## Install

[Supported Zalo versions](https://catalog.eza.dpdns.org/)

- Download [latest release APK](https://github.com/amarinne/zalo-patch/releases/latest).

### Root

- Install [LSPosed/Vector](https://github.com/JingMatrix/Vector/releases/latest).
- Enable Zalo Patch.
- Select Zalo in scope.

### No root

- Install [LSPatch](https://github.com/JingMatrix/LSPatch/releases/latest) (Android 17: [LSPatch canary 497](https://github.com/jano22gran-hub/LSPatch/releases/tag/canary-497) or [NPatch](https://github.com/7723mod/NPatch)).
- Patch Zalo in Manager mode (on NPatch, set signature bypass level to **Extreme / Lv3**).
- Install patched Zalo and Zalo Patch in same Android user.
- Enable Zalo Patch for patched Zalo.

> [!WARNING]
> Patched Zalo is re-signed. Replacing official Zalo requires uninstalling it, which deletes its data.

## Usage

- For best experience, do not update Zalo.
- Tweaks are off by default.
- Change tweaks in Zalo Patch or Zalo Settings.
- Tap **Restart Zalo**. Without root, force stop Zalo in App info, then open it.
- For a Zalo clone, add its package name in **Developer tools → Zalo clone packages**, then enable
  Zalo Patch for it.

---

Not affiliated with Zalo or VNG. [MIT License](LICENSE)

[![Telegram](https://img.shields.io/badge/Telegram-Zalo%20Patch-26A5E4?logo=telegram&logoColor=white)](https://t.me/Zalopatch)
