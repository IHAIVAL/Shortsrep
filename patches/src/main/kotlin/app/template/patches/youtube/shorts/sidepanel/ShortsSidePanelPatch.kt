package app.template.patches.youtube.shorts.sidepanel

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.template.patches.shared.Constants.COMPATIBILITY_YOUTUBE
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

@Suppress("unused")
val shortsSidePanelPatch = patch(
    name = "Shorts side panel in portrait",
    description = "Opens Shorts comments as a side panel in portrait on large screens " +
            "(foldables and tablets), the same way as in landscape.",
    default = true
) {
    compatibleWith(COMPATIBILITY_YOUTUBE)

    execute {
        ShortsSidePanelEligibilityFingerprint.let {
            it.method.apply {
                // move-result of the isLandscape(context) call.
                val moveResultIndex = it.instructionMatches.last().index
                val register = getInstruction<OneRegisterInstruction>(moveResultIndex).registerA

                // Always treat the device as landscape for this check.
                // The large screen check (smallestScreenWidthDp >= 600) is left untouched.
                addInstruction(
                    moveResultIndex + 1,
                    "const/4 v$register, 0x1"
                )
            }
        }

        // Treat the orientation as landscape (2) for the engagement panel style check,
        // so panels that open on the side in landscape also do so in portrait.
        EngagementPanelOrientationFingerprint.method.addInstruction(
            0,
            "const/4 p1, 0x2"
        )
    }
}
