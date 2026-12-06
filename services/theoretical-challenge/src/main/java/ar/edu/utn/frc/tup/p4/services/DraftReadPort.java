package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.contents.StudentContentResponse;
import ar.edu.utn.frc.tup.p4.models.AttemptAccess;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** HU47 y HU65: el intento del alumno, la presentacion de sus preguntas y su borrador. */
public interface DraftReadPort {

    /**
     * Resuelve el intento y verifica que sea del alumno.
     *
     * @param studentId el alumno que trae el gateway
     * @param attemptId el intento del motor
     * @return el intento del alumno
     * @throws org.springframework.web.server.ResponseStatusException 404 si el intento no existe,
     *         403 si es de otro alumno
     */
    AttemptAccess open(String studentId, UUID attemptId);

    /**
     * CI-53: fija las versiones presentadas la primera vez (sin su orden) y devuelve el borrador.
     *
     * @param attempt  el intento ya resuelto con {@link #open(String, UUID)}
     * @param versions el conjunto de versiones que muestra la vista
     * @return el borrador guardado, o vacio si todavia no se guardo nada
     */
    Optional<StudentContentResponse.Draft> present(AttemptAccess attempt, Set<Long> versions);

    /**
     * HU100: el orden en el que el alumno ve las preguntas del intento. Si el contenido mezcla, el
     * primer pedido lo sortea y lo guarda con el intento, y los siguientes devuelven el guardado
     * (CA2). Si no mezcla, es el orden del profesor (CA4).
     *
     * @param attempt  el intento ya resuelto con {@link #open(String, UUID)}
     * @param composed las versiones en el orden con el que se compuso el contenido
     * @param shuffle  si el contenido sortea un orden por intento
     * @return las versiones en el orden del intento
     * @throws org.springframework.web.server.ResponseStatusException 409 si el orden guardado ya no
     *         corresponde a las versiones del contenido
     */
    List<Long> questionOrder(AttemptAccess attempt, List<Long> composed, boolean shuffle);

    /**
     * HU79: agrega al borrador la respuesta confirmada de una pregunta del cuestionario del mago, con
     * el mismo bloqueo, las mismas validaciones y la misma normalizacion que el guardado comun.
     * Confirmar otra vez la misma respuesta no cambia nada.
     *
     * @param studentId     el alumno que trae el gateway
     * @param attemptId     el intento del motor
     * @param itemVersionId la version que contesta
     * @param response      la respuesta como llego
     * @return la respuesta normalizada, la que queda guardada
     * @throws org.springframework.web.server.ResponseStatusException 400 si la version no es del intento
     *         o la respuesta no es valida, 409 si el intento esta cerrado, vencio su plazo o la pregunta ya
     *         tenia otra respuesta
     */
    JsonNode appendAnswer(String studentId, UUID attemptId, Long itemVersionId, JsonNode response);
}
