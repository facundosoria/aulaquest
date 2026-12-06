package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ItemSharingRequest;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ItemSharingResponse;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.MarketplaceItemResponse;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.ItemMarketplace;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * HU89: el catalogo de preguntas que los profesores eligen compartir.
 *
 * <p>Issue #204: profesores y gestores usan el catalogo con sus permisos de persona, como
 * {@link ItemController}. Publicar y retirar conservan la autoria y escritura en el curso;
 * copiar exige escritura en el curso de destino.</p>
 */
@RestController
@RequestMapping(value = "${app.endpoints.items}", produces = "application/json")
@RequiredArgsConstructor
@Validated
public class ItemMarketplaceController {

    /** Codigos que repiten las anotaciones de la documentacion. */
    private static final String OK = "200";
    /** Pregunta inexistente, ajena, dada de baja o copia de un contenido (HU11). */
    private static final String NOT_FOUND = "404";
    /** El texto del 404 de publicar y retirar. */
    private static final String NOT_IN_BANK = "La pregunta no esta en el banco del profesor: no existe, es de otro "
            + "profesor, esta dada de baja o es la copia de un contenido";

    /** Tamano maximo de pagina, el mismo que el catalogo de desafios del motor. */
    private static final int MAX_PAGE_SIZE = 100;

    /** Publicar, buscar y copiar. */
    private final ItemMarketplace marketplace;

    /** HU111: la copia entra al banco de un curso del que el profesor es docente. */
    private final CourseBankGuard courseBankGuard;

    /**
     * HU89 CA6: publica una pregunta propia del banco.
     *
     * @param principal identidad inyectada por el filtro del gateway
     * @param itemId    la pregunta
     * @param request   HU112: optional; who sees the publication ({@code ORGANIZATION} by default)
     * @return la publicacion activa; la misma si ya estaba publicada
     */
    @CoursesUnavailableResponse
    @PutMapping("/{itemId}/sharing")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.MARKETPLACE_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    @Operation(summary = "Publicar una pregunta en el catalogo",
            description = "HU89: publicar dos veces devuelve la misma publicacion y no la mueve en el catalogo")
    @ApiResponse(responseCode = OK, description = "Publicada, o ya estaba publicada")
    @ApiResponse(responseCode = NOT_FOUND, description = NOT_IN_BANK,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<ItemSharingResponse> share(@AuthenticationPrincipal final GatewayPrincipal principal,
                                                     @PathVariable final Long itemId,
                                                     @RequestBody(required = false)
                                                     final ItemSharingRequest request) {
        return ResponseEntity.ok(marketplace.share(principal.organizationId(), itemId, principal.id(),
                ItemSharingRequest.scopeOf(request)));
    }

    /**
     * HU89 CA6: retira una pregunta propia del catalogo.
     *
     * @param principal identidad inyectada por el filtro del gateway
     * @param itemId    la pregunta
     * @return 204, tambien si no estaba publicada
     */
    @CoursesUnavailableResponse
    @DeleteMapping("/{itemId}/sharing")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.MARKETPLACE_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    @Operation(summary = "Retirar una pregunta del catalogo",
            description = "HU89: las copias que ya hicieron otros profesores no cambian")
    @ApiResponse(responseCode = "204", description = "Retirada, o no estaba publicada")
    @ApiResponse(responseCode = NOT_FOUND, description = NOT_IN_BANK,
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<Void> withdraw(@AuthenticationPrincipal final GatewayPrincipal principal,
                                         @PathVariable final Long itemId) {
        marketplace.withdraw(principal.organizationId(), itemId, principal.id());
        return ResponseEntity.noContent().build();
    }

    /**
     * HU89 CA7: una pagina del catalogo de preguntas publicadas.
     *
     * @param principal identidad inyectada por el filtro del gateway; HU112: su organizacion acota el catalogo
     * @param type   tipo de la version vigente
     * @param q      busqueda sobre el enunciado, sin mayusculas ni acentos
     * @param author el profesor que publico
     * @param page   numero de pagina, base 0
     * @param size   tamano de pagina, entre 1 y {@value #MAX_PAGE_SIZE}
     * @return la pagina, de la publicacion mas nueva a la mas vieja, sin claves de correccion
     */
    @GetMapping("/marketplace")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.MARKETPLACE_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    @Operation(summary = "Buscar en el catalogo de preguntas publicadas",
            description = "HU89: orden fijo por fecha de publicacion, de la mas nueva a la mas vieja")
    @ApiResponse(responseCode = OK, description = "Pagina del catalogo con totales")
    @ApiResponse(responseCode = "400", description = "Tipo invalido, busqueda demasiado larga o paginacion fuera de "
            + "rango", content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<PageResponseDto<MarketplaceItemResponse>> search(
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @RequestParam(required = false) final ItemType type,
            @RequestParam(required = false) final String q,
            @RequestParam(required = false) final String author,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "debe ser mayor o igual a 0") final int page,
            @RequestParam(defaultValue = "20")
            @Min(value = 1, message = "debe ser mayor o igual a 1")
            @Max(value = MAX_PAGE_SIZE, message = "no puede superar " + MAX_PAGE_SIZE) final int size) {
        return ResponseEntity.ok(marketplace.search(principal.organizationId(), type, q, author, page, size));
    }

    /**
     * HU89 CA8: copia una pregunta publicada al banco del profesor.
     *
     * @param principal identidad inyectada por el filtro del gateway
     * @param itemId    la pregunta publicada
     * @param cohortId  HU111: el curso del banco al que se copia
     * @return 201 con la pregunta nueva de su banco, o 200 con la que ya habia copiado
     */
    @CoursesUnavailableResponse
    @PostMapping("/marketplace/{itemId}/copy")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.MARKETPLACE_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    @Operation(summary = "Copiar una pregunta del catalogo al banco propio",
            description = "HU89: la copia es independiente. HU111: ?cohortId= es obligatorio y la copia queda en ese "
                    + "curso; el profesor tiene que ser docente del curso con escritura (403 si no, 503 si Cursos no "
                    + "responde). Copiar otra vez la misma version en el mismo curso devuelve la copia que ya estaba, "
                    + "asi un doble clic no la repite; en otro curso crea otra copia, la de ese curso")
    @ApiResponse(responseCode = "201", description = "Copia nueva en el banco del curso")
    @ApiResponse(responseCode = OK, description = "Ya la habia copiado en ese curso")
    @ApiResponse(responseCode = NOT_FOUND, description = "La pregunta no esta publicada",
            content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    public ResponseEntity<ItemResponseDto> copy(@AuthenticationPrincipal final GatewayPrincipal principal,
                                                @PathVariable final Long itemId,
                                                @Parameter(description = ItemController.COHORT_PARAM)
                                                @RequestParam final UUID cohortId) {
        courseBankGuard.requireWriter(principal.organizationId(), cohortId, principal.id());
        final ItemMarketplace.Copy copy = marketplace.copy(principal.organizationId(), itemId, principal.id(), cohortId);
        return ResponseEntity.status(copy.created() ? HttpStatus.CREATED : HttpStatus.OK).body(copy.item());
    }
}
