package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionDraftValidationService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionReadService;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionService;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

import io.swagger.v3.oas.annotations.Operation;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Professor-only composition endpoints that are bound to one challenge. Git is only read. */
@RestController
@RequestMapping("${app.api.private-path}/challenges")
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class ChallengeCompositionController {

    /** Reads the composition. */
    private final CompositionReadService reads;

    /** Previews the files of a new component. */
    private final ComponentScaffoldService scaffolds;

    /** Judges an editor draft. */
    private final CompositionDraftValidationService drafts;

    /** Proposes the first composition of a new draft. */
    private final InitialCompositionService initials;

    /**
     * Reads the composition of the challenge from its canonical refs.
     * @param id the challenge id
     * @param callerId the id of the calling professor, from the gateway header
     * @return the composition, its verdict and the baseline to send back as {@code expected_refs}
     */
    @GetMapping("/{id}/composition")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge-authoring.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @Operation(summary = "Read the composition of a challenge",
            description = "Reads .tpi/composition.json and the private evaluation from the canonical refs the "
                    + "editor works on. Hidden tests are only counted, never named. Nothing is stored.")
    public CompositionReadResponse composition(@PathVariable String id,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return reads.read(id, callerId);
    }

    /**
     * Judges an editor draft of the two composition files and says whether the editor is still on the current
     * refs. Validation never blocks saving.
     * @param id the challenge id
     * @param request the draft files and the refs the editor observed
     * @param callerId the id of the calling professor, from the gateway header
     * @return the verdict, which never repeats file content, and the baseline state
     */
    @PostMapping("/{id}/composition/validate-draft")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge-authoring.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @Operation(summary = "Validate an editor draft of the composition",
            description = "Stateless verdict plus baseline_current, true only when expected_refs are the current "
                    + "refs. An invalid or stale draft still answers 200; saving is never blocked by this call.")
    public CompositionDraftValidationResponse validateDraft(@PathVariable String id,
            @RequestBody CompositionDraftValidationRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return drafts.validate(id, callerId, request);
    }

    /**
     * Previews the files of a new component. Nothing is written: the editor merges the proposal into its draft
     * and saves it with the ordinary template save.
     * @param id the challenge id
     * @param request the intent, the refs the editor observed and its current state
     * @param callerId the id of the calling professor, from the gateway header
     * @return the proposed files, or the problems to repair; a refusal is a 200 answer, not an error
     */
    @PostMapping("/{id}/composition/scaffold-preview")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge-authoring.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @Operation(summary = "Preview the files of a new component",
            description = "Stateless. Checks the observed refs like the template save does, takes the files from "
                    + "the pinned template of the technology and never overwrites a draft file. With "
                    + "include_examples it also proposes the example files the template stages under examples/, at "
                    + "the paths they mirror. With a stack_id the component is written as an HTTP service at the "
                    + "folder of its stack (components/<id>) and carries that stack_id; a stack this deployment "
                    + "does not run, or one that contradicts the technology or the function, is refused. A refusal "
                    + "carries repairable diagnostics. Git is not written; save through template/sync.")
    public ScaffoldPreviewResponse scaffoldPreview(@PathVariable String id,
            @RequestBody ScaffoldPreviewRequest request, @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return scaffolds.preview(id, callerId, request);
    }

    /**
     * Previews the first composition of a draft created by the composition-aware flow.
     * @param id the challenge id
     * @param request the refs the editor observed and its state
     * @param callerId the id of the calling professor, from the gateway header
     * @return the proposed composition file or the problems; nothing is written
     */
    @PostMapping("/{id}/composition/initial-preview")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge-authoring.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @Operation(summary = "Preview the first composition of a new draft",
            description = "Stateless. Only for drafts created by the composition-aware flow; legacy drafts are "
                    + "refused. Proposes .tpi/composition.json describing the template project, checks the observed "
                    + "refs like the template save does and never overwrites. With a stack_id it also proposes the "
                    + "pinned template under the component folder, and with include_examples the example files the "
                    + "template stages under examples/ at the paths they mirror. Git is not written; save through "
                    + "template/sync.")
    public ScaffoldPreviewResponse initialPreview(@PathVariable String id,
            @RequestBody InitialCompositionRequest request, @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return initials.preview(id, callerId, request);
    }
}
