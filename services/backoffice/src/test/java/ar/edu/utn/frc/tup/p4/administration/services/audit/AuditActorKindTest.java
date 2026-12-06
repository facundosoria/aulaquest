package ar.edu.utn.frc.tup.p4.administration.services.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Tests legacy actor identifier classification. */
@Tag("unit")
@DisplayName("Audit actor kinds")
class AuditActorKindTest {

    /** Verifies fromActorId missingOrSystem returnsSystem.
     * @param actorId scenario input
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "SYSTEM", "system", " SYSTEM "})
    @DisplayName("Missing identifiers and the system marker mean SYSTEM")
    void fromActorId_missingOrSystem_returnsSystem(String actorId) {
        // GIVEN / WHEN
        AuditActorKind actual = AuditActorKind.fromActorId(actorId);
        // THEN
        assertEquals(AuditActorKind.SYSTEM, actual);
    }

    /** Verifies fromActorId explicitActor returnsPerson.
     * @param actorId scenario input
     */
    @ParameterizedTest
    @ValueSource(strings = {"user-1", "SYSTEM-user", "service-1"})
    @DisplayName("An explicit non-system identifier means PERSON")
    void fromActorId_explicitActor_returnsPerson(String actorId) {
        // GIVEN / WHEN
        AuditActorKind actual = AuditActorKind.fromActorId(actorId);
        // THEN
        assertEquals(AuditActorKind.PERSON, actual);
        assertEquals(AuditActorKind.SERVICE, AuditActorKind.valueOf("SERVICE"));
    }
}
