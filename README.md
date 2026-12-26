# SkyChat

**SkyChat** is a modern, client-side Fabric mod for **Minecraft 26.2 and 26.3** built specifically for **Hypixel SkyBlock**. It transforms the default Minecraft chat into a clean, multi-window messaging experience inspired by WhatsApp, Telegram, and Messenger.

> **Author:** ZanoKuro  
> **Targets:** Minecraft `26.2` & `26.3` (Fabric, Java 25, Stonecutter multi-version)  
> **License:** MIT

---

## Features

- **Multi-Window Chat HUD:** Automatically routes `Guild` & `Officer` (top-right), `Party & Co-op` (top-left), and `DM` (bottom-right) into independent messenger-style corner windows with channel accent bars, scissor clipping, cached line wrapping, independent mouse-wheel scrolling, and smooth fade-out.
- **Drag-and-Drop HUD Editor:** Press **`Right Shift`** (or run `/skychat hud`) to drag windows, resize via the bottom-right corner grip, right-click for quick settings (channels, opacity, visibility), and preview with live mock SkyBlock messages. Layouts persist as normalized (`0.0f - 1.0f`) screen ratios in `config/skychat.json`.
- **Custom Chat Filters:** Create keyword (`Contains`, `Starts With`) or pre-compiled `Regex` rules to `Hide` spam, `Route` or `Copy` messages into dedicated windows (such as `Drops`), or `Highlight` alerts with an optional client-side ping sound. Includes 3 disabled-by-default SkyBlock presets and a **Live Filter Tester** inside `/skychat filters`, persisted in `config/skychat_filters.json`.
- **Client-Side Timestamps & Full Interaction Preservation:** Prepends local client time (`[HH:mm]` or `[HH:mm:ss]`) in dark gray while keeping all original Hypixel colors, `Style` trees, `ClickEvent` actions, and `HoverEvent` tooltips working inside every HUD window.
- **Emojis & Local Message Reactions:** Type shortcodes (`:fire:`, `:skull:`, `:heart:`) that convert on Space or send, click the compact `☺` Emoji button next to the chat input bar to open the categorized `EmojiPickerWidget` (`Faces`, `Combat`, `Symbols`), and hover any message in chat to toggle local quick-reactions (`👍 ❤️ 😂 🔥 💀`) as pills (`[🔥 1]`) directly below the message.
- **Compact Message Formatting:** Optional toggles to strip redundant channel prefixes (`Guild > `, `Party > `, `Co-op > `, `From ` / `To `), player rank tags (`[VIP+]`, `[MVP++]`, `[YOUTUBE]`, `[ADMIN]`), and guild rank tags (`[GM]`, `[Officer]`, `[TAG]`) while preserving username colors, `ClickEvent`, `HoverEvent`, and `[brackets]` inside the message body.
- **Native Settings, Visibility Controls & Overlay Customization:** Configure global HUD toggle (`Right Control` / `/skychat toggle`), per-window visibility, **Vanilla Chat Mode** (`Keep All`, `Hide Routed Only`, `Hide All`), **Overlay Display Mode** (`Auto-Fade`, `Always Visible`, `Chat Open Only` with per-window overrides), **Overlay Opacity** (`0%–100%`), **Font Size** (`50%–200%` globally with per-window overrides), **Line Spacing** (`0px–6px`), **Compact Mode**, **Hide in F3 Debug**, **Show in Container GUIs** (AH/Bazaar/Chests), and timestamp format (`HH:mm` / `HH:mm:ss`) via `/skychat config` or through **Mod Menu** (no external config library required).

---

## Screenshots

<!-- Replace placeholders below with in-game captures before publishing to GitHub Releases / Modrinth -->
| Multi-Window Messenger HUD | Drag-and-Drop HUD Editor |
| :---: | :---: |
| ![Multi-Window Chat HUD](docs/screenshots/hud-overview.png) | ![HUD Layout Editor](docs/screenshots/hud-editor.png) |

| Custom Chat Filters & Live Tester | Emoji Picker & Quick Reactions |
| :---: | :---: |
| ![Filter Manager Screen](docs/screenshots/filter-manager.png) | ![Emoji Picker and Reactions](docs/screenshots/emoji-reactions.png) |

---

## Hypixel Fair Play Compliance

SkyChat is **100% client-side visual and UX only**:
- Never sends automated chat messages or commands.
- Never spams `/gc` or `/pc` to sync reactions (`LocalReactionProvider` is 100% client-side).
- Does not modify movement, combat, or gameplay packets.

---

## Commands & Keybinds

| Command / Keybind | Description |
| :--- | :--- |
| `Right Shift` | Opens the drag-and-drop HUD layout editor (rebindable in Controls -> SkyChat) |
| `Right Control` | Toggles global SkyChat HUD visibility ON / OFF (rebindable in Controls -> SkyChat) |
| `/skychat` or `/skychat config` | Opens the SkyChat settings screen (visibility, overlay modes, scale, opacity, windows) |
| `/skychat toggle` | Instantly toggles all SkyChat HUD windows ON / OFF |
| `/skychat hud` | Opens the drag-and-drop HUD layout editor |
| `/skychat filters` | Opens the Custom Chat Filter manager & Live Filter Tester |
| `/skychat clearhistory [windowId]` | Clears saved persistent chat history for all windows or a specific window ID |
| `/skychat test` | Injects sample Guild, Officer, Party, Co-op, DM, and Rare Drop messages for offline Singleplayer testing |

---

## Supported Minecraft Targets

| Minecraft | Fabric Loader | Fabric API | Optional Mod Menu | Artifact |
| :--- | :--- | :--- | :--- | :--- |
| `26.2` (`~26.2`) | `>=0.20.1` | `0.161.2+26.2` | `>=20.0.0` | `skychat-<version>+mc26.2.jar` |
| `26.3` (`~26.3`) | `>=0.20.1` | `0.170.0+26.3` | `>=21.0.0` | `skychat-<version>+mc26.3.jar` |

---

## Configuration Files

- `config/skychat.json` — Global preferences (visibility, overlay modes, font size, line spacing, timestamp mode, compact formatting) and normalized HUD window layouts (`0.0f - 1.0f`).
- `config/skychat_filters.json` — Custom chat filter rules and built-in SkyBlock presets.
- `config/skychat/history/<windowId>.json` — Persistent per-window chat history (auto-pruned by count and retention days).

---

## Requirements & Installation

1. Install **Java 25** and **Fabric Loader** (`>= 0.20.1`) for **Minecraft 26.2** or **Minecraft 26.3**.
2. Download and install the matching **Fabric API** version for your Minecraft version.
3. *(Optional)* Install **Mod Menu** (`>= 20.0.0` for 26.2 / `>= 21.0.0` for 26.3) to open SkyChat settings directly from the Mods list.
4. Download the matching `skychat-*+mc26.2.jar` or `skychat-*+mc26.3.jar` from **Modrinth** or **GitHub Releases** and place it in your `.minecraft/mods` folder.

---

## Building from Source (Stonecutter Multi-Version)

SkyChat uses **Stonecutter** to build both `26.2` and `26.3` from one shared codebase (`versions/26.2/gradle.properties` and `versions/26.3/gradle.properties`).

```bash
# Run unit tests and build JARs for BOTH Minecraft 26.2 and 26.3
./gradlew test build
# (Equivalent Stonecutter tasks: ./gradlew chiseledTest chiseledBuild)

# Build a single Minecraft version target
./gradlew :26.2:buildAndCollect
./gradlew :26.3:buildAndCollect

# Switch the active IDE target version
./gradlew "Set active project to 26.2"
./gradlew "Set active project to 26.3"
```

On Windows PowerShell, replace `./gradlew` with `.\gradlew.bat`.

Compiled release JARs are collected into `build/libs/`:
- `build/libs/skychat-<version>+mc26.2.jar`
- `build/libs/skychat-<version>+mc26.3.jar`

---

## License

Licensed under the [MIT License](LICENSE). Copyright (c) 2026 ZanoKuro.
