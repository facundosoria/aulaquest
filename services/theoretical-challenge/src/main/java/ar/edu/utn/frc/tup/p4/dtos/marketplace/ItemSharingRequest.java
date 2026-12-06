package ar.edu.utn.frc.tup.p4.dtos.marketplace;

import ar.edu.utn.frc.tup.p4.models.SharingScope;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * HU112 - How a question is shared. The body is optional: without it, or without a scope, the question is
 * shared only inside the author's organization.
 *
 * @param sharingScope who sees the publication, or {@code null} for {@link SharingScope#ORGANIZATION}
 */
@Schema(description = "Como se publica una pregunta en el catalogo")
public record ItemSharingRequest(
        @Schema(description = "ORGANIZATION (por defecto): solo la organizacion del autor. "
                + "PLATFORM: todas las organizaciones, sin mostrar el autor")
        @JsonProperty("sharing_scope") SharingScope sharingScope) {

    /**
     * The scope to apply, with the default when the body or the field is missing.
     *
     * @param request the body, or {@code null}
     * @return the requested scope, or {@link SharingScope#ORGANIZATION}
     */
    public static SharingScope scopeOf(final ItemSharingRequest request) {
        return request == null || request.sharingScope() == null ? SharingScope.ORGANIZATION : request.sharingScope();
    }
}
