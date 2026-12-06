package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.ProgressDtos.XpMovementView;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Set;
import java.util.UUID;

/**
 * Lectura paginada del historial de XP de un alumno (issue #349). No autoriza:
 * cada endpoint aplica su guarda antes de llamar, y no exige matrícula activa.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class XpHistoryService {

    /** Orden por defecto: fecha de registro. */
    public static final String RECORDED_AT = "recordedAt";

    /** Desempate estable. */
    public static final String ID = "id";

    /** Nombre persistente del atributo del alumno. */
    private static final String STUDENT_ID = "studentId";

    /** Nombre persistente del atributo de cohorte. */
    private static final String COURSE_COHORT_ID = "courseCohortId";

    /** Límite inferior práctico para timestamps consultables y compatible con PostgreSQL. */
    private static final Instant MIN_RECORDED_AT = Instant.parse("0001-01-01T00:00:00Z");

    /** Límite superior práctico para timestamps consultables y compatible con PostgreSQL. */
    private static final Instant MAX_RECORDED_AT = Instant.parse("9999-12-31T23:59:59.999999999Z");

    /** Tope de tamaño de página (size), igual que en ProgressController. */
    private static final int MAX_PAGE_SIZE = 200;

    /** Campos por los que se puede ordenar; otro daría 500 en Spring Data. */
    private static final Set<String> SORTABLE = Set.of(RECORDED_AT, "xp", "resultRevision", ID);

    /** Movimientos de XP. */
    private final XpMovementRepository movements;

    /**
     * Lee una página del historial, sin filtrar por período.
     * @param courseCohortId cohorte consultada
     * @param studentId alumno
     * @param pageable paginación solicitada
     * @return la página de movimientos
     * @throws ApiException 400 si se pide ordenar por un campo desconocido
     */
    public Page<XpMovementView> historyOf(UUID courseCohortId, UUID studentId, Pageable pageable) {
        return historyOf(courseCohortId, studentId, null, null, pageable);
    }

    /**
     * Lee una página del historial, acotada al período {@code [from, to)} sobre {@code recordedAt}.
     * Cada extremo es opcional; sin ninguno responde igual que {@link #historyOf(UUID, UUID, Pageable)}.
     * {@code totalElements} y {@code totalPages} cuentan solo lo que cae en el período.
     * @param courseCohortId cohorte consultada
     * @param studentId alumno
     * @param from inicio inclusivo, con el offset que mandó el cliente, o {@code null} para no acotar por abajo
     * @param to fin exclusivo, con el offset que mandó el cliente, o {@code null} para no acotar por arriba
     * @param pageable paginación solicitada
     * @return la página de movimientos del período
     * @throws ApiException 400 {@code xp-history.range-invalid} si {@code from} no es anterior a {@code to}, o si
     *     algún extremo, convertido a UTC, queda fuera de los años 0001..9999. El año se mide en UTC y no sobre el
     *     offset recibido: {@code 9999-12-31T22:00:00-03:00} es el año 10000 en UTC y se rechaza. Los argumentos
     *     del error conservan los valores originales con su offset. También 400 si se pide ordenar por un campo
     *     desconocido
     */
    public Page<XpMovementView> historyOf(UUID courseCohortId, UUID studentId, OffsetDateTime from, OffsetDateTime to,
                                          Pageable pageable) {
        Instant fromInstant = from == null ? null : from.toInstant();
        Instant toInstant = to == null ? null : to.toInstant();
        if (!isInSupportedRange(fromInstant) || !isInSupportedRange(toInstant)
                || fromInstant != null && toInstant != null && !fromInstant.isBefore(toInstant)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "xp-history.range-invalid", from, to);
        }
        return movements.findAll(inPeriod(courseCohortId, studentId, fromInstant, toInstant),
                withStableSortAndBoundedSize(pageable)).map(XpMovementView::from);
    }

    private static boolean isInSupportedRange(Instant value) {
        return value == null || !value.isBefore(MIN_RECORDED_AT) && !value.isAfter(MAX_RECORDED_AT);
    }

    /**
     * Movimientos del alumno en la cohorte dentro del período. Los extremos nulos no agregan condición.
     * @param courseCohortId cohorte consultada
     * @param studentId alumno
     * @param from instante inicial inclusivo, o {@code null}
     * @param to instante final exclusivo, o {@code null}
     * @return la condición de la consulta
     */
    private static Specification<XpMovementEntity> inPeriod(UUID courseCohortId, UUID studentId, Instant from,
                                                           Instant to) {
        return (root, query, cb) -> {
            var matches = cb.and(cb.equal(root.get(STUDENT_ID), studentId),
                    cb.equal(root.get(COURSE_COHORT_ID), courseCohortId));
            if (from != null) {
                matches = cb.and(matches, cb.greaterThanOrEqualTo(root.<Instant>get(RECORDED_AT), from));
            }
            if (to != null) {
                matches = cb.and(matches, cb.lessThan(root.<Instant>get(RECORDED_AT), to));
            }
            return matches;
        };
    }

    /**
     * Acota el tamaño de página, rechaza campos de orden desconocidos (400)
     * y asegura orden estable con desempate por id DESC.
     * @param pageable paginación solicitada
     * @return paginación con tamaño acotado y desempate por id
     */
    private static Pageable withStableSortAndBoundedSize(Pageable pageable) {
        int boundedSize = Math.min(Math.max(1, pageable.getPageSize()), MAX_PAGE_SIZE);
        Sort sort = pageable.getSort();
        sort.forEach(order -> {
            if (!SORTABLE.contains(order.getProperty())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "xp-history.sort-unknown", order.getProperty());
            }
        });
        if (sort.isUnsorted()) {
            sort = Sort.by(Sort.Order.desc(RECORDED_AT), Sort.Order.desc(ID));
        } else if (sort.getOrderFor(ID) == null) {
            sort = sort.and(Sort.by(Sort.Order.desc(ID)));
        }
        return PageRequest.of(Math.max(0, pageable.getPageNumber()), boundedSize, sort);
    }
}
