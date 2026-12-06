package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestPermissions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** SEG-01: fijar la decision de producto atravesando ContentAccessGuard e IntegrityAccessGuard reales. */
@EnabledIfDockerAvailable
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(properties = "authz.mode=on")
@Transactional
class IntegrityAdminPolicyPostgresTest {
    private static final String BASE = "/api/theoretical-challenge/corrections/integrity/";
    private static final UUID ADMIN = UUID.randomUUID();
    @Autowired private WebApplicationContext context;
    @Autowired private ContentRepository contents;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private TestPermissions users;
    @MockitoBean private CourseBankGuard courses;

    @Test
    void SEG01_adminWithoutMembershipReadsButCannotResolveOrContact() throws Exception {
        users.account(ADMIN, TestOrganizations.PRIMARY, Permissions.ADMIN);
        users.deny(ADMIN, Permissions.INTEGRITY_AUDIT);
        final Instant now = Instant.parse("2026-11-04T12:00:00Z");
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "other", now);
        content.setTotalPoints(new BigDecimal("100.00"));
        content.setCorrection(CorrectionMode.IMMEDIATE);
        content.setCourseCohortId(UUID.randomUUID());
        content.setChallengeId(UUID.randomUUID());
        contents.saveAndFlush(content);
        final UUID attempt = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().deliveryId(attempt).contentId(content.getId())
                .studentId("student").closed(true).createdAt(now).updatedAt(now).build());
        final EvaluationEntity evaluation = evaluations.saveAndFlush(EvaluationEntity.builder()
                .deliveryId(attempt).contentId(content.getId()).createdAt(now).closedAt(now).attemptNumber(1)
                .status("FINAL").correction("IMMEDIATE").grade(BigDecimal.TEN).build());
        final MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        final String detail = BASE + evaluation.getId();
        mvc.perform(asAdmin(get(detail))).andExpect(status().isOk())
                .andExpect(jsonPath("$.evaluation_id").value(evaluation.getId().toString()));
        final String flag = detail + "/flags/" + UUID.randomUUID();
        mvc.perform(asAdmin(patch(flag)).contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"DISMISS\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(asAdmin(post(flag + "/contact")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Consulta sobre la entrega\"}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(courses);
    }

    private static MockHttpServletRequestBuilder asAdmin(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, ADMIN.toString()).header(IdentityHeaders.USER_ROLES, Permissions.ADMIN);
    }

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
    }

    @TestConfiguration
    static class Users {
        @Bean
        TestPermissions testPermissions() {
            return new TestPermissions();
        }
    }
}
