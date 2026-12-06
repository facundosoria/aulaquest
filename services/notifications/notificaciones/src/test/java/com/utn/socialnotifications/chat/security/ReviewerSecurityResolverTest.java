package com.utn.socialnotifications.chat.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

/** Who is reviewing: the signed-in principal first, then the gateway header, then a bearer id. */
class ReviewerSecurityResolverTest {

    private final ReviewerSecurityResolver resolver = new ReviewerSecurityResolver();
    private final UUID id = UUID.randomUUID();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void theGatewayPrincipalWins() {
        signIn(new GatewayPrincipal("user", id.toString()));

        assertThat(resolver.resolveReviewerId(UUID.randomUUID().toString(), null)).isEqualTo(id);
    }

    @Test
    void aStringPrincipalIsReadToo() {
        signIn(id.toString());

        assertThat(resolver.resolveReviewerId(null, null)).isEqualTo(id);
    }

    @Test
    void anUnreadablePrincipalFallsBackToTheHeader() {
        signIn("not-a-uuid");

        assertThat(resolver.resolveReviewerId(" " + id + " ", null)).isEqualTo(id);
    }

    @Test
    void aPrincipalWithoutSubjectOrOfAnotherKindFallsBackToo() {
        signIn(new GatewayPrincipal("service", null));
        assertThat(resolver.resolveReviewerId(id.toString(), null)).isEqualTo(id);

        signIn(42);
        assertThat(resolver.resolveReviewerId(id.toString(), null)).isEqualTo(id);
    }

    @Test
    void anUnauthenticatedContextIsIgnored() {
        final TestingAuthenticationToken anonymous = new TestingAuthenticationToken(UUID.randomUUID().toString(), null);
        anonymous.setAuthenticated(false);
        SecurityContextHolder.getContext().setAuthentication(anonymous);

        assertThat(resolver.resolveReviewerId(id.toString(), null)).isEqualTo(id);
    }

    @Test
    void aMalformedHeaderIsRefused() {
        assertThrows(MissingUserIdentityException.class, () -> resolver.resolveReviewerId("abc", null));
    }

    @Test
    void aBearerIdIsTheLastResort() {
        assertThat(resolver.resolveReviewerId(" ", "Bearer " + id)).isEqualTo(id);
    }

    @Test
    void withoutAnyIdentityItIsRefused() {
        assertThrows(MissingUserIdentityException.class, () -> resolver.resolveReviewerId(null, null));
        assertThrows(MissingUserIdentityException.class, () -> resolver.resolveReviewerId(null, "Basic abc"));
        assertThrows(MissingUserIdentityException.class, () -> resolver.resolveReviewerId(null, "Bearer jwt.token"));
    }

    @Test
    void rolesComeFromTheContextOrTheHeader() {
        assertThat(resolver.isAdmin("STUDENT, admin")).isTrue();
        assertThat(resolver.isAdmin("ROLE_ADMIN")).isTrue();
        assertThat(resolver.isAdmin(null)).isFalse();
        assertThat(resolver.isAdmin(" ")).isFalse();
        assertThat(resolver.isProfessor("professor")).isTrue();
        assertThat(resolver.isProfessor("STUDENT")).isFalse();

        signIn(id.toString(), "ROLE_PROFESSOR");
        assertThat(resolver.isProfessor(null)).isTrue();
        assertThat(resolver.isAdmin(null)).isFalse();

        signIn(id.toString(), "admin");
        assertThat(resolver.isAdmin(null)).isTrue();
    }

    private static void signIn(final Object principal, final String... roles) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, AuthorityUtils.createAuthorityList(roles)));
    }
}
