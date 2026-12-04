package app.template.patches.youtube.toast

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.template.patches.shared.Constants.COMPATIBILITY_YOUTUBE
import app.template.patches.youtube.settings.manhatanSettingsPatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val EXTENSION_CLASS = "Lapp/template/extension/ToastFilter;"
private const val MAKE_TEXT = "Landroid/widget/Toast;->makeText(Landroid/content/Context;Ljava/lang/CharSequence;I)Landroid/widget/Toast;"

@Suppress("unused")
val hideJavaScriptToastPatch = patch(
    name = "Hide JavaScript error toasts",
    description = "Hides the error toasts of the Morphe JavaScript player code, " +
            "such as \"JavaScriptManager: Failed to compile playerJs\". Other Morphe toasts are kept.",
    default = true
) {
    compatibleWith(COMPATIBILITY_YOUTUBE)

    dependsOn(manhatanSettingsPatch)

    extendWith("extensions/extension.mpe")

    // The Morphe extension classes are added while the Morphe patches run, so its toast calls are
    // looked for after every patch has run.
    finalize {
        val classes = mutableListOf<ClassDef>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith("Lapp/morphe/extension/") &&
                classDef.methods.any { method ->
                    method.implementation?.instructions?.any { isMakeText(it) } == true
                }
            ) {
                classes.add(classDef)
            }
        }

        classes.forEach { classDef ->
            mutableClassDefBy(classDef).methods.forEach { method ->
                val instructions = method.implementation?.instructions?.toList() ?: return@forEach
                instructions.forEachIndexed { index, instruction ->
                    if (!isMakeText(instruction)) return@forEachIndexed
                    val target = "$EXTENSION_CLASS->makeText(Landroid/content/Context;Ljava/lang/CharSequence;I)Landroid/widget/Toast;"
                    val replacement = if (instruction.opcode == Opcode.INVOKE_STATIC_RANGE) {
                        val range = instruction as RegisterRangeInstruction
                        "invoke-static/range { v${range.startRegister} .. v${range.startRegister + 2} }, $target"
                    } else {
                        val five = instruction as FiveRegisterInstruction
                        "invoke-static { v${five.registerC}, v${five.registerD}, v${five.registerE} }, $target"
                    }
                    method.replaceInstruction(index, replacement)
                }
            }
        }
    }
}

private fun isMakeText(instruction: com.android.tools.smali.dexlib2.iface.instruction.Instruction): Boolean {
    if (instruction.opcode != Opcode.INVOKE_STATIC && instruction.opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return "${reference.definingClass}->${reference.name}(${reference.parameterTypes.joinToString("")})${reference.returnType}" == MAKE_TEXT
}
