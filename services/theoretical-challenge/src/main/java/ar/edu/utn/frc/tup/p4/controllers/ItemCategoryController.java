package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategoryRequest;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategoryResponse;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.services.ItemCategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * HU110 - ABM de las categorias del banco de preguntas.
 *
 * <p>BAN-07: las categorias son del curso, como su banco (HU111): las ven todos sus docentes y las cambia quien
 * escribe en el. Un curso tiene hasta 100 y cada una hasta 20 subcategorias. La identidad va siempre por el GatewayPrincipal, y una
 * categoria que no se puede ver responde 404 igual que una inexistente (HU11, D8).</p>
 */
@CoursesUnavailableResponse
@RestController
@RequestMapping("${app.endpoints.item-categories}")
@RequiredArgsConstructor
public class ItemCategoryController {

    /** Igual que el banco: solo un profesor, nunca un alumno ni otro servicio (HU18). */
    private static final String PROFESSOR = "hasRole('PROFESSOR') and principal.user";

    /** Codigos que repiten las anotaciones de la documentacion. */
    private static final String OK = "200";
    /** Categoria inexistente, ajena o borrada. */
    private static final String NOT_FOUND = "404";
    /** Nombre invalido. */
    private static final String BAD_REQUEST = "400";
    /** Nombre repetido. */
    private static final String CONFLICT = "409";

    /** Servicio de categorias. */
    private final ItemCategoryService itemCategoryService;

    /**
     * Las categorias del curso con cuantas preguntas tiene cada una.
     *
     * @param principal identidad inyectada por el filtro del gateway
     * @param cohortId  BAN-07: el curso, obligatorio
     * @return 200 OK con las categorias por nombre
     */
    @Operation(summary = "Listar las categorias del banco",
            description = "HU110: las categorias, por nombre, con cuantas preguntas vivas del banco tiene cada una. "
                    + "BAN-07: la lista es plana; una subcategoria trae el parent_id de su categoria, y el conteo "
                    + "de una categoria incluye las preguntas de sus subcategorias. "
                    + "BAN-07: ?cohortId= es obligatorio (400 si falta); son las del curso, de todos sus docentes, "
                    + "tambien los de solo lectura (403 si no es docente del curso, 503 si Cursos no responde). "
                    + "\"Sin categoria\" no es una "
                    + "categoria guardada: es el filtro ?uncategorized=true de GET /items.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Las categorias del curso"),
            @ApiResponse(responseCode = BAD_REQUEST, description = "Falta cohortId o no es un UUID",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "403", description = "BAN-07: no es docente del curso",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<List<ItemCategoryResponse>> list(@AuthenticationPrincipal final GatewayPrincipal principal,
                                                           @Parameter(required = true, description = "BAN-07: el curso")
                                                           @RequestParam(required = false) final UUID cohortId)
            throws MissingServletRequestParameterException {
        // H-02: cohortId es opcional en el binding para que la autorizacion (@PreAuthorize y @RequirePermission)
        // corra antes: una alumna sin cohortId recibe 403, y solo quien llega a este punto recibe el 400, con el
        // mismo cuerpo que Spring arma para un parametro faltante.
        if (cohortId == null) {
            throw new MissingServletRequestParameterException("cohortId", "UUID");
        }
        return ResponseEntity.ok(itemCategoryService.list(principal.organizationId(), principal.id(), cohortId));
    }

    /**
     * Crea una categoria, o una subcategoria si viene {@code parentId}.
     *
     * @param request   el nombre
     * @param principal identidad inyectada por el filtro del gateway
     * @param cohortId  BAN-07: el curso dueno, obligatorio
     * @param parentId  BAN-07: la categoria padre, de primer nivel y del mismo curso, o ausente
     * @return 201 Created con la categoria nueva
     */
    @Operation(summary = "Crear una categoria o subcategoria del banco", description = "HU110: el nombre se recorta "
            + "y va de 1 a 60 caracteres; no se repite entre sus hermanas sin distinguir mayusculas (las de primer "
            + "nivel del curso, o las subcategorias del mismo padre). BAN-07: ?cohortId= es obligatorio; la categoria "
            + "es del curso y la usan todos sus docentes (403 si no escribe en el curso, por ejemplo un docente de "
            + "solo lectura). Con ?parentId= es una subcategoria: hasta 20 por categoria y un solo nivel.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Categoria creada, sin preguntas"),
            @ApiResponse(responseCode = BAD_REQUEST, description = "Nombre vacio o de mas de 60 caracteres, o falta "
                    + "cohortId",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "403", description = "BAN-07: no escribe en el curso",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "BAN-07: la categoria padre no existe, esta borrada o "
                    + "es de otro curso",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "Una hermana ya tiene ese nombre: "
                    + "code THEORY_ITEM_CATEGORY_NAME_TAKEN",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "422", description = "El curso ya tiene 100 categorias o el padre ya tiene 20 "
                    + "subcategorias: code THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED, params.max. El padre es una "
                    + "subcategoria: code THEORY_ITEM_CATEGORY_TOO_DEEP",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<ItemCategoryResponse> create(@Valid @RequestBody final ItemCategoryRequest request,
                                                       @AuthenticationPrincipal final GatewayPrincipal principal,
                                                       @RequestParam final UUID cohortId,
                                                       @RequestParam(required = false) final Long parentId) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(itemCategoryService.create(principal.organizationId(), request.name(), principal.id(),
                        cohortId, parentId));
    }

    /**
     * Renombra una categoria del curso.
     *
     * @param categoryId la categoria
     * @param request    el nombre nuevo
     * @param principal  identidad inyectada por el filtro del gateway
     * @return 200 OK con la categoria renombrada
     */
    @Operation(summary = "Renombrar una categoria del banco",
            description = "HU110: mismas reglas de nombre que el alta. Sus preguntas no cambian. BAN-07: sirve para "
                    + "una categoria o una subcategoria (el nombre no se repite entre sus hermanas); la renombra "
                    + "cualquier docente que escribe en el curso (403 si es de solo lectura).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Categoria renombrada"),
            @ApiResponse(responseCode = BAD_REQUEST, description = "Nombre vacio o de mas de 60 caracteres",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "La categoria no existe o no es de un curso del docente",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "Otra categoria del curso ya tiene ese nombre: "
                    + "code THEORY_ITEM_CATEGORY_NAME_TAKEN",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PutMapping("/{categoryId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<ItemCategoryResponse> rename(@PathVariable final Long categoryId,
                                                       @Valid @RequestBody final ItemCategoryRequest request,
                                                       @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(itemCategoryService.rename(principal.organizationId(), categoryId, request.name(),
                principal.id()));
    }

    /**
     * Borra una categoria. Sus preguntas no se borran ni cambian: solo pierden esa asociacion.
     *
     * @param categoryId la categoria
     * @param principal  identidad inyectada por el filtro del gateway
     * @return 204 No Content
     */
    @Operation(summary = "Borrar una categoria del banco",
            description = "HU110: baja logica de la categoria y de sus asociaciones. Las preguntas no se borran ni "
                    + "cambian; las que no tenian otra categoria pasan a \"Sin categoria\". BAN-07: la borra cualquier "
                    + "docente que escribe en el curso (403 si es de solo lectura). Borrar una categoria borra tambien "
                    + "sus subcategorias y las asociaciones de estas.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Categoria borrada"),
            @ApiResponse(responseCode = NOT_FOUND, description = "La categoria no existe, no es de un curso del docente o ya "
                    + "estaba borrada",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @DeleteMapping("/{categoryId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<Void> delete(@PathVariable final Long categoryId,
                                       @AuthenticationPrincipal final GatewayPrincipal principal) {
        itemCategoryService.delete(principal.organizationId(), categoryId, principal.id());
        return ResponseEntity.noContent().build();
    }
}
