package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.ConsentTextResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public route the desktop app reads before pairing, when it has no token yet
 * (SES-004): the text to show and the hash to send back with the acceptance.
 */
@Tag(name = "Assessment sessions (public)", description = "Pairing of the desktop app with an attempt")
@RestController
@RequestMapping("${app.api.public-path}/assessment/consent")
@RequiredArgsConstructor
public class ConsentController {

    /** Contract version check. */
    private final ContractVersionPolicy contractVersions;

    /** The released texts. */
    private final ConsentCatalog catalog;

    /**
     * Gives the consent text the app must show now.
     * @param contractVersion the contract version the app speaks, {@code MAJOR.MINOR}
     * @return the version, language, text and hash
     */
    @Operation(summary = "Current consent text",
            description = "The text to show before pairing. The app sends back its version and hash.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Current text",
                    content = @Content(schema = @Schema(implementation = ConsentTextResponse.class))),
            @ApiResponse(responseCode = "400", description = "Unsupported contract version "
                    + "(unsupported-contract-version)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/current")
    public ConsentTextResponse current(
            @RequestHeader(value = PublicSessionController.CONTRACT_HEADER, required = false) String contractVersion) {
        contractVersions.require(contractVersion);
        return ConsentTextResponse.from(catalog.current());
    }
}
