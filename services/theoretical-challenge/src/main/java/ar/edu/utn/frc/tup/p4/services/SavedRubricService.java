package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedRubricResponse;

import java.util.UUID;

/**
 * D24 T-R4 - La biblioteca de rubricas de un curso: el buscador y el ABM.
 *
 * <p>Guardar una rubrica guarda tambien cada criterio nuevo como criterio suelto, en la misma transaccion, para
 * poder reusarlo solo. Mismo acceso que {@link SavedCriterionService}.</p>
 */
public interface SavedRubricService {

    /**
     * El buscador de rubricas del curso.
     *
     * @param kind           criterio o penalizacion: cada uno es una biblioteca aparte
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param q              busca en el nombre, la descripcion, el texto y los nombres de sus criterios, sin distinguir
     *                       mayusculas ni acentos; puede ser {@code null}
     * @param page           la pagina, base 0
     * @param size           el tamano de pagina
     * @return las rubricas en su version vigente, por nombre
     */
    PageResponseDto<SavedRubricResponse> search(LibraryKind kind, UUID organizationId, UUID cohortId, String userId, String q,
                                                int page, int size);

    /**
     * Una rubrica del curso en su version vigente.
     *
     * @param kind           criterio o penalizacion: cada uno es una biblioteca aparte
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param rubricId       la rubrica
     * @return la rubrica con sus criterios
     */
    SavedRubricResponse get(LibraryKind kind, UUID organizationId, UUID cohortId, String userId, UUID rubricId);

    /**
     * Guarda una rubrica nueva, en su version 1.
     *
     * @param kind           criterio o penalizacion: cada uno es una biblioteca aparte
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param request        la rubrica
     * @return la rubrica guardada
     */
    SavedRubricResponse create(LibraryKind kind, UUID organizationId, UUID cohortId, String userId, SavedRubricRequest request);

    /**
     * Edita una rubrica: crea la version siguiente.
     *
     * @param kind           criterio o penalizacion: cada uno es una biblioteca aparte
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param rubricId       la rubrica
     * @param request        el contenido nuevo
     * @return la rubrica en su version nueva
     */
    SavedRubricResponse update(LibraryKind kind, UUID organizationId, UUID cohortId, String userId, UUID rubricId,
                               SavedRubricRequest request);

    /**
     * Da de baja una rubrica. Sus criterios sueltos y las preguntas que la usan no cambian.
     *
     * @param kind           criterio o penalizacion: cada uno es una biblioteca aparte
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param rubricId       la rubrica
     */
    void delete(LibraryKind kind, UUID organizationId, UUID cohortId, String userId, UUID rubricId);
}
