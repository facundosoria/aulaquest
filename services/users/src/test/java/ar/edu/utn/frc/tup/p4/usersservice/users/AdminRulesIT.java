package ar.edu.utn.frc.tup.p4.usersservice.users;

import ar.edu.utn.frc.tup.p4.usersservice.support.FakeBackoffice;
import ar.edu.utn.frc.tup.p4.usersservice.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.usersservice.auth.TestOtpSpy;
import ar.edu.utn.frc.tup.p4.usersservice.auth.store.TokenStore;
import ar.edu.utn.frc.tup.p4.usersservice.auth.twofactor.SecondFactorProvider;
import ar.edu.utn.frc.tup.p4.usersservice.shared.events.entities.OutboxEvent;
import ar.edu.utn.frc.tup.p4.usersservice.shared.web.ApiException;
import ar.edu.utn.frc.tup.p4.usersservice.users.dto.AdminDeactivationRequest;
import ar.edu.utn.frc.tup.p4.usersservice.users.dto.UserListItemResponse;
import ar.edu.utn.frc.tup.p4.usersservice.users.entities.Organization;
import ar.edu.utn.frc.tup.p4.usersservice.users.entities.UserPackAssignment;
import ar.edu.utn.frc.tup.p4.usersservice.users.entities.User;
import ar.edu.utn.frc.tup.p4.usersservice.users.enums.AccountStatus;
import ar.edu.utn.frc.tup.p4.usersservice.users.enums.Role;
import ar.edu.utn.frc.tup.p4.usersservice.users.permissions.FactoryPack;
import ar.edu.utn.frc.tup.p4.usersservice.users.repositories.OrganizationRepository;
import ar.edu.utn.frc.tup.p4.usersservice.users.repositories.PermissionPackRepository;
import ar.edu.utn.frc.tup.p4.usersservice.users.repositories.UserPackAssignmentRepository;
import ar.edu.utn.frc.tup.p4.usersservice.users.repositories.UserRepository;
import ar.edu.utn.frc.tup.p4.usersservice.users.services.UserService;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * WARNING: this class DEACTIVATES every active ADMIN before each test, and it
 * is the only place in the suite that does so. The rule under test is global
 * (lockActive(ADMIN).size() <= 1), so unique emails are not enough: no ADMIN
 * from another test may stay active while this one runs.
 *
 * It deactivates instead of deleting because rows are never physically removed
 * (audit): `repo.deleteAll()` is rejected by the audit listener.
 *
 * There is ONE database, shared by every test class without cleanup between
 * them. If a class needs its rows to survive another class, it will not work:
 * do not depend on execution order.
 */
@Import({TestOtpSpy.Config.class, FakeBackoffice.Config.class})   // every deactivation needs a REAL second factor
class AdminRulesIT extends AbstractIntegrationTest {

    @Autowired ar.edu.utn.frc.tup.p4.usersservice.users.permissions.FactoryPackSeeder packSeeder;
    @Autowired ar.edu.utn.frc.tup.p4.usersservice.users.permissions.InitialPackAssignment initialPacks;

    /** Gives the saved account the factory pack of its role, as account creation does. */
    private User withPack(User saved) {
        packSeeder.seed();
        initialPacks.forRole(saved.getId(), saved.getRole());
        return saved;
    }

    @Autowired UserService users;
    @Autowired UserRepository repo;
    @Autowired PermissionPackRepository permissionPacks;
    @Autowired UserPackAssignmentRepository packAssignments;
    @Autowired OrganizationRepository organizations;
    @Autowired PasswordEncoder encoder;
    @Autowired SecondFactorProvider secondFactor;
    @Autowired TestOtpSpy otpSpy;
    @Autowired TokenStore tokens;

    @BeforeEach
    void deactivate_existing_admins() {
        List<User> activeAdmins = repo.findByDeletedAtIsNullOrderByCreatedAtDesc().stream()
                .filter(user -> user.getRole() == Role.ADMIN)
                .toList();
        activeAdmins.forEach(User::deactivate);
        repo.saveAllAndFlush(activeAdmins);
        String slug = "ar" + java.util.UUID.randomUUID().toString().substring(0, 8);
        organizationId = organizations.save(Organization.create(slug, "Admin rules " + slug)).getId();
    }

    private User admin(String email) {
        User u = User.createAdminForOrganization(organizationId, "Ad", "Min", email,
                encoder.encode("validpassword1"), "v1");
        u.changePassword(encoder.encode("validpassword1"));   // clears mustChangePassword
        return withPack(repo.saveAndFlush(u));
    }

    private java.util.UUID organizationId;

    // Each test uses its own organization so directory assertions stay isolated.
    private User inOrganization(Role role, String email) {
        User u = role == Role.ADMIN
                ? User.createAdminForOrganization(organizationId, "First", "Last", email,
                        encoder.encode("validpassword1"), "v1")
                : User.createForOrganization(organizationId, "First", "Last", email,
                        encoder.encode("validpassword1"), role, "v1");
        u.forceStatusForTest(ar.edu.utn.frc.tup.p4.usersservice.users.enums.AccountStatus.ACTIVE);
        return withPack(repo.saveAndFlush(u));
    }

    private User withRole(Role role, String email) {
        User u = User.createForOrganization(organizationId, "First", "Last", email,
                encoder.encode("validpassword1"), role, "v1");
        return withPack(repo.saveAndFlush(u));
    }

    /**
     * A request that does NOT carry a usable second factor. Only good for the
     * cases rejected BEFORE the code is checked (role scope, self-target,
     * written confirmation) and for proving that a made-up code is refused.
     * Anything that is meant to succeed has to use {@link #reinforced}.
     */
    private AdminDeactivationRequest confirmation(String username) {
        return new AdminDeactivationRequest("validpassword1", "123456", username);
    }

    /**
     * The full RF-ROL-06 request: it triggers a real challenge for the actor
     * and reads the code out of the email, exactly as the screen does through
     * the login endpoint right before confirming.
     */
    private AdminDeactivationRequest reinforced(User actor, String username) {
        secondFactor.generateChallenge(actor.getId(), actor.getEmail(), actor.getFirstNames());
        return new AdminDeactivationRequest("validpassword1", otpSpy.lastCode(), username);
    }

    @Test
    void the_platform_cannot_be_left_without_an_ADMIN() {
        User onlyAdmin = admin("usuario203@example.com");
        assertThatThrownBy(() -> users.deactivate(onlyAdmin.getId(), onlyAdmin.getId(),
                confirmation("usuario203@example.com")))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void an_ADMIN_cannot_deactivate_itself() {
        admin("usuario22@example.com");
        User a = admin("usuario204@example.com");
        assertThatThrownBy(() -> users.deactivate(a.getId(), a.getId(), confirmation("usuario204@example.com")))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void ADMIN_deactivation_requires_written_username_confirmation() {
        User actor = admin("usuario205@example.com");
        User target = admin("usuario206@example.com");
        assertThatThrownBy(() -> users.deactivate(actor.getId(), target.getId(),
                confirmation("usuario207@example.com")))
                .isInstanceOf(ApiException.class);

        users.deactivate(actor.getId(), target.getId(), reinforced(actor, "usuario206@example.com"));
        assertThat(repo.findById(target.getId()))
                .get().extracting(User::getAccountStatus).isEqualTo(AccountStatus.DEACTIVATED);
    }

    @Test
    void deactivation_requires_a_valid_second_factor() {
        User actor = admin("usuario208@example.com");
        User target = admin("usuario209@example.com");

        // Everything else about this request is correct: right password, right
        // written confirmation. Only the code is made up — which is exactly
        // what USED to be accepted, because nothing read the field.
        assertThatThrownBy(() -> users.deactivate(actor.getId(), target.getId(),
                confirmation("usuario209@example.com")))
                .isInstanceOf(ApiException.class);

        assertThat(repo.findById(target.getId()))
                .get().extracting(User::getAccountStatus).isNotEqualTo(AccountStatus.DEACTIVATED);
    }

    /**
     * The reinforcement is about WHO IS ASKING, so it does not depend on the
     * target's role. It used to run only when the target was an ADMIN, which
     * left every STUDENT, PROFESSOR and GESTOR account deactivatable with a
     * session and nothing else.
     */
    @Test
    void a_NON_ADMIN_target_also_requires_the_reinforced_confirmation() {
        User manager = withRole(Role.GESTOR, "usuario210@example.com");
        User professor = withRole(Role.PROFESSOR, "usuario211@example.com");

        // Made-up code, everything else right.
        assertThatThrownBy(() -> users.deactivate(manager.getId(), professor.getId(),
                confirmation("usuario211@example.com")))
                .isInstanceOf(ApiException.class);

        // Wrong password, real code.
        assertThatThrownBy(() -> {
            AdminDeactivationRequest good = reinforced(manager, "usuario211@example.com");
            users.deactivate(manager.getId(), professor.getId(),
                    new AdminDeactivationRequest("not-the-password", good.twoFactorCode(),
                            "usuario211@example.com"));
        }).isInstanceOf(ApiException.class);

        // Wrong written confirmation.
        assertThatThrownBy(() -> users.deactivate(manager.getId(), professor.getId(),
                reinforced(manager, "usuario212@example.com")))
                .isInstanceOf(ApiException.class);

        assertThat(repo.findById(professor.getId()))
                .get().extracting(User::getAccountStatus).isNotEqualTo(AccountStatus.DEACTIVATED);

        // And with all three right, it goes through.
        users.deactivate(manager.getId(), professor.getId(),
                reinforced(manager, "usuario211@example.com"));
        assertThat(repo.findById(professor.getId()))
                .get().extracting(User::getAccountStatus).isEqualTo(AccountStatus.DEACTIVATED);
    }

    @Test
    void a_second_factor_code_is_single_use() {
        User actor = admin("usuario213@example.com");
        User first = admin("usuario214@example.com");
        User second = admin("usuario215@example.com");

        AdminDeactivationRequest used = reinforced(actor, "usuario214@example.com");
        users.deactivate(actor.getId(), first.getId(), used);

        // The same code against a second target: the OTP was consumed
        // atomically, so one challenge buys exactly one destructive action.
        assertThatThrownBy(() -> users.deactivate(actor.getId(), second.getId(),
                new AdminDeactivationRequest("validpassword1", used.twoFactorCode(),
                        "usuario215@example.com")))
                .isInstanceOf(ApiException.class);

        assertThat(repo.findById(second.getId()))
                .get().extracting(User::getAccountStatus).isNotEqualTo(AccountStatus.DEACTIVATED);
    }

    @Test
    void deactivation_closes_the_session_of_the_target() {
        User manager = withRole(Role.GESTOR, "usuario216@example.com");
        User target = withRole(Role.PROFESSOR, "usuario217@example.com");
        tokens.saveSession(target.getId(), "sid-still-open", java.time.Duration.ofMinutes(10));

        users.deactivate(manager.getId(), target.getId(),
                reinforced(manager, target.getEmail()));

        // DEC-22. Without this the person keeps the access token they already
        // hold for up to a full access-ttl: the gateway reads `est` from the
        // token, not from this table.
        assertThat(tokens.findSessionId(target.getId())).isEmpty();
    }

    @Test
    void deactivation_publishes_an_ACCOUNT_DEACTIVATED_event() throws Exception {
        User manager = withRole(Role.GESTOR, "usuario218@example.com");
        User target = withRole(Role.PROFESSOR, "usuario219@example.com");

        users.deactivate(manager.getId(), target.getId(),
                reinforced(manager, target.getEmail()));

        OutboxEvent event = findOutboxEvent(target.getId(), "ACCOUNT_DEACTIVATED");

        // The message key orders every event of the same user on one partition.
        assertThat(event.getMessageKey()).isEqualTo(target.getId().toString());
        assertThat(event.getDestinationTopic()).isEqualTo("users.events");

        // Parsed, not string-matched: the envelope's serialization is not the
        // contract, its fields are (KAFKA-EVENT-CONTRACTS.md).
        JsonNode envelope = outboxEnvelope(event);
        assertThat(envelope.get("event_type").asText()).isEqualTo("ACCOUNT_DEACTIVATED");
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);

        JsonNode payload = envelope.get("payload");
        assertThat(payload.get("user_id").asText()).isEqualTo(target.getId().toString());
        assertThat(payload.get("role").asText()).isEqualTo(Role.PROFESSOR.name());
        assertThat(payload.get("deactivated_by").asText()).isEqualTo(manager.getId().toString());
        assertThat(payload.get("deactivated_at").asText()).isNotBlank();
    }

    /**
     * ONE OPERATOR PER THREAD, and that is not incidental: the second factor is
     * single-use, so one ADMIN cannot have two reinforced deactivations in
     * flight at the same time — the second one dies on the consumed code, never
     * reaching the lock this test is about. Two operators racing is the only
     * shape of this scenario that still exercises lockActive.
     */
    @Test
    void two_CONCURRENT_deactivations_cannot_leave_zero_ADMIN_accounts() throws Exception {
        // EXACTLY TWO, and they deactivate each other. With four ADMINs -- two
        // targets plus two separate operators -- the count never reaches the
        // threshold, so both threads succeed and the test passes with the
        // last-ADMIN lock deleted outright. Cross-deactivating keeps one
        // operator per thread while starting the race at the boundary, which is
        // the only arrangement that can actually fail when the lock is broken.
        User a = admin("usuario220@example.com");
        User b = admin("usuario221@example.com");

        // Both challenges are created BEFORE the race, one per operator, and
        // sequentially: the e-mail spy keeps only the LAST code, so generating
        // them inside the threads would race over the spy instead of over the
        // lock.
        record Attempt(User actor, User target, AdminDeactivationRequest request) { }
        List<Attempt> attempts = List.of(
                new Attempt(b, a, reinforced(b, a.getEmail())),
                new Attempt(a, b, reinforced(a, b.getEmail())));

        var pool = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();

        for (Attempt attempt : attempts) {
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    users.deactivate(attempt.actor().getId(), attempt.target().getId(),
                            attempt.request());
                    successes.incrementAndGet();
                } catch (Exception ignored) { }
            });
        }
        ready.await();
        start.countDown();
        pool.shutdown();
        pool.awaitTermination(30, TimeUnit.SECONDS);

        // EXACTLY one, not "at most two": with two ADMINs racing to remove each
        // other, one must win and the other must hit the lock. `<= 2` was true
        // of a broken lock as well.
        assertThat(successes.get()).isEqualTo(1);
        assertThat(repo.countByRoleAndDeletedAtIsNull(Role.ADMIN)).isEqualTo(1);
    }

    @Test
    void changing_the_last_ADMIN_role_is_also_blocked() {
        User onlyAdmin = admin("usuario222@example.com");
        assertThatThrownBy(() -> users.changeRole(onlyAdmin.getId(), onlyAdmin.getId(), Role.PROFESSOR))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void a_GESTOR_cannot_deactivate_an_ADMIN() {
        User manager = withRole(Role.GESTOR, "usuario223@example.com");
        User target = admin("usuario224@example.com");
        assertThatThrownBy(() -> users.deactivate(manager.getId(), target.getId(),
                confirmation("usuario224@example.com")))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void a_GESTOR_cannot_deactivate_a_STUDENT() {
        User manager = withRole(Role.GESTOR, "usuario225@example.com");
        User target = withRole(Role.STUDENT, "usuario226@example.com");
        assertThatThrownBy(() -> users.deactivate(manager.getId(), target.getId(),
                new AdminDeactivationRequest("na", "na", "na")))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void a_GESTOR_can_deactivate_a_PROFESSOR_or_GESTOR() {
        User manager = withRole(Role.GESTOR, "usuario227@example.com");
        User professor = withRole(Role.PROFESSOR, "usuario228@example.com");
        User otherManager = withRole(Role.GESTOR, "usuario229@example.com");

        // One challenge per deactivation: the code is single-use.
        users.deactivate(manager.getId(), professor.getId(),
                reinforced(manager, professor.getEmail()));
        users.deactivate(manager.getId(), otherManager.getId(),
                reinforced(manager, otherManager.getEmail()));

        assertThat(repo.findById(professor.getId()))
                .get().extracting(User::getAccountStatus).isEqualTo(AccountStatus.DEACTIVATED);
        assertThat(repo.findById(otherManager.getId()))
                .get().extracting(User::getAccountStatus).isEqualTo(AccountStatus.DEACTIVATED);
    }

    @Test
    void a_GESTOR_cannot_grant_or_modify_the_ADMIN_role() {
        User manager = withRole(Role.GESTOR, "usuario230@example.com");
        User admin = admin("usuario231@example.com");
        User professor = withRole(Role.PROFESSOR, "usuario232@example.com");

        assertThatThrownBy(() -> users.changeRole(manager.getId(), admin.getId(), Role.PROFESSOR))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> users.changeRole(manager.getId(), professor.getId(), Role.ADMIN))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void a_GESTOR_cannot_change_a_STUDENT_role() {
        User manager = withRole(Role.GESTOR, "usuario233@example.com");
        User student = withRole(Role.STUDENT, "usuario234@example.com");

        assertThatThrownBy(() -> users.changeRole(manager.getId(), student.getId(), Role.PROFESSOR))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void a_GESTOR_can_move_accounts_between_PROFESSOR_and_GESTOR_without_replacing_the_pack() {
        User manager = withRole(Role.GESTOR, "usuario235@example.com");
        User professor = withRole(Role.PROFESSOR, "usuario236@example.com");
        UUID professorPack = permissionPacks.findByKeyAndOrganizationIdIsNullAndDeletedAtIsNull(
                FactoryPack.PROFESSOR.name()).orElseThrow().getId();
        List<UUID> assignedPacks = packAssignments.findByUserId(professor.getId()).stream()
                .map(UserPackAssignment::getPackId).toList();

        assertThat(assignedPacks).containsExactly(professorPack);

        users.changeRole(manager.getId(), professor.getId(), Role.GESTOR);

        assertThat(repo.findById(professor.getId()))
                .get().extracting(User::getRole).isEqualTo(Role.GESTOR);
        assertThat(packAssignments.findByUserId(professor.getId()).stream()
                .map(UserPackAssignment::getPackId).toList()).containsExactlyElementsOf(assignedPacks);
    }

    @Test
    void role_change_closes_the_session_of_the_target() {
        User manager = withRole(Role.GESTOR, "usuario237@example.com");
        User target = withRole(Role.PROFESSOR, "usuario238@example.com");
        tokens.saveSession(target.getId(), "sid-still-open", java.time.Duration.ofMinutes(10));

        users.changeRole(manager.getId(), target.getId(), Role.GESTOR);

        // Without this, a demoted ADMIN keeps the old ROLE_* on every request
        // until the token expires: the gateway's AccountStateGuard reads the
        // role from the token, not from this table.
        assertThat(tokens.findSessionId(target.getId())).isEmpty();
    }

    @Test
    void role_change_publishes_a_ROLE_CHANGED_event() throws Exception {
        User manager = withRole(Role.GESTOR, "usuario239@example.com");
        User target = withRole(Role.PROFESSOR, "usuario240@example.com");

        users.changeRole(manager.getId(), target.getId(), Role.GESTOR);

        OutboxEvent event = findOutboxEvent(target.getId(), "ROLE_CHANGED");

        assertThat(event.getMessageKey()).isEqualTo(target.getId().toString());
        assertThat(event.getDestinationTopic()).isEqualTo("identity.audit.events");

        JsonNode envelope = outboxEnvelope(event);
        assertThat(envelope.get("event_type").asText()).isEqualTo("ROLE_CHANGED");
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);

        JsonNode payload = envelope.get("payload");
        assertThat(payload.get("user_id").asText()).isEqualTo(target.getId().toString());
        assertThat(payload.get("old_role").asText()).isEqualTo(Role.PROFESSOR.name());
        assertThat(payload.get("new_role").asText()).isEqualTo(Role.GESTOR.name());
        assertThat(payload.get("changed_by").asText()).isEqualTo(manager.getId().toString());
    }

    @Test
    void admin_creation_publishes_an_ACCOUNT_CREATED_BY_ADMIN_event() throws Exception {
        User actor = admin("usuario241@example.com");

        var createdId = users.create(actor.getId(), "New", "Admin",
                "usuario242@example.com", "validpassword1");

        OutboxEvent event = findOutboxEvent(createdId, "ACCOUNT_CREATED_BY_ADMIN");

        assertThat(event.getMessageKey()).isEqualTo(createdId.toString());
        assertThat(event.getDestinationTopic()).isEqualTo("identity.audit.events");

        JsonNode envelope = outboxEnvelope(event);
        assertThat(envelope.get("event_type").asText()).isEqualTo("ACCOUNT_CREATED_BY_ADMIN");
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);

        JsonNode payload = envelope.get("payload");
        assertThat(payload.get("user_id").asText()).isEqualTo(createdId.toString());
        assertThat(payload.get("email").asText()).isEqualTo("usuario242@example.com");
        assertThat(payload.get("role").asText()).isEqualTo(Role.ADMIN.name());
        assertThat(payload.get("created_by").asText()).isEqualTo(actor.getId().toString());
    }

    @Test
    void a_duplicate_email_on_admin_creation_leaves_no_event_in_the_outbox() {
        User actor = admin("usuario243@example.com");
        users.create(actor.getId(), "First", "Admin", "usuario244@example.com", "validpassword1");

        long before = totalOutboxEvents();
        assertThatThrownBy(() -> users.create(actor.getId(), "Second", "Admin",
                "usuario244@example.com", "validpassword1"))
                .isInstanceOf(ApiException.class);

        assertThat(totalOutboxEvents()).isEqualTo(before);
    }

    @Test
    void the_last_ADMIN_role_change_lock_leaves_no_event_in_the_outbox() {
        User onlyAdmin = admin("usuario245@example.com");

        long before = totalOutboxEvents();
        assertThatThrownBy(() -> users.changeRole(onlyAdmin.getId(), onlyAdmin.getId(), Role.PROFESSOR))
                .isInstanceOf(ApiException.class);

        assertThat(totalOutboxEvents()).isEqualTo(before);
    }

    @Test
    void a_GESTOR_list_does_not_include_ADMIN_or_STUDENT_accounts() {
        User manager = inOrganization(Role.GESTOR, "usuario246@example.com");
        User otherManager = inOrganization(Role.GESTOR, "usuario247@example.com");
        User professor = inOrganization(Role.PROFESSOR, "usuario248@example.com");
        inOrganization(Role.ADMIN, "usuario249@example.com");
        inOrganization(Role.STUDENT, "usuario250@example.com");

        List<UserListItemResponse> usersList = users.list(manager.getId());

        assertThat(usersList).extracting(UserListItemResponse::role)
                .containsOnly(Role.PROFESSOR, Role.GESTOR);
        assertThat(usersList).extracting(UserListItemResponse::id)
                .contains(otherManager.getId().toString(), professor.getId().toString());
    }

    @Test
    void a_PROFESSOR_list_does_not_include_ADMIN_or_STUDENT_accounts() {
        User professor = inOrganization(Role.PROFESSOR, "usuario251@example.com");
        User otherProfessor = inOrganization(Role.PROFESSOR, "usuario252@example.com");
        User manager = inOrganization(Role.GESTOR, "usuario253@example.com");
        inOrganization(Role.ADMIN, "usuario254@example.com");
        inOrganization(Role.STUDENT, "usuario255@example.com");

        List<UserListItemResponse> usersList = users.list(professor.getId());

        assertThat(usersList).extracting(UserListItemResponse::role)
                .containsOnly(Role.PROFESSOR, Role.GESTOR);
        assertThat(usersList).extracting(UserListItemResponse::id)
                .contains(otherProfessor.getId().toString(), manager.getId().toString());
    }

    @Test
    void a_STUDENT_list_is_denied() {
        User student = withRole(Role.STUDENT, "usuario256@example.com");

        assertThatThrownBy(() -> users.list(student.getId()))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }
}
