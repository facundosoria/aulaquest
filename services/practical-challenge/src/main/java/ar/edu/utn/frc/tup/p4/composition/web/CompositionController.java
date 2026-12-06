package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionValidationService;

import io.swagger.v3.oas.annotations.Operation;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authoring-only, read-only endpoints of composition v2. Nothing is stored or published. */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CompositionController {

    /** What may run here. */
    private final CompositionCapabilityService capabilityService;

    /** Verdict on a draft. */
    private final CompositionValidationService validation;

    /**
     * Lists what a composition v2 component may use in this deployment.
     * @return the capabilities, the execution budget and the publication state
     */
    @GetMapping("/technology-catalog/composition-capabilities")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge-authoring.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @Operation(summary = "List composition v2 capabilities",
            description = "Technology, function and mode combinations a component may use. A combination is "
                    + "available only when its technology is configured here and its mode is verified to run. "
                    + "Publication of v2 compositions is disabled until the shared contract is agreed.")
    public CompositionCapabilitiesResponse capabilities() {
        return capabilityService.capabilities();
    }

    /**
     * Judges a draft of the two composition files without storing anything.
     * @param request the files exactly as the editor holds them
     * @return the verdict and its diagnostics
     */
    @PostMapping("/technology-catalog/composition/validate")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge-authoring.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @Operation(summary = "Validate composition v2 draft files",
            description = "Stateless. An invalid draft is still savable; the verdict only says what blocks "
                    + "publishing. The answer never repeats the content of either file, so hidden test "
                    + "references are not echoed.")
    public CompositionValidationResponse validate(@RequestBody CompositionValidationRequest request) {
        return validation.validate(request.compositionJson(), request.evaluationJson(), request.gradingYaml());
    }
}
