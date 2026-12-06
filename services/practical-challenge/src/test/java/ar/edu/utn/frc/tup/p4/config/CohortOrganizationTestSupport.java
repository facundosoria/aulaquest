package ar.edu.utn.frc.tup.p4.config;

import java.util.UUID;

/** Organization source for service-caller HTTP contract tests. */
public final class CohortOrganizationTestSupport {

    /** Organization persisted by the test fixtures. */
    public static final UUID ORGANIZATION_ID = UUID.fromString("00000000-0000-4000-8000-000000000002");

    private CohortOrganizationTestSupport() { }

    /** Returns a resolver for test cohorts owned by {@link #ORGANIZATION_ID}. */
    public static CohortOrganizationResolver resolved() {
        return cohortId -> ORGANIZATION_ID;
    }
}
