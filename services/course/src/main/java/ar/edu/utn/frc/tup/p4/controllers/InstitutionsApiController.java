package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.InstitutionResponseDto;
import ar.edu.utn.frc.tup.p4.services.institution.InstitutionService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

/** Implementation of the generated Institution API contract. */
@Controller
public class InstitutionsApiController implements InstitutionsApi {

    /** Catalogue permission course.institution.read. */
    private static final String INSTITUTION_READ = "course.institution.read";

    /** Institution business operations. */
    private final InstitutionService institutionService;

    /**
     * Creates the controller.
     *
     * @param service Institution business operations
     */
    public InstitutionsApiController(InstitutionService service) {
        this.institutionService = service;
    }

    /** Delegates the Institution lookup to the service. */
    @Override
    @RequirePermission(value = INSTITUTION_READ, legacyRoles = {"GESTOR", "PROFESSOR", "ADMIN"})
    public ResponseEntity<InstitutionResponseDto> getInstitutionByName(String name) {
        return ResponseEntity.ok(institutionService.getByName(name));
    }
}
