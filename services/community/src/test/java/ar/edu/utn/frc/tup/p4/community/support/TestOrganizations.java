package ar.edu.utn.frc.tup.p4.community.support;

import java.util.UUID;

/** Stable organization identifiers for tests and fixtures. */
public final class TestOrganizations {

    /** Organization used by most tests. */
    public static final UUID ORGANIZATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    /** Second organization for isolation tests. */
    public static final UUID OTHER_ORGANIZATION_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private TestOrganizations() {
    }
}
