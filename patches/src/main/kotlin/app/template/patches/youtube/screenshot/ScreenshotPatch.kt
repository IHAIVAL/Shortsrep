package app.template.patches.youtube.screenshot

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import app.template.patches.shared.Constants.COMPATIBILITY_YOUTUBE
import app.template.patches.youtube.settings.manhatanSettingsPatch

private const val EXTENSION_CLASS = "Lapp/template/extension/ScreenshotPatch;"

/** Morphe player overlay buttons. `initializeButton(View)` is called when the player buttons are created. */
/** Morphe "Shorts action buttons". Its static list `BUTTONS` holds the buttons placed above the Shorts action buttons. */
private const val MORPHE_SHORTS_ACTION_BUTTONS_CLASS = "Lapp/morphe/extension/youtube/patches/ShortsActionButtonsPatch;"

private const val MORPHE_OVERLAY_BUTTON_CLASS = "Lapp/morphe/extension/youtube/videoplayer/PlayerOverlayButton;"

internal object MainActivityOnCreateFingerprint : Fingerprint(
    definingClass = "Lcom/google/android/apps/youtube/app/watchwhile/MainActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)

@Suppress("unused")
val screenshotPatch = patch(
    name = "Video frame screenshot",
    description = "Adds a button that saves the current video frame without any UI. " +
            "Regular videos: in the player overlay button row (Morphe patches 2.7.0+ needed for the row, " +
            "else a floating button). Shorts: one of the Morphe Shorts action buttons (Morphe patches 2.7.0+), " +
            "else at the top of the right action column. " +
            "Settings are in Morphe settings > ManhatanPatch.",
    default = true
) {
    compatibleWith(COMPATIBILITY_YOUTUBE)

    dependsOn(manhatanSettingsPatch)

    extendWith("extensions/extension.mpe")

    execute {
        MainActivityOnCreateFingerprint.method.addInstruction(
            0,
            // /range: p0 is a high register (v25) in this method, which plain invoke-static cannot address.
            "invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->onActivityCreated(Landroid/app/Activity;)V"
        )
    }

    // Morphe patches 2.7.0 have no listener for the creation of the player buttons that an add-on
    // can use, so the regular video button is added from the Morphe method that sets them up.
    // The Morphe extension classes are added while the Morphe patches run, so this is done after
    // every patch has run. Without them (no Morphe player buttons), the floating button is used.
    finalize {
        var overlayButton: ClassDef? = null
        var shortsActionButtons: ClassDef? = null
        classDefForEach { classDef ->
            if (classDef.type == MORPHE_OVERLAY_BUTTON_CLASS) overlayButton = classDef
            if (classDef.type == MORPHE_SHORTS_ACTION_BUTTONS_CLASS) shortsActionButtons = classDef
        }

        // Shorts: the button joins the Morphe Shorts action buttons, so the two do not overlap.
        // BUTTONS = ScreenshotPatch.addShortsActionButton(list), in the static initializer.
        shortsActionButtons?.let { classDef ->
            val initializer = mutableClassDefBy(classDef).methods.firstOrNull { it.name == "<clinit>" }
                ?: return@let
            val instructions = initializer.implementation?.instructions?.toList() ?: return@let
            val index = instructions.indexOfFirst { instruction ->
                instruction.opcode == Opcode.SPUT_OBJECT &&
                        ((instruction as ReferenceInstruction).reference as FieldReference).let {
                            it.definingClass == MORPHE_SHORTS_ACTION_BUTTONS_CLASS &&
                                    it.name == "BUTTONS" && it.type == "Ljava/util/List;"
                        }
            }
            if (index < 0) return@let
            val register = (instructions[index] as OneRegisterInstruction).registerA
            initializer.addInstructions(
                index,
                """
                    invoke-static/range { v$register .. v$register }, $EXTENSION_CLASS->addShortsActionButton(Ljava/util/List;)Ljava/util/List;
                    move-result-object v$register
                """
            )
            mutableClassDefBy(EXTENSION_CLASS).methods.single { it.name == "isShortsActionButtonHooked" }
                .addInstructions(
                    0,
                    """
                        const/4 v0, 0x1
                        return v0
                    """
                )
        }

        val classDef = overlayButton ?: return@finalize
        val initializer = mutableClassDefBy(classDef).methods.firstOrNull { method ->
            method.name == "initializeButton" && method.returnType == "V" &&
                    method.parameterTypes.map { it.toString() } == listOf("Landroid/view/View;")
        } ?: return@finalize

        initializer.addInstruction(
            0,
            "invoke-static { p0 }, $EXTENSION_CLASS->addOverlayButton(Landroid/view/View;)V"
        )
        mutableClassDefBy(EXTENSION_CLASS).methods.single { it.name == "isOverlayButtonHooked" }
            .addInstructions(
                0,
                """
                    const/4 v0, 0x1
                    return v0
                """
            )
    }
}
