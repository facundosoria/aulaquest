package ar.edu.utn.frc.tup.p4;

import java.util.UUID;

/** Organization identifiers used by tests. */
public final class TestOrganizations {

    /** Stable UUID for the primary test organization. */
    public static final String TEST_ORGANIZATION_ID = "11111111-1111-4111-8111-111111111111";

    /** Primary test organization as a UUID. */
    public static final UUID TEST_ORGANIZATION = UUID.fromString(TEST_ORGANIZATION_ID);

    /** A second test organization for isolation checks. */
    public static final String OTHER_ID = "22222222-2222-4222-8222-222222222222";

    /** The second organization as a UUID. */
    public static final UUID OTHER = UUID.fromString(OTHER_ID);

    private TestOrganizations() {
    }
}
