package ar.edu.utn.frc.tup.p4.community.users.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.users.dtos.UserCardResponse;
import ar.edu.utn.frc.tup.p4.community.users.services.UserCardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Author card for any signed-in person. tpi-users already opens the mini
 * profile to every person, so the card adds no cohort check.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}/users")
@Tag(name = "Users", description = "Tarjeta de autor con datos de tpi-users")
public class UserCardController {

    /** Author cards. */
    private final UserCardService service;

    /**
     * Creates the controller.
     * @param userCardService author cards
     */
    public UserCardController(final UserCardService userCardService) {
        this.service = userCardService;
    }

    /**
     * Returns the author card of a user.
     * @param userId id of the user in tpi-users
     * @return the card, {@code DEACTIVATED} when tpi-users does not show the account
     */
    @GetMapping("/{userId}/card")
    @RequirePermission(value = "community.author.read")
    @PreAuthorize("isAuthenticated() and principal.isPerson()")
    @Operation(summary = "Author card: names, GitHub username, avatar, banner and description from tpi-users")
    @ApiResponses({
            @ApiResponse(responseCode = "200",
                    description = "Tarjeta; status DEACTIVATED si tpi-users no muestra la cuenta"),
            @ApiResponse(responseCode = "400", description = "userId no es un UUID"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Quien llama es un servicio, no una persona"),
            @ApiResponse(responseCode = "503", description = "tpi-users no respondio; reintentar segun Retry-After")
    })
    public UserCardResponse card(@PathVariable final UUID userId) {
        return service.card(userId);
    }
}
