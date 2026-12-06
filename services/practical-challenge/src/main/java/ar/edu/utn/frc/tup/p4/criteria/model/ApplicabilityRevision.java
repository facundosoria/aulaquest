package ar.edu.utn.frc.tup.p4.criteria.model;

/**
 * Revision of the catalog applicability a rubric or a plan was built with. The applicability of a criterion per
 * language grows with the catalog (for example, TypeScript gains readers); a stored rubric has to keep scoring
 * with the applicability it had when it was saved, otherwise its grade would change on its own. A document
 * without a revision predates this field and is read with {@link #LEGACY}.
 */
@SuppressWarnings({"PMD.CommentSize"})
public final class ApplicabilityRevision {

    /** Applicability of the original catalog, before the coverage expansion. */
    public static final int LEGACY = 1;

    /** Current applicability: the one stamped on new or edited rubrics and plans. */
    public static final int CURRENT = 2;

    private ApplicabilityRevision() {
    }

    /**
     * Effective revision of a stored document.
     * @param stored the stored revision, or null when the document predates the field
     * @return the revision the document is read with
     */
    public static int ofStored(Integer stored) {
        return stored == null ? LEGACY : stored;
    }

    /**
     * Effective revision of a document being authored: the one it carries, or the current one when it has none,
     * because a new rubric is validated with today's catalog.
     * @param given the revision of the document, or null when it has none yet
     * @return the revision the document is validated with
     */
    public static int ofAuthored(Integer given) {
        return given == null ? CURRENT : given;
    }

    /**
     * Whether a revision exists.
     * @param revision the revision to check
     * @return true when it is one of the known revisions
     */
    public static boolean isKnown(int revision) {
        return revision >= LEGACY && revision <= CURRENT;
    }
}
