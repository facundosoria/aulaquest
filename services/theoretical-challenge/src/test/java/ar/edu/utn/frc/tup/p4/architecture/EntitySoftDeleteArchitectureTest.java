package ar.edu.utn.frc.tup.p4.architecture;

import ar.edu.utn.frc.tup.p4.entities.CorrectionHistoryEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeRectificationEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemAuditEntity;
import ar.edu.utn.frc.tup.p4.entities.SoftDeletable;
import jakarta.persistence.EntityManager;
import jakarta.persistence.metamodel.EntityType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU20 - Baja logica verificada en todas las entidades.
 *
 * <p>CA1 / Escenario 1 y 3: Toda entidad del dominio tiene un campo de baja logica
 * (deleted_at) heredado de {@link SoftDeletable}. Si alguien agrega una entidad a
 * futuro sin heredar baja logica, este test falla y la senala antes de que llegue
 * a produccion.</p>
 */
@SpringBootTest
public class EntitySoftDeleteArchitectureTest {

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("CA1 / Escenario 1: Toda entidad del modelo tiene campo de baja logica")
    void allEntitiesHaveSoftDelete() {
        Set<EntityType<?>> entities = entityManager.getMetamodel().getEntities();

        assertFalse(entities.isEmpty(), "No se encontro ninguna entidad en el metamodelo JPA");
        assertTrue(entities.size() >= 12,
                "Se esperaban al menos 12 entidades en el metamodelo pero se encontraron " + entities.size());

        for (EntityType<?> entityType : entities) {
            Class<?> javaType = entityType.getJavaType();
            if (isExemptFromSoftDelete(javaType)) {
                continue;
            }
            verifyEntityHasSoftDelete(javaType);
        }
    }

    @Test
    @DisplayName("HU34: ItemAuditEntity esta exceptuada de baja logica por ser append-only inmutable")
    void auditEntityIsExempt() {
        assertTrue(isExemptFromSoftDelete(ItemAuditEntity.class),
                "ItemAuditEntity debe estar expresamente documentada como exceptuada de baja logica.");
        assertFalse(hasSoftDelete(ItemAuditEntity.class),
                "ItemAuditEntity no debe extender de SoftDeletable ya que los registros de auditoria son inmutables.");
    }

    @Test
    @DisplayName("HU34 (Task #4796): CorrectionHistoryEntity esta exceptuada de baja logica por ser append-only inmutable")
    void correctionHistoryEntityIsExempt() {
        assertTrue(isExemptFromSoftDelete(CorrectionHistoryEntity.class),
                "CorrectionHistoryEntity debe estar expresamente documentada como exceptuada de baja logica.");
        assertFalse(hasSoftDelete(CorrectionHistoryEntity.class),
                "CorrectionHistoryEntity no debe extender de SoftDeletable ya que los registros de auditoria son inmutables.");
    }

    @Test
    @DisplayName("HU54: GradeRectificationEntity esta exceptuada de baja logica por ser append-only inmutable")
    void gradeRectificationEntityIsExempt() {
        assertTrue(isExemptFromSoftDelete(GradeRectificationEntity.class),
                "GradeRectificationEntity debe estar expresamente documentada como exceptuada de baja logica.");
        assertFalse(hasSoftDelete(GradeRectificationEntity.class),
                "GradeRectificationEntity no debe extender de SoftDeletable ya que es un asiento inmutable.");
    }

    /**
     * Determina si una entidad esta expresamente exceptuada de la regla de baja logica.
     *
     * <p>ItemAuditEntity, CorrectionHistoryEntity y GradeRectificationEntity (HU54): las tablas de
     * auditoria son inmutables segun HU34. Un registro de auditoria no puede ser dado de baja ni modificado, por lo
     * que queda exceptuado de SoftDeletable.</p>
     *
     * @param clazz clase de entidad a inspeccionar
     * @return true si la entidad esta justificada y formalmente exceptuada
     */
    public static boolean isExemptFromSoftDelete(final Class<?> clazz) {
        return ItemAuditEntity.class.equals(clazz) || CorrectionHistoryEntity.class.equals(clazz)
                || GradeRectificationEntity.class.equals(clazz);
    }

    /**
     * Verifica que una entidad individual cumpla con la regla de baja logica (CA1 / Escenario 3).
     *
     * @param entityClass clase de entidad a validar
     */
    public static void verifyEntityHasSoftDelete(Class<?> entityClass) {
        assertTrue(hasSoftDelete(entityClass),
                "La entidad " + entityClass.getName()
                        + " no cumple con la regla de baja logica (CA1): debe extender de SoftDeletable.");
    }

    /**
     * Determina si una clase cumple con la regla de baja logica.
     *
     * @param clazz clase a inspeccionar
     * @return true si hereda de {@link SoftDeletable}
     */
    public static boolean hasSoftDelete(Class<?> clazz) {
        return SoftDeletable.class.isAssignableFrom(clazz);
    }
}
