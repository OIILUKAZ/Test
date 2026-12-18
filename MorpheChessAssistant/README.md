# Chess Assistant — Maia-3 Morphe patch

Morphe patch bundle for **Chess.com Android 4.10.28-googleplay** (package `com.chess`).

## Maia-3 move prediction

The bundled Stockfish runtime and its remote Stockfish fallback have been removed. Analysis now runs **Maia-3 locally on the device** using the ONNX Runtime Android package and legal move generation.

The appearance panel lets you choose one of three Maia-3 exports:

| Model | Parameters | Approx. ONNX size |
|---|---:|---:|
| Maia-3 5M | 5.2 million | 21 MB |
| Maia-3 23M | 22.9 million | 91 MB |
| Maia-3 79M | 78.9 million | 312 MB |

The default is Maia-3 5M. Only the selected model is loaded into the ONNX session. The selected model file is downloaded from the Maia-3 ONNX export on first use and cached in the app-private files directory; the MPP does not bundle all three multi-hundred-megabyte weights. Previously downloaded models remain cached for later selection.

Maia-3 is a **human-move prediction model**, not a conventional chess engine. It estimates which legal move a player is likely to choose from the position, Elo inputs, and model policy. Its highest-probability prediction must not be interpreted as a mathematically optimal move or as a Stockfish evaluation. The panel reports the model's policy probability rather than calling the prediction a best move.

Model source: [Maia-3 ONNX exports](https://huggingface.co/bqrio/maia3-onnx). The ONNX export is distributed under AGPL-3.0; see the model repository for its licensing and attribution details.

## Theme-menu floating bubble and appearance controls

The theme settings activity receives a small floating appearance bubble beside the native **Piece sounds** row. It is shown only while that row is visible in the theme menu. Tapping the bubble opens the assistant's appearance panel.

Appearance controls include:
- Player arrow, opponent arrow, and destination-highlight colors, with custom `#RRGGBB` and `#AARRGGBB` HEX input.
- Destination square presentation: fill the full square or draw an outline around its edges.
- Arrow visibility, thickness, opacity, and shape.
- Native Chess.com Coach feedback icon visibility.
- Maia-3 model selection: 5M, 23M, or 79M.
- A live board preview and saved preferences.

## Native Chess.com move feedback

The patch continues to observe Chess.com's native `PositionAnalysis` result and render the original Coach Icons artwork for recognized classifications. The classification is attached to the played move's destination square. Maia-3 move prediction is kept separate: a predicted human move is not mislabeled as a native "best", "excellent", or other Coach classification.

The patch keeps the online-game, bot-game, and standalone-analysis UI hooks. Existing automatic input remains restricted to the bot-game activity.

## Supported screens

- **Online human games:** `RealGameActivity`; local Maia-3 predictions and visual assistance. The patch does not automatically submit moves in human-vs-human games.
- **Play vs Bots:** `BotGameActivityV2`; Maia-3 predictions and the existing optional AUTO control.
- **Standalone analysis:** `StandaloneAnalysisActivityV2`.
- **Theme settings:** `ThemeSettingsActivity`; floating appearance bubble.

## Build

The GitHub Actions workflow **Build Maia-3 Morphe Chess Assistant** runs `gradle buildAndroid`, checks that the generated MPP contains the extension and Coach Icons, verifies that Stockfish runtime assets are absent, and uploads `chess-assistant-maia3-theme-bubble`.

## Verification notes

A successful package build verifies compilation, DEX packaging, model-runtime dependencies, and archive integrity. It does not replace an on-device check of model downloading, ONNX inference on each selected model, the theme-menu bubble's visibility, or overlay rendering on the supported Chess.com version.
