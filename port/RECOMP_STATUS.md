# Shadow of the Tomb Raider Android — Port Status & Verification Ledger

Last updated: **2026-12-11**. This ledger records only what has been verified for **this game**. Earlier versions of this file contained status/benchmark data inherited from the upstream runtime this project was forked from (a different game); those claims did not apply here and have been removed.

## Target

- **Game:** Shadow of the Tomb Raider (PC Steam, AppID `750920`, DirectX 11, launched with `-nolauncher`)
- **Executable:** `SOTTR.exe`, ~38 MB, x86-64 PE32+, ~88,490 functions (`.pdata`), SSE2/XMM only (no AVX/YMM), ~1,005 imports across 38 DLLs
- **Game data:** `.tiger` bigfile archives; full import ~37.8 GB
- **Package:** `ch.plum.sottrrecomp`

## Test Device

- **Redmi Turbo 4 Pro** (Xiaomi 25053RT47C)
- Snapdragon 8s Gen 4 (SM8735) · Adreno 825 · 12 GB RAM / 256 GB storage
- Android 17 (API 37)
- Known-good Vulkan selection: custom Turnip v27 A8xx. Bundled Turnip falls back to the system driver on Adreno 825.

## Architecture

- **CPU:** On-device x86-64 → ARM64 Cranelift Lazy JIT (`jit/`, `libsottrjit.a`, `sottrjit-v4`) with persistent disk code cache. Functions compile on demand as the game reaches them; the cache survives launches and in-place APK updates (stable signing).
- **Graphics:** Direct3D 11 + DXGI → DXVK-Native 1.9.2b (`gfx/dxvk/`, `gfx/hp_d3d11.cpp`) → Vulkan. DXVK is only the D3D11→Vulkan translation layer; game CPU code runs as native ARM64. No Wine/Box64/emulator.
- **Audio:** WASAPI → SDL3 AAudio (init reached; quality unverified).
- **Input:** XInput + Win32 raw input + touch overlay (`PadView.java`) — unverified in gameplay.
- **Win64 runtime:** Clean-room implementations in `runtime/src/` adapted for this game (kernel32/user32/MSVCP/UCRT, offline-faked Steam with AppID `750920`, EOS offline/no-platform, Bink and other DLL stubs/semantics as needed).

## Verification Ledger

### Verified on device — Redmi Turbo 4 Pro, 2026-12-11

| Milestone | Status | Evidence |
|---|---|---|
| Game import (~37.8 GB) into app storage | PASS | Launcher import on device |
| APK stable signing, in-place update without re-copying game data | PASS | Confirmed on device 2026-12-11 |
| Lara Croft face launcher icon in APK | PASS | Installed on device |
| Lazy JIT compiles and caches SOTTR functions | PASS | Cache grew 4,692 → 9,792 → 22,271 functions across runs; persists between launches |
| D3D11 device creation (DXVK-Native 1.9.2b, feature level `0xb000`) | PASS | Device logs |
| DLC/bigfile scan completes | PASS | Device logs after MSVCP stream fixes |
| Display-adapter check passes (SetupDi PCI enumeration) | PASS | `prop=7 -> Display`, HardwareID match, no MessageBox |
| In-game NxApp launcher passed (auto-Enter Play) | PASS | `TR11NxApp launcher window: auto Enter (Play)` |
| Game window + swapchain created | PASS | 2772×1280 native; 960×448 at 540p |
| First DXGI `Present` | PASS | `[dxgi] Present gate: first Present -> 0` |
| Shader / input-layout creation | PASS | 658 `D3DGetInputSignatureBlob` successes in logo-run log |
| libuv init (ntdll symbols, Winsock, `SO_PROTOCOL_INFO`) | PASS | Boot proceeds past previous fatal sites |
| **Opening logos rendered** (Square Enix / Eidos Montréal / Crystal Dynamics / Nixxes) | **PASS** | Device screenshot 2026-12-11 22:56 + log `sottr-log-20261211-225606` (v0.3.9, 540p/low, system Vulkan fallback) |
| Main menu | **NOT VERIFIED** | Crash after logos: `SteamFriends015#7`, guest `0x140fd91c0+0x6c8` |
| Gameplay | **NOT VERIFIED** | — |
| FPS / thermals | **NOT VERIFIED** | No frame-rate measurement yet |
| Saves, controls, audio quality | **NOT VERIFIED** | — |

### Boot blockers fixed so far (2026-12-11, in order)

1. Version-info stubs returned failure → NxApp PreInit exit. Real VERSION implementation.
2. PEB `LoaderLock` NULL → CRT crash. Real critical sections.
3. Bigfile `.nfo` scan infinite loop → MSVCP `setstate`/`clear` no-ops, `_Ipfx` always failing, `sgetc`/`snextc` EOF without reading. Real stream semantics (plus batch Win32 fixes: IOCP, threadpool waits, PulseEvent, overlapped results, LoadLibrary coverage, EOS/Steam offline callbacks, registry, window/message handling).
4. `_Schedule_chore` crash → non-polymorphic `_Threadpool_chore` routed to polymorphic handler. Runs `_M_callback` on its own guest thread.
5. "No display adapter installed" exit → SetupDi PCI enumeration empty, then `SPDRP_CLASS` mismatch, then HardwareID mismatch caused by stream formatting printing decimal instead of hex (`setw`/`uppercase` ignored), so the game built the wrong ID itself. All fixed; adapter accepted.
6. In-game launcher bitmap gate → `GetObjectW` stub returned 0. Real BITMAP handling + auto-Enter (Play) on the launcher window only.
7. Steam language NULL → `SteamUtils` slot 23 (`GetSteamUILanguage`) returned NULL into unchecked `strcmp`. Returns `"english"`; string functions made NULL-safe.
8. Shader signature crash → `D3DGetInputSignatureBlob` was an `E_FAIL` stub and the game dereferenced the NULL blob. Real DXBC signature extraction + D3DCompiler batch (blob parts, strip, reflection).
9. libuv fatal errors → missing ntdll entry points (`NtDeviceIoControlFile`, `NtQuery/SetInformationFile`, etc.), missing `INTERNET` permission failing socket creation (`WSAENETDOWN`), and `getsockopt(SO_PROTOCOL_INFO)` returning `WSAENOPROTOOPT`. All fixed.
10. **Current:** crash after logos at `SteamFriends015#7` — fix in progress.

### Order of work

Boot first (menu), then gameplay, then FPS/heat, saves, audio, controls. No performance or playability claim is made until measured on device.
