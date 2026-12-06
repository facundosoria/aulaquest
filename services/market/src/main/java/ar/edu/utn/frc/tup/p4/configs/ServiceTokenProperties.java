package ar.edu.utn.frc.tup.p4.configs;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * Destinations of the service token Mercado sends to call other
 * microservices through the Gateway (US-5202 T02): the audience and scope of
 * each. The token itself, the credentials ({@code app.client-id},
 * {@code app.client-secret}) and the token endpoint are configured under
 * {@code authz.service-token.*} and served by the shared provider of the
 * authz starter, which keeps one token per organization.
 */
@Component
@Validated
@ConfigurationProperties(prefix = "market.service-token")
@Getter
@Setter
@NoArgsConstructor
@ToString
public class ServiceTokenProperties {

    /**
     * Default audience of the token used to call Cursos.
     */
    public static final String DEFAULT_COURSE_AUDIENCE = "course-service";

    /**
     * Default scope of the token used to call Cursos.
     */
    public static final String DEFAULT_COURSE_SCOPE = "course.enrollment.read";

    /**
     * Default audience of the token used to call Accounting (US-5193 T09).
     */
    public static final String DEFAULT_ACCOUNTING_AUDIENCE = "accounting-service";

    /**
     * Default scope of the token used to call Accounting: the one its
     * equip-summary and hold status endpoints require (US-5193 T09).
     */
    public static final String DEFAULT_ACCOUNTING_SCOPE = "accounting.account.read";

    /**
     * Default scope of the token used for write calls to Accounting (order holds).
     */
    public static final String DEFAULT_ACCOUNTING_WRITE_SCOPE = "accounting.hold.write";

    /**
     * Audience of the token used to call Cursos.
     */
    @NotBlank
    private String courseAudience = DEFAULT_COURSE_AUDIENCE;

    /**
     * Scope of the token used to call Cursos.
     */
    @NotBlank
    private String courseScope = DEFAULT_COURSE_SCOPE;

    /**
     * Audience of the token used to call Accounting.
     */
    @NotBlank
    private String accountingAudience = DEFAULT_ACCOUNTING_AUDIENCE;

    /**
     * Scope of the token used to call Accounting.
     */
    @NotBlank
    private String accountingScope = DEFAULT_ACCOUNTING_SCOPE;

    /**
     * Scope of the token used for write calls to Accounting (order holds).
     */
    @NotBlank
    private String accountingWriteScope = DEFAULT_ACCOUNTING_WRITE_SCOPE;
}
