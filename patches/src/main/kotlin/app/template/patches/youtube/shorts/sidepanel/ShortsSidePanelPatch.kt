package app.template.patches.youtube.shorts.sidepanel

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.template.patches.shared.Constants.COMPATIBILITY_YOUTUBE
import app.template.patches.youtube.settings.EXTENSION_SETTINGS_CLASS
import app.template.patches.youtube.settings.manhatanSettingsPatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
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
        // Extension class whose methods return the obfuscated names the extension needs.
        val names = mutableClassDefBy(OBFUSCATED_NAMES_CLASS)

        /**
         * The engagement panel container setup when its fingerprint does not match: a method that
         * uses the size behavior, maps a stream and combines streams with `new X(id)` instances.
         */
        fun findPanelContainerSetup(): MutableMethod? {
            val candidates = mutableListOf<Pair<ClassDef, Method>>()
            classDefForEach { classDef ->
                classDef.methods.forEach { method ->
                    if (method.returnType == "V" && method.usesType(ENGAGEMENT_PANEL_SIZE_BEHAVIOR_CLASS)) {
                        if (method.hasMapAndCombine()) candidates += classDef to method
                    }
                }
            }
            val (classDef, method) = candidates.singleOrNull()
                ?: candidates.singleOrNull { (_, method) ->
                    method.constructions().map { it.id }.containsAll(listOf(10, 15))
                }
                ?: return null
            return mutableClassDefBy(classDef).methods.first { it.signature() == method.signature() }
        }

        /** Methods the container setup may be, for the error when it is not found. */
        fun describePanelContainerCandidates(): String {
            val usesBehavior = mutableListOf<Method>()
            val usesFlag = mutableListOf<Method>()
            classDefForEach { classDef ->
                classDef.methods.forEach { method ->
                    if (method.usesType(ENGAGEMENT_PANEL_SIZE_BEHAVIOR_CLASS)) usesBehavior += method
                    if (method.returnType == "V" && method.implementation?.instructions?.any {
                            (it as? WideLiteralInstruction)?.wideLiteral == 45400535L
                        } == true
                    ) usesFlag += method
                }
            }
            fun List<Method>.describe() = take(12).joinToString("; ") { method ->
                method.signature() + method.constructions().joinToString(prefix = " [", postfix = "]") {
                    "new ${it.type}(${it.id})->${it.use}"
                }
            }
            return "Methods using EngagementPanelSizeBehavior (${usesBehavior.size}): ${usesBehavior.describe()}. " +
                    "Methods with flag 45400535 (${usesFlag.size}): ${usesFlag.describe()}"
        }

        // Everything is looked up before any change, so a version this patch does not fit is
        // left unchanged, and the error names every part that was not found at once.
        val containerSetup = EngagementPanelContainerSetupFingerprint.methodOrNull
            ?.takeIf { it.hasMapAndCombine() }
            ?: findPanelContainerSetup()
        /** Every method of the app that matches [predicate], ready to change. */
        fun findMethods(predicate: (ClassDef, Method) -> Boolean): List<MutableMethod> {
            val found = mutableListOf<Pair<ClassDef, Method>>()
            classDefForEach { classDef ->
                classDef.methods.forEach { method -> if (predicate(classDef, method)) found += classDef to method }
            }
            return found.map { (classDef, method) ->
                mutableClassDefBy(classDef).methods.first { it.signature() == method.signature() }
            }
        }

        // Engagement panel layout. Without the fingerprint (21.35.448), any method that applies a
        // layout spec and sets the panel padding; the gravity and feature flag literals break a tie.
        var panelLayoutCandidates = emptyList<MutableMethod>()
        val panelLayout = EngagementPanelLayoutFingerprint.methodOrNull ?: run {
            panelLayoutCandidates = findMethods { _, method -> method.isPanelLayout() }
            panelLayoutCandidates.singleOrNull()
                ?: panelLayoutCandidates.filter { it.setsRelativeLayoutPadding() }.let { relative ->
                    relative.singleOrNull()
                        ?: relative.filter { it.hasLiteral(8388613L) }.singleOrNull()
                        ?: relative.filter { it.hasLiteral(8388613L) && it.hasLiteral(45400535L) }.singleOrNull()
                }
                ?: panelLayoutCandidates.filter { it.hasLiteral(8388613L) }.singleOrNull()
        }

        // Panel slide animation stream. Without the fingerprint (its lambda ids change), the
        // static (config, stream, ?, boolean) -> stream method next to the side stream that
        // shares the configuration stream. Optional: without it the panel only animates less.
        val animateStream = EngagementPanelAnimateStreamFingerprint.methodOrNull
            ?: EngagementPanelSideStreamFingerprint.methodOrNull?.let { sideStream ->
                fun Method.isAnimateStream() = AccessFlags.STATIC.isSet(accessFlags) &&
                        returnType == sideStream.returnType &&
                        parameterTypes.size == 4 && parameterTypes.last().toString() == "Z" &&
                        parameterTypes.first().toString() == sideStream.parameterTypes.first().toString() &&
                        configShareIndexes().isNotEmpty()
                EngagementPanelSideStreamFingerprint.classDef.methods.filter { it.isAnimateStream() }.singleOrNull()
                    ?: findMethods { _, method -> method.isAnimateStream() }.singleOrNull()
            }

        // Side size function (`new F(19)` in 21.30.216): the method and the index of its
        // constructor. Optional: without it the side panel keeps the app's own slide offset.
        val sideSize: Pair<MutableMethod, Int>? = EngagementPanelSizeSelectFingerprint.matchOrNull()?.let { match ->
            val method = match.method
            val instructions = method.implementation!!.instructions.toList()
            val idRegister = (instructions[match.instructionMatches[1].index] as OneRegisterInstruction).registerA
            val constructorIndex = instructions.indices.first { index ->
                val instruction = instructions[index]
                instruction.opcode == Opcode.INVOKE_DIRECT &&
                        ((instruction as ReferenceInstruction).reference as MethodReference).let {
                            it.name == "<init>" && it.parameterTypes.map { type -> type.toString() } == listOf("I")
                        } && (instruction as FiveRegisterInstruction).registerD == idRegister
            }
            method to constructorIndex
        } ?: findMethods { _, method ->
            method.returnType == "Ljava/lang/Object;" &&
                    method.parameterTypes.map { it.toString() } == listOf("Ljava/lang/Object;") &&
                    method.hasLiteral(45418217L)
        }.firstNotNullOfOrNull { method -> method.findSideSizeConstruction()?.let { method to it } }

        val missing = listOf(
            "ShortsSidePanelEligibility" to ShortsSidePanelEligibilityFingerprint,
            "EngagementPanelOrientation" to EngagementPanelOrientationFingerprint,
            "ShortsPlayerPanelLayout" to ShortsPlayerPanelLayoutFingerprint,
            "EngagementPanelSideStream" to EngagementPanelSideStreamFingerprint,
            "EngagementPanelCorners" to EngagementPanelCornersFingerprint,
            "EngagementPanelCornerStyle" to EngagementPanelCornerStyleFingerprint,
            "EngagementPanelSlide" to EngagementPanelSlideFingerprint,
            "ShortsIsLandscape" to ShortsIsLandscapeFingerprint,
        ).filter { (_, fingerprint) -> fingerprint.matchOrNull() == null }.map { it.first }
        if (containerSetup == null || panelLayout == null || missing.isNotEmpty()) {
            throw PatchException(
                "Not found: " + (missing + listOfNotNull(
                    "EngagementPanelContainerSetup".takeIf { containerSetup == null },
                    "EngagementPanelLayout".takeIf { panelLayout == null }
                )).joinToString() +
                    (if (containerSetup == null) ". " + describePanelContainerCandidates() else "") +
                    (if (panelLayout == null) ". Panel layout candidates (${panelLayoutCandidates.size}): " +
                            panelLayoutCandidates.take(12).joinToString("; ") { method ->
                                method.signature() + " 8388613=" + method.hasLiteral(8388613L) +
                                        " 45400535=" + method.hasLiteral(45400535L)
                            } else "")
            )
        }

        // The size helper that the side stream calls (in the same class).
        val sizeHelper = EngagementPanelSideStreamFingerprint.let { fingerprint ->
            val helper = fingerprint.method.implementation!!.instructions
                .filter { it.opcode == Opcode.INVOKE_STATIC }
                .map { (it as ReferenceInstruction).reference as MethodReference }
                .first { it.definingClass == fingerprint.method.definingClass }
            fingerprint.classDef.methods.singleMethod("Engagement panel size helper") { method ->
                method.name == helper.name &&
                        method.parameterTypes.map { it.toString() } == helper.parameterTypes.map { it.toString() }
            }
        }
        // The `new X(id)` instances replaced below, checked before anything is changed.
        listOf(
            Triple(containerSetup, 15, InstanceRole.COMBINE),
            Triple(containerSetup, 10, InstanceRole.MAP),
            Triple(sizeHelper, 11, InstanceRole.COMBINE),
            Triple(EngagementPanelSideStreamFingerprint.method, 16, InstanceRole.MAP),
        ).forEach { (method, id, role) -> method.findConstruction(id, role) }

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
        ShortsPlayerPanelLayoutFingerprint.classDef.methods.singleMethod("Shorts side panel stream getter") { method ->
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
            setObfuscatedName(names, "shortsSideStreamType", returnType)
        }

        // 4. Engagement panel container: combines "landscape" with the panel and places the
        //    panel beside the content when it is true. The combiner (`new X(15)`) is wrapped so
        //    the Shorts panel is placed beside the video in portrait on large screens too. It
        //    runs for every panel, so other panels (posts, regular videos) keep their layout.
        val containerCombinerCall = wrapConstructedInstance(
            containerSetup,
            15,
            InstanceRole.COMBINE,
            "wrapPanelContainerCombiner",
            names,
            "containerCombinerType"
        )
        // Its "landscape" input (`new X(10)`) reports large screens as landscape, so it changes
        // (and the combiner runs again) when the device is folded or unfolded.
        val containerMapCall = wrapConstructedInstance(
            containerSetup,
            10,
            InstanceRole.MAP,
            "replacePanelLandscapeMapper",
            names,
            "containerMapperType"
        )

        // 5. Engagement panel size: combines "landscape" with the panel content to pick the side
        //    size or the bottom size. The combiner (`new X(11)`) in the helper called by the
        //    side stream is wrapped the same way.
        val sizeMapCall = EngagementPanelSideStreamFingerprint.let { fingerprint ->
            wrapConstructedInstance(sizeHelper, 11, InstanceRole.COMBINE, "wrapPanelSizeCombiner", names, "sizeCombinerType")
            // Same for its "landscape" input (`new X(16)` in the side stream itself).
            wrapConstructedInstance(
                fingerprint.method, 16, InstanceRole.MAP, "replacePanelSizeLandscapeMapper", names, "sizeMapperType"
            )
        }

        // The extension builds its own map functions and combiners with reflection. Their
        // obfuscated names change with every app version, so they are taken from the calls
        // that use the instances replaced above: stream.map(function) and
        // combine(stream, stream, combiner).
        listOf(containerMapCall, sizeMapCall).firstOrNull { it.reference.parameterTypes.size == 1 }?.let { call ->
            setObfuscatedName(names, "streamClass", call.reference.definingClass)
            setObfuscatedName(names, "streamMapMethod", call.reference.name, isType = false)
            setObfuscatedName(names, "functionInterface", call.parameterType)
        }
        setObfuscatedName(names, "combinerInterface", containerCombinerCall.parameterType)

        // Shorts player view, to tell when a panel belongs to Shorts.
        ShortsPlayerPanelLayoutFingerprint.method.addInstructions(
            0,
            "invoke-static/range { p0 .. p1 }, $EXTENSION_SETTINGS_CLASS->setShortsPlayer(Ljava/lang/Object;Landroid/view/View;)V"
        )

        //     The current page (overlay with the progress bar, title and buttons) gets the same
        //     margin in its own setter (one object parameter); each margin spec applied there is
        //     mirrored too, using the margin it was built with.
        ShortsPlayerPanelLayoutFingerprint.classDef.methods.singleMethod("Shorts page margin setter") { method ->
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
        EngagementPanelCornersFingerprint.method.addInstructions(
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
        ShortsPlayerPanelLayoutFingerprint.classDef.methods.singleMethod("Shorts player top margin setter") { method ->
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
        }.apply {
            addInstructions(
                0,
                """
                    invoke-static { p1 }, $EXTENSION_SETTINGS_CLASS->adjustPlayerTopMargin(I)I
                    move-result p1
                """
            )
            setObfuscatedName(names, "playerTopMarginMethod", name, isType = false)
        }

        // 6. Engagement panel side size: the function that makes size(width, 0) from the side
        //    width. Created as `new F(19)` with the id in a register set at the method start.
        //    Skipped when it is not found in this app version.
        sideSize?.let { (method, constructorIndex) ->
            method.apply {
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
                setObfuscatedName(names, "sideSizeType", functionType.toString())
            }
        }

        // 7. Engagement panel layout: after each layout update, narrow the panel to the space
        //    beside the video. The update is applied with a static helper
        //    (View, LayoutSpec, Class) -> void.
        panelLayout.apply {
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
        EngagementPanelCornerStyleFingerprint.let { fingerprint ->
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
        animateStream?.apply {
            val streamType = returnType
            setObfuscatedName(names, "animationStreamType", streamType)
            val shareIndexes = configShareIndexes()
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
        ShortsPlayerPanelLayoutFingerprint.classDef.methods.singleMethod("Shorts player margin setter") { method ->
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
            // Remembered, so the extension can apply the same margin again.
            addInstructions(0, "invoke-static { p1 }, $EXTENSION_SETTINGS_CLASS->recordPlayerMargin(I)V")
            setObfuscatedName(names, "playerMarginMethod", name, isType = false)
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

private const val OBFUSCATED_NAMES_CLASS = "Lapp/template/extension/ObfuscatedNames;"

/**
 * Makes the extension method [method] of [names] ([OBFUSCATED_NAMES_CLASS]) return [value], the name
 * found in the app that is being patched. A type descriptor (`Lfoo/Bar;`) is turned into the
 * class name that `Class.forName` takes.
 */
private fun setObfuscatedName(names: MutableClass, method: String, value: String, isType: Boolean = true) {
    val name = if (isType) {
        check(value.startsWith("L") && value.endsWith(";")) { "Not a class type: $value" }
        value.substring(1, value.length - 1).replace('/', '.')
    } else {
        value
    }
    names.methods.single { it.name == method }.addInstructions(
        0,
        """
            const-string v0, "$name"
            return-object v0
        """
    )
}

/** The call that uses an instance replaced by [wrapConstructedInstance]. */
private class InstanceUse(
    val reference: MethodReference,
    /** Type of the parameter the instance is passed as. */
    val parameterType: String
)

/** How a `new X(id)` instance is used by the call right after its constructor. */
private enum class InstanceRole {
    /** stream.map(function): the only parameter of a virtual call that returns a value. */
    MAP,

    /** combine(stream, stream, combiner): the last of two or more parameters. */
    COMBINE,

    OTHER
}

/** A `new X(id)` instance (X(int) is a switch-based function class) and the call that uses it. */
private class Construction(
    /** Index of the constructor call. */
    val index: Int,
    val type: String,
    val id: Int?,
    val role: InstanceRole,
    /** The call that uses the instance, for error messages. */
    val use: String
)

private fun Instruction.invokeRegisters(): List<Int>? = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> null
}

private fun Method.constructions(): List<Construction> {
    val instructions = implementation?.instructions?.toList() ?: return emptyList()
    return instructions.indices.mapNotNull { index ->
        val instruction = instructions[index]
        if (instruction.opcode != Opcode.INVOKE_DIRECT) return@mapNotNull null
        val reference = (instruction as ReferenceInstruction).reference as MethodReference
        if (reference.name != "<init>" || reference.parameterTypes.map { it.toString() } != listOf("I")) {
            return@mapNotNull null
        }
        val register = instruction.invokeRegisters()!!.first()
        val id = (instructions.getOrNull(index - 1) as? NarrowLiteralInstruction)?.narrowLiteral
        val user = instructions.getOrNull(index + 1)
        val userReference = (user as? ReferenceInstruction)?.reference as? MethodReference
        val userRegisters = user?.invokeRegisters()
        var role = InstanceRole.OTHER
        var use = "?"
        if (user != null && userReference != null && userRegisters != null) {
            val isStatic = user.opcode == Opcode.INVOKE_STATIC || user.opcode == Opcode.INVOKE_STATIC_RANGE
            val position = userRegisters.indexOf(register) - (if (isStatic) 0 else 1)
            val parameterCount = userReference.parameterTypes.size
            role = when {
                !isStatic && parameterCount == 1 && position == 0 && userReference.returnType != "V" -> InstanceRole.MAP
                parameterCount >= 2 && position == parameterCount - 1 -> InstanceRole.COMBINE
                else -> InstanceRole.OTHER
            }
            use = "${userReference.name}/$parameterCount"
        }
        Construction(index, reference.definingClass, id, role, use)
    }
}

private fun Method.hasLiteral(value: Long) = implementation?.instructions?.any {
    (it as? WideLiteralInstruction)?.wideLiteral == value
} == true

private fun Method.calls(predicate: (Instruction, MethodReference) -> Boolean) =
    implementation?.instructions?.any { instruction ->
        val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
        reference != null && predicate(instruction, reference)
    } == true

private fun Method.setsRelativeLayoutPadding() = calls { _, reference ->
    reference.definingClass == "Landroid/widget/RelativeLayout;" && reference.name == "setPaddingRelative"
}

/**
 * Applies the engagement panel layout: (Object) -> void that sets a padding and applies layout
 * specs with the static helper (View, LayoutSpec, Class) -> void.
 */
private fun Method.isPanelLayout() = returnType == "V" &&
        parameterTypes.map { it.toString() } == listOf("Ljava/lang/Object;") &&
        calls { _, reference -> reference.name == "setPaddingRelative" } &&
        calls { instruction, reference ->
            val parameters = reference.parameterTypes.map { it.toString() }
            instruction.opcode == Opcode.INVOKE_STATIC && reference.returnType == "V" && parameters.size == 3 &&
                    parameters.first() == "Landroid/view/View;" && parameters.last() == "Ljava/lang/Class;"
        }

/**
 * Calls that share the configuration stream (the first parameter) as a stream of the return type,
 * each followed by its move-result-object.
 */
private fun Method.configShareIndexes(): List<Int> {
    val configType = parameterTypes.firstOrNull()?.toString() ?: return emptyList()
    val instructions = implementation?.instructions?.toList() ?: return emptyList()
    return instructions.indices.filter { index ->
        val instruction = instructions[index]
        if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@filter false
        val reference = (instruction as ReferenceInstruction).reference as MethodReference
        reference.definingClass == configType && reference.returnType == returnType &&
                reference.parameterTypes.size == 1 &&
                instructions.getOrNull(index + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT
    }
}

/**
 * In the panel size select function (with feature flag 45418217): `isSide ? side.map(new F(a)) :
 * bottom.map(new F(b))`. The ids are set in registers earlier in the method. The first two
 * mapped instances after the flag with consecutive ids are taken, and the lower id is the side
 * one (21.30.216: 19 side, 20 bottom). The index of its constructor, or null.
 */
private fun Method.findSideSizeConstruction(): Int? {
    val instructions = implementation?.instructions?.toList() ?: return null
    val flagIndex = instructions.indexOfFirst { (it as? WideLiteralInstruction)?.wideLiteral == 45418217L }
    if (flagIndex < 0) return null
    val mapped = constructions().filter { it.index > flagIndex && it.role == InstanceRole.MAP }.mapNotNull { construction ->
        val idRegister = instructions[construction.index].invokeRegisters()?.getOrNull(1) ?: return@mapNotNull null
        val setter = (construction.index - 1 downTo 0).map { instructions[it] }.firstOrNull {
            it.opcode.setsRegister() && (it as? OneRegisterInstruction)?.registerA == idRegister
        }
        val id = (setter as? NarrowLiteralInstruction)?.narrowLiteral ?: return@mapNotNull null
        construction.index to id
    }.take(2)
    if (mapped.size != 2 || kotlin.math.abs(mapped[0].second - mapped[1].second) != 1) return null
    return mapped.minBy { it.second }.first
}

private fun Method.hasMapAndCombine() = constructions().let { constructions ->
    constructions.any { it.role == InstanceRole.MAP } && constructions.any { it.role == InstanceRole.COMBINE }
}

/**
 * The `new X(id)` instance in the method. Its id is preferred when the instance is used as
 * [role]; ids change between app versions, so otherwise the only instance used as [role] is taken.
 */
private fun Method.findConstruction(id: Int, role: InstanceRole, extensionMethod: String = ""): Construction {
    val constructions = constructions()
    val byId = constructions.firstOrNull { it.id == id }
    val byRole = constructions.filter { it.role == role }
    return byId?.takeIf { it.role == role }
        ?: byRole.singleOrNull()
        ?: byId
        ?: throw PatchException(
            "$extensionMethod: new X($id) used as $role not found in ${signature()}. Found: " +
                    constructions.joinToString { "new ${it.type}(${it.id})->${it.use} ${it.role}" }
        )
}

/**
 * Replaces the instance made by `new X(id)` in the method with the result of the extension
 * method, right after its constructor.
 */
private fun wrapConstructedInstance(
    method: MutableMethod,
    id: Int,
    role: InstanceRole,
    extensionMethod: String,
    names: MutableClass,
    /** [OBFUSCATED_NAMES_CLASS] method that tells the extension the type this site expects. */
    typeNameMethod: String
): InstanceUse {
    method.apply {
        val instructions = implementation!!.instructions.toList()
        val constructorIndex = findConstruction(id, role, extensionMethod).index
        val register = instructions[constructorIndex].invokeRegisters()!!.first()
        // Type expected by the instruction that uses the instance.
        val user = instructions[constructorIndex + 1]
        val userReference = (user as ReferenceInstruction).reference as MethodReference
        val userRegisters = user.invokeRegisters()!!
        val isStatic = user.opcode == Opcode.INVOKE_STATIC || user.opcode == Opcode.INVOKE_STATIC_RANGE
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
        setObfuscatedName(names, typeNameMethod, type)
        return InstanceUse(userReference, type)
    }
}

private fun Method.signature() =
    "$definingClass->$name(${parameterTypes.joinToString("")})$returnType"

/** The single method matching [predicate], or an error that names [description] and what was found. */
private fun <T : Method> Iterable<T>.singleMethod(description: String, predicate: (T) -> Boolean): T {
    val matches = filter(predicate)
    if (matches.size != 1) {
        throw PatchException(
            "$description: expected 1 method, found ${matches.size}" +
                    matches.joinToString(prefix = if (matches.isEmpty()) "" else ": ") { it.signature() }
        )
    }
    return matches.single()
}
