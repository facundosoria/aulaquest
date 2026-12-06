package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/** Wiring of the attendance module. */
@Configuration
public class AttendanceConfig {

    /**
     * Clock that tells what "today" is for a class: classes follow the local
     * calendar of the institution, not the one of the server.
     *
     * @param zoneId time zone of the institution
     * @return the attendance clock
     */
    @Bean
    public Clock attendanceClock(
            @Value("${app.attendance.zone-id:America/Argentina/Cordoba}") String zoneId) {
        return Clock.system(ZoneId.of(zoneId));
    }
}
