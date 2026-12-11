<p align="center">
  <img src="docs/icon_512.png" width="128" alt="Shadow of the Tomb Raider Android Icon" />
</p>

# Shadow of the Tomb Raider — Android ARM64 (Lazy JIT)

**[Deutsch (README.de.md)](README.de.md)**

A native Android ARM64 port-in-progress of **Shadow of the Tomb Raider** (PC Steam, AppID `750920`, DirectX 11) built on an on-device x86-64 → ARM64 Cranelift Lazy JIT plus a clean-room Win64 runtime. No Wine, no Box64, no x86 emulator, and **zero copyrighted game files** in this repository or the APK — you supply your own legally owned PC copy.

> **Legal Notice:** You must own a legal PC copy of *Shadow of the Tomb Raider*. The APK contains only open-source runtime/JIT code and compiles functions on-device from your own `SOTTR.exe` into a persistent local cache. The game is launched with `-nolauncher` and DX11 forced in config.

## Current Status (2026-12-11) — BOOTING, NOT PLAYABLE YET

**The game boots and renders its opening logos on real hardware.** Menu and gameplay are **not yet verified** — the current build crashes shortly after the logo screen. This is an active bring-up, not a finished port. There are no verified FPS numbers yet; any performance claims from the upstream runtime this project was forked from do **not** apply to this game and have been removed from these docs.

### Verified on device (2026-12-11)

- **Device:** Redmi Turbo 4 Pro (Xiaomi 25053RT47C) · Snapdragon 8s Gen 4 (SM8735) · Adreno 825 · 12 GB RAM / 256 GB storage · Android 17 (API 37)
- **Build:** v0.3.9, Lazy JIT `sottrjit-v4`, 540p / low preset / 30 FPS cap, system Vulkan driver (bundled Turnip fell back on Adreno 825; a custom Turnip v27 A8xx driver is the known-good selection on this device)
- **Evidence:** screenshot of the Square Enix / Eidos Montréal / Crystal Dynamics / Nixxes logo screen rendered by the game, plus device log (`sottr-log-20261211-225606`)
- **Reached so far:** game import (~37.8 GB), JIT cache grown to 22,271 compiled functions (of ~88,490 in `SOTTR.exe`; functions compile on demand and persist between launches), D3D11 device creation via DXVK-Native, window + swapchain creation, first `Present`, shader/input-layout creation, audio init, opening logos
- **Current blocker:** crash after the logos in a SteamFriends call (`SteamFriends015#7`, guest `0x140fd91c0`) — fix in progress
- **Not yet verified:** main menu, gameplay, FPS/thermals, saves, controls, audio quality

### Boot progress timeline (2026-12-11)

Each step was found from device logs + static analysis of `SOTTR.exe`, fixed, and re-tested on the device above:

1. Version-info check (`GetFileVersionInfo`/`VerQueryValue`) — real VERSION implementation
2. PEB LoaderLock NULL crash — real critical sections
3. D3D11 device created via DXVK-Native 1.9.2b
4. DLC/bigfile scan hang — MSVCP stream `setstate`/`clear`, `_Ipfx`, `sgetc`/`snextc` semantics
5. `_Schedule_chore` PPL task crash — non-polymorphic `_Threadpool_chore` handling
6. "No display adapter installed" exit — SetupDi PCI enumeration (`SPDRP_CLASS=Display`, exact HardwareID match) and hex stream formatting (`setw`/`uppercase`) so the game constructs the correct adapter ID
7. In-game NxApp launcher bitmap gate — real `GetObjectW` + auto-Enter (Play)
8. Game window + swapchain created (2772×1280 native, 960×448 at 540p)
9. Steam language NULL crash — `SteamUtils` slot 23 returns `"english"`, NULL-safe string functions
10. Shader crash — real `D3DGetInputSignatureBlob` + D3DCompiler batch (blob parts, strip, reflection)
11. libuv fatal errors — missing ntdll entry points, `INTERNET` permission for socket creation, `SO_PROTOCOL_INFO` getsockopt
12. **Opening logos rendered** ← current state; SteamFriends crash next

## Architecture

- **CPU:** On-device x86-64 → ARM64 Cranelift Lazy JIT (`jit/`, `libsottrjit.a`, `sottrjit-v4`) with persistent disk code cache. `SOTTR.exe` is ~38 MB with ~88,490 functions, SSE2/XMM only (no AVX), which the JIT covers. Functions compile as the game reaches them; the cache persists across launches and APK updates.
- **Graphics:** Direct3D 11 + DXGI → DXVK-Native 1.9.2b (`gfx/dxvk/`, `gfx/hp_d3d11.cpp`) → Vulkan. DXVK is only the D3D11→Vulkan translation layer; game CPU code runs as native ARM64.
- **Audio:** WASAPI → SDL3 AAudio (init reached; quality unverified).
- **Input:** XInput + Win32 raw input, touch overlay (`PadView.java`) — unverified in gameplay.
- **Win64 runtime:** Clean-room implementations in `runtime/src/` (kernel32/user32/MSVCP/UCRT/Steam/EOS-offline/Bink stubs and semantics as needed by this game). Steam is faked offline (AppID `750920`); EOS runs offline/no-platform.
- **Launcher:** Import game folder/ZIP, resolution/preset/FPS/driver selection, custom Vulkan driver import, log export. APKs are stable-signed so updates install in place without re-copying game data.

## Required PC Files

Your own PC install folder containing at minimum:
- `SOTTR.exe` (~38 MB, x86-64)
- The `.tiger` bigfile archives (full import is ~37.8 GB)

## Building from Source

CI builds the Lazy JIT APK via GitHub Actions (`.github/workflows/build-lazy-apk.yml`) and uploads it as the `shadow-of-the-tomb-raider-android-lazy-apk` artifact. Local Docker build:

```sh
./build.sh --lazy
```

Run the clean-tree check before committing:

```sh
python3 tools/audit_clean_tree.py
```

## License

Original runtime, JIT glue, Android launcher, and tools are licensed under the [MIT License](LICENSE). This project was forked from an earlier MIT-licensed Android recompilation runtime and adapted for this game. Third-party dependencies fetched at build time (`dxvk-native`, `SDL3`, `libadrenotools`, `Mesa Turnip`, `Cranelift`, `iced-x86`) retain their respective open-source licenses. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

See [port/RECOMP_STATUS.md](port/RECOMP_STATUS.md) for the verification ledger.
