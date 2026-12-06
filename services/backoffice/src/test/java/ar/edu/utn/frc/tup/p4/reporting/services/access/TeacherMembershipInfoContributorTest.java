package ar.edu.utn.frc.tup.p4.reporting.services.access;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.info.Info;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The info document tells whether professors can read the reports (#385).
 */
@Tag("unit")
@DisplayName("TeacherMembershipInfoContributor")
class TeacherMembershipInfoContributorTest {

    private static Object contributedWith(boolean membershipEnabled) {
        ReportAccessProperties properties = new ReportAccessProperties();
        properties.setT02MembershipEnabled(membershipEnabled);
        Info.Builder builder = new Info.Builder();
        new TeacherMembershipInfoContributor(properties).contribute(builder);
        return builder.build().getDetails().get(TeacherMembershipInfoContributor.DETAIL_KEY);
    }

    @Test
    @DisplayName("With the T02 membership off the info says it is fail-closed")
    void contribute_membershipOff_reportsFailClosed() {
        assertEquals(Map.of("enabled", false, "source", "FAIL_CLOSED"), contributedWith(false));
    }

    @Test
    @DisplayName("With the T02 membership on the info says T02 answers")
    void contribute_membershipOn_reportsT02() {
        assertEquals(Map.of("enabled", true, "source", "T02"), contributedWith(true));
    }
}
