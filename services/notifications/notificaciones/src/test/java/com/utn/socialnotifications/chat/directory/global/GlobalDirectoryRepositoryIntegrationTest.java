package com.utn.socialnotifications.chat.directory.global;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The directory queries against PostgreSQL with the Flyway chain: who is listed, the search, the
 * course filter, the order, the paging and the deactivation of the accounts a pass did not see.
 */
class GlobalDirectoryRepositoryIntegrationTest extends ChatPostgresIntegrationTest {

    private static final Instant AT = Instant.parse("2026-10-22T10:00:00Z");
    private static final UUID ME = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();

    @Autowired
    private DirectoryPersonRepository people;

    @Autowired
    private CourseProjectionRepository courses;

    @Autowired
    private CourseMembershipProjectionRepository memberships;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanUp() {
        memberships.deleteAll();
        courses.deleteAll();
        people.deleteAll();
    }

    @Test
    void listsActiveStudentsAndProfessorsByNameWithoutTheCaller() {
        save(ME, "Yo", "Mismo", "STUDENT", "ACTIVE");
        final UUID zoe = save(UUID.randomUUID(), "Zoe", "Álvarez", "STUDENT", "ACTIVE");
        final UUID bruno = save(UUID.randomUUID(), "Bruno", "Ibáñez", "PROFESSOR", "ACTIVE");
        save(UUID.randomUUID(), "Ada", "Admin", "ADMIN", "ACTIVE");
        save(UUID.randomUUID(), "Carla", "Baja", "STUDENT", "INACTIVE");

        assertEquals(List.of(zoe, bruno), ids(people.findListed(ME, "{}", PageRequest.of(0, 20))));
    }

    @Test
    void findsByEveryWordInAnyOrderWithoutAccents() {
        final UUID sofia = save(UUID.randomUUID(), "Sofía", "Peña Gómez", "STUDENT", "ACTIVE");
        save(UUID.randomUUID(), "Sofía", "Ruiz", "STUDENT", "ACTIVE");

        assertEquals(List.of(sofia), ids(people.findListed(ME, words("gomez SOFIA"), PageRequest.of(0, 20))));
        assertEquals(List.of(sofia), ids(people.findListed(ME, words("pena"), PageRequest.of(0, 20))));
        assertEquals(List.of(), ids(people.findListed(ME, words("perez"), PageRequest.of(0, 20))));
    }

    @Test
    void narrowsToTheActiveMembersOfACourse() {
        courses.save(new CourseProjection(COURSE, UUID.randomUUID(), CourseStatus.ACTIVE, AT));
        final UUID member = save(UUID.randomUUID(), "Ana", "Gómez", "STUDENT", "ACTIVE");
        final UUID left = save(UUID.randomUUID(), "Luis", "Pérez", "STUDENT", "ACTIVE");
        save(UUID.randomUUID(), "Otro", "Curso", "STUDENT", "ACTIVE");
        memberships.save(new CourseMembershipProjection(COURSE, member, ParticipantRole.STUDENT, AT));
        final CourseMembershipProjection gone = new CourseMembershipProjection(COURSE, left,
                ParticipantRole.STUDENT, AT);
        gone.deactivate(AT);
        memberships.save(gone);

        assertEquals(List.of(member), ids(people.findListedInCourse(ME, COURSE, "{}", PageRequest.of(0, 20))));
    }

    @Test
    void pagesAndCounts() {
        for (int i = 0; i < 5; i++) {
            save(UUID.randomUUID(), "Persona", "Apellido " + i, "STUDENT", "ACTIVE");
        }

        final Page<DirectoryPerson> second = people.findListed(ME, "{}", PageRequest.of(1, 2));

        assertEquals(5, second.getTotalElements());
        assertEquals(3, second.getTotalPages());
        assertEquals("Persona Apellido 2", second.getContent().get(0).fullName());
    }

    @Test
    void tellsWhoIsListedForPresence() {
        final UUID student = save(UUID.randomUUID(), "Ana", "Gómez", "STUDENT", "ACTIVE");
        final UUID admin = save(UUID.randomUUID(), "Ada", "Admin", "ADMIN", "ACTIVE");
        final UUID inactive = save(UUID.randomUUID(), "Carla", "Baja", "PROFESSOR", "INACTIVE");

        assertEquals(List.of(student), people.findListedIds(List.of(student, admin, inactive, UUID.randomUUID())));
    }

    @Test
    void deactivatesOnlyTheAccountsThePassDidNotSee() {
        final UUID stale = UUID.randomUUID();
        final UUID fresh = UUID.randomUUID();
        save(stale, "Viejo", "Dato", "STUDENT", "ACTIVE", AT.minusSeconds(3600));
        save(fresh, "Nuevo", "Dato", "STUDENT", "ACTIVE", AT.plusSeconds(1));

        final Integer changed = new TransactionTemplate(transactionManager).execute(status -> people.deactivateNotSeenSince(AT, AT.plusSeconds(5)));

        assertEquals(1, changed);
        assertEquals(DirectoryPerson.INACTIVE, people.findById(stale).orElseThrow().getAccountStatus());
        assertEquals(DirectoryPerson.ACTIVE, people.findById(fresh).orElseThrow().getAccountStatus());
    }

    @Test
    void anAccountUsersStillReportsButCannotBeReadIsKeptAndComesBackActive() {
        final UUID unreadable = UUID.randomUUID();
        final UUID wronglyDeactivated = UUID.randomUUID();
        final UUID gone = UUID.randomUUID();
        save(unreadable, "Sin", "Organizacion", "STUDENT", "ACTIVE", AT.minusSeconds(3600));
        save(wronglyDeactivated, "Dado", "DeBaja", "PROFESSOR", "INACTIVE", AT.minusSeconds(3600));
        save(gone, "Ya", "NoEsta", "STUDENT", "ACTIVE", AT.minusSeconds(3600));
        final TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        final Integer kept = transaction.execute(status ->
                people.markSeenActive(List.of(unreadable, wronglyDeactivated), AT.plusSeconds(1)));
        final Integer changed = transaction.execute(status -> people.deactivateNotSeenSince(AT, AT.plusSeconds(5)));

        assertEquals(2, kept);
        assertEquals(1, changed);
        assertEquals(DirectoryPerson.ACTIVE, people.findById(unreadable).orElseThrow().getAccountStatus());
        assertEquals(DirectoryPerson.ACTIVE, people.findById(wronglyDeactivated).orElseThrow().getAccountStatus());
        assertEquals("Dado DeBaja", people.findById(wronglyDeactivated).orElseThrow().fullName());
        assertEquals(DirectoryPerson.INACTIVE, people.findById(gone).orElseThrow().getAccountStatus());
    }

    @Test
    void tellsWhetherAnybodyIsActive() {
        save(UUID.randomUUID(), "Dado", "DeBaja", "STUDENT", "INACTIVE");
        assertFalse(people.existsByAccountStatus(DirectoryPerson.ACTIVE));

        save(UUID.randomUUID(), "Ana", "Activa", "STUDENT", "ACTIVE");
        assertTrue(people.existsByAccountStatus(DirectoryPerson.ACTIVE));
    }

    private UUID save(final UUID id, final String first, final String last, final String role, final String status) {
        return save(id, first, last, role, status, AT);
    }

    private UUID save(final UUID id, final String first, final String last, final String role, final String status,
                      final Instant syncedAt) {
        final DirectoryPerson person = new DirectoryPerson(id);
        person.apply(first, last, role, status, syncedAt);
        people.save(person);
        return id;
    }

    private static String words(final String term) {
        return SearchText.arrayLiteral(SearchText.tokens(term));
    }

    private static List<UUID> ids(final Page<DirectoryPerson> page) {
        return page.getContent().stream().map(DirectoryPerson::getUserId).toList();
    }
}
