package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionRequest;
import ar.edu.utn.frc.tup.p4.dtos.ReferenceSolutionResponse;
import ar.edu.utn.frc.tup.p4.services.ReferenceSolutionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;

/** Private reference authoring, separate from public challenge detail. */
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challengeId}/reference-solution")
@RequiredArgsConstructor
public class ReferenceSolutionController {
    /** Authorized private authoring use case. */
    private final ReferenceSolutionService service;

    /**
     * Reads the private reference and reviewed challenge version.
     * @param challengeId challenge identifier
     * @param authentication Gateway-authenticated teacher
     * @return private authoring state with browser caching disabled
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.reference-solution.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @GetMapping
    public ResponseEntity<ReferenceSolutionResponse> get(@PathVariable String challengeId, Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.get(challengeId, authentication.getName()));
    }

    /**
     * Confirms an immutable private revision.
     * @param challengeId challenge identifier
     * @param request reviewed snapshot and private content
     * @param authentication Gateway-authenticated teacher
     * @return confirmed revision with browser caching disabled
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.reference-solution.write", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @PostMapping("/revisions")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ReferenceSolutionResponse> confirm(@PathVariable String challengeId,
            @RequestBody ReferenceSolutionRequest request, Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(service.confirm(challengeId, authentication.getName(), request));
    }
}
