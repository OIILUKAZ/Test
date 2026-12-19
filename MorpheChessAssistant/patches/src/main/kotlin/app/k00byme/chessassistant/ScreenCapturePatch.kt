package app.k00byme.chessassistant

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

private const val SCREEN_CAPTURE_EXTENSION_CLASS =
    "Lapp/k00byme/chessassistant/extension/ScreenCaptureExtension;"

/**
 * Makes screenshots and screen recording available on Chess.com game/analysis
 * screens by removing FLAG_SECURE from those Activity windows only.
 *
 * The companion Android adapter separately hides its own floating UI whenever
 * Android reports that this app is being recorded.
 */
@Suppress("unused")
val screenCapturePatch = patch(
    name = "Allow screenshots and screen recording",
    description = "Removes FLAG_SECURE on game and analysis screens. The assistant overlay hides itself during screen recording.",
    default = true
) {
    compatibleWith(Constants.CHESS_COM_COMPATIBILITY)
    extendWith("extensions/extension.mpe")

    execute {
        val clearSecureFlag = ImmutableMethodReference(
            SCREEN_CAPTURE_EXTENSION_CLASS,
            "install",
            listOf("Landroid/app/Activity;"),
            "V"
        )

        fun hookActivity(className: String) {
            val fingerprint = Fingerprint(
                definingClass = className,
                name = "onCreate",
                returnType = "V",
                parameters = listOf("Landroid/os/Bundle;"),
                isStatic = false
            )
            val method = fingerprint.methodOrNull ?: throw fingerprint.patchException()
            val implementation = method.implementation
                ?: throw IllegalStateException("onCreate has no DEX implementation: $className")
            val parameterRegisters = method.parameters.sumOf { parameter ->
                if (parameter.type == "J" || parameter.type == "D") 2 else 1
            }
            val activityRegister = implementation.registerCount - parameterRegisters - 1
            require(activityRegister >= 0) {
                "Invalid Activity register for $className.onCreate"
            }
            method.addInstruction(
                0,
                BuilderInstruction3rc(
                    Opcode.INVOKE_STATIC_RANGE,
                    activityRegister,
                    1,
                    clearSecureFlag
                )
            )
        }

        hookActivity("Lcom/chess/realchess/ui/game/RealGameActivity;")
        hookActivity("Lcom/chess/features/versusbots/game/BotGameActivityV2;")
        hookActivity("Lcom/chess/features/analysis/standalonev2/StandaloneAnalysisActivityV2;")
    }
}
