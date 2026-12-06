package ar.edu.utn.frc.tup.p4.reporting.configs;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Controls course audit projection independently of lifecycle counts. */
@Getter
@Setter
@NoArgsConstructor
@Component
@ConfigurationProperties(prefix = "audit.course-events")
public class CourseAuditProperties {

    /** Whether course governance events are projected into the audit trail. */
    private boolean enabled = true;
}
