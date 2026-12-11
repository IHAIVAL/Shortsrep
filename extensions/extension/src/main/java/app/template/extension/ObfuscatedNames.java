package app.template.extension;

/**
 * Obfuscated names in the YouTube app that the extension uses with reflection.
 * <p>
 * The names change with every YouTube version, so the patches replace the body of each method
 * with the name found in the app that is being patched. The values here are only defaults, for
 * YouTube 21.30.216, used when a name could not be found while patching.
 */
@SuppressWarnings("unused")
public final class ObfuscatedNames {
    private ObfuscatedNames() {
    }

    /** Stream class (an observable) whose map operator is used. */
    public static String streamClass() {
        return "bsnn";
    }

    /** Map operator of {@link #streamClass()}, which takes a {@link #functionInterface()}. */
    public static String streamMapMethod() {
        return "T";
    }

    /** Function interface with one argument, used by the map operator. */
    public static String functionInterface() {
        return "bspv";
    }

    /** Function interface with two arguments, used to combine two streams. */
    public static String combinerInterface() {
        return "bspm";
    }

    /** Shorts player layout method that applies the player top margin (int). */
    public static String playerTopMarginMethod() {
        return "e";
    }

    /** Shorts player layout method that applies the side panel margin of the player (int). */
    public static String playerMarginMethod() {
        return "d";
    }

    // Types each call site expects for the instance the patch replaces there. A proxy can only
    // stand in for an interface that the app's own instance implements; otherwise the app's
    // instance is kept. Empty when the site was not patched.

    /** Function type of the engagement panel container's "landscape" map. */
    public static String containerMapperType() {
        return "";
    }

    /** Combiner type of the engagement panel container. */
    public static String containerCombinerType() {
        return "";
    }

    /** Function type of the panel size "landscape" map. */
    public static String sizeMapperType() {
        return "";
    }

    /** Combiner type of the panel size helper. */
    public static String sizeCombinerType() {
        return "";
    }

    /** Function type of the side size map. */
    public static String sideSizeType() {
        return "";
    }

    /** Stream type returned by the Shorts side panel stream getter. */
    public static String shortsSideStreamType() {
        return "";
    }

    /** Stream type of the panel animation configuration stream. */
    public static String animationStreamType() {
        return "";
    }
}
