package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.GatewayCourseAccessClient;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class CourseReadAccessConfigurationTest {
    @Test
    void onlyExplicitReadConsumersCacheWhileDefaultWriteChecksStayFresh() {
        UUID cohort = UUID.randomUUID();
        UUID organization = UUID.randomUUID();
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        GatewayServiceTokenProvider tokens = mock(GatewayServiceTokenProvider.class);
        when(tokens.tokenFor("course-service", "course.parameters.read", organization)).thenReturn("token");
        CourseAccessClient remote = new GatewayCourseAccessClient(builder.build(), tokens, "",
                "course-service", "course.teaching-membership.read", "course.enrollment.read", new MockEnvironment());
        String url = "http://gateway/api/course/course-cohorts/" + cohort
                + "/configuration?organization_id=" + organization;
        server.expect(requestTo(url)).andRespond(withSuccess());
        server.expect(requestTo(url)).andRespond(withSuccess());
        server.expect(requestTo(url)).andRespond(withSuccess());

        new ApplicationContextRunner()
                .withInitializer(context -> context.getBeanFactory()
                        .setConversionService(new ApplicationConversionService()))
                .withUserConfiguration(CourseReadAccessConfiguration.class)
                .withBean("fresh", CourseAccessClient.class, () -> remote)
                .withBean(Clock.class, () -> Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
                .withBean(ReadConsumer.class)
                .withBean(WriteConsumer.class)
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    CourseAccessClient reads = context.getBean(ReadConsumer.class).client();
                    CourseAccessClient writes = context.getBean(WriteConsumer.class).client();
                    assertTrue(reads.belongsToOrganization(cohort, organization));
                    assertTrue(reads.belongsToOrganization(cohort, organization));
                    assertTrue(writes.belongsToOrganization(cohort, organization));
                    assertTrue(writes.belongsToOrganization(cohort, organization));
                });
        server.verify();
    }

    record ReadConsumer(@Qualifier("readCourseAccessClient") CourseAccessClient client) {
    }

    record WriteConsumer(CourseAccessClient client) {
    }
}
