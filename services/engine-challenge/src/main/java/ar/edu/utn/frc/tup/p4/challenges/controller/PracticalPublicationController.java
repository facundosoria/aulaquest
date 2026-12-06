package ar.edu.utn.frc.tup.p4.challenges.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.challenges.service.PracticalPublicationFreeze;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.PublicationFreezeRequest;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.PublicationFreezeResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP adaptation of the practical publication freeze that precedes publishing a practical draft. */
@RestController
@RequiredArgsConstructor
@RequestMapping("${app.api.private-path}/challenges")
@SuppressWarnings("PMD.CommentSize")
public class PracticalPublicationController {
    /** Permission to author challenges of the caller's organization. */
    private static final String CHALLENGE_WRITE = "engine-challenge.challenge.write";
    /** Legacy role of professors, kept for the off and shadow modes. */
    private static final String PROFESSOR = "PROFESSOR";
    /** Legacy role of administrators. */
    private static final String ADMIN = "ADMIN";
    /** Legacy role of titular gestores, who also author challenges. */
    private static final String GESTOR = "GESTOR";

    /** Freeze use case. */
    private final PracticalPublicationFreeze freezes;

    /** Freezes the current draft with Tema 05 so it can then be published.
     * @param id challenge identity
     * @param request idempotency key
     * @param authentication gateway identity
     * @return 200 CONFIRMED or LEGACY_DRAFT, 202 FROZEN_PENDING (retry with the same operation),
     *     409 REJECTED or SUPERSEDED
     */
    @PostMapping("/{id}/publication/freeze")
    @RequirePermission(value = CHALLENGE_WRITE, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(operationId = "freezePracticalPublication", summary = "Freeze a practical draft with Tema 05",
            description = "Idempotent by operation_id. Only a CONFIRMED freeze, or LEGACY_DRAFT for a v1 draft "
                    + "without composition, lets the draft be published.",
            tags = {"practical-publication-controller"})
    public ResponseEntity<PublicationFreezeResponse> freeze(@PathVariable UUID id,
            @Valid @RequestBody PublicationFreezeRequest request, Authentication authentication) {
        PublicationFreezeResponse body = freezes.freeze(id, request.operationId(), CurrentUser.from(authentication));
        return ResponseEntity.status(httpStatus(body.status())).body(body);
    }

    private static HttpStatus httpStatus(String freezeStatus) {
        if ("CONFIRMED".equals(freezeStatus) || "LEGACY_DRAFT".equals(freezeStatus)) {
            return HttpStatus.OK;
        }
        return "FROZEN_PENDING".equals(freezeStatus) ? HttpStatus.ACCEPTED : HttpStatus.CONFLICT;
    }
}
