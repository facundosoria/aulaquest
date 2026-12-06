package ar.edu.utn.frc.tup.p4.progress.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

/** The shipped default keeps the enrollment check off until the Courses student route is integrated. */
class StudentEnrollmentDefaultsTest {
    @Test
    void shippedDefaultLeavesTheEnrollmentCheckOffUntilCoursesExposesItsRoute() throws Exception {
        String key = "app.progress.student-course-check.enabled";
        String setting = PropertiesLoaderUtils.loadProperties(
                new FileSystemResource("src/main/resources/application.properties")).getProperty(key);
        assertThat(setting).endsWith(":false}");
        CourseAccessClient courses = mock(CourseAccessClient.class);
        UUID student = UUID.randomUUID();
        new ApplicationContextRunner()
                .withBean("readCourseAccessClient", CourseAccessClient.class, () -> courses)
                .withBean(ProgressAccessPolicy.class).run(context -> {
                    ProgressAccessPolicy policy = context.getBean(ProgressAccessPolicy.class);
                    assertThat(policy.resolveStudent(student, List.of("ROLE_STUDENT"),
                            TestOrganizations.TEST_ORGANIZATION, UUID.randomUUID(), null)).isEqualTo(student);
                    verifyNoInteractions(courses);
                });
    }
}
