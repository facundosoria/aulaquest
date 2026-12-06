package com.utn.tpi.roadmap.support;

import java.util.UUID;

/** Organization used by tests; the service has no built-in organization. */
public final class TestOrganization {

    /** Organization bound to test requests, events and jobs. */
    public static final UUID ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private TestOrganization() {
    }
}
