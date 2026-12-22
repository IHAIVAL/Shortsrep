package app.template.patches.youtube.screenshot

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.iface.ClassDef
import app.template.patches.shared.Constants.COMPATIBILITY_YOUTUBE
import app.template.patches.youtube.settings.manhatanSettingsPatch

private const val EXTENSION_CLASS = "Lapp/template/extension/ScreenshotPatch;"

/** Morphe player overlay buttons. `initializeButton(View)` is called when the player buttons are created. */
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
            "else a floating button). Shorts: at the top of the right action column. " +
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
        classDefForEach { classDef ->
            if (classDef.type == MORPHE_OVERLAY_BUTTON_CLASS) overlayButton = classDef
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
