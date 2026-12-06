package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedCriterionRequest;
import ar.edu.utn.frc.tup.p4.dtos.library.SavedCriterionResponse;

import java.util.UUID;

/**
 * D24 T-R4 - La biblioteca de criterios sueltos de un curso: el buscador y el ABM.
 *
 * <p>Cualquier docente del curso la ve; escribir pide el permiso de escritura de Cursos (HU111). Quien no es
 * docente del curso recibe 404, igual que un criterio inexistente o de otro curso.</p>
 */
public interface SavedCriterionService {

    /**
     * El buscador de criterios del curso.
     *
     * @param kind           criterio o penalizacion: cada uno es una biblioteca aparte
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param q              busca en el nombre y la descripcion, sin distinguir mayusculas ni acentos; puede ser
     *                       {@code null}
     * @param page           la pagina, base 0
     * @param size           el tamano de pagina
     * @return los criterios en su version vigente, por nombre
     */
    PageResponseDto<SavedCriterionResponse> search(LibraryKind kind, UUID organizationId, UUID cohortId, String userId, String q,
                                                   int page, int size);

    /**
     * Un criterio del curso en su version vigente.
     *
     * @param kind           criterio o penalizacion: cada uno es una biblioteca aparte
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param criterionId    el criterio
     * @return el criterio
     */
    SavedCriterionResponse get(LibraryKind kind, UUID organizationId, UUID cohortId, String userId, UUID criterionId);

    /**
     * Guarda un criterio nuevo, en su version 1.
     *
     * @param kind           criterio o penalizacion: cada uno es una biblioteca aparte
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param request        el criterio
     * @return el criterio guardado
     */
    SavedCriterionResponse create(LibraryKind kind, UUID organizationId, UUID cohortId, String userId, SavedCriterionRequest request);

    /**
     * Edita un criterio: crea la version siguiente, o no hace nada si el texto es el mismo.
     *
     * @param kind           criterio o penalizacion: cada uno es una biblioteca aparte
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param criterionId    el criterio
     * @param request        el texto nuevo
     * @return el criterio en su version vigente
     */
    SavedCriterionResponse update(LibraryKind kind, UUID organizationId, UUID cohortId, String userId, UUID criterionId,
                                  SavedCriterionRequest request);

    /**
     * Da de baja un criterio. Las preguntas y rubricas que lo usan no cambian.
     *
     * @param kind           criterio o penalizacion: cada uno es una biblioteca aparte
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     * @param userId         el docente, del gateway
     * @param criterionId    el criterio
     */
    void delete(LibraryKind kind, UUID organizationId, UUID cohortId, String userId, UUID criterionId);
}
