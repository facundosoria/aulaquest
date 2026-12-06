package com.utn.tpi.roadmap.clients.accounting;

import java.util.Map;
import java.util.UUID;

/**
 * Vidas perdidas históricas de los alumnos de un curso, según Accounting
 * (HU-25, T-25.2; acta {@code accounting-roadmap-v1.md} §3.5). Es el segundo
 * criterio de desempate del ranking. Roadmap solo lee.
 */
public interface LostLivesClient {

    /**
     * Vidas perdidas de cada alumno con cuenta en el curso, por lote.
     * Un alumno sin entrada no tiene cuenta en Accounting: su dato es desconocido.
     * @param courseId curso consultado
     * @return vidas perdidas por {@code studentId}
     * @throws LostLivesUnavailableException si Accounting no responde o la rechaza
     */
    Map<UUID, Integer> lostLivesOf(UUID courseId);
}
