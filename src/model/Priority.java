package model;

/** Task priority. Default for new tasks is MEDIUM. */
public enum Priority {
    LOW, MEDIUM, HIGH;

    /** Case-insensitive parse; returns null when the text is not a valid priority. */
    public static Priority parse(String text) {
        if (text == null) {
            return null;
        }
        for (Priority p : values()) {
            if (p.name().equalsIgnoreCase(text.trim())) {
                return p;
            }
        }
        return null;
    }
}
