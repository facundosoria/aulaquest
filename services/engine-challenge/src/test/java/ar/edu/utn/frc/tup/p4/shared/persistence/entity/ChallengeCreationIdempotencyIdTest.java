package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** The identity Hibernate compares to tell one idempotency claim from another. */
class ChallengeCreationIdempotencyIdTest {
    private static final UUID ORGANIZATION = UUID.randomUUID();
    private static final UUID AUTHOR = UUID.randomUUID();

    private static ChallengeCreationIdempotencyId id(UUID organization, UUID author, String key) {
        ChallengeCreationIdempotencyId id = new ChallengeCreationIdempotencyId();
        ReflectionTestUtils.setField(id, "organizationId", organization);
        ReflectionTestUtils.setField(id, "authorId", author);
        ReflectionTestUtils.setField(id, "idempotencyKey", key);
        return id;
    }

    @Test
    void sameOrganizationAuthorAndKeyAreTheSameClaimWithTheSameHash() {
        ChallengeCreationIdempotencyId first = id(ORGANIZATION, AUTHOR, "key-for-one");
        ChallengeCreationIdempotencyId second = id(ORGANIZATION, AUTHOR, "key-for-one");

        assertThat(first).isEqualTo(first).isEqualTo(second);
        assertThat(first).hasSameHashCodeAs(second);
    }

    @Test
    void changingAnyPartOfTheIdentityMakesAnotherClaim() {
        ChallengeCreationIdempotencyId base = id(ORGANIZATION, AUTHOR, "key-for-one");

        assertThat(base).isNotEqualTo(id(UUID.randomUUID(), AUTHOR, "key-for-one"));
        assertThat(base).isNotEqualTo(id(ORGANIZATION, UUID.randomUUID(), "key-for-one"));
        assertThat(base).isNotEqualTo(id(ORGANIZATION, AUTHOR, "key-for-two"));
    }

    @Test
    void absentPartsAreComparedWithoutFailing() {
        assertThat(id(null, null, null)).isEqualTo(id(null, null, null)).isNotEqualTo(id(ORGANIZATION, AUTHOR, "k"));
        assertThat(id(null, null, null)).hasSameHashCodeAs(id(null, null, null));
    }

    @Test
    void isNeverEqualToNullOrToAnotherType() {
        ChallengeCreationIdempotencyId base = id(ORGANIZATION, AUTHOR, "key-for-one");

        assertThat(base).isNotEqualTo(null).isNotEqualTo("key-for-one");
    }
}
