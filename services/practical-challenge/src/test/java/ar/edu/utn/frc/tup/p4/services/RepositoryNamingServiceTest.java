package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.RepositoryNameReservationEntity;
import ar.edu.utn.frc.tup.p4.entities.RepositoryNameReservationEntity.Kind;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.RepositoryNameReservationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOrdinalExhaustedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidRepositoryNameException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import(RepositoryNamingService.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RepositoryNamingServiceTest {

    private static final AtomicInteger LANGUAGE_SEQUENCE = new AtomicInteger();

    @Autowired
    private RepositoryNamingService naming;

    @Autowired
    private RepositoryNameReservationJpaRepository reservations;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clearReservations() {
        reservations.deleteAll();
    }

    @Test
    void reservesTheReadableBaseTemplateNameAndReplaysIt() {
        String first = naming.reserveTemplateName("challenge-replay", "Suma de enteros", "Profesor-1");
        String second = naming.reserveTemplateName("challenge-replay", "Otro titulo", "otro-profesor");

        assertThat(first).isEqualTo("suma-de-enteros-profesor-1");
        assertThat(second).isEqualTo(first);
        assertThat(reservations.findByKindAndOwnerId(Kind.TEMPLATE, "challenge-replay"))
                .get()
                .extracting(RepositoryNameReservationEntity::getTitleSeed)
                .isEqualTo("suma-de-enteros");
    }

    @Test
    void appendsTheCollisionOrdinalForTheSameProfessorAndTitle() {
        String first = naming.reserveTemplateName("challenge-collision-1", "Repetido", "prof");
        String second = naming.reserveTemplateName("challenge-collision-2", "Repetido", "prof");

        assertThat(first).isEqualTo("repetido-prof");
        assertThat(second).isEqualTo("repetido-prof-2");
        assertThat(second).hasSizeLessThanOrEqualTo(75);
    }

    @Test
    void doesNotConfuseALiteralTrailingNumberWithACollisionSuffix() {
        assertThat(naming.reserveTemplateName("challenge-literal-1", "Practico 2", "prof"))
                .isEqualTo("practico-2-prof");
        assertThat(naming.reserveTemplateName("challenge-literal-2", "Practico 2", "prof"))
                .isEqualTo("practico-2-prof-2");
    }

    @Test
    void truncatesOnlyTheTitleAndKeepsTheWholeUsername() {
        String login = "a".repeat(39);
        String name = naming.reserveTemplateName("challenge-long", "a".repeat(500), login);

        assertThat(name).hasSize(75);
        assertThat(name).endsWith("-" + login);
    }

    @Test
    void rejectsATitleWithoutUsableCharactersWithoutReservingAnything() {
        long before = reservations.count();

        assertThatThrownBy(() -> naming.reserveTemplateName("challenge-invalid", "!!! ???", "prof"))
                .isInstanceOf(InvalidRepositoryNameException.class);

        assertThat(reservations.count()).isEqualTo(before);
    }

    @Test
    void advancesANonMaterializedReservationAndPersistsTheSlugTogether() {
        seedChallenge("challenge-advance", "suma-prof", ProvisioningStatus.PROVISIONING);
        naming.reserveTemplateName("challenge-advance", "suma", "prof");

        String advanced = naming.reserveNextTemplateName("challenge-advance", List.of("SUMA-PROF"));

        assertThat(advanced).isEqualTo("suma-prof-2");
        assertThat(reservations.findByKindAndOwnerId(Kind.TEMPLATE, "challenge-advance"))
                .get()
                .extracting(RepositoryNameReservationEntity::getRepositoryName)
                .isEqualTo("suma-prof-2");
        assertThat(reservations.existsByCanonicalRepositoryName("suma-prof")).isFalse();
        assertThat(challenges.findById("challenge-advance").orElseThrow().getRepositorySlug())
                .isEqualTo("suma-prof-2");
    }

    @Test
    void freesTheOldNameAfterAdvancing() {
        seedChallenge("challenge-free-old", "suma-prof", ProvisioningStatus.PROVISIONING);
        naming.reserveTemplateName("challenge-free-old", "suma", "prof");
        naming.reserveNextTemplateName("challenge-free-old", List.of("suma-prof"));

        String reused = naming.reserveTemplateName("challenge-new-owner", "suma", "prof");

        assertThat(reused).isEqualTo("suma-prof");
    }

    @Test
    void keepsTheReservationWhenTheProviderNameIsFree() {
        seedChallenge("challenge-free", "suma-prof", ProvisioningStatus.PROVISIONING);
        naming.reserveTemplateName("challenge-free", "suma", "prof");

        assertThat(naming.reserveNextTemplateName("challenge-free", List.of("otro-repo")))
                .isEqualTo("suma-prof");
    }

    @Test
    void forbidsAdvancingAMaterializedChallenge() {
        seedChallenge("challenge-ready", "suma-prof", ProvisioningStatus.READY);
        naming.reserveTemplateName("challenge-ready", "suma", "prof");

        assertThatThrownBy(() -> naming.reserveNextTemplateName("challenge-ready", List.of("suma-prof")))
                .isInstanceOf(RepositoryConflictException.class);
        assertThat(challenges.findById("challenge-ready").orElseThrow().getRepositorySlug())
                .isEqualTo("suma-prof");
    }

    @Test
    void forbidsAdvancingWhenThePersistedSlugDoesNotMatchTheReservation() {
        seedChallenge("challenge-inconsistent", "otro-repo", ProvisioningStatus.PROVISIONING);
        naming.reserveTemplateName("challenge-inconsistent", "suma", "prof");

        assertThatThrownBy(() -> naming.reserveNextTemplateName("challenge-inconsistent", List.of("suma-prof")))
                .isInstanceOf(RepositoryConflictException.class);
    }

    @Test
    void reservesAttemptOrdinalsPerStudentAndChallenge() {
        seedChallenge("challenge-attempts", "suma-prof", ProvisioningStatus.READY);
        seedChallenge("challenge-other", "resta-prof", ProvisioningStatus.READY);

        AttemptRepositoryName first = naming.reserveAttemptName("attempt-1", "challenge-attempts", "student-1",
                "12345678");
        AttemptRepositoryName second = naming.reserveAttemptName("attempt-2", "challenge-attempts", "student-1",
                "12345678");
        AttemptRepositoryName otherStudent = naming.reserveAttemptName("attempt-3", "challenge-attempts", "student-2",
                "87654321");
        AttemptRepositoryName otherChallenge = naming.reserveAttemptName("attempt-4", "challenge-other", "student-1",
                "12345678");

        assertThat(first.name()).isEqualTo("suma-prof-12345678-1");
        assertThat(second.name()).isEqualTo("suma-prof-12345678-2");
        assertThat(otherStudent.name()).isEqualTo("suma-prof-87654321-1");
        assertThat(otherChallenge.name()).isEqualTo("resta-prof-12345678-1");
    }

    @Test
    void replaysTheSameAttemptReservation() {
        seedChallenge("challenge-attempt-replay", "suma-prof", ProvisioningStatus.READY);
        AttemptRepositoryName first = naming.reserveAttemptName("attempt-replay", "challenge-attempt-replay",
                "student-1", "12345678");
        long before = reservations.count();

        AttemptRepositoryName replayed = naming.reserveAttemptName("attempt-replay", "challenge-attempt-replay",
                "student-1", "12345678");

        assertThat(replayed).isEqualTo(first);
        assertThat(reservations.count()).isEqualTo(before);
    }

    @Test
    void rejectsAReplayForAnotherOwner() {
        seedChallenge("challenge-replay-a", "suma-prof", ProvisioningStatus.READY);
        seedChallenge("challenge-replay-b", "resta-prof", ProvisioningStatus.READY);
        naming.reserveAttemptName("attempt-owner", "challenge-replay-a", "student-1", "12345678");

        assertThatThrownBy(() -> naming.reserveAttemptName("attempt-owner", "challenge-replay-b", "student-1",
                "12345678"))
                .isInstanceOf(RepositoryConflictException.class);
    }

    @Test
    void preservesTheLegajoCaseAndReachesTheExactHundredCharacterBudget() {
        String slug = "a".repeat(75);
        String legajo = "B".repeat(20);
        seedChallenge("challenge-budget", slug, ProvisioningStatus.READY);
        reservations.saveAndFlush(RepositoryNameReservationEntity.attempt(
                "previous-name", "attempt-previous", "challenge-budget", "student-budget", 998));

        AttemptRepositoryName name = naming.reserveAttemptName("attempt-budget", "challenge-budget",
                "student-budget", legajo);

        assertThat(name.name()).isEqualTo(slug + "-" + legajo + "-999");
        assertThat(name.name()).hasSize(100);
    }

    @Test
    void rejectsAnUnrepresentableLegajoWithoutReservingAnything() {
        seedChallenge("challenge-legajo", "suma-prof", ProvisioningStatus.READY);
        long before = reservations.count();

        assertThatThrownBy(() -> naming.reserveAttemptName("attempt-legajo", "challenge-legajo", "student-1",
                "b".repeat(21)))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> naming.reserveAttemptName("attempt-legajo", "challenge-legajo", "student-1",
                "123 456"))
                .isInstanceOf(InvalidRepositoryNameException.class);

        assertThat(reservations.count()).isEqualTo(before);
    }

    @Test
    void rejectsTheThousandthOrdinal() {
        seedChallenge("challenge-exhausted", "suma-prof", ProvisioningStatus.READY);
        reservations.saveAndFlush(RepositoryNameReservationEntity.attempt(
                "previous-name", "attempt-previous", "challenge-exhausted", "student-1", 999));

        assertThatThrownBy(() -> naming.reserveAttemptName("attempt-1000", "challenge-exhausted", "student-1",
                "12345678"))
                .isInstanceOf(AttemptOrdinalExhaustedException.class);
        assertThat(reservations.findByKindAndOwnerId(Kind.ATTEMPT, "attempt-1000")).isEmpty();
    }

    @Test
    void rejectsAnAttemptNameAlreadyTakenInTheSharedNamespace() {
        seedChallenge("challenge-shared", "suma-prof", ProvisioningStatus.READY);
        reservations.saveAndFlush(RepositoryNameReservationEntity.template(
                "suma-prof-AbC-1", "challenge-template", "suma", "prof"));

        assertThatThrownBy(() -> naming.reserveAttemptName("attempt-shared", "challenge-shared", "student-1",
                "AbC"))
                .isInstanceOf(RepositoryConflictException.class);
        assertThat(reservations.findByKindAndOwnerId(Kind.ATTEMPT, "attempt-shared")).isEmpty();
    }

    @Test
    void requiresAChallengeSlugAndAnExistingChallenge() {
        seedChallenge("challenge-legacy", "suma-prof", ProvisioningStatus.READY);
        jdbc.update("update practical_challenges set repository_slug = null where practical_challenge_id = ?",
                "challenge-legacy");

        assertThatThrownBy(() -> naming.reserveAttemptName("attempt-legacy", "challenge-legacy", "student-1",
                "12345678"))
                .isInstanceOf(InvalidRepositoryNameException.class);
        assertThatThrownBy(() -> naming.reserveAttemptName("attempt-missing", "challenge-unknown", "student-1",
                "12345678"))
                .isInstanceOf(InvalidRepositoryNameException.class);
    }

    private void seedChallenge(String id, String slug, ProvisioningStatus status) {
        String languageName = "JAVA-SVC-" + LANGUAGE_SEQUENCE.incrementAndGet();
        jdbc.update("insert into languages (language_id, name) values (?, ?)", "lang-" + id, languageName);
        jdbc.update("insert into profiles (profile_id, name, language_id, version, is_active) "
                + "values (?, 'Java', ?, 1, true)", "profile-" + id, "lang-" + id);
        jdbc.update("insert into challenge_types (challenge_type_id, profile_id, modification_datetime, version, "
                + "is_active, allow_multifile, frontend_kind) values (?, ?, now(), 1, true, false, 'NONE')",
                "type-" + id, "profile-" + id);
        jdbc.update("insert into practical_challenges (practical_challenge_id, challenge_id, challenge_type_id, "
                + "statement, repository_url, repository_slug, user_creator_id, creation_datetime, version, "
                + "provisioning_status, provisioning_attempts) "
                + "values (?, ?, ?, 'statement', ?, ?, 'professor-1', now(), 1, ?, 0)",
                id, id, "type-" + id, "https://git.test/org/" + id, slug, status.name());
    }
}
