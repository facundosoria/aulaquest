package ar.edu.utn.frc.tup.p4.architecture;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU20 - Baja logica verificada en todas las entidades.
 *
 * <p>Task #4731 / Escenarios 3 y 4: Prueba con clases fixture que los detectores
 * de violaciones de arquitectura (CA1 y CA2) efectivamente fallan e informan
 * claramente la entidad o el repositorio infractor cuando se introducen violaciones.</p>
 */
class SoftDeleteViolationDetectionTest {

    // --- Clases Fixture para provocar violaciones intencionales ---

    /**
     * Fixture: Entidad simulada que NO hereda de SoftDeletable (violacion de CA1).
     */
    static class FixtureEntityWithoutSoftDelete {
        private Long id;
        private String name;
    }

    /**
     * Fixture: Repositorio simulado que declara un metodo deleteById (violacion de CA2).
     */
    interface FixtureRepositoryWithDeleteMethod extends Repository<Object, Long> {
        void deleteById(Long id);
    }

    /**
     * Fixture: Repositorio simulado que declara un metodo removeByAuthorId (violacion de CA2).
     */
    interface FixtureRepositoryWithRemoveMethod extends Repository<Object, Long> {
        void removeByAuthorId(String authorId);
    }

    /**
     * Fixture: Repositorio simulado que declara una sentencia DELETE en @Query/@Modifying (violacion de CA2).
     */
    interface FixtureRepositoryWithDeleteQuery extends Repository<Object, Long> {
        @Modifying
        @Query("DELETE FROM items WHERE id = :id")
        void purgeItem(Long id);
    }

    @Test
    @DisplayName("Escenario 3: El test detecta una entidad que no tiene baja logica")
    void testDetectsEntityWithoutSoftDelete() {
        AssertionError error = assertThrows(AssertionError.class, () ->
                EntitySoftDeleteArchitectureTest.verifyEntityHasSoftDelete(FixtureEntityWithoutSoftDelete.class)
        );

        assertTrue(error.getMessage().contains("FixtureEntityWithoutSoftDelete"),
                "El mensaje debe identificar la entidad infractora: " + error.getMessage());
        assertTrue(error.getMessage().contains("SoftDeletable"),
                "El mensaje debe indicar la regla violada (SoftDeletable): " + error.getMessage());
    }

    @Test
    @DisplayName("Escenario 4: El test detecta un repositorio con metodo delete*")
    void testDetectsRepositoryWithDeleteMethod() {
        AssertionError error = assertThrows(AssertionError.class, () ->
                RepositoryNoDeleteArchitectureTest.verifyRepositoryHasNoDelete(FixtureRepositoryWithDeleteMethod.class)
        );

        assertTrue(error.getMessage().contains("FixtureRepositoryWithDeleteMethod"),
                "El mensaje debe identificar el repositorio infractor: " + error.getMessage());
        assertTrue(error.getMessage().contains("deleteById()"),
                "El mensaje debe identificar el metodo de borrado: " + error.getMessage());
    }

    @Test
    @DisplayName("Escenario 4: El test detecta un repositorio con metodo remove*")
    void testDetectsRepositoryWithRemoveMethod() {
        AssertionError error = assertThrows(AssertionError.class, () ->
                RepositoryNoDeleteArchitectureTest.verifyRepositoryHasNoDelete(FixtureRepositoryWithRemoveMethod.class)
        );

        assertTrue(error.getMessage().contains("FixtureRepositoryWithRemoveMethod"),
                "El mensaje debe identificar el repositorio infractor: " + error.getMessage());
        assertTrue(error.getMessage().contains("removeByAuthorId()"),
                "El mensaje debe identificar el metodo de borrado: " + error.getMessage());
    }

    @Test
    @DisplayName("Escenario 4: El test detecta un repositorio con consulta DELETE en @Query")
    void testDetectsRepositoryWithDeleteQuery() {
        AssertionError error = assertThrows(AssertionError.class, () ->
                RepositoryNoDeleteArchitectureTest.verifyRepositoryHasNoDelete(FixtureRepositoryWithDeleteQuery.class)
        );

        assertTrue(error.getMessage().contains("FixtureRepositoryWithDeleteQuery"),
                "El mensaje debe identificar el repositorio infractor: " + error.getMessage());
        assertTrue(error.getMessage().contains("purgeItem()"),
                "El mensaje debe identificar el metodo con la query: " + error.getMessage());
    }
}
