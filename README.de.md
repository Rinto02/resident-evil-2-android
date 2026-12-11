<p align="center">
  <img src="docs/icon_512.png" width="128" alt="Shadow of the Tomb Raider Android Icon" />
</p>

# Shadow of the Tomb Raider — Android ARM64 (Lazy JIT)

**[English (README.md)](README.md)**

Eine native Android-ARM64-Portierung von **Shadow of the Tomb Raider** (PC-Steam, AppID `750920`, DirectX 11) im Aufbau — basierend auf einem On-Device-x86-64→ARM64-Cranelift-Lazy-JIT plus Clean-Room-Win64-Runtime. Ohne Wine, ohne Box64, ohne x86-Emulator und mit **null urheberrechtlich geschützten Spieldateien** im Repository oder in der APK — du stellst deine eigene, legal erworbene PC-Version bereit.

> **Rechtlicher Hinweis:** Es wird deine eigene, legal erworbene PC-Version von *Shadow of the Tomb Raider* benötigt. Die APK enthält ausschließlich Open-Source-Runtime-/JIT-Code und kompiliert Funktionen direkt auf dem Gerät aus deiner eigenen `SOTTR.exe` in einen persistenten lokalen Cache. Gestartet wird mit `-nolauncher`, DX11 ist per Config erzwungen.

## Aktueller Status (11.12.2026) — BOOTET, NOCH NICHT SPIELBAR

**Das Spiel bootet und rendert seine Opening-Logos auf echter Hardware.** Menü und Gameplay sind **noch nicht verifiziert** — der aktuelle Build stürzt kurz nach dem Logo-Screen ab. Dies ist ein aktives Bring-up, keine fertige Portierung. Es gibt noch keine verifizierten FPS-Zahlen; Leistungsangaben aus der Upstream-Runtime, von der dieses Projekt geforkt wurde, gelten **nicht** für dieses Spiel und wurden aus dieser Doku entfernt.

### Auf dem Gerät verifiziert (11.12.2026)

- **Gerät:** Redmi Turbo 4 Pro (Xiaomi 25053RT47C) · Snapdragon 8s Gen 4 (SM8735) · Adreno 825 · 12 GB RAM / 256 GB Speicher · Android 17 (API 37)
- **Build:** v0.3.9, Lazy JIT `sottrjit-v4`, 540p / Niedrig-Preset / 30-FPS-Cap, System-Vulkan-Treiber (gebündeltes Turnip fiel auf der Adreno 825 zurück; ein Custom-Turnip-v27-A8xx-Treiber ist die bekannte gute Auswahl auf diesem Gerät)
- **Beleg:** Screenshot des Square-Enix- / Eidos-Montréal- / Crystal-Dynamics- / Nixxes-Logo-Screens, vom Spiel gerendert, plus Geräte-Log (`sottr-log-20261211-225606`)
- **Bisher erreicht:** Spiel-Import (~37,8 GB), JIT-Cache auf 22.271 kompilierte Funktionen gewachsen (von ~88.490 in der `SOTTR.exe`; Funktionen kompilieren bei Bedarf und bleiben zwischen Starts erhalten), D3D11-Device via DXVK-Native, Fenster + Swapchain, erstes `Present`, Shader-/Input-Layout-Erstellung, Audio-Init, Opening-Logos
- **Aktueller Blocker:** Absturz nach den Logos in einem SteamFriends-Aufruf (`SteamFriends015#7`, Guest `0x140fd91c0`) — Fix in Arbeit
- **Noch nicht verifiziert:** Hauptmenü, Gameplay, FPS/Thermik, Spielstände, Steuerung, Audioqualität

## Architektur

- **CPU:** On-Device-x86-64→ARM64-Cranelift-Lazy-JIT (`jit/`, `libsottrjit.a`, `sottrjit-v4`) mit persistentem Disk-Code-Cache. Die `SOTTR.exe` ist ~38 MB groß mit ~88.490 Funktionen, nur SSE2/XMM (kein AVX), was der JIT abdeckt.
- **Grafik:** Direct3D 11 + DXGI → DXVK-Native 1.9.2b (`gfx/dxvk/`, `gfx/hp_d3d11.cpp`) → Vulkan. DXVK ist nur die D3D11→Vulkan-Übersetzungsschicht; Spiel-CPU-Code läuft als natives ARM64.
- **Audio:** WASAPI → SDL3 AAudio (Init erreicht; Qualität unverifiziert).
- **Eingabe:** XInput + Win32 Raw Input, Touch-Overlay (`PadView.java`) — im Gameplay unverifiziert.
- **Win64-Runtime:** Clean-Room-Implementierungen in `runtime/src/` (kernel32/user32/MSVCP/UCRT/Steam/EOS-offline/Bink nach Bedarf dieses Spiels). Steam wird offline gefakt (AppID `750920`); EOS läuft offline/ohne Plattform.
- **Launcher:** Spielordner-/ZIP-Import, Auflösungs-/Preset-/FPS-/Treiber-Auswahl, Custom-Vulkan-Treiber-Import, Log-Export. APKs sind stabil signiert, Updates installieren sich ohne erneutes Kopieren der Spieldaten.

## Benötigte PC-Dateien

Dein eigener PC-Installationsordner mit mindestens:
- `SOTTR.exe` (~38 MB, x86-64)
- Die `.tiger`-Bigfile-Archive (voller Import ~37,8 GB)

## Selbst bauen

CI baut die Lazy-JIT-APK über GitHub Actions (`.github/workflows/build-lazy-apk.yml`) und lädt sie als Artefakt `shadow-of-the-tomb-raider-android-lazy-apk` hoch. Lokaler Docker-Build:

```sh
./build.sh --lazy
```

Vor dem Commit den Clean-Tree-Check ausführen:

```sh
python3 tools/audit_clean_tree.py
```

## Lizenz

Originale Runtime, JIT-Glue, Android-Launcher und Tools stehen unter der [MIT-Lizenz](LICENSE). Dieses Projekt wurde von einer früheren MIT-lizenzierten Android-Rekompilierungs-Runtime geforkt und für dieses Spiel angepasst. Drittanbieter-Abhängigkeiten (`dxvk-native`, `SDL3`, `libadrenotools`, `Mesa Turnip`, `Cranelift`, `iced-x86`) behalten ihre jeweiligen Open-Source-Lizenzen. Siehe [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) und [port/RECOMP_STATUS.md](port/RECOMP_STATUS.md).
