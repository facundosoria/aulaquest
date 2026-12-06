package ar.edu.utn.frc.tup.p4.community.posts.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedPageResponse;
import ar.edu.utn.frc.tup.p4.community.posts.dtos.FeedRequest;
import ar.edu.utn.frc.tup.p4.community.posts.services.FeedService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.beans.PropertyEditorSupport;
import java.util.List;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Cohort feed and Spanish full-text search for authenticated members. */
@RestController
@RequestMapping("${app.api.private-path:/api/community}/cohorts/{cohortId}/posts")
@Tag(name = "Posts", description = "Endpoints de consulta e interaccion con publicaciones")
public class FeedController {

    /** Authorized feed queries. */
    private final FeedService service;

    /**
     * Creates the controller.
     * @param feedService feed queries
     */
    public FeedController(final FeedService feedService) {
        this.service = feedService;
    }

    /**
     * Keeps a single {@code tag} value whole: Spring would split "c,c++" on the comma.
     * @param binder binder of the query parameters
     */
    @InitBinder
    void keepCommasInTags(final WebDataBinder binder) {
        binder.registerCustomEditor(List.class, new SingleValueListEditor());
    }

    /**
     * Lists visible posts by tab, forum, tags and full-text query.
     * @param cohortId requested cohort
     * @param request query parameters, validated
     * @param principal gateway identity
     * @return one page and the total of visible matches
     */
    @GetMapping
    @RequirePermission(value = "community.post.read")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List visible cohort posts by tab, forum, tag and full-text query")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Pagina del feed con el total visible"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "No es miembro de la cohorte"),
            @ApiResponse(responseCode = "404", description = "Comunidad no encontrada"),
            @ApiResponse(responseCode = "422", description = "Parametros invalidos")
    })
    public FeedPageResponse list(@PathVariable final UUID cohortId,
            @Valid @ParameterObject final FeedRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return service.list(cohortId, request, principal);
    }

    /** Binds the raw values as a list, without splitting on commas. */
    private static final class SingleValueListEditor extends PropertyEditorSupport {
        @Override
        public void setAsText(final String text) {
            setValue(List.of(text));
        }

        @Override
        public void setValue(final Object value) {
            super.setValue(value instanceof String[] values ? List.of(values) : value);
        }
    }
}
