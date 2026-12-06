package ar.edu.utn.frc.tup.p4.support;

import org.junit.jupiter.params.provider.Arguments;

import java.util.UUID;
import java.util.stream.Stream;

/**
 * Organizations used by tests. These fixture identifiers keep test data
 * independent from any seeded organization or migration behavior.
 */
public final class TestOrganizations {

    /**
     * First test organization.
     */
    public static final UUID ORG_A = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    /**
     * Second test organization, used for isolation scenarios.
     */
    public static final UUID ORG_B = UUID.fromString("00000000-0000-4000-8000-000000000002");

    /**
     * Both ownership directions for the same isolation scenario.
     *
     * @return owner organization and foreign caller organization
     */
    public static Stream<Arguments> directions() {
        return Stream.of(Arguments.of(ORG_A, ORG_B), Arguments.of(ORG_B, ORG_A));
    }

    private TestOrganizations() {
    }
}
