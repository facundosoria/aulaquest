package com.utn.socialnotifications.notifications.triggercatalog.template;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * JDBC-backed template reference validator.
 *
 * <p>Reads the status of every version of the template in {@code notification_templates}: an
 * {@code APROBADA} version makes it available; otherwise a {@code BORRADOR} draft means it is not
 * approved yet, and only {@code DEPRECADA} versions mean it is no longer active. A failed lookup is
 * not hidden as an invalid reference: the exception propagates and the request ends as 500.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class JdbcTemplateReferenceValidator implements TemplateReferenceValidator {

    /** Statuses of every version of a template. */
    private static final String STATUS_SQL = "SELECT status FROM notification_templates WHERE template_id = ?";

    /** Status of an approved version. */
    private static final String APPROVED = "APROBADA";

    /** Status of a draft version. */
    private static final String DRAFT = "BORRADOR";

    /** JDBC access to the platform database. */
    private final JdbcTemplate jdbcTemplate;

    /**
     * Creates the validator.
     *
     * @param templateJdbc JDBC access for template lookups.
     */
    public JdbcTemplateReferenceValidator(final JdbcTemplate templateJdbc) {
        this.jdbcTemplate = templateJdbc;
    }

    /**
     * Checks whether the referenced template can be used by a trigger.
     *
     * @param templateId template identifier to validate.
     * @return the availability, with the reason when it is not available.
     * @throws org.springframework.dao.DataAccessException when the lookup fails.
     */
    @Override
    public TemplateReferenceStatus check(final String templateId) {
        List<String> statuses = jdbcTemplate.queryForList(STATUS_SQL, String.class, templateId);
        if (statuses.isEmpty()) {
            return TemplateReferenceStatus.NOT_FOUND;
        }
        if (statuses.contains(APPROVED)) {
            return TemplateReferenceStatus.AVAILABLE;
        }
        return statuses.contains(DRAFT) ? TemplateReferenceStatus.NOT_APPROVED : TemplateReferenceStatus.NOT_ACTIVE;
    }
}
