package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.EditContentRequest;

import java.util.UUID;

/**
 * Edita el cuestionario de un desafio: preguntas, orden, puntajes y configuracion.
 *
 * <p>La edicion no modifica el contenido en el lugar: compone una version nueva con las mismas reglas
 * que la primera vez, que reciben los intentos que se abran despues, como una recomposicion (HU64).
 * Los intentos abiertos y las entregas siguen con la suya; el anterior se da de baja solo si no tenia
 * intentos ({@link ContentEditability}).</p>
 */
public interface ContentEditor {

    /**
     * Reemplaza el cuestionario vigente por el pedido.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param teacherId quien edita: el id que trae el gateway, nunca uno del body
     * @param contentId el contenido vigente que se edita
     * @param request   el cuestionario completo, con las mismas reglas que al componer, y las preguntas
     *                  guardadas que cambiaron, que se aplican en la misma transaccion
     * @return el contenido nuevo, con su id, su puntaje total y su correccion
     */
    ComposedContentResponse edit(UUID organizationId, String teacherId, UUID contentId, EditContentRequest request);
}
