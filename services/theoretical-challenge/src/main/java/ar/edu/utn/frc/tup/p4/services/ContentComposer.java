package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposedContentResponse;
import java.util.UUID;

/**
 * Compone un contenido teorico a partir del banco propio de un profesor (HU14).
 *
 * <p>Quien lo implemente valida que cada pregunta sea del profesor y no este
 * dada de baja; calcula el puntaje total y la correccion (CI-73,
 * {@link ar.edu.utn.frc.tup.p4.models.CorrectionMode}); y persiste todo o nada.</p>
 *
 * <p>El CA2 de HU14 pide ademas que la pregunta este en estado <em>LISTO</em>.
 * Ese estado no existe: no lo modela el banco (HU10, HU11) ni los tipos (HU12),
 * y aparece unicamente en la descripcion de nuestra propia historia. Queda
 * planteado en el frente; mientras tanto no se valida, y decirlo aca es mejor
 * que prometerlo en una firma que nadie cumple.</p>
 */
public interface ContentComposer {

    /**
     * Compone y guarda el contenido.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId quien compone: el id que trae el gateway, nunca uno del body
     * @param request   las preguntas, ya validadas en su forma
     * @return el contenido creado
     */
    ComposedContentResponse compose(UUID organizationId, String teacherId, ComposeContentRequest request);

    /**
     * Compone una edicion cuyo historial se completa despues de editar las copias.
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId escritor
     * @param request contenido nuevo
     * @return version creada
     */
    ComposedContentResponse composeForEdit(UUID organizationId, String teacherId, ComposeContentRequest request);

    /**
     * Restaura una version anterior del desafio en una composicion nueva.
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId escritor del curso
     * @param challengeId desafio
     * @param sourceId version elegida
     * @param historyId entrada del historial elegida, o null para usar los puntajes actuales de la version (H-63)
     * @return contenido nuevo
     */
    ComposedContentResponse restore(UUID organizationId, String teacherId, UUID challengeId, UUID sourceId,
                                    Long historyId);
}
