# Maia-3 Mobile Chess Assistant — Morphe Android patch

Android adaptation of the supplied 14.5.5 Chess Assistant userscript, retaining its Maia-3 runtime, analysis UI, move feedback and mobile controls.

## Target

- Application: Chess.com Android
- Package: `com.chess`
- Target version: `4.10.28-googleplay`
- Activities:
  - `com.chess.features.versusbots.game.BotGameActivityV2`
  - `com.chess.realchess.ui.game.RealGameActivity`
  - `com.chess.features.analysis.standalonev2.StandaloneAnalysisActivityV2`

The source APK is not stored in this repository. Compatibility is declared for the exact version above; the build checks patch packaging, not patch application against a private APK.

## Mobile interface

The script has a settings menu, so the Android port uses a native draggable floating bubble:

- Tap the gear bubble to open or restore the script settings panel.
- Drag the bubble to reposition it; its position is saved.
- Minimize the panel to hide it and return to the bubble.
- The bubble is created only after a native chessboard is visible. The overlay is hidden while the board is absent, leaving profile, editing, loading and other native screens unobstructed.
- The panel uses the script's single-column layout by default.
- The transparent WebView captures touches only inside its own panel and dialogs; other touches continue to Chess.com.

## Adaptation architecture

The supplied JavaScript remains the analysis and interface runtime. It runs in a transparent Android WebView. A small Java adapter bridges the WebView to Chess.com's native board:

- Reads the live FEN from the native `ChessBoardView`.
- Reads player color and board orientation from native metadata, with orientation fallback.
- Supplies clock values when the app exposes readable clock views.
- Reuses the source script's `ChessMini` legal-move generator.
- Converts UCI moves into native board touch input.
- Sends the board rectangle and orientation to the transparent drawing layer.
- Allows the native board to receive touches when the user is interacting outside the panel.

The WebView loop is adjusted for mobile. The script defaults to a one-column panel. On Android, Cloud and Online API modes are disabled; the assistant uses local engines only. Maia runtime downloads retry through alternate public CDNs when the primary CDN fails.

## Source-script functionality retained

The supplied script includes:

- Maia-3 5M, 23M and 79M model options.
- Maia-3 5M ONNX is the default local mobile engine; the 5M preset is selected for lower phone resource use.
- Stockfish model options remain selectable as alternatives in the original model registry.
- Auto-analysis, principal variation, MultiPV candidates and engine focus.
- Move grading and per-side score tallies.
- Humanized move selection and timing presets.
- Auto-Move, manual move keybinds and Auto-Queue.
- Evaluation bar, arrows, board highlights and defended/undefended piece overlays.
- Lichess opening data and explorer lookup.
- Theme, panel format, advanced UI, help and language settings.

Maia-3 is forced as the initial local engine during a one-time migration from prior Stockfish defaults; afterward, the user can change engine and model settings. Move grading and multi-best arrows remain user-configurable.

## Native behavior notes

- Online games and bot games use the same FEN and move-input adapter.
- The script chooses moves; the Android layer only translates those UCI moves into native board touches.
- Promotion reaches the Chess.com promotion chooser; the player selects the promotion piece in the native dialog.
- Clock-dependent analysis falls back to the script's fixed-depth behavior when the native app does not expose both clocks.
- Lichess website DOM selectors and Lichess live-WebSocket capture are not used by this Android Chess.com target. The script's generic engine, book and grading code remains bundled.

## Assets and licenses

- `ChessAssistant.js`: Android-adapted copy of the user-supplied 14.5.5 userscript.
- `stockfish-19-lite-single.js` and `.wasm`: Stockfish 19.0.1 Lite runtime fetched from the version-pinned unpkg package during the build.
- Original userscript license and copyright are preserved in `chess-assistant/LICENSE.txt`.
- Android bridge details are recorded in `chess-assistant/ANDROID-ADAPTATION.txt`.

## Build

GitHub Actions workflow: **Build Maia-3 Mobile Chess Assistant**.

It runs JavaScript syntax checks, checks the Maia-3 default and game-activity hooks, fetches the optional Stockfish WebAssembly alternative, builds the Morphe bundle using `gradle buildAndroid`, checks the generated `.mpp` archive and uploads the artifact.

A successful CI build validates the bundle and its contents. It does not replace installation and runtime testing on the exact Chess.com APK.
