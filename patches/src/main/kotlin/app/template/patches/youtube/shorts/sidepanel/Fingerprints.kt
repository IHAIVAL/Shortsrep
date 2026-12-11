package app.template.patches.youtube.shorts.sidepanel

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

/**
 * Decides if a Shorts engagement panel (comments, comment replies) opens as a side panel.
 *
 * 21.30.216: Lanav;->Z(Landroid/content/Context;Ljava/lang/String;)Z
 *
 * Pseudo code of the original method:
 *
 *   if (!(featureFlag(45794852) && smallestScreenWidthDp >= 600)) return false;
 *   List<String> panelIds = featureFlag(45799409); // "shorts-comments-panel", ...
 *   return isLandscape(context) && panelIds.contains(panelId);
 */
internal object ShortsSidePanelEligibilityFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf("Landroid/content/Context;", "Ljava/lang/String;"),
    filters = listOf(
        // Feature flag holding the list of panel ids that may open as a side panel.
        literal(45799409L),

        // isLandscape(context)
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            parameters = listOf("Landroid/content/Context;"),
            returnType = "Z"
        ),
        opcode(Opcode.MOVE_RESULT, MatchAfterImmediately())
    )
)

/**
 * Engagement panel check that depends on the screen orientation.
 * One panel style (5) is only allowed as a side panel when orientation == landscape (2).
 *
 * 21.30.216: Lajsy;->U(I)Z   (parameter = Configuration.orientation)
 */
internal object EngagementPanelOrientationFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf("I"),
    filters = listOf(
        opcode(Opcode.AND_INT_LIT8),
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            parameters = listOf("I"),
            returnType = "I"
        ),
        literal(5L)
    )
)

/**
 * Shorts "is landscape" check used by the Shorts watch fragment layout.
 *
 * 21.30.216: Lasim;->bZ(Landroid/content/res/Configuration;)Z
 *
 *   return configuration.orientation == 2;
 */
internal object ShortsIsLandscapeFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "Z",
    parameters = listOf("Landroid/content/res/Configuration;"),
    filters = listOf(
        opcode(Opcode.IGET),
        literal(2L),
        opcode(Opcode.IF_NE)
    )
)

/**
 * Shorts player layout around engagement panels. Its class also holds the method that returns
 * the stream telling whether panels open beside the player (true) or below it (false).
 *
 * 21.30.216: Lashm;->k(ReelPlayerView, ReelRecyclerView, Lnrh;)V  (stream getter: Lashm;->b()Lbsnn;)
 */
internal object ShortsPlayerPanelLayoutFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf(
        "Lcom/google/android/libraries/youtube/reel/internal/player/ReelPlayerView;",
        "Lcom/google/android/libraries/youtube/reel/internal/pager/ReelRecyclerView;",
        "L"
    )
)

/**
 * Engagement panel container setup. Maps the configuration stream with a function that returns
 * orientation == landscape, and places the panel beside the content when it is true.
 *
 * 21.30.216: Lajwk;->e(Lafqz; Lbsny;)V, the function is Lafmv;(10)
 *
 * The feature flag and the use of the size behavior are matched in any order. When this does not
 * match (21.35.448), the patch searches the methods that use the size behavior instead.
 */
internal object EngagementPanelContainerSetupFingerprint : Fingerprint(
    returnType = "V",
    filters = listOf(
        literal(45400535L)
    ),
    custom = { method, _ -> method.usesType(ENGAGEMENT_PANEL_SIZE_BEHAVIOR_CLASS) }
)

internal const val ENGAGEMENT_PANEL_SIZE_BEHAVIOR_CLASS =
    "Lcom/google/android/libraries/youtube/engagementpanel/size/EngagementPanelSizeBehavior;"

/** True if an instruction of the method refers to [type]: a call, a field or the type itself. */
internal fun Method.usesType(type: String) = implementation?.instructions?.any { instruction ->
    when (val reference = (instruction as? ReferenceInstruction)?.reference) {
        is MethodReference -> reference.definingClass == type || reference.returnType == type ||
                reference.parameterTypes.any { it.toString() == type }
        is FieldReference -> reference.definingClass == type || reference.type == type
        is TypeReference -> reference.type == type
        else -> false
    }
} == true

/**
 * Engagement panel size: "is the panel beside the content" stream. Maps the configuration with a
 * function that returns orientation == landscape (`new X(16)`), then the panel controller picks
 * the side size (width, 0) or the bottom size (0, height) from it.
 *
 * 21.30.216: Lakgv;->s(Lbsny; Lbsnn;)Lbsnn;
 */
internal object EngagementPanelSideStreamFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "L",
    parameters = listOf("L", "L"),
    filters = listOf(
        opcode(Opcode.SGET_OBJECT),
        opcode(Opcode.INVOKE_VIRTUAL, MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
        opcode(Opcode.NEW_INSTANCE, MatchAfterImmediately()),
        // new X(id): the id may be set with const/4 or const/16, so only its constructor is matched.
        opcode(Opcode.INVOKE_DIRECT, MatchAfterWithin(2)),
        opcode(Opcode.INVOKE_VIRTUAL, MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
        opcode(Opcode.INVOKE_VIRTUAL, MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
        opcode(Opcode.INVOKE_STATIC, MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
        opcode(Opcode.RETURN_OBJECT, MatchAfterImmediately())
    )
)

/**
 * Switch-based function class that, among others, picks the engagement panel side size or bottom
 * size: `isSide ? sideWidth.map(new F(19)) : bottomHeight.map(new F(20))`, where F(19) makes
 * size(width, 0).
 *
 * 21.30.216: Lsfa;->a(Ljava/lang/Object;)Ljava/lang/Object;, F = Lafmv;
 */
internal object EngagementPanelSizeSelectFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
    filters = listOf(
        literal(45418217L),
        literal(19L),
        literal(20L)
    )
)

/**
 * Applies the engagement panel layout (width, gravity, padding) from the panel layout state.
 *
 * 21.30.216: Lajwf;->a(Ljava/lang/Object;)V
 */
internal object EngagementPanelLayoutFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("Ljava/lang/Object;"),
    filters = listOf(
        literal(45400535L),
        literal(8388613L),
        methodCall(definingClass = "Landroid/widget/RelativeLayout;", name = "setPaddingRelative")
    )
)

/**
 * Applies the engagement panel corner style. Decides with `isFloating(context, width, style, max)`
 * whether the panel is a floating side panel with all corners rounded.
 *
 * 21.30.216: Lajzo;->a(Ljava/lang/Object;)V, isFloating = Lajve;->e(Landroid/content/Context; I I I)Z
 */
internal object EngagementPanelCornerStyleFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf("Ljava/lang/Object;"),
    filters = listOf(
        methodCall(definingClass = "Landroid/graphics/Rect;", name = "width"),
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            parameters = listOf("Landroid/content/Context;", "I", "I", "I"),
            returnType = "Z"
        ),
        opcode(Opcode.MOVE_RESULT, MatchAfterImmediately())
    )
)

/**
 * Engagement panel: "animate the side panel" stream. Combines the side panel stream with the
 * configuration stream, and only animates in landscape.
 *
 * 21.30.216: Lakgv;->t(Lbsny; Lbsnn; Lafpa; Z)Lbsnn;
 */
internal object EngagementPanelAnimateStreamFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "L",
    parameters = listOf("L", "L", "L", "Z"),
    filters = listOf(
        literal(8L),
        literal(14L),
        literal(4L),
        literal(17L)
    )
)

/**
 * Applies the engagement panel slide (translation) and size from the panel size stream.
 *
 * 21.30.216: Lagfj;->a(Ljava/lang/Object;)V
 */
internal object EngagementPanelSlideFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("Ljava/lang/Object;"),
    filters = listOf(
        methodCall(definingClass = "Landroid/widget/RelativeLayout;", name = "setTranslationX"),
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            parameters = listOf("Landroid/widget/RelativeLayout;", "I", "I"),
            returnType = "V"
        )
    )
)

/**
 * Engagement panel corner style: (context, side, ?, ?, floating, panel, content, config).
 * Floating rounds all corners; otherwise only the corners away from the screen edge it expects.
 *
 * 21.30.216: Lajve;->f(Landroid/content/Context; Z Z Z Z Landroid/view/View; Landroid/view/View; Lyba;)V
 */
internal object EngagementPanelCornersFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "V",
    parameters = listOf("Landroid/content/Context;", "Z", "Z", "Z", "Z", "Landroid/view/View;", "Landroid/view/View;", "L"),
    filters = listOf(
        methodCall(definingClass = "Landroid/graphics/drawable/GradientDrawable;", name = "setCornerRadii")
    )
)
