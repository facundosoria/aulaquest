package ar.edu.utn.frc.tup.p4.services;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * HU74: el Motor de mentira para los tests con contexto de Spring. Por defecto responde {@code ON_PASS} con la
 * correccion visible, como un intento aprobado; cada test puede pedir otra decision y mirar los pedidos.
 *
 * <p>El cliente HTTP se prueba en {@code EngineCorrectionReleaseClientTest}.</p>
 */
@Component
@Profile("test")
public final class StudentCorrectionReleasePortStub implements StudentCorrectionReleasePort {

    /** La decision por defecto: aprobado, con la correccion visible. */
    public static final Decision RELEASED = new Decision(CorrectionRelease.ON_PASS, true);

    /** Un pedido recibido. */
    public record Call(UUID organizationId, UUID challengeId, UUID attemptId) {
    }

    private final List<Call> calls = new CopyOnWriteArrayList<>();
    private final AtomicReference<Decision> next = new AtomicReference<>(RELEASED);

    @Override
    public Decision decision(final UUID organizationId, final UUID challengeId, final UUID attemptId) {
        calls.add(new Call(organizationId, challengeId, attemptId));
        return next.get();
    }

    /**
     * Lo que va a responder desde ahora.
     *
     * @param decision la decision
     */
    public void answer(final Decision decision) {
        next.set(decision);
    }

    /**
     * Los pedidos recibidos, en orden.
     *
     * @return una copia
     */
    public List<Call> calls() {
        return List.copyOf(calls);
    }

    /** Olvida los pedidos y vuelve a la decision por defecto. */
    public void reset() {
        calls.clear();
        next.set(RELEASED);
    }
}
