package com.utn.tpi.roadmap.clients;

import com.utn.tpi.roadmap.clients.accounting.ChestRewardClient;
import com.utn.tpi.roadmap.clients.accounting.ChestRewardConfig;
import com.utn.tpi.roadmap.clients.accounting.LostLivesClient;
import com.utn.tpi.roadmap.clients.accounting.LostLivesConfig;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsConfig;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsConfig;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsConfig;
import com.utn.tpi.roadmap.clients.courses.CourseSectionsClient;
import com.utn.tpi.roadmap.clients.courses.CoursesCatalogConfig;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialConfig;
import com.utn.tpi.roadmap.clients.courses.CourseSectionsConfig;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogConfig;
import com.utn.tpi.roadmap.clients.users.UserProfilesClient;
import com.utn.tpi.roadmap.clients.users.UserProfilesConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * T-09.3: los dobles ({@code InMemory*}, {@code Pending*}) viven en
 * {@code src/test}, así que las configuraciones de producción no publican
 * ningún bean de cliente en modo stub. En el perfil integrado no hay
 * ningún doble activable.
 */
class NoDoublesInMainTest {

    /** Solo las configuraciones de producción, sin la test-config de dobles. */
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(LostLivesConfig.class, ChestRewardConfig.class, CoursesCatalogConfig.class, CourseSectionsConfig.class,
                    CoursesMaterialConfig.class, CourseGroupsConfig.class, CourseRestrictionsConfig.class,
                    CourseParticipantsConfig.class, MotorCatalogConfig.class, UserProfilesConfig.class)
            .withPropertyValues(
                    "app.clients.lost-lives.mode=stub",
                    "app.clients.chest-reward.mode=stub",
                    "app.clients.motor.mode=stub",
                    "app.clients.courses.mode=stub",
                    "app.clients.course-sections.mode=stub",
                    "app.clients.course-materials.mode=stub",
                    "app.clients.course-groups.mode=stub",
                    "app.clients.course-restrictions.mode=stub",
                    "app.clients.course-participants.mode=stub",
                    "app.clients.user-profiles.mode=stub");

    @Test
    void stubModesPublishNoClientBeansFromMain() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThatThrownBy(() -> context.getBean(LostLivesClient.class))
                    .isInstanceOf(NoSuchBeanDefinitionException.class);
            assertThatThrownBy(() -> context.getBean(ChestRewardClient.class))
                    .isInstanceOf(NoSuchBeanDefinitionException.class);
            assertThatThrownBy(() -> context.getBean(MotorCatalogClient.class))
                    .isInstanceOf(NoSuchBeanDefinitionException.class);
            assertThatThrownBy(() -> context.getBean(CohortOwnershipClient.class))
                    .isInstanceOf(NoSuchBeanDefinitionException.class);
            assertThatThrownBy(() -> context.getBean(CourseAiPolicyClient.class))
                    .isInstanceOf(NoSuchBeanDefinitionException.class);
            assertThatThrownBy(() -> context.getBean(CourseSectionsClient.class))
                    .isInstanceOf(NoSuchBeanDefinitionException.class);
            assertThatThrownBy(() -> context.getBean(CoursesMaterialClient.class))
                    .isInstanceOf(NoSuchBeanDefinitionException.class);
            assertThatThrownBy(() -> context.getBean(CourseGroupsClient.class))
                    .isInstanceOf(NoSuchBeanDefinitionException.class);
            assertThatThrownBy(() -> context.getBean(CourseRestrictionsClient.class))
                    .isInstanceOf(NoSuchBeanDefinitionException.class);
            assertThatThrownBy(() -> context.getBean(CourseParticipantsClient.class))
                    .isInstanceOf(NoSuchBeanDefinitionException.class);
        });
    }
}
