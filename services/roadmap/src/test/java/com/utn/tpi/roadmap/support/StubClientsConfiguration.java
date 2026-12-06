package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.clients.accounting.ChestRewardClient;
import com.utn.tpi.roadmap.clients.accounting.InMemoryChestRewardClient;
import com.utn.tpi.roadmap.clients.accounting.InMemoryLostLivesClient;
import com.utn.tpi.roadmap.clients.accounting.LostLivesClient;
import com.utn.tpi.roadmap.clients.courses.CohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.CourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.courses.CourseCohortsClient;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.CourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseSectionsClient;
import com.utn.tpi.roadmap.clients.courses.CourseSectionsProperties;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialProperties;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseCohortsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseGroupsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseParticipantsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCourseRestrictionsClient;
import com.utn.tpi.roadmap.clients.courses.InMemoryCoursesMaterialClient;
import com.utn.tpi.roadmap.clients.courses.PendingCohortOwnershipClient;
import com.utn.tpi.roadmap.clients.courses.PendingCourseAiPolicyClient;
import com.utn.tpi.roadmap.clients.courses.PendingCourseSectionsClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogClient;
import com.utn.tpi.roadmap.clients.motor.MotorCatalogProperties;
import com.utn.tpi.roadmap.clients.users.InMemoryUserProfilesClient;
import com.utn.tpi.roadmap.clients.users.UserProfilesClient;
import com.utn.tpi.roadmap.clients.motor.PendingMotorCatalogClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Dobles de clientes externos solo para tests (HT-09, T-09.3): las clases
 * viven en {@code src/test} y estos beans solo existen cuando el modo es
 * {@code stub}. En el perfil integrado no hay ningún doble publicable.
 *
 * <p>Es {@code @Configuration} a propósito (no {@code @TestConfiguration}):
 * así el escaneo de componentes de los tests la registra sin
 * {@code @Import} en cada clase. Nunca viaja al jar de producción porque
 * vive en {@code src/test}.
 */
@Configuration
public class StubClientsConfiguration {

    /**
     * Doble pendiente de pertenencia por cohorte.
     * @return el cliente de pertenencia
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.courses", name = "mode", havingValue = "stub")
    public CohortOwnershipClient pendingCohortOwnershipClient() {
        return new PendingCohortOwnershipClient();
    }

    /**
     * Doble pendiente de la política de IA de la cohorte (#332).
     * @return el cliente de política de IA
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.courses", name = "mode", havingValue = "stub")
    public CourseAiPolicyClient pendingCourseAiPolicyClient() {
        return new PendingCourseAiPolicyClient();
    }

    /**
     * Doble en memoria del lote de vidas perdidas de Accounting (HU-25, T-25.2).
     * @return el doble de vidas perdidas
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.lost-lives", name = "mode", havingValue = "stub")
    public LostLivesClient inMemoryLostLivesClient() {
        return new InMemoryLostLivesClient();
    }

    /**
     * Doble del crédito del cofre.
     * @return el cliente de acreditación
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.chest-reward", name = "mode", havingValue = "stub")
    public ChestRewardClient inMemoryChestRewardClient() {
        return new InMemoryChestRewardClient();
    }

    /**
     * Doble pendiente de secciones de Courses.
     * @return el cliente de secciones
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.course-sections", name = "mode", havingValue = "stub")
    public CourseSectionsClient pendingCourseSectionsClient() {
        return new PendingCourseSectionsClient();
    }

    /**
     * Doble en memoria de las comisiones de Courses (HT-10, T-10.2).
     * @return el doble de comisiones
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.course-groups", name = "mode", havingValue = "stub")
    public CourseGroupsClient inMemoryCourseGroupsClient() {
        return new InMemoryCourseGroupsClient();
    }

    /**
     * Doble en memoria de las cohortes asignadas a un docente (F-05).
     * @return el doble de cohortes
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.course-cohorts", name = "mode", havingValue = "stub")
    public CourseCohortsClient inMemoryCourseCohortsClient() {
        return new InMemoryCourseCohortsClient();
    }

    /**
     * Doble en memoria del lote de participantes de Courses (HU-48, T9).
     * @return el doble de participantes
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.course-participants", name = "mode", havingValue = "stub")
    public CourseParticipantsClient inMemoryCourseParticipantsClient() {
        return new InMemoryCourseParticipantsClient();
    }

    /**
     * Doble en memoria de las restricciones de sección de Courses (HU-44, T-44.1).
     * @return el doble de restricciones
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.course-restrictions", name = "mode", havingValue = "stub")
    public CourseRestrictionsClient inMemoryCourseRestrictionsClient() {
        return new InMemoryCourseRestrictionsClient();
    }

    /**
     * Doble en memoria de los perfiles de Users (HU-24, T-24.3).
     * @return el doble de perfiles
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.user-profiles", name = "mode", havingValue = "stub")
    public UserProfilesClient inMemoryUserProfilesClient() {
        return new InMemoryUserProfilesClient();
    }

    /**
     * Doble en memoria del material de Courses por lote (P-11.6).
     * @param properties configuración externa del cliente
     * @return el doble del material
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.course-materials", name = "mode", havingValue = "stub")
    public CoursesMaterialClient inMemoryCoursesMaterialClient(CoursesMaterialProperties properties) {
        return new InMemoryCoursesMaterialClient(properties);
    }

    /**
     * Doble pendiente del catálogo del Motor.
     * @param properties configuración externa del cliente
     * @return el cliente de catálogo
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.clients.motor", name = "mode", havingValue = "stub")
    public MotorCatalogClient pendingMotorCatalogClient(MotorCatalogProperties properties) {
        return new PendingMotorCatalogClient(properties);
    }
}
