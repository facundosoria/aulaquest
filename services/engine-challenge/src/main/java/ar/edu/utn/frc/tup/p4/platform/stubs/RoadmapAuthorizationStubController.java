package ar.edu.utn.frc.tup.p4.platform.stubs;

import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapEligibilityEnvelope;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapEligibilityResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapIneligibilityReason;
import ar.edu.utn.frc.tup.p4.platform.stubs.dto.AttemptOpeningAuthorizationResponse;
import ar.edu.utn.frc.tup.p4.platform.stubs.dto.AttemptOpeningRejectionResponse;
import ar.edu.utn.frc.tup.p4.platform.stubs.dto.AttemptOpeningRequest;
import jakarta.validation.Valid;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Development stub for the Roadmap authorization endpoint.
 *
 * <p>It stays disabled unless {@code challenge.stubs.enabled=true}.
 */
@SuppressWarnings("PMD.CommentSize")
@RestController
@Profile("dev & !prod")
@ConditionalOnProperty(name = "challenge.stubs.enabled", havingValue = "true")
public class RoadmapAuthorizationStubController {

    /** Delay used by the simulated slow-response mode. */
    private static final long DEMORA_MS = 3000L;

    /** Lifetime of a simulated authorization in minutes. */
    private static final long VIGENCIA_MINUTOS = 15L;

    /** Fixed course section the local stub reports so the flow covers the case with a section (#462). */
    private static final UUID STUB_COURSE_SECTION_ID = UUID.fromString("00000000-0000-4000-8000-0000000c5ec0");

    /** Supported query value for the slow-response mode. */
    private static final String MODO_DEMORA = "DEMORA";

    /** Supported query value for the rejection mode. */
    private static final String MODO_RECHAZAR = "RECHAZAR";

    /**
     * Development stub for the Roadmap eligibility GET contract.
     *
     * @param courseId course identifier
     * @param studentId student identifier
     * @param nodeId node identifier
     * @param userId optional student identifier header
     * @param modo simulation mode (APROBAR, RECHAZAR, DEMORA)
     * @param reason optional reason code when rejecting
     * @return 200 with eligibility response
     */
    @GetMapping("${app.api.stub-roadmap-path}/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility")
    public ResponseEntity<RoadmapEligibilityEnvelope> consultarElegibilidad(
            @PathVariable("courseId") UUID courseId,
            @PathVariable("studentId") UUID studentId,
            @PathVariable("nodeId") UUID nodeId,
            @RequestHeader(name = "X-User-Id", required = false) UUID userId,
            @RequestParam(name = "modo", defaultValue = "APROBAR") String modo,
            @RequestParam(name = "reason", required = false) String reason) {
        String modoNormalizado = modo.toUpperCase(Locale.ROOT);

        if (MODO_DEMORA.equals(modoNormalizado)) {
            simularDemora();
        }

        if (MODO_RECHAZAR.equals(modoNormalizado)) {
            String rejectionReason = (reason != null && !reason.isBlank())
                    ? reason
                    : RoadmapIneligibilityReason.PREREQUISITE_PENDING.getValue();
            return ResponseEntity.ok(envelope(new RoadmapEligibilityResponse(false, rejectionReason)));
        }

        return ResponseEntity.ok(envelope(new RoadmapEligibilityResponse(
                true, null, null, null, null, null, null, STUB_COURSE_SECTION_ID, null, null, null)));
    }

    /**
     * Legacy authorization endpoint retained for backwards compatibility
     * with existing stubs tests.
     *
     * @param request student, challenge, and course IDs
     * @param modo APROBAR, RECHAZAR, or DEMORA
     * @return 200 with an authorization, or 403 with a rejection
     * @deprecated since sprint-1, replaced by
     *             GET /api/roadmap/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility
     */
    @Deprecated(since = "sprint-1")
    @PostMapping("/autorizaciones/apertura")
    public ResponseEntity<Object> solicitarAutorizacionApertura(
            @Valid @RequestBody AttemptOpeningRequest request,
            @RequestParam(name = "modo", defaultValue = "APROBAR") String modo) {
        String modoNormalizado = modo.toUpperCase(Locale.ROOT);

        if (MODO_DEMORA.equals(modoNormalizado)) {
            simularDemora();
        }

        if (MODO_RECHAZAR.equals(modoNormalizado)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(new AttemptOpeningRejectionResponse(
                            "SIN_VIDAS_DISPONIBLES", "Rejection simulated by the stub (mode=RECHAZAR)"));
        }

        OffsetDateTime emitidaEn = OffsetDateTime.now();
        AttemptOpeningAuthorizationResponse autorizacion = new AttemptOpeningAuthorizationResponse(
                UUID.randomUUID(),
                request.alumnoId(),
                request.desafioId(),
                emitidaEn,
                emitidaEn.plusMinutes(VIGENCIA_MINUTOS),
                "stub-signature-" + UUID.randomUUID());
        return ResponseEntity.ok(autorizacion);
    }

    private RoadmapEligibilityEnvelope envelope(RoadmapEligibilityResponse data) {
        return new RoadmapEligibilityEnvelope(data, null, true, Instant.now().toString());
    }

    private void simularDemora() {
        try {
            Thread.sleep(DEMORA_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
