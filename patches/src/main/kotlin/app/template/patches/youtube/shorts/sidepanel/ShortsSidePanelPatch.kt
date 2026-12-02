package app.template.patches.youtube.shorts.sidepanel

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.template.patches.shared.Constants.COMPATIBILITY_YOUTUBE
import app.template.patches.youtube.settings.EXTENSION_SETTINGS_CLASS
import app.template.patches.youtube.settings.manhatanSettingsPatch
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

@Suppress("unused")
val shortsSidePanelPatch = patch(
    name = "Shorts side panel in portrait",
    description = "Opens Shorts comments as a side panel in portrait on large screens " +
            "(foldables and tablets), the same way as in landscape. " +
            "Can be turned off in Morphe settings > ManhatanPatch.",
    default = true
) {
    compatibleWith(COMPATIBILITY_YOUTUBE)

    dependsOn(manhatanSettingsPatch)

    extendWith("extensions/extension.mpe")

    execute {
        // 1. Shorts side panel eligibility: the landscape check.
        ShortsSidePanelEligibilityFingerprint.let {
            it.method.apply {
                val moveResultIndex = it.instructionMatches.last().index
                val register = getInstruction<OneRegisterInstruction>(moveResultIndex).registerA

                addInstructions(
                    moveResultIndex + 1,
                    """
                        invoke-static { v$register }, $EXTENSION_SETTINGS_CLASS->overrideSidePanelLandscape(Z)Z
                        move-result v$register
                    """
                )
            }
        }

        // 2. Engagement panel style check that depends on the orientation.
        EngagementPanelOrientationFingerprint.method.addInstructions(
            0,
            """
                invoke-static { p1 }, $EXTENSION_SETTINGS_CLASS->overridePanelOrientation(I)I
                move-result p1
            """
        )

        // 3. Shorts layout landscape check. Replaced by the extension.
        ShortsIsLandscapeFingerprint.method.addInstructions(
            0,
            """
                invoke-static { p0 }, $EXTENSION_SETTINGS_CLASS->shortsIsLandscape(Landroid/content/res/Configuration;)Z
                move-result v0
                return v0
            """
        )
    }
}
