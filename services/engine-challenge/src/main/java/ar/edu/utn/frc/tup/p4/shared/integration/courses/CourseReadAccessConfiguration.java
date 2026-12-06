package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Explicitly registers the opt-in Courses authorization cache for read queries. */
@Configuration(proxyBeanMethods = false)
public class CourseReadAccessConfiguration {
    /** Creates the read cache without changing unqualified fresh write checks.
     * @param fresh fresh Courses port
     * @param ttl positive membership answer lifetime
     * @param clock expiration clock
     * @return read-only authorization decorator
     */
    @Bean(defaultCandidate = false)
    CourseAccessClient readCourseAccessClient(CourseAccessClient fresh,
            @Value("${app.courses.membership-cache-ttl:PT45S}") Duration ttl, Clock clock) {
        return new ReadCourseAccessClient(fresh, ttl, clock);
    }
}
