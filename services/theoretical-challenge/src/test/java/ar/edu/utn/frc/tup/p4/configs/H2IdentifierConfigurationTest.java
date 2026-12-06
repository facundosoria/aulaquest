package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** HU50 (CI-72), issue #102: los ids siguen siendo unicos al recrear una H2 compartida. */
class H2IdentifierConfigurationTest {

    @ParameterizedTest
    @CsvSource({"dev,true", "test,true", "prod,false"})
    @DisplayName("HU50 CI-72, issue #102: el ajuste de H2 solo se registra en desarrollo y test")
    void optimizerConfigurationIsLimitedToLocalProfiles(final String profile, final boolean expected) {
        new ApplicationContextRunner()
                .withUserConfiguration(H2IdentifierConfiguration.class)
                .withBean(DataSource.class, () -> mock(DataSource.class))
                .withPropertyValues("spring.profiles.active=" + profile)
                .run(context -> assertThat(context.containsBean("h2IdentifierOptimizer")).isEqualTo(expected));
    }

    @Test
    @DisplayName("HU50 CI-72, issue #102: dos contextos H2 no reutilizan reservas despues de recrear el esquema")
    void recreatingAnH2SchemaDoesNotLeaveStaleIdentifierBlocks() {
        final DataSource source = h2DataSource();
        try (SessionFactory first = factory(source)) {
            persistQuestion(first);
            try (SessionFactory recreated = factory(source)) {
                final long firstId = persistQuestion(recreated);
                final long secondId = persistQuestion(recreated);
                final long continuedId = persistQuestion(first);
                assertThat(continuedId).isNotIn(firstId, secondId);
                final JdbcTemplate jdbc = new JdbcTemplate(source);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.items", Long.class)).isEqualTo(3);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_versions", Long.class)).isEqualTo(3);
            }
        }
    }

    @Test
    @DisplayName("HU50 CI-72, issue #102: PostgreSQL conserva la reserva por bloques sin overrides")
    void postgresKeepsItsDefaultPooledOptimizer() throws SQLException {
        final DataSource source = mock(DataSource.class);
        final Connection connection = mock(Connection.class);
        final DatabaseMetaData metadata = mock(DatabaseMetaData.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn("PostgreSQL");
        final Map<String, Object> properties = new HashMap<>();

        new H2IdentifierConfiguration().h2IdentifierOptimizer(source).customize(properties);

        assertThat(properties).doesNotContainKey(AvailableSettings.PREFERRED_POOLED_OPTIMIZER);
    }

    @Test
    @DisplayName("HU50 issue #102: una configuracion explicita del optimizador se conserva")
    void anExplicitOptimizerSettingIsPreserved() {
        final Map<String, Object> properties = new HashMap<>();
        properties.put(AvailableSettings.PREFERRED_POOLED_OPTIMIZER, "pooled-lo");

        new H2IdentifierConfiguration().h2IdentifierOptimizer(h2DataSource()).customize(properties);

        assertThat(properties).containsEntry(AvailableSettings.PREFERRED_POOLED_OPTIMIZER, "pooled-lo");
    }

    @Test
    @DisplayName("HU50 issue #102: una base inaccesible no elige silenciosamente una politica de ids")
    void anUnavailableDatabaseFailsExplicitly() throws SQLException {
        final DataSource source = mock(DataSource.class);
        when(source.getConnection()).thenThrow(new SQLException("sin conexion"));

        assertThatThrownBy(() -> new H2IdentifierConfiguration().h2IdentifierOptimizer(source).customize(new HashMap<>()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No se pudo determinar la base");
    }

    private static DataSource h2DataSource() {
        return new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";DB_CLOSE_DELAY=-1;INIT=CREATE SCHEMA IF NOT EXISTS teoricos", "sa", "");
    }

    private static SessionFactory factory(final DataSource source) {
        final Map<String, Object> properties = new HashMap<>();
        properties.put(AvailableSettings.DATASOURCE, source);
        properties.put(AvailableSettings.HBM2DDL_AUTO, "create-drop");
        new H2IdentifierConfiguration().h2IdentifierOptimizer(source).customize(properties);
        final Configuration configuration = new Configuration()
                .addAnnotatedClass(ItemEntity.class)
                .addAnnotatedClass(ItemVersionEntity.class);
        configuration.getProperties().putAll(properties);
        return configuration.buildSessionFactory();
    }

    private static long persistQuestion(final SessionFactory factory) {
        try (var session = factory.openSession()) {
            final var transaction = session.beginTransaction();
            final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, "teacher-102", Instant.now());
            item.addVersion("Pregunta", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", Instant.now());
            session.persist(item);
            transaction.commit();
            return item.getId();
        }
    }
}
