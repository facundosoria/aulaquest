package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceErasureService;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Private ADMIN erasure command; actor comes exclusively from authentication.
 */
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}/evidence/events/{eventId}/erasure")
@RequiredArgsConstructor
public class EvidenceErasureController {

    /** Authorized single-event command. */
    private final EvidenceErasureService service;

    /**
     * Replaces one event's sensitive content with its audit reference.
     * @param attemptId owning attempt
     * @param eventId target event
     * @param authentication trusted gateway identity
     * @param request controlled reason only
     * @return erasure marker identifying the audit
     */
    @Operation(summary = "Erase one sensitive evidence payload",
            description = "ADMIN only. Reason must be CREDENTIAL_EXPOSURE, PERSONAL_DATA_EXPOSURE or "
                    + "SENSITIVE_DATA_EXPOSURE. Original hashes and identity are retained (CON-008, EVS-004).")
    @RequirePermission(value = "practical-challenge.assessment-evidence.erase", legacyRoles = {"ADMIN"},
            sensitive = true)
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    public ResponseEntity<ErasureResponse> erase(@PathVariable UUID attemptId, @PathVariable UUID eventId,
            Authentication authentication, @RequestBody ErasureRequest request) {
        UUID auditId = service.erase(attemptId, eventId, authentication.getName(), request.reason());
        return ResponseEntity.ok(new ErasureResponse(true, auditId));
    }

    /**
     * No free text or target list is accepted.
     * @param reason mandatory controlled reason
     */
    public record ErasureRequest(@JsonProperty("reason") String reason) {
    }

    /**
     * HTTP marker uses snake_case; stored CON-008 marker remains camelCase.
     * @param erased whether content was replaced
     * @param erasureEventId immutable audit reference
     */
    public record ErasureResponse(@JsonProperty("erased") boolean erased,
            @JsonProperty("erasure_event_id") UUID erasureEventId) {
    }
}
