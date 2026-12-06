package ar.edu.utn.frc.tup.p4.services.impl;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.hibernate.Session;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * D24 T-R4 - Serializa las altas y ediciones de la biblioteca de criterios de un curso.
 *
 * <p>Un advisory lock transaccional de PostgreSQL: se toma antes de contar las claves y se libera al cerrar la
 * transaccion. La clave vive en la version, no en la cabecera, asi que no hay fila que bloquear ni indice unico que
 * poner. En cualquier otra base (H2 de los tests de integracion) no hace nada: esa base no tiene el lock.</p>
 */
@Component
@RequiredArgsConstructor
class CourseLibraryLock {

    /** La conexion y la transaccion del llamador. */
    private final EntityManager entityManager;

    /** Si la base es PostgreSQL; se averigua una vez, la primera vez que hace falta. */
    private volatile Boolean postgres;

    /**
     * Toma el lock de la biblioteca del curso. Vale solo dentro de una transaccion.
     *
     * @param organizationId la organizacion del contexto validado
     * @param cohortId       el curso
     */
    void lockCourse(final UUID organizationId, final UUID cohortId) {
        if (!isPostgres()) {
            return;
        }
        entityManager.createNativeQuery("select cast(pg_advisory_xact_lock(hashtext(:lockKey)) as text)")
                .setParameter("lockKey", "saved-criterion:" + organizationId + ":" + cohortId)
                .getSingleResult();
    }

    private boolean isPostgres() {
        Boolean known = postgres;
        if (known == null) {
            known = "PostgreSQL".equals(entityManager.unwrap(Session.class)
                    .doReturningWork(connection -> connection.getMetaData().getDatabaseProductName()));
            postgres = known;
        }
        return known;
    }
}
