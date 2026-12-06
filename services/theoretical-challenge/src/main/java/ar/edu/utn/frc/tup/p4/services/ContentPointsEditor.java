package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.contents.ComposedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentPointsImpactResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.UpdateContentPointsRequest;

import java.util.UUID;

/**
 * Cambia los puntajes de un contenido ya compuesto (HU49).
 *
 * <p>Con la misma regla que la composicion: sumar exactamente 100,00 (CI-69). Y
 * solo mientras ningun alumno haya abierto un intento: cambiar un puntaje obliga a
 * recalcular las notas ya calculadas (HU48), ese recalculo (HU53) todavia no existe,
 * y un intento abierto ya le mostro al alumno los puntajes de antes.</p>
 */
public interface ContentPointsEditor {

    /**
     * Reemplaza los puntajes de todas las preguntas del contenido.
     *
     * @param teacherId quien edita: el id que trae el gateway, nunca uno del body
     * @param contentId el contenido
     * @param request   el puntaje nuevo de cada pregunta, ya validado en su forma
     * @return el contenido con su puntaje total y su correccion
     */
    ComposedContentResponse updatePoints(String teacherId, UUID contentId, UpdateContentPointsRequest request);
    /**
     * Valida el cambio y estima su alcance sin modificarlo.
     * @param teacherId escritor
     * @param contentId version
     * @param request ponderacion propuesta
     * @return entregas a recalcular
     */
    ContentPointsImpactResponse impact(String teacherId, UUID contentId, UpdateContentPointsRequest request);
}
