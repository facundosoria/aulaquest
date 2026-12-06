package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.GeneratedRandomMatching;

/**
 * Genera un emparejamiento aleatorio (HU37) a partir del banco de preguntas
 * de respuesta corta de un profesor.
 */
public interface RandomMatchingGenerator {

    /**
     * Elige al azar {@code quantity} preguntas de respuesta corta activas del
     * banco propio del profesor y arma su payload/criterion de emparejamiento.
     *
     * @param authorId identificador del profesor dueno del banco
     * @param quantity cantidad de pares a generar, mayor a cero
     * @return el payload y el criterion generados, listos para persistir
     * @throws org.springframework.web.server.ResponseStatusException 422 si el profesor
     *         no tiene al menos {@code quantity} preguntas de respuesta corta activas (HU37-CA4)
     */
    GeneratedRandomMatching generate(String authorId, int quantity);
}
