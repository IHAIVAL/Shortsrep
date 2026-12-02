package app.template.patches.youtube.screenshot

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.patch
import app.template.patches.shared.Constants.COMPATIBILITY_YOUTUBE
import app.template.patches.youtube.settings.manhatanSettingsPatch

private const val EXTENSION_CLASS = "Lapp/template/extension/ScreenshotPatch;"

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
            "Regular videos: in the player overlay button row. Shorts: at the top of the right action column. " +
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
}
