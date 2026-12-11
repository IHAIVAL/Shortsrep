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
}
