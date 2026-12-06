package ar.edu.utn.frc.tup.p4.configs;

import org.hibernate.cfg.AvailableSettings;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.support.JdbcUtils;
import org.springframework.jdbc.support.MetaDataAccessException;

import javax.sql.DataSource;
import java.sql.DatabaseMetaData;

/**
 * HU50 (CI-72), issue #102: la reserva por bloques beneficia a PostgreSQL, no a H2 en memoria.
 *
 * <p>H2 obtiene cada id de su secuencia local sin cache de bloques. Asi un contexto que
 * recrea el esquema no deja reservas viejas en otro contexto que usa la misma base.
 * PostgreSQL conserva el optimizador de bloques y su incremento validado por Flyway.</p>
 */
@Configuration(proxyBeanMethods = false)
@Profile({"dev", "test"})
public class H2IdentifierConfiguration {

    /** Nombre del motor que genera cada id sin reservas compartidas entre contextos. */
    private static final String H2_DATABASE = "H2";

    /**
     * Selecciona la politica por la base real, tambien cuando un test reemplaza el datasource.
     *
     * @param dataSource la conexion que utilizara Hibernate
     * @return ajuste de ids exclusivo de H2, sin reemplazar una eleccion explicita del operador
     */
    @Bean
    public HibernatePropertiesCustomizer h2IdentifierOptimizer(final DataSource dataSource) {
        return properties -> {
            try {
                final String database = JdbcUtils.extractDatabaseMetaData(dataSource, DatabaseMetaData::getDatabaseProductName);
                if (H2_DATABASE.equals(database)) {
                    properties.putIfAbsent(AvailableSettings.PREFERRED_POOLED_OPTIMIZER, "none");
                }
            } catch (MetaDataAccessException ex) {
                throw new IllegalStateException("No se pudo determinar la base para configurar la reserva de ids", ex);
            }
        };
    }
}
