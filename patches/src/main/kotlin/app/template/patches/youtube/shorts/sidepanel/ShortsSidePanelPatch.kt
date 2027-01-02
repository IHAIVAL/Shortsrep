package app.template.patches.youtube.shorts.sidepanel

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.template.patches.shared.Constants.COMPATIBILITY_YOUTUBE
import app.template.patches.youtube.settings.EXTENSION_SETTINGS_CLASS
import app.template.patches.youtube.settings.manhatanSettingsPatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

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
        // Look for all code the panel cannot do without first, so a new app version reports
        // everything that is missing at once. The matches are cleared again, because the hooks
        // below change methods that more than one fingerprint can match.
        val required = mapOf(
            "eligibility" to ShortsSidePanelEligibilityFingerprint,
            "orientation" to EngagementPanelOrientationFingerprint,
            "player layout" to ShortsPlayerPanelLayoutFingerprint,
            "container" to EngagementPanelContainerSetupFingerprint,
            "side stream" to EngagementPanelSideStreamFingerprint,
            "size" to EngagementPanelSizeSelectFingerprint,
            "layout" to EngagementPanelLayoutFingerprint,
            "slide" to EngagementPanelSlideFingerprint,
            "landscape" to ShortsIsLandscapeFingerprint
        )
        val missing = required.filter { it.value.matchOrNull() == null }.keys
        required.values.forEach { it.clearMatch() }
        if (missing.isNotEmpty()) {
            throw PatchException("This app version is not supported yet. Not found: " + missing.joinToString())
        }

        // The name of the stream map operator, which the extension calls by reflection. It is taken
        // from the side stream, which maps the configuration with the first function it makes:
        // "T" on 21.30.216 and 21.35.448, "V" on 21.40.166.
        val streamMapName = EngagementPanelSideStreamFingerprint.method.let { method ->
            val instructions = method.implementation!!.instructions.toList()
            val constructorIndex = instructions.indexOfFirst { it.opcode == Opcode.INVOKE_DIRECT }
            val user = findUser(
                instructions,
                constructorIndex,
                (instructions[constructorIndex] as FiveRegisterInstruction).registerC
            ) ?: throw PatchException("Stream map operator not found")
            ((user as ReferenceInstruction).reference as MethodReference).name
        }
        mutableClassDefBy(EXTENSION_SETTINGS_CLASS).methods.single { it.name == "streamMapName" }.addInstructions(
            0,
            """
                const-string v0, "$streamMapName"
                return-object v0
            """
        )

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

        // 3. Shorts player: stream of "panels open beside the player". The getter only reads
        //    a field of a field and returns it: iget-object, iget-object, return-object.
        ShortsPlayerPanelLayoutFingerprint.classDef.methods.single { method ->
            method.parameters.isEmpty() && method.implementation?.instructions?.map { it.opcode } ==
                    listOf(Opcode.IGET_OBJECT, Opcode.IGET_OBJECT, Opcode.RETURN_OBJECT)
        }.apply {
            val returnIndex = implementation!!.instructions.indexOfFirst { it.opcode == Opcode.RETURN_OBJECT }
            val register = getInstruction<OneRegisterInstruction>(returnIndex).registerA
            addInstructions(
                returnIndex,
                """
                    invoke-static { v$register }, $EXTENSION_SETTINGS_CLASS->wrapShortsSidePanelStream(Ljava/lang/Object;)Ljava/lang/Object;
                    move-result-object v$register
                    check-cast v$register, $returnType
                """
            )
        }

        // 4. Engagement panel container: combines "landscape" with the panel and places the
        //    panel beside the content when it is true. The combiner (passed to the static combine
        //    call; `new X(15)` on 21.30.216, `new X(14)` on 21.35.448) is wrapped so
        //    the Shorts panel is placed beside the video in portrait on large screens too. It
        //    runs for every panel, so other panels (posts, regular videos) keep their layout.
        wrapConstructedInstance(
            EngagementPanelContainerSetupFingerprint.method,
            ConstructedInstance.COMBINER,
            "wrapPanelContainerCombiner"
        )
        // Its "landscape" input (the first function made in the method, `new X(10)`) reports
        // large screens as landscape, so it changes (and the combiner runs again) when the
        // device is folded or unfolded.
        wrapConstructedInstance(
            EngagementPanelContainerSetupFingerprint.method,
            ConstructedInstance.FIRST,
            "replacePanelLandscapeMapper"
        )

        // 5. Engagement panel size: combines "landscape" with the panel content to pick the side
        //    size or the bottom size. The combiner (`new X(11)` / `new X(8)`) in the helper called by the
        //    side stream is wrapped the same way.
        EngagementPanelSideStreamFingerprint.let { fingerprint ->
            val helper = fingerprint.method.implementation!!.instructions
                .filter { it.opcode == Opcode.INVOKE_STATIC }
                .map { (it as ReferenceInstruction).reference as MethodReference }
                .first { it.definingClass == fingerprint.method.definingClass }
            val helperMethod = fingerprint.classDef.methods.single { method ->
                method.name == helper.name &&
                        method.parameterTypes.map { it.toString() } == helper.parameterTypes.map { it.toString() }
            }
            wrapConstructedInstance(helperMethod, ConstructedInstance.COMBINER, "wrapPanelSizeCombiner")
            // Same for its "landscape" input (`new X(16)` / `new X(15)`, the only function made
            // in the side stream itself).
            wrapConstructedInstance(fingerprint.method, ConstructedInstance.FIRST, "replacePanelSizeLandscapeMapper")
        }

        // Shorts player view, to tell when a panel belongs to Shorts.
        ShortsPlayerPanelLayoutFingerprint.method.addInstructions(
            0,
            "invoke-static/range { p0 .. p1 }, $EXTENSION_SETTINGS_CLASS->setShortsPlayer(Ljava/lang/Object;Landroid/view/View;)V"
        )

        //     The current page (overlay with the progress bar, title and buttons) gets the same
        //     margin in its own setter (one object parameter); each margin spec applied there is
        //     mirrored too, using the margin it was built with.
        ShortsPlayerPanelLayoutFingerprint.classDef.methods.single { method ->
            method.parameterTypes.size == 1 && method.parameterTypes.first().toString().let {
                it.startsWith("L") && !it.startsWith("Landroid/") && !it.startsWith("Ljava/")
            } && method.returnType == "V" &&
                    method.implementation?.instructions?.any { instruction ->
                        instruction.opcode == Opcode.CONST_CLASS &&
                                (instruction as ReferenceInstruction).reference.toString() ==
                                "Landroid/widget/FrameLayout\$LayoutParams;"
                    } == true
        }.apply {
            val instructions = implementation!!.instructions.toList()
            // Margin specs: new X(margin, 0) directly followed by the static
            // apply(View, spec, Class). The gravity spec is followed by its class constant.
            val applyIndexes = instructions.indices.filter { index ->
                val instruction = instructions[index]
                instruction.opcode == Opcode.INVOKE_STATIC &&
                        ((instruction as ReferenceInstruction).reference as MethodReference).parameterTypes
                            .map { it.toString() }.let { it.size == 3 && it.first() == "Landroid/view/View;" } &&
                        (instructions.getOrNull(index - 1) as? ReferenceInstruction)?.reference?.let { reference ->
                            reference is MethodReference && reference.name == "<init>" &&
                                    reference.parameterTypes.map { it.toString() } == listOf("I", "I")
                        } == true
            }
            check(applyIndexes.isNotEmpty()) { "Shorts page margin not found" }
            applyIndexes.asReversed().forEach { index ->
                val view = getInstruction<FiveRegisterInstruction>(index).registerC
                val margin = getInstruction<FiveRegisterInstruction>(index - 1).registerD
                addInstructions(
                    index + 1,
                    "invoke-static { v$view, v$margin }, $EXTENSION_SETTINGS_CLASS->mirrorPlayerMargin(Landroid/view/View;I)V"
                )
            }
        }

        // Panel corners: the Shorts side panel uses the floating style (all corners rounded), so
        // the inner corners are rounded when it is on the left too. Flags: p1 = side, p4 = floating.
        // Only the look depends on it, so the panel works without it.
        (EngagementPanelCornersFingerprint.methodOrNull
            ?: EngagementPanelCornersLegacyFingerprint.methodOrNull)?.addInstructions(
            0,
            """
                invoke-static { p1 }, $EXTENSION_SETTINGS_CLASS->overridePanelCornerFlag(Z)Z
                move-result p1
                invoke-static { p4 }, $EXTENSION_SETTINGS_CLASS->overridePanelCornerFlag(Z)Z
                move-result p4
            """
        )

        // Shorts player top margin: kept below the status bar on large screens in portrait.
        // The setter applies the margin to the player and the current page (layout spec 4).
        ShortsPlayerPanelLayoutFingerprint.classDef.methods.single { method ->
            method.parameterTypes.map { it.toString() } == listOf("I") && method.returnType == "V" &&
                    method.implementation?.instructions?.let { instructions ->
                        instructions.any {
                            it.opcode == Opcode.CONST_CLASS && (it as ReferenceInstruction).reference.toString() ==
                                    "Landroid/view/ViewGroup\$MarginLayoutParams;"
                        } && instructions.none {
                            it.opcode == Opcode.CONST_CLASS && (it as ReferenceInstruction).reference.toString() ==
                                    "Landroid/widget/FrameLayout\$LayoutParams;"
                        } && instructions.any {
                            it.opcode == Opcode.CONST_4 && (it as NarrowLiteralInstruction).narrowLiteral == 4
                        }
                    } == true
        }.addInstructions(
            0,
            """
                invoke-static { p1 }, $EXTENSION_SETTINGS_CLASS->adjustPlayerTopMargin(I)I
                move-result p1
            """
        )

        // 6. Engagement panel side size: the function that makes size(width, 0) from the side
        //    width. The side size and the bottom size functions are made one after the other, with
        //    ids that follow each other: F(19) and F(20) on 21.30.216 and 21.35.448, F(16) and
        //    F(17) on 21.40.166. The first one is the side size.
        EngagementPanelSizeSelectFingerprint.method.apply {
            val instructions = implementation!!.instructions.toList()
            // The id is a literal set in its register before the constructor: at the method
            // start (21.30.216) or right before it (21.35.448).
            val constructors = instructions.indices.filter { index ->
                val instruction = instructions[index]
                if (instruction.opcode != Opcode.INVOKE_DIRECT) return@filter false
                val reference = (instruction as ReferenceInstruction).reference as MethodReference
                reference.name == "<init>" && reference.parameterTypes.map { it.toString() } == listOf("I")
            }.map { index ->
                val instruction = instructions[index]
                Triple(
                    index,
                    ((instruction as ReferenceInstruction).reference as MethodReference).definingClass,
                    literalBefore(instructions, index, (instruction as FiveRegisterInstruction).registerD)
                )
            }
            val constructorIndex = constructors.zipWithNext().firstOrNull { (side, bottom) ->
                val sideId = side.third
                side.second == bottom.second && sideId != null && bottom.third == sideId + 1
            }?.first?.first ?: throw PatchException("Engagement panel side size function not found")
            val register = getInstruction<FiveRegisterInstruction>(constructorIndex).registerC
            val functionType = (getInstruction<ReferenceInstruction>(constructorIndex + 1)
                .reference as MethodReference).parameterTypes.first()
            addInstructions(
                constructorIndex + 1,
                """
                    invoke-static { v$register }, $EXTENSION_SETTINGS_CLASS->replaceSideSizeMapper(Ljava/lang/Object;)Ljava/lang/Object;
                    move-result-object v$register
                    check-cast v$register, $functionType
                """
            )
        }

        // 7. Engagement panel layout: after each layout update, narrow the panel to the space
        //    beside the video. The update is applied with a static helper
        //    (View, LayoutSpec, Class) -> void.
        EngagementPanelLayoutFingerprint.method.apply {
            val instructions = implementation!!.instructions.toList()
            val applyIndexes = instructions.indices.filter { index ->
                val instruction = instructions[index]
                if (instruction.opcode != Opcode.INVOKE_STATIC) return@filter false
                val reference = (instruction as ReferenceInstruction).reference as MethodReference
                val parameters = reference.parameterTypes.map { it.toString() }
                reference.returnType == "V" && parameters.size == 3 &&
                        parameters.first() == "Landroid/view/View;" && parameters.last() == "Ljava/lang/Class;"
            }
            check(applyIndexes.isNotEmpty()) { "Engagement panel layout update not found" }
            applyIndexes.asReversed().forEach { index ->
                val viewRegister = getInstruction<FiveRegisterInstruction>(index).registerC
                addInstructions(
                    index + 1,
                    "invoke-static { v$viewRegister }, $EXTENSION_SETTINGS_CLASS->enforceSidePanelWidth(Landroid/view/View;)V"
                )
            }
        }

        // 8. Engagement panel corner style: floating side panel (all corners rounded) in portrait
        //    on large screens too. The panel style is the 3rd argument of the check.
        //    Only the look depends on it, so the panel works without it.
        EngagementPanelCornerStyleFingerprint.takeIf { it.matchOrNull() != null }?.let { fingerprint ->
            fingerprint.method.apply {
                val checkIndex = fingerprint.instructionMatches[1].index
                val styleRegister = getInstruction<FiveRegisterInstruction>(checkIndex).registerE
                val moveResultIndex = fingerprint.instructionMatches[2].index
                val resultRegister = getInstruction<OneRegisterInstruction>(moveResultIndex).registerA
                addInstructions(
                    moveResultIndex + 1,
                    """
                        invoke-static { v$resultRegister, v$styleRegister }, $EXTENSION_SETTINGS_CLASS->overrideFloatingPanel(ZI)Z
                        move-result v$resultRegister
                    """
                )
            }
        }

        // 9. Engagement panel slide animation: it is only enabled in landscape. The configuration
        //    streams it reads (configStream.share(), the first parameter's type to the return
        //    type) are wrapped to report landscape on large screens in portrait.
        //    The method is the other public static method of the side stream class with a boolean
        //    last parameter that returns the same stream type.
        EngagementPanelSideStreamFingerprint.let { fingerprint ->
            fingerprint.classDef.methods.single { method ->
                AccessFlags.STATIC.isSet(method.accessFlags) && method.parameterTypes.size == 4 &&
                        method.parameterTypes.last().toString() == "Z" &&
                        method.returnType == fingerprint.method.returnType
            }
        }.apply {
            val configType = parameterTypes.first().toString()
            val streamType = returnType
            val instructions = implementation!!.instructions.toList()
            val shareIndexes = instructions.indices.filter { index ->
                val instruction = instructions[index]
                if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@filter false
                val reference = (instruction as ReferenceInstruction).reference as MethodReference
                reference.definingClass == configType && reference.returnType == streamType &&
                        reference.parameterTypes.size == 1 &&
                        instructions.getOrNull(index + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT
            }
            check(shareIndexes.isNotEmpty()) { "Panel animation configuration stream not found" }
            shareIndexes.asReversed().forEach { index ->
                val register = getInstruction<OneRegisterInstruction>(index + 1).registerA
                addInstructions(
                    index + 2,
                    """
                        invoke-static { v$register }, $EXTENSION_SETTINGS_CLASS->wrapPanelAnimationConfigStream(Ljava/lang/Object;)Ljava/lang/Object;
                        move-result-object v$register
                        check-cast v$register, $streamType
                    """
                )
            }
        }

        // 10. Panel on the left: the panel slides in from the left edge ...
        EngagementPanelSlideFingerprint.method.apply {
            val instructions = implementation!!.instructions.toList()
            instructions.indices.filter { index ->
                val instruction = instructions[index]
                instruction.opcode == Opcode.INVOKE_VIRTUAL &&
                        ((instruction as ReferenceInstruction).reference as MethodReference).let {
                            it.definingClass == "Landroid/widget/RelativeLayout;" && it.name == "setTranslationX"
                        }
            }.forEach { index ->
                val call = getInstruction<FiveRegisterInstruction>(index)
                replaceInstruction(
                    index,
                    "invoke-static { v${call.registerC}, v${call.registerD} }, " +
                            "$EXTENSION_SETTINGS_CLASS->setPanelTranslationX(Landroid/view/View;F)V"
                )
            }
        }

        //     ... and the Shorts player gets its margin on the start instead of the end. The
        //     player margin setter applies a FrameLayout gravity, then a margin.
        ShortsPlayerPanelLayoutFingerprint.classDef.methods.single { method ->
            method.parameterTypes.map { it.toString() } == listOf("I") && method.returnType == "V" &&
                    method.implementation?.instructions?.any { instruction ->
                        instruction.opcode == Opcode.CONST_CLASS &&
                                (instruction as ReferenceInstruction).reference.toString() ==
                                "Landroid/widget/FrameLayout\$LayoutParams;"
                    } == true
        }.apply {
            val instructions = implementation!!.instructions.toList()
            val applyIndex = instructions.indices.filter { index ->
                val instruction = instructions[index]
                instruction.opcode == Opcode.INVOKE_STATIC &&
                        ((instruction as ReferenceInstruction).reference as MethodReference).parameterTypes
                            .map { it.toString() }.let { it.size == 3 && it.first() == "Landroid/view/View;" }
            }[1]
            val playerRegister = getInstruction<FiveRegisterInstruction>(applyIndex).registerC
            addInstructions(
                applyIndex + 1,
                "invoke-static { v$playerRegister, p1 }, $EXTENSION_SETTINGS_CLASS->mirrorPlayerMargin(Landroid/view/View;I)V"
            )
        }

        // 11. Shorts layout landscape check. Replaced by the extension.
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

private enum class ConstructedInstance {
    /** The first `new X(id)` of the method. */
    FIRST,

    /** The `new X(id)` passed as the last argument of a static call with three arguments (a combine call). */
    COMBINER
}

/**
 * Replaces an instance made by `new X(id)` (X(int) is a switch-based function class) in the
 * method with the result of the extension method, right after its constructor. The ids change
 * between app versions, so the instance is picked by its place in the method.
 */
private fun wrapConstructedInstance(method: MutableMethod, which: ConstructedInstance, extensionMethod: String) {
    method.apply {
        val instructions = implementation!!.instructions.toList()
        val constructorIndexes = instructions.indices.filter { index ->
            val instruction = instructions[index]
            if (instruction.opcode != Opcode.INVOKE_DIRECT) return@filter false
            val reference = (instruction as ReferenceInstruction).reference as MethodReference
            reference.name == "<init>" && reference.parameterTypes.map { it.toString() } == listOf("I")
        }
        val constructorIndex = when (which) {
            ConstructedInstance.FIRST -> constructorIndexes.first()
            ConstructedInstance.COMBINER -> constructorIndexes.first { index ->
                val register = (instructions[index] as FiveRegisterInstruction).registerC
                val user = findUser(instructions, index, register) ?: return@first false
                user.opcode == Opcode.INVOKE_STATIC && user.registerCount == 3 &&
                        (user as FiveRegisterInstruction).registerE == register
            }
        }
        val register = (instructions[constructorIndex] as FiveRegisterInstruction).registerC
        // Type expected by the instruction that uses the instance.
        val user = findUser(instructions, constructorIndex, register)
            ?: throw IllegalStateException("No use of the instance made in $name")
        val userReference = (user as ReferenceInstruction).reference as MethodReference
        val userRegisters = listOf(user.registerC, user.registerD, user.registerE, user.registerF, user.registerG)
            .take(user.registerCount)
        val isStatic = user.opcode == Opcode.INVOKE_STATIC
        val position = userRegisters.indexOf(register) - (if (isStatic) 0 else 1)
        val type = userReference.parameterTypes[position].toString()
        addInstructions(
            constructorIndex + 1,
            """
                invoke-static { v$register }, $EXTENSION_SETTINGS_CLASS->$extensionMethod(Ljava/lang/Object;)Ljava/lang/Object;
                move-result-object v$register
                check-cast v$register, $type
            """
        )
    }
}

private val INVOKE_OPCODES = setOf(
    Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_SUPER, Opcode.INVOKE_DIRECT, Opcode.INVOKE_STATIC, Opcode.INVOKE_INTERFACE
)

private val READ_ONLY_OPCODES = setOf(
    Opcode.IF_EQZ, Opcode.IF_NEZ, Opcode.IF_LTZ, Opcode.IF_GEZ, Opcode.IF_GTZ, Opcode.IF_LEZ,
    Opcode.RETURN, Opcode.RETURN_WIDE, Opcode.RETURN_OBJECT, Opcode.THROW,
    Opcode.MONITOR_ENTER, Opcode.MONITOR_EXIT, Opcode.PACKED_SWITCH, Opcode.SPARSE_SWITCH
)

/** The first call after [index] that takes [register] as an argument. */
private fun findUser(
    instructions: List<Instruction>,
    index: Int,
    register: Int
): FiveRegisterInstruction? = instructions.drop(index + 1).take(8).firstOrNull { instruction ->
    instruction is FiveRegisterInstruction && instruction is ReferenceInstruction &&
            instruction.opcode in INVOKE_OPCODES &&
            listOf(instruction.registerC, instruction.registerD, instruction.registerE,
                instruction.registerF, instruction.registerG).take(instruction.registerCount).contains(register)
} as FiveRegisterInstruction?

/** The value of the nearest literal set in [register] before [index], if there is one. */
private fun literalBefore(instructions: List<Instruction>, index: Int, register: Int): Int? {
    for (i in index - 1 downTo 0) {
        val instruction = instructions[i]
        if (instruction !is OneRegisterInstruction || instruction.registerA != register) continue
        // Branches, returns and the like only read the register.
        if (instruction.opcode in READ_ONLY_OPCODES) continue
        return (instruction as? NarrowLiteralInstruction)?.narrowLiteral
    }
    return null
}
