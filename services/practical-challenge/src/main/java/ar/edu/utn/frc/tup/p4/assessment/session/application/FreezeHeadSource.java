package ar.edu.utn.frc.tup.p4.assessment.session.application;

/**
 * Where the sha frozen by the deadline job came from (SES-015). It is stored with the freeze so a
 * reviewer can tell a delivery from an attempt closed with none. A provider that cannot be read never
 * produces a freeze: the attempt stays open and is retried.
 */
@SuppressWarnings("PMD.CommentSize")
public enum FreezeHeadSource {

    /** The head of the delivery branch, read from the provider at the freeze. */
    PROVIDER_HEAD,

    /** The branch has no commit beyond its base, so the attempt closes without a delivery. */
    NO_COMMIT,

    /** The commit the paired desktop sealed at the deadline, confirmed delivered inside its upload window. */
    DEADLINE_UPLOAD,

    /**
     * The sealed commit never arrived inside its window: the head read before the claim was stored (or no
     * commit, when that read found only the starter commit).
     */
    DEADLINE_FALLBACK
}
