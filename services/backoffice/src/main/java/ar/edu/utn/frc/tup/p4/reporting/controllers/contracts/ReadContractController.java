package ar.edu.utn.frc.tup.p4.reporting.controllers.contracts;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.configs.security.LegacyRoles;
import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import ar.edu.utn.frc.tup.p4.reporting.dtos.contracts.ReadContractResponseDto;
import ar.edu.utn.frc.tup.p4.reporting.services.contracts.ReadContractService;
import org.springframework.security.access.prepost.PreAuthorize;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST controller of the read contracts registry (S8, HT01).
 * Thin layer: delegates to the service and returns a plain JSON array.
 */
@RestController
@RequestMapping({"${app.api.private-path:/api/backoffice}/reports", "/api/reports"})
@RequiredArgsConstructor
@Tag(name = "Read contracts", description = "Registro de contratos de lectura con los temas proveedores")
public class ReadContractController {

    /** Read side of the contracts registry. */
    private final ReadContractService readContractService;

    /**
     * Lists every read contract with its live ingestion state.
     * @return one entry per registered theme, sorted by team
     */
    @Operation(
            summary = "Contratos de lectura por tema",
            description = "Devuelve por tema el estado del contrato, el mecanismo, el topic, los tipos de evento "
                    + "acordados y el estado de ingesta en vivo (ultimo evento, contadores y frescura). Rol: solo ADMIN.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Contratos de lectura"),
            @ApiResponse(
                    responseCode = "403",
                    description = "Rol sin permiso",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Internal Server Error",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize(SecurityExpressions.PERSONS_ONLY)
    @RequirePermission(value = BackofficePermissions.REPORT_CONTRACTS_READ, legacyRoles = {LegacyRoles.ADMIN})
    @GetMapping("/contracts")
    public List<ReadContractResponseDto> findAll() {
        return readContractService.findAll();
    }
}
