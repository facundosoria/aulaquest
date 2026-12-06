package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyCatalogResponse;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionResponse;
import ar.edu.utn.frc.tup.p4.services.PracticalTechnologyCatalogService;
import ar.edu.utn.frc.tup.p4.services.TechnologySelectionResolver;

import io.swagger.v3.oas.annotations.Operation;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authoritative read-only catalog for practical challenge authoring. */
@RestController
@RequestMapping("${app.api.private-path}")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class PracticalTechnologyCatalogController {

    /** Catalog application service. */
    private final PracticalTechnologyCatalogService service;

    /** Resolver of technology selections. */
    private final TechnologySelectionResolver resolver;

    /**
     * Lists stable technology identities and their current production availability.
     * @return the versioned catalog
     */
    @GetMapping("/technology-catalog")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge.read", legacyRoles = {"PROFESSOR", "STUDENT"})
    @Operation(summary = "List practical technology catalog",
            description = "Developer-maintained identities are stable; availability is deployment-specific. "
                    + "PROFESSOR and STUDENT may read it; it carries no secrets, images or credentials.")
    public PracticalTechnologyCatalogResponse catalog() {
        return service.catalog();
    }

    /**
     * Resolves an unordered selection of technologies into the fields challenge creation takes. Read-only: it
     * answers on every call and persists nothing.
     * @param request the selected technology ids and the optional answers to earlier questions
     * @return RESOLVED with the creation fields, NEEDS_CLARIFICATION with questions, or UNSUPPORTED with a reason
     */
    @PostMapping("/technology-catalog/composition")
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge.read", legacyRoles = {"PROFESSOR", "STUDENT"})
    @Operation(summary = "Resolve a technology selection",
            description = "Pure function of the set of selected technologies; click order never matters. "
                    + "A RESOLVED answer carries exactly the language, frontend_kind, composition_version and "
                    + "execution_function that challenge creation takes. The optional stack_id applies the "
                    + "persistence and stack rule of creation: UNSUPPORTED persistence_unavailable or "
                    + "stack_mismatch. Nothing is stored.")
    public TechnologySelectionResponse resolve(@RequestBody TechnologySelectionRequest request) {
        return resolver.resolve(request);
    }
}
