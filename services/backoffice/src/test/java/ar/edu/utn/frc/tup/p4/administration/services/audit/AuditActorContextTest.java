package ar.edu.utn.frc.tup.p4.administration.services.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Verifies request state never survives cleanup or crosses threads. */
@Tag("unit")
@DisplayName("Audit actor context")
class AuditActorContextTest {

    /** Verifies the holder lifecycle and thread isolation.
     * @throws InterruptedException if the isolated worker is interrupted
     */
    @Test
    @DisplayName("Resolved identities remain thread-local and are removed on clear")
    void set_requestIdentity_isolatesAndClears() throws InterruptedException {
        // GIVEN
        AuditActorContext context = new AuditActorContext();
        assertNull(context.getActorId());
        assertNull(context.getActorName());
        // WHEN
        context.set("actor-1", "Ana Gomez");
        Thread isolated = new Thread(() -> context.set("other", "Other"));
        isolated.start();
        isolated.join();
        // THEN
        assertEquals("actor-1", context.getActorId());
        assertEquals("Ana Gomez", context.getActorName());
        context.clear();
        assertNull(context.getActorId());
        assertNull(context.getActorName());
    }
}
