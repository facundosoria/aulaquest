package com.utn.socialnotifications.notifications.triggercatalog.template;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.Statement;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

class JdbcTemplateReferenceValidatorTest {

    private static final JdbcDataSource DATA_SOURCE;

    static {
        DATA_SOURCE = new JdbcDataSource();
        DATA_SOURCE.setURL("jdbc:h2:mem:trigger_validator_versions;DB_CLOSE_DELAY=-1");
    }

    private JdbcTemplateReferenceValidator validator;

    @BeforeEach
    void setUp() throws Exception {
        try (Connection connection = DATA_SOURCE.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS notification_templates ("
                    + "template_id VARCHAR(100) NOT NULL, version INT NOT NULL, status VARCHAR(20) NOT NULL, "
                    + "PRIMARY KEY (template_id, version))");
            statement.execute("TRUNCATE TABLE notification_templates");
            statement.execute("INSERT INTO notification_templates (template_id, version, status) VALUES "
                    + "('TPL_APROBADA', 1, 'DEPRECADA'), ('TPL_APROBADA', 2, 'APROBADA'), "
                    + "('TPL_APROBADA', 3, 'BORRADOR'), "
                    + "('TPL_BORRADOR', 1, 'BORRADOR'), "
                    + "('TPL_REEMPLAZO', 1, 'DEPRECADA'), ('TPL_REEMPLAZO', 2, 'BORRADOR'), "
                    + "('TPL_DEPRECADA', 1, 'DEPRECADA'), ('TPL_DEPRECADA', 2, 'DEPRECADA')");
        }
        validator = new JdbcTemplateReferenceValidator(new JdbcTemplate(DATA_SOURCE));
    }

    @Test
    void templateWithAnApprovedVersionIsAvailable() {
        assertEquals(TemplateReferenceStatus.AVAILABLE, validator.check("TPL_APROBADA"));
    }

    @Test
    void missingTemplateIsNotFound() {
        assertEquals(TemplateReferenceStatus.NOT_FOUND, validator.check("TPL_INEXISTENTE"));
    }

    @Test
    void draftOnlyTemplateIsNotApproved() {
        assertEquals(TemplateReferenceStatus.NOT_APPROVED, validator.check("TPL_BORRADOR"));
    }

    @Test
    void deprecatedTemplateWithANewDraftIsNotApproved() {
        assertEquals(TemplateReferenceStatus.NOT_APPROVED, validator.check("TPL_REEMPLAZO"));
    }

    @Test
    void onlyDeprecatedVersionsIsNotActive() {
        assertEquals(TemplateReferenceStatus.NOT_ACTIVE, validator.check("TPL_DEPRECADA"));
    }

    @Test
    void databaseFailurePropagates() {
        JdbcDataSource isolated = new JdbcDataSource();
        isolated.setURL("jdbc:h2:mem:trigger_validator_shutdown_v2;DB_CLOSE_DELAY=-1");
        JdbcTemplate template = new JdbcTemplate(isolated);
        template.execute("CREATE TABLE probe (id INT)");
        template.execute("SHUTDOWN");

        JdbcTemplateReferenceValidator shutdownValidator = new JdbcTemplateReferenceValidator(template);

        assertThrows(DataAccessException.class, () -> shutdownValidator.check("TPL_APROBADA"));
    }
}
