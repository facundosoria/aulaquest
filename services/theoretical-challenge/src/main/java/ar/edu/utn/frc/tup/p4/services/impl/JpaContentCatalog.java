package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.contents.ContentPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentSummaryResponse;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.ContentCatalog;
import ar.edu.utn.frc.tup.p4.services.ContentAccessGuard;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** HU60 CA1: lista "Mis cuestionarios" leyendo directo del repositorio, sin cache. */
@Service
@RequiredArgsConstructor
public class JpaContentCatalog implements ContentCatalog {

    /** El tamano de pagina mas chico que se acepta. */
    private static final int MIN_SIZE = 1;

    /** El tamano de pagina mas grande que se acepta, para no permitir un dump completo. */
    private static final int MAX_SIZE = 100;

    /** Contenidos compuestos. */
    private final ContentRepository contents;

    /** Permisos del curso. */
    private final CourseBankGuard courses;

    /**
     * Pagina los contenidos del profesor que llama, del mas nuevo al mas viejo.
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId identidad del gateway
     * @param page      la pagina pedida, desde 0
     * @param size      el tamano de pagina pedido
     * @return la pagina de contenidos propios
     */
    @Override
    @Transactional(readOnly = true)
    public ContentPageResponse listOwn(final UUID organizationId, final String teacherId, final int page,
                                       final int size) {
        return listCourse(organizationId, teacherId, null, page, size);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public ContentPageResponse listCourse(final UUID organizationId, final String teacherId, final UUID cohortId,
                                          final int page, final int size) {
        if (cohortId != null && !ContentAccessGuard.isAdmin()) {
            courses.requireReader(organizationId, cohortId, teacherId);
        }
        if (page < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "la pagina no puede ser negativa");
        }
        if (size < MIN_SIZE || size > MAX_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "el tamano de pagina tiene que estar entre " + MIN_SIZE + " y " + MAX_SIZE);
        }
        PageOffsets.requireFits(page, size);
        final Page<ContentSummaryResponse> found = contents.findSummariesByCourse(
                organizationId, teacherId, cohortId, PageRequest.of(page, size));
        return new ContentPageResponse(found.getContent(), page, size, found.getTotalElements(), found.getTotalPages());
    }
}
