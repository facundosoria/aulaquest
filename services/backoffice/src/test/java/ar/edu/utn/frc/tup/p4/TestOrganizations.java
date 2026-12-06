package ar.edu.utn.frc.tup.p4;

import java.util.UUID;

/**
 * Organizations used by tests. The platform seeds no organization of its own: every test supplies the one it needs.
 */
public final class TestOrganizations {

    /** Identifier of the organization most tests run under. */
    public static final String ORGANIZATION_ID_VALUE = "11111111-1111-4111-8111-111111111111";

    /** Organization most tests run under. */
    public static final UUID ORGANIZATION_ID = UUID.fromString(ORGANIZATION_ID_VALUE);

    /** A second organization, for isolation tests. */
    public static final UUID OTHER_ORGANIZATION_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private TestOrganizations() {
    }
}
