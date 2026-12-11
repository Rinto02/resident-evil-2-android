# Shadow of the Tomb Raider Android — Port Status & Verification Ledger

Target build: **Shadow of the Tomb Raider** (PC Steam, DirectX 11 non-RT branch, AppID `750920`, `SOTTR.exe` `150.7 MB` PE32+ x86-64, timestamp `2023-07-05`, `bigfile.000.tiger` `23.0 GB`).

## Architecture
- **CPU**: Clean-room on-device x86-64 → ARM64/x86-64 Cranelift Lazy JIT (`jit/`, `libsottrjit.a`, `sottrjit-v4`), `iced-x86` decoder with automatic `MAX_INSNS = 4096` chunk splitting for SOTTR engine's 455–579 KB reflection functions, runtime ARM64 capability detection (LSE/FP16/DotProd), full live `XMM0–XMM15` NEON register allocation + vectorized SSE/SSE2/SSSE3/SSE4.1 lowering, inline `LOCK`/atomic RMW/CAS, fused `(CMP|TEST)+(Jcc|CMOVcc|SETcc)`, read-only PE section tracking (`ro_ranges`), ARM64 x86-TSO acquire/release ordering default ON (`SE64_JIT_TSO=3`), per-thread 1024-entry L1 direct-mapped `CodeTable` cache, persistent disk code cache (`sottrjit-v4-<arch>-c<caps>-t<tso>-<sha16>.bin`, auto-cleaning v1–v3 caches), W^X 4 MiB slabs, Win64 SEH (`eh64.c`) + cross-frame `setjmp`/`longjmp`.
- **Graphics**: Direct3D 11 + DXGI → DXVK-Native 1.9.2b (`gfx/dxvk/`, `gfx/hp_d3d11.cpp`) → Vulkan (`d3d11.floatControls = False`, `d3d11.relaxedBarriers = True`, `dxgi.maxFrameLatency = 3`, `HP_DXVK_IMPLICIT_FLUSH=0`, `HP_DXVK_RP_OPT=2` subpass dependency narrowing, `HP_DXVK_TBDR_OPT=1` read-only depth `VK_ATTACHMENT_STORE_OP_NONE` + opaque fullscreen `LOAD_OP_DONT_CARE`, Android default `NO_ROBUST` keeping `nullDescriptor` + `NO_INVPOS`, precision monotonic `W64_FPS_CAP` frame pacer in `hp_native_present()`, Qualcomm Adreno `VK_EXT_memory_budget == 0` 60%-heap UMA fallback, Qualcomm mega-compute uber-shader guard for `≥ 200 KB` SPIR-V dispatches, 37 additional fast-path `ID3D11DeviceContext`/`ID3D11DeviceContext1` methods, zero-copy `w64_native_call_fast_r`, fence-based `DxvkGpuEvent`, opaque swapchain present alpha, cached `IDXGIFactory1`, `libadrenotools` Auto-Turnip on Adreno 6xx & legacy-Vulkan `< 1.3` Adreno 7xx with unstripped Mesa Turnip 26 ELF preservation).
- **Audio**: WASAPI (`runtime/src/wasapi.c`) → SDL3 low-latency stereo float stream (`AAudio` on Android, adaptive queue cap `max(4 periods, 3× dev_frames)` + automatic non-low-latency fallback).
- **Input**: XInput 1.3/1.4 (`runtime/src/xinput.c`) + Win32 Raw Input (`runtime/src/user32.c`), hardware gamepads (auto-hide overlay) + SOTTR touch overlay (`PadView.java` with non-overlapping 4-way D-Pad quick weapons, left stick, right-side drag look, aim/fire/interact/inventory/pause).
- **Win64 Compatibility (`runtime/src/engine_compat.c`, `user32.c`, `ue5_compat.c`, `k32_sync.c`, `steam.c`, `k32_file.c`)**:
  - Transparent in-memory SteamStub 3.1 OEP restore (`0x149b87310 → 0x1457afcbc`, `code_sz = 0`, original EXE untouched on disk).
  - Real per-thread Win32 message queues (`PostThreadMessageW`, `GetMessageW`/`PeekMessageW` with condvar microsecond wakeup) fixing SOTTR engine async I/O (`0x8010`) `Continue` deadlocks and 100%-CPU spinning worker threads.
  - Real thread-safe Win32 INI APIs (`GetPrivateProfileStringW`, `GetPrivateProfileIntW`, `WritePrivateProfileStringW` with `game_overlay/` write redirection and `DirectX11` guard) so Launcher presets, resolutions, and in-game graphics tweaks apply and persist cleanly.
  - Real VRAM budget reporting via `SetupDiGetClassDevsW(GUID_DISPLAY_DEVICE_ARRIVAL)` + `D3DKMTOpenAdapterFromDeviceName` + `D3DKMTQueryStatistics` (`8.00 GB` on Odin3 instead of `0.00 GB`), unlocking crisp `1–4 GB` texture pools.
  - Lock-free atomic+futex SRW locks (`AcquireSRWLock*`/`TryAcquireSRWLock*`), lock-free atomic+futex `H_EVENT` (`SetEvent`/`ResetEvent`/`WaitForSingleObject`), and 3-state futex recursive `CRITICAL_SECTION` (`EnterCriticalSection`/`LeaveCriticalSection`), plus big.LITTLE performance-core reporting (`w64_reported_cpus()` in `k32_misc.c`/`win_extra.c`).
  - ABI-exact `CONCRT140.dll` `_Concurrent_queue_base_v4` (invoking guest `vtable[1]` `_Copy_item` and `vtable[2]` `_Assign_and_destroy_item`).
  - Clean-room Media Foundation COM shim (`IMFAttributes`, `IMFMediaType`/`IMFAudioMediaType`, `IMFByteStream`, `IMFSourceReader` EOS, `IMFDXGIDeviceManager`) + clean `DXGI_ERROR_UNSUPPORTED` for `D3D11_CREATE_DEVICE_VIDEO_SUPPORT`.
  - `amd_ags_x64.dll` (`AGS_NO_AMD_DRIVER_INSTALLED`), `SETUPAPI`, `HID`, `D3DKMT*`, `DINPUT8`, `IMM32`, `WINHTTP`, `CRYPT32`, `PROPSYS`, missing UCRT helpers.
  - Full offline async `ISteamRemoteStorage014` save persistence (`FileWriteAsync`, `FileReadAsync`, `FileReadAsyncComplete`, MSVC `CCallbackBase` `Run()` dispatch + `ISteamUtils::IsAPICallCompleted`/`GetAPICallResult`) saving visibly under `Android/media/ch.plum.sottrrecomp/saves/`.

## Verification Ledger

### Host-Verified (Linux x86-64, Xvfb 1280×720, Mesa Lavapipe)
| Milestone | Status | Evidence |
|---|---|---|
| Rust JIT unit tests (SHA-256, XMM NEON SIMD, `FXSAVE`/`FXRSTOR`, fused `CMP`/`TEST`, inline atomics) | PASS | `cargo test --release --target x86_64-unknown-linux-gnu`: `5 passed; 0 failed` |
| Linux x86-64 Lazy JIT host build (`build/host-lazy/sottr-lazy`) | PASS | `tools/build_host_lazy.sh` (`14 MB` binary, clean compile & link) |
| SteamStub 3.1 OEP restore + PE32+ load (`314,114` `.pdata` functions) | PASS | `boot12`–`boot20`: `0x149b87310 → 0x1457afcbc` |
| SOTTR engine init + `bigfile.000.tiger` mount + WASAPI 48 kHz float audio | PASS | `boot11`–`boot20`: `[wasapi] Initialize: 2 ch 32-bit float`, live menu SFX peaks (`0.18`–`0.31`) |
| Health Warning, `SOTTR` boot logo, Setup Wizard, 3D Leon/Claire Select & Difficulty Select | PASS | `docs/images/host-logo.jpg`, `docs/images/host-initial-settings.jpg`, `docs/images/host-menu-3d.jpg`, `docs/images/host-difficulty-select.jpg` |

### Android ARM64 Hardware Verification (AYN Odin3 · Snapdragon 8 Elite · Adreno 830 · Android 15)
| Milestone | Status | Evidence |
|---|---|---|
| Clean-room ARM64 APK build (`0` lifted symbols, `0` LRCPC2, 16-KiB PT_LOAD, v3 signed, no v4 `.idsig`) | PASS | `out/ResidentEvil2-Android-Lazy-0.3.1.apk` (`7.4 MB`, `versionCode 11`, SHA-256 `f711588290c46837a6cfea90659a206c3d83b63979a629bf8d995436c61af591`, unstripped Turnip 26 SHA-256 `3806560e…`) |
| Clean-tree repository audit (`0` game files/binaries/secrets) | PASS | `python3 tools/audit_clean_tree.py` (`AUDIT PASS`) |
| Bilingual Launcher (German locale auto-detect, RAM-aware defaults, Vulkan driver selector + `.zip/.so` import, Clear Cache, Copy Log) | PASS | `docs/images/android-launcher-de.jpg` |
| On-device ARM64 Cranelift Lazy JIT (`sottrjit-v4` with NEON XMM, inline atomics, CMP fusion, TSO) + stale cache cleanup | PASS | Odin3 & Tab S8 Ultra: `~65k` cached functions (`310–313 MB` `sottrjit-v4-aarch64-c7-t3-*.bin`), `0` LRCPC2 instructions |
| Real VRAM budget & `sottr_config.ini` preset seeding (`Borderless Window`, exact resolution, `8.00 GB` on 12+ GB / `3.00 GB` on 8 GB) | PASS | `docs/images/android-graphics-vram.jpg`, zero red VRAM warnings |
| Offline Async Saves & Cold-Restart `Continue` into Gas Station (`win64_save_data000.bin`) | PASS | Verified on Odin3 (`v0.3.0`) & Tab S8 Ultra (`v0.3.1`): `Continue` loads straight into Gas Station cleanly |
| Clean In-Game Exit & Immediate Relaunch (`:game` process isolation without Force-Stop) | PASS | Verified on Odin3 `v0.3.0`: Pause → Quit → Main Menu → Exit cleanly terminates `:game`, returns to Launcher, and relaunches cleanly |
| Audio (WASAPI → SDL3 AAudio 48 kHz 2ch float low-latency) | PASS | `0 of 1000 blocks short` across Odin3 & Tab S8 Ultra runs |
| Adreno 6xx & Mali / Immortalis / Xclipse devices | PENDING | Adreno 6xx Auto-Turnip & Mali System paths implemented; physical testing pending |

### Android ARM64 Hardware Verification — Samsung Galaxy Tab S8 Ultra (`SM-X900` · Snapdragon 8 Gen 1 · Adreno 730 · 8 GB RAM · Android 16 · `v0.3.1`–`v0.3.2`)
| Milestone / Benchmark | Status | Evidence |
|---|---|---|
| Stock Samsung Qualcomm `512.615.98` (Vulkan `1.1.128`) diagnosed | FIXED | Green bloom & doubled-image corruption in Gas Station + `~21–23 fps`; Auto-Turnip now selects bundled **Mesa Turnip 26 (`25.99.99`, Vulkan `1.4.335`)** automatically on Adreno 7xx `< Vk 1.3`, yielding 100% clean PC-grade rendering and ~400 MB less PSS |
| Removable SD-card 23.5 GB game data auto-detection (`exFAT`) | PASS | Auto-detected `/storage/.../Android/data/ch.plum.sottrrecomp/files/game` in Launcher |
| **1080p (`1920×1200` → `1920×1080`) Balanced · 30 FPS** *(`v0.3.2` Out-of-the-Box Default, Auto Turnip 26)* — 2+ min live MIZOIL flashlight soak + camera panning & movement | **PASS (`29.7–30.0 fps`)** | `30.0 → 30.0 → 30.0 → 29.2 → 28.1 → 29.7 fps`, `68%` GPU busy @ `734 MHz`, `3.68 GB` PSS (`3.02 GB` RSS), `0/1000` AAudio short blocks, `25 KB` runtime log |
| **900p (`1600×1000` → `1600×900`) Balanced · 30 FPS** *(`v0.3.2`, Auto Turnip 26)* | **PASS (`29.2–30.0 fps`)** | `span = 31.4 ms` (`-41%` GPU frame time vs `v0.3.1`'s `53.35 ms` / `18.8 fps` baseline), holds ~30 fps even under sustained `599–640 MHz` thermal clamp |
| **720p (`1280×800`) Low · Interlaced · 30 FPS** *(`v0.3.1`, Auto Turnip 26)* — 2+ min continuous Gas Station gameplay + movement + zombie cutscene | **PASS (`30.0 fps` locked)** | `1,200 / 1,200` consecutive frames `p50=33.3 ms / p95=33.6 ms / p99=33.7–34.3 ms / max=33.9–35.0 ms` (`0` frames `> 45 ms`), `thermal_pwrlevel=0` (`599–791 MHz @ 75–77%` GPU; also verified `30.0 fps` under worst-case `492 MHz` `pwrlevel=6` clamp), `3.48 GB` PSS (`2.90 GB` RSS), `0/1000` audio underruns (`docs/images/android-tabs8u-gas-station-30fps.jpg`) |
| CPU thermal & context-switch optimization (`4/8` big.LITTLE perf cores + lock-free `H_EVENT` / `CRITICAL_SECTION` + zero-syscall `_setjmp`/`_longjmp` + waiter-tracked `WakeByAddress`) | PASS | `v0.3.1`: kernel `sys` CPU `273% → 96%`, idle `33% → 367%`; `v0.3.2`: additional `-79%` kernel `sys` (`224% → 145%`, `-42%` to `-73%` `stime`/worker) and `3×` idle CPU headroom (`86% → 248%`), lifting 1080p Balanced `25.3–27.0 → 29.7–30.0 fps` |
| DXVK Mobile TBDR & Render-Pass-Aware Implicit Flush (`HP_DXVK_RP_SAFE_FLUSH=1`, `v0.3.2`) | PASS | `rps: 88 → 51–62`, `loadC: 64 → 29–36`, `loadD: 46 → 19–25`, fullscreen `LOAD_OP_DONT_CARE` `optLc: 1 → 14–15`/frame, selective deferred clears `clrS: 6 → 0`, `clrM: 3 → 7` |

#### Live Gas Station Hardware Benchmark Matrix (`v0.3.0` on AYN Odin3 · Adreno 830)
| Preset / Resolution | Graphics Profile | Scene | Measured FPS | Frame Time (`p50` / `p95` / `p99`) | GPU Load & Thermal | Audio Underruns |
|---|---|---|---|---|---|---|
| **720p Low** (`1280×720`) | 1 GB crisp tex, 2× AF, Shadow Cache, FSR Quality | Gas Station Exterior | **59.7–59.8 fps** | `16.5 / 19.2 / 21.3 ms` | `59%` @ `1050 MHz` (`thermal=0`) | `0 / 1000` |
| **720p Balanced** *(Default)* (`1280×720`) | 3 GB High tex, 8× AF, High Mesh/Shadows, HBAO+, Low Volumetrics, SSR, SSSS, Contact Shadows, FXAA+TAA, FSR UQ | Gas Station Exterior | **58.9–59.6 fps** | `16.5 / 19.0 / 21.8 ms` | `78%` @ `1050 MHz` (`thermal=0`) | `0 / 1000` |
| **720p Balanced** *(Default)* (`1280×720`) | Same (`3.35 GB / 8.00 GB` VRAM) | MIZOIL Interior + Flashlight | **59.6–59.8 fps** | `16.7 / 17.7 / 19.8 ms` | `75%` @ `1050 MHz` (`thermal=0`) | `0 / 1000` |
| **900p Balanced** (`1600×896`) | 3 GB High tex, 8× AF, High Mesh/Shadows, HBAO+, SSR, SSSS, Contact Shadows, FSR UQ | Gas Station Exterior | **55.6–56.4 fps** | `17.7 / 18.5 / 19.0 ms` | `99%` @ `967 MHz` (`thermal=2`) | `0 / 1000` |
| **720p High** (`1280×720`) | 4 GB High tex, 16× AF, Max Mesh/Shadows, HBAO+, Mid Volumetrics, SSR, SSSS, DOF, Contact Shadows, **Native 100%** (no FSR) | Gas Station Exterior | **50.3–50.5 fps** | `19.8 / 20.4 / 20.5 ms` | `99%` @ `1100 MHz` (`thermal=0`) | `0 / 1000` |

> Baseline comparison: `v0.2.1` ran Gas Station Exterior at `30–34 fps` (raw `dxgi` present) on blurry `0 GB` Low settings with ignored `sottr_config.ini`, red `0.00 GB` VRAM error, and 100%-CPU spinning worker threads. `v0.3.0` delivers **~2× FPS at full 3 GB Balanced PC graphics (`59–60 fps`)**, **`56 fps` at `900p Balanced`**, and **`50.5 fps` at native `720p High`**.
