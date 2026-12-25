package ca.venn.velocity.util;

public final class UnicodeText {
    private UnicodeText() {
    }

    /** Finds half of a surrogate pair, which is not a character and cannot be written as UTF-8. */
    public static boolean hasUnpairedSurrogate(String text) {
        // codePoints() joins valid pairs, so any surrogate left over has no partner.
        return text.codePoints().anyMatch(codePoint -> Character.getType(codePoint) == Character.SURROGATE);
    }
}
