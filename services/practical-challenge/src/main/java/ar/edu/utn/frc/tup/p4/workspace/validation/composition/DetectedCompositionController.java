package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;

import io.swagger.v3.oas.annotations.Operation;

import lombok.RequiredArgsConstructor;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Professor-only endpoint that proposes the composition manifest of a challenge from its repository. Git is only
 * read and nothing is stored. It takes the permission of the composition endpoints and no service or assessment
 * principal reaches it.
 */
@RestController
@RequestMapping("${app.api.private-path}/challenges")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class DetectedCompositionController {

    /** Proposes the manifest. */
    private final DetectedCompositionService detected;

    /**
     * Proposes the manifest of the challenge from the projects its repository holds.
     * @param id the challenge id
     * @param request the refs the editor observed, its state and the choices already made
     * @param callerId the id of the calling professor, from the gateway header
     * @return the proposal, the questions or the problems; nothing is written
     */
    @PostMapping("/{id}/composition/detected-preview")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge-authoring.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @Operation(summary = "Propose the composition from the detected projects",
            description = "Stateless. Only for drafts created by the composition-aware flow; a legacy draft and a "
                    + "draft that already has a manifest are refused. Detects the projects of the repository, asks "
                    + "what it cannot decide (the role of a JavaScript project) and proposes .tpi/composition.json, "
                    + "validated like a saved manifest. It never proposes the private evaluation nor a hidden test. "
                    + "Git is not written; save through template/sync.")
    public ResponseEntity<DetectedCompositionResponse> detectedPreview(@PathVariable String id,
            @RequestBody DetectedCompositionRequest request, @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(detected.preview(id, callerId, request));
    }
}
