package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

/**
 * Where the hot-path state of the sessions lives (S3-HU16): the device proof challenges and the
 * exchange rate limit. With {@code app.assessment.shared-state.enabled} on, it lives in the
 * PostgreSQL tables of V51, so every replica of the service sees the same challenges and counts;
 * off, it stays in the memory of each instance. It follows Flyway by default: the tables exist
 * exactly where the migrations run, and the dev profile on H2 has a single instance.
 */
@SuppressWarnings("PMD.CommentSize")
public final class SharedSessionState {

    /** Condition of the beans that keep the state in PostgreSQL, shared by every replica. */
    public static final String ENABLED =
            "${app.assessment.shared-state.enabled:${spring.flyway.enabled:false}}";

    /** Condition of the beans that keep the state in the memory of one instance. */
    public static final String DISABLED = "!" + ENABLED;

    private SharedSessionState() {
    }
}
