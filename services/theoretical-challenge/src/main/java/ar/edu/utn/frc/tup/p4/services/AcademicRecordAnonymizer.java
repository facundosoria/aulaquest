package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.anonymization.AnonymizationRunResponse;

import java.util.List;
import java.util.UUID;

/**
 * Anonimizacion del registro academico (HU19): corta el vinculo entre un alumno y sus respuestas y
 * correcciones sin borrar ni cambiar la historia academica.
 *
 * <p>En este servicio el alumno vive en un solo lugar: {@code draft_attempt.student_id}. La
 * evaluacion no lo guarda (CI-75), los eventos solo llevan el {@code attemptId} y la cola de
 * correccion usa ids anonimos (HU56). Anonimizar es reemplazar esa columna; la nota, el estado y el
 * contenido de las respuestas no se tocan (CA2).</p>
 *
 * <p>El alcance del CA3 es este microservicio. Lo que queda afuera (el vinculo
 * {@code attemptId -> alumno} que conserva el motor, los logs del gateway y de cada pedido, los
 * mensajes ya publicados en Kafka y el texto libre que el alumno haya escrito) esta documentado en
 * {@code docs/app_doc/hu19-anonimizacion.md}.</p>
 */
public interface AcademicRecordAnonymizer {

    /**
     * Anonimiza un lote de alumnos, todo o nada.
     *
     * <p>Si algun alumno del lote todavia no cumplio el plazo de retencion o tiene un intento en
     * curso (D13), se rechaza el lote entero y no cambia nada. Si se puede, cada alumno recibe un
     * codigo aleatorio nuevo, uno solo para todos sus intentos (D11), y la ejecucion queda registrada
     * con conteos (D12).</p>
     *
     * @param organizationId HU112: the ADMIN's organization; students and runs of another organization are never touched
     * @param operatorId el ADMIN que trajo el gateway
     * @param studentIds los alumnos a anonimizar; los repetidos cuentan una vez
     * @return el resumen de la ejecucion
     * @throws org.springframework.web.server.ResponseStatusException 409 si algun alumno no cumple la
     *                                                                 regla de D13, 400 si el lote supera
     *                                                                 el tamano maximo
     */
    AnonymizationRunResponse anonymize(UUID organizationId, String operatorId, List<String> studentIds);

    /**
     * El historial de ejecuciones, de la mas nueva a la mas vieja (HU19, extra).
     *
     * @param organizationId HU112: the ADMIN's organization; students and runs of another organization are never touched
     * @param page la pagina, desde 0
     * @param size el tamano de pagina
     * @return una pagina de ejecuciones, sin identificadores de alumnos
     * @throws org.springframework.web.server.ResponseStatusException 400 si la pagina o el tamano son
     *                                                                 invalidos
     */
    AnonymizationRunPageResponse history(UUID organizationId, int page, int size);
}
