package ar.edu.utn.frc.tup.hu06.entities;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Una entidad mapeada a una tabla que ninguna migracion crea. Existe solo para
 * que SchemaValidationStopsStartupTest pueda provocar el desajuste del escenario
 * 4 de HU06.
 *
 * <p>Vive fuera de {@code ar.edu.utn.frc.tup.p4} a proposito: dentro del paquete
 * base la levantaria el escaneo de entidades de todos los demas
 * {@code @SpringBootTest}, y una entidad de mentira terminaria formando parte
 * del modelo de cualquier test que levante un contexto. Aca solo la ve el test
 * que la registra a mano con {@code @EntityScan}.</p>
 */
@Entity
@Table(name = "table_no_migration_creates", schema = "teoricos")
public class MismatchedEntity {

    @Id
    private Long id;

    /** Lombok no se usa aca para no depender de nada al margen de JPA. */
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }
}
