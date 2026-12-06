package ar.edu.utn.frc.tup.p4.progress.controller;

import ar.edu.utn.frc.tup.p4.progress.model.AttemptHistoryQuery;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.web.bind.annotation.BindParam;

/**
 * Query parameters of the paged attempt history, bound with their snake_case wire names.
 *
 * @param page zero-based page, 0 when absent
 * @param pageSize rows per page, 8 when absent
 * @param search optional challenge title search
 * @param state optional challenge state: passed, failed, pendingCorrection or inProgress
 * @param type optional challenge type
 * @param challengeId optional challenge to focus
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptHistoryParams(
        @Schema(description = "Numero de pagina (cero-indexado)", defaultValue = "0")
        @Min(0)
        Integer page,

        @Parameter(name = "page_size", description = "Cantidad de elementos por pagina")
        @Schema(description = "Cantidad de elementos por pagina", defaultValue = "8")
        @BindParam("page_size")
        @Min(AttemptHistoryParams.MIN_PAGE_SIZE) @Max(AttemptHistoryParams.MAX_PAGE_SIZE)
        Integer pageSize,

        @Schema(description = "Filtro de busqueda por titulo de desafio")
        @Size(max = AttemptHistoryParams.MAX_SEARCH_LENGTH)
        String search,

        @Schema(description = "Estado del desafio: passed, failed, pendingCorrection, inProgress")
        String state,

        @Schema(description = "Tipo de desafio")
        ChallengeType type,

        @Parameter(name = "challenge_id", description = "Identificador del desafio a enfocar")
        @Schema(description = "Identificador del desafio a enfocar")
        @BindParam("challenge_id")
        UUID challengeId) {
    /** Page size used when the caller sends none. */
    public static final int DEFAULT_PAGE_SIZE = 8;
    /** Smallest page size accepted. */
    public static final int MIN_PAGE_SIZE = 1;
    /** Largest page size accepted. */
    public static final int MAX_PAGE_SIZE = 50;
    /** Longest search text accepted. */
    public static final int MAX_SEARCH_LENGTH = 120;

    /**
     * Resolves defaults and the wire state into the immutable service query.
     *
     * @return the query for the service layer
     */
    public AttemptHistoryQuery toQuery() {
        return AttemptHistoryQuery.of(
                page == null ? 0 : page,
                pageSize == null ? DEFAULT_PAGE_SIZE : pageSize,
                search,
                state,
                type,
                challengeId);
    }
}
