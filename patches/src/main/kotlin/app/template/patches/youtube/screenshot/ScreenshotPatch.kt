package app.template.patches.youtube.screenshot

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.template.patches.shared.Constants.COMPATIBILITY_YOUTUBE
import app.template.patches.youtube.settings.manhatanSettingsPatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val EXTENSION_CLASS = "Lapp/template/extension/ScreenshotPatch;"

/**
 * Extension class of the Morphe "Shorts action buttons" patch (Morphe patches 2.5.0+). Its static
 * list `BUTTONS` holds the buttons it adds above the Shorts action buttons.
 */
private const val MORPHE_SHORTS_ACTION_BUTTONS_CLASS =
    "Lapp/morphe/extension/youtube/patches/ShortsActionButtonsPatch;"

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
            "Regular videos: in the player overlay button row. Shorts: at the top of the right action column, " +
            "as one of the Morphe Shorts action buttons when that patch is included. " +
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

    // The Morphe extension classes are added while the Morphe patches run, so the Shorts action
    // buttons are looked for after every patch has run. Without them (older Morphe patches), the
    // floating Shorts button is used.
    finalize {
        var actionButtons: ClassDef? = null
        classDefForEach { classDef ->
            if (classDef.type == MORPHE_SHORTS_ACTION_BUTTONS_CLASS) actionButtons = classDef
        }
        val classDef = actionButtons ?: return@finalize

        val initializer = mutableClassDefBy(classDef).methods.firstOrNull { it.name == "<clinit>" }
            ?: return@finalize
        val instructions = initializer.implementation?.instructions?.toList() ?: return@finalize
        val index = instructions.indexOfFirst { instruction ->
            instruction.opcode == Opcode.SPUT_OBJECT &&
                    ((instruction as ReferenceInstruction).reference as FieldReference).let {
                        it.definingClass == MORPHE_SHORTS_ACTION_BUTTONS_CLASS &&
                                it.name == "BUTTONS" && it.type == "Ljava/util/List;"
                    }
        }
        if (index < 0) return@finalize

        // BUTTONS = ScreenshotPatch.addShortsActionButton(list)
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
}
