package ar.edu.utn.frc.tup.p4.assessment.session.web;

/**
 * Language of the public install script and of the one-line command that runs it. The request only
 * chooses among these three values: anything else is English, so no request text ever reaches a script.
 */
@SuppressWarnings("PMD.CommentSize")
public enum InstallLanguage {

    /** English, the default. */
    EN,

    /** Spanish. */
    ES,

    /** Portuguese. */
    PT;

    /**
     * Normalises a requested language.
     * @param raw the {@code lang} query parameter, possibly null or unknown
     * @return the matching language, or {@link #EN} for null, blank or unknown values
     */
    public static InstallLanguage of(String raw) {
        if (raw == null) {
            return EN;
        }
        String candidate = raw.trim();
        for (InstallLanguage language : values()) {
            if (language.name().equalsIgnoreCase(candidate)) {
                return language;
            }
        }
        return EN;
    }
}
