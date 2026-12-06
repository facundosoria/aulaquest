package ar.edu.utn.frc.tup.p4.reporting.services.access;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Publishes in {@code /actuator/info} whether the T02 teacher membership is
 * on. While it is off no teacher membership is confirmed and the report
 * reads that require it are denied (#385), so that state is seen before a
 * person opens the panel.
 */
@Component
@RequiredArgsConstructor
public class TeacherMembershipInfoContributor implements InfoContributor {

    /** Key of the detail in the info document. */
    static final String DETAIL_KEY = "teacher_membership";

    /** Settings of the report access control. */
    private final ReportAccessProperties properties;

    /**
     * {@inheritDoc}
     */
    @Override
    public void contribute(Info.Builder builder) {
        boolean enabled = properties.isT02MembershipEnabled();
        builder.withDetail(DETAIL_KEY, Map.of("enabled", enabled, "source", enabled ? "T02" : "FAIL_CLOSED"));
    }
}
