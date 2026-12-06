package ar.edu.utn.frc.tup.p4.usersservice.users.services;

import ar.edu.utn.frc.tup.p4.usersservice.users.dto.LastLoginProjection;
import ar.edu.utn.frc.tup.p4.usersservice.users.dto.RosterByIdResponse;
import ar.edu.utn.frc.tup.p4.usersservice.users.dto.UserBatchResponse;
import ar.edu.utn.frc.tup.p4.usersservice.users.entities.User;
import ar.edu.utn.frc.tup.p4.usersservice.users.enums.AccountStatus;
import ar.edu.utn.frc.tup.p4.usersservice.users.enums.BatchEmailStatus;
import ar.edu.utn.frc.tup.p4.usersservice.users.enums.Role;
import ar.edu.utn.frc.tup.p4.usersservice.users.repositories.EmailWhitelistRepository;
import ar.edu.utn.frc.tup.p4.usersservice.users.repositories.UserProfileDetailsRepository;
import ar.edu.utn.frc.tup.p4.usersservice.users.repositories.UserRepository;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Task 3 unit tests for {@link UserBatchService}: ordering, deduplication,
 * classification, full_name composition, and query short-circuits.
 */
@ExtendWith(MockitoExtension.class)
class UserBatchServiceTest {

    private static final UUID TUP_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");

    @Mock
    private UserRepository users;

    @Mock
    private EmailWhitelistRepository whitelist;

    @Mock
    private UserProfileDetailsRepository profileDetails;

    private UserBatchService service;

    @BeforeEach
    void setUp() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        service = new UserBatchService(users, whitelist, profileDetails, validator);
    }

    @Test
    void empty_and_all_invalid_inputs_short_circuit_all_repositories() {
        assertThat(service.byEmails(List.of(), TUP_ID)).isEmpty();
        verifyNoInteractions(users, whitelist, profileDetails);

        List<UserBatchResponse> invalidResult = service.byEmails(
                List.of("Bad Value", "bad value", "   ", " usuario285@example.com"), TUP_ID);
        verifyNoInteractions(users, whitelist, profileDetails);

        assertThat(invalidResult).containsExactly(
                UserBatchResponse.nonRegistered("Bad Value", BatchEmailStatus.INVALID),
                UserBatchResponse.nonRegistered("   ", BatchEmailStatus.INVALID),
                UserBatchResponse.nonRegistered(" usuario285@example.com", BatchEmailStatus.INVALID));
    }

    @Test
    void preserves_first_occurrence_order_deduplicates_case_insensitively_and_echoes_first_invalid() {
        User ana = userWithStatus("Ana", "Pérez", "usuario336@example.com", Role.STUDENT, AccountStatus.ACTIVE);
        User admin = userWithStatus("Root", "Admin", "usuario2@example.com", Role.ADMIN, AccountStatus.ACTIVE);
        Instant anaLogin = Instant.parse("2026-10-05T20:15:30Z");

        when(users.findByActiveEmailIn(TUP_ID, Set.of(
                "usuario337@example.com", "usuario336@example.com", "usuario338@example.com", "usuario2@example.com")))
                .thenReturn(List.of(ana, admin));
        when(profileDetails.findLastLoginByUserIds(Set.of(ana.getId(), admin.getId())))
                .thenReturn(List.of(projection(ana.getId(), anaLogin)));
        when(whitelist.findActiveEmailsIn(TUP_ID.toString(), Set.of("usuario337@example.com", "usuario338@example.com")))
                .thenReturn(List.of("usuario337@example.com"));

        List<UserBatchResponse> rows = service.byEmails(List.of(
                "usuario337@example.com",
                "Bad Input",
                "usuario336@example.com",
                "usuario337@example.com",
                "bad input",
                "usuario338@example.com",
                "usuario2@example.com",
                "usuario336@example.com"), TUP_ID);

        assertThat(rows).containsExactly(
                UserBatchResponse.nonRegistered("usuario337@example.com", BatchEmailStatus.INVITED),
                UserBatchResponse.nonRegistered("Bad Input", BatchEmailStatus.INVALID),
                new UserBatchResponse(
                        ana.getId().toString(),
                        "usuario336@example.com",
                        "Ana",
                        "Pérez",
                        "Ana Pérez",
                        Role.STUDENT,
                        AccountStatus.ACTIVE,
                        anaLogin,
                        BatchEmailStatus.REGISTERED),
                UserBatchResponse.nonRegistered("usuario338@example.com", BatchEmailStatus.NOT_FOUND),
                new UserBatchResponse(
                        admin.getId().toString(),
                        "usuario2@example.com",
                        "Root",
                        "Admin",
                        "Root Admin",
                        Role.ADMIN,
                        AccountStatus.ACTIVE,
                        null,
                        BatchEmailStatus.REGISTERED));
    }

    @Test
    void registered_beats_whitelist_and_skips_whitelist_query_when_all_valid_emails_match_users() {
        User pendingStudent = userWithStatus(
                "Juan", "Gómez", "usuario162@example.com", Role.STUDENT, AccountStatus.PENDING_COURSE);
        User pendingEmailProf = userWithStatus(
                "María", "López", "usuario164@example.com", Role.PROFESSOR, AccountStatus.PENDING_EMAIL);

        when(users.findByActiveEmailIn(TUP_ID, Set.of("usuario162@example.com", "usuario164@example.com")))
                .thenReturn(List.of(pendingStudent, pendingEmailProf));
        when(profileDetails.findLastLoginByUserIds(Set.of(pendingStudent.getId(), pendingEmailProf.getId())))
                .thenReturn(List.of());

        List<UserBatchResponse> rows = service.byEmails(
                List.of("usuario162@example.com", "usuario164@example.com"), TUP_ID);

        verify(whitelist, never()).findActiveEmailsIn(eq(TUP_ID.toString()), any());
        assertThat(rows)
                .extracting(UserBatchResponse::status)
                .containsExactly(BatchEmailStatus.REGISTERED, BatchEmailStatus.REGISTERED);
        assertThat(rows)
                .extracting(UserBatchResponse::accountStatus)
                .containsExactly(AccountStatus.PENDING_COURSE, AccountStatus.PENDING_EMAIL);
    }

    @Test
    void skips_last_login_query_when_no_user_matches() {
        when(users.findByActiveEmailIn(TUP_ID, Set.of("usuario339@example.com", "usuario184@example.com")))
                .thenReturn(List.of());
        when(whitelist.findActiveEmailsIn(TUP_ID.toString(), Set.of("usuario339@example.com", "usuario184@example.com")))
                .thenReturn(List.of("usuario339@example.com"));

        List<UserBatchResponse> rows = service.byEmails(
                List.of("usuario339@example.com", "usuario184@example.com"), TUP_ID);

        verify(profileDetails, never()).findLastLoginByUserIds(any());
        assertThat(rows).containsExactly(
                UserBatchResponse.nonRegistered("usuario339@example.com", BatchEmailStatus.INVITED),
                UserBatchResponse.nonRegistered("usuario184@example.com", BatchEmailStatus.NOT_FOUND));
    }

    @Test
    void full_name_handles_null_and_blank_parts_without_extra_spaces_or_null() {
        User both = userWithStatus("  Ana María ", " Pérez  ", "usuario340@example.com", Role.STUDENT, AccountStatus.ACTIVE);
        User onlyFirst = userWithStatus("Ana", "   ", "usuario323@example.com", Role.STUDENT, AccountStatus.ACTIVE);
        User onlyLast = userWithStatus(null, "Pérez", "usuario341@example.com", Role.STUDENT, AccountStatus.ACTIVE);
        User bothEmpty = userWithStatus("  ", null, "usuario342@example.com", Role.STUDENT, AccountStatus.ACTIVE);

        when(users.findByActiveEmailIn(eq(TUP_ID), any()))
                .thenReturn(List.of(both, onlyFirst, onlyLast, bothEmpty));
        when(profileDetails.findLastLoginByUserIds(any())).thenReturn(List.of());

        List<UserBatchResponse> rows = service.byEmails(
                List.of("usuario340@example.com", "usuario323@example.com", "usuario341@example.com", "usuario342@example.com"), TUP_ID);

        assertThat(rows)
                .extracting(UserBatchResponse::fullName)
                .containsExactly("Ana María Pérez", "Ana", "Pérez", "");
    }

    @Test
    void byIds_with_no_ids_short_circuits_the_repository() {
        assertThat(service.byIds(List.of(), TUP_ID)).isEmpty();
        assertThat(service.byIds(null, TUP_ID)).isEmpty();

        verifyNoInteractions(users, whitelist, profileDetails);
    }

    @Test
    void byIds_returns_email_for_found_ids_and_bare_rows_for_missing_ones_in_first_occurrence_order() {
        User ana = userWithStatus("Ana", "Pérez", "usuario14@example.com", Role.PROFESSOR, AccountStatus.ACTIVE);
        User deactivated = userWithStatus("Luis", "Gómez", "usuario343@example.com", Role.ADMIN, AccountStatus.DEACTIVATED);
        ana.setLegajo("12345");
        UUID missing = UUID.randomUUID();

        when(users.findByOrganizationIdAndIdInAndDeletedAtIsNull(
                eq(TUP_ID), eq(new LinkedHashSet<>(List.of(deactivated.getId(), missing, ana.getId())))))
                .thenReturn(List.of(ana, deactivated));

        List<RosterByIdResponse> rows = service.byIds(
                List.of(deactivated.getId(), missing, ana.getId(), deactivated.getId()), TUP_ID);

        assertThat(rows).containsExactly(
                new RosterByIdResponse(deactivated.getId().toString(), true, "Luis", "Gómez", "usuario343@example.com",
                        Role.ADMIN, AccountStatus.DEACTIVATED, null),
                RosterByIdResponse.notFound(missing.toString()),
                new RosterByIdResponse(ana.getId().toString(), true, "Ana", "Pérez", "usuario14@example.com",
                        Role.PROFESSOR, AccountStatus.ACTIVE, "12345"));
        verifyNoInteractions(whitelist, profileDetails);
    }

    @Test
    void byIds_scopes_the_query_to_the_organization_so_other_organizations_come_back_not_found() {
        UUID foreignId = UUID.randomUUID();
        when(users.findByOrganizationIdAndIdInAndDeletedAtIsNull(eq(TUP_ID), any())).thenReturn(List.of());

        List<RosterByIdResponse> rows = service.byIds(List.of(foreignId), TUP_ID);

        assertThat(rows).containsExactly(RosterByIdResponse.notFound(foreignId.toString()));
        assertThat(rows.get(0).email()).isNull();
    }

    private static User userWithStatus(
            String firstNames, String lastNames, String email, Role role, AccountStatus status) {
        User user = User.create(firstNames, lastNames, email, "$2a$12$h", role, "v1");
        user.forceStatusForTest(status);
        return user;
    }

    private static LastLoginProjection projection(UUID userId, Instant lastLoginAt) {
        return new LastLoginProjection() {
            @Override
            public UUID getUserId() {
                return userId;
            }

            @Override
            public Instant getLastLoginAt() {
                return lastLoginAt;
            }
        };
    }
}
