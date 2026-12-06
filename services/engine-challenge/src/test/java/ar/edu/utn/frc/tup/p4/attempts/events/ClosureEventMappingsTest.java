package ar.edu.utn.frc.tup.p4.attempts.events;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests covering boundary and edge cases for {@link ClosureEventMappings}.
 */
class ClosureEventMappingsTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-10-20T12:00:00Z"), ZoneOffset.UTC);

    @Test
    @DisplayName("categoryOf returns NORMAL when category is null, otherwise returns configured category")
    void categoryOfResolvesDefaultAndExplicit() {
        AttemptEntity entityWithoutCategory = new AttemptEntity();
        entityWithoutCategory.setCategory(null);
        assertThat(ClosureEventMappings.categoryOf(entityWithoutCategory)).isEqualTo(ChallengeCategory.NORMAL);

        AttemptEntity entityWithCategory = new AttemptEntity();
        entityWithCategory.setCategory(ChallengeCategory.RECOVERY);
        assertThat(ClosureEventMappings.categoryOf(entityWithCategory)).isEqualTo(ChallengeCategory.RECOVERY);

        entityWithCategory.setCategory(ChallengeCategory.LLM);
        assertThat(ClosureEventMappings.categoryOf(entityWithCategory)).isEqualTo(ChallengeCategory.LLM);
    }

    @Test
    @DisplayName("attemptType maps all ChallengeCategory enum variants")
    void attemptTypeMapsAllCategories() {
        assertThat(ClosureEventMappings.attemptType(ChallengeCategory.NORMAL)).isEqualTo(AttemptType.NORMAL.name());
        assertThat(ClosureEventMappings.attemptType(ChallengeCategory.RECOVERY)).isEqualTo(AttemptType.LIVES.name());
        assertThat(ClosureEventMappings.attemptType(ChallengeCategory.LLM)).isEqualTo(AttemptType.LLM.name());
    }

    @Test
    @DisplayName("coinsOrZero sets scale to 2 and defaults null to ZERO")
    void coinsOrZeroScalesAppropriately() {
        assertThat(ClosureEventMappings.coinsOrZero(null)).isEqualTo(new BigDecimal("0.00"));
        assertThat(ClosureEventMappings.coinsOrZero(new BigDecimal("15"))).isEqualTo(new BigDecimal("15.00"));
        assertThat(ClosureEventMappings.coinsOrZero(new BigDecimal("10.555"))).isEqualTo(new BigDecimal("10.56"));
    }

    @Test
    @DisplayName("parseItems parses valid UUIDs and ignores non-UUIDs, nulls, or empty strings")
    void parseItemsFiltersNonUuids() {
        assertThat(ClosureEventMappings.parseItems(null)).isEmpty();
        assertThat(ClosureEventMappings.parseItems("")).isEmpty();
        assertThat(ClosureEventMappings.parseItems("   ")).isEmpty();

        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        String jsonArray = "[\"" + first + "\", \"invalid-uuid\", \"" + second + "\"]";

        List<String> parsed = ClosureEventMappings.parseItems(jsonArray);
        assertThat(parsed).containsExactly(first.toString(), second.toString());
    }

    @Test
    @DisplayName("maxAttempts adds the initial attempt to the frozen retries and rejects unfrozen rows")
    void maxAttemptsUsesFrozenRetries() {
        assertThat(ClosureEventMappings.maxAttempts(AttemptEntity.builder().effectiveRetries(0).build())).isEqualTo(1);
        assertThat(ClosureEventMappings.maxAttempts(AttemptEntity.builder().effectiveRetries(3).build())).isEqualTo(4);
        assertThat(ClosureEventMappings.maxAttempts(AttemptEntity.builder()
                .effectiveRetries(1).nodeAllowedRetries(5).build())).isEqualTo(2);
        assertThatThrownBy(() -> ClosureEventMappings.maxAttempts(AttemptEntity.builder().build()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("approvalThreshold returns default when null, otherwise entity value")
    void approvalThresholdHandlesNullAndValues() {
        ChallengeVersionEntity version = new ChallengeVersionEntity();
        version.setApprovalThreshold(null);
        assertThat(ClosureEventMappings.approvalThreshold(version)).isEqualTo(60);

        version.setApprovalThreshold(80);
        assertThat(ClosureEventMappings.approvalThreshold(version)).isEqualTo(80);
    }

    @Test
    @DisplayName("isMandatory evaluates attempt before version, then false fallback")
    void isMandatoryEvaluatesHierarchy() {
        AttemptEntity attemptWithoutMandatory = new AttemptEntity();
        attemptWithoutMandatory.setIsMandatory(null);
        ChallengeVersionEntity version = new ChallengeVersionEntity();

        assertThat(ClosureEventMappings.isMandatory(null, null)).isFalse();
        assertThat(ClosureEventMappings.isMandatory(attemptWithoutMandatory, version)).isFalse();

        version.setMandatory(true);
        assertThat(ClosureEventMappings.isMandatory(attemptWithoutMandatory, version)).isTrue();

        AttemptEntity attemptFalse = new AttemptEntity();
        attemptFalse.setIsMandatory(false);
        assertThat(ClosureEventMappings.isMandatory(attemptFalse, version)).isFalse();

        AttemptEntity attemptTrue = new AttemptEntity();
        attemptTrue.setIsMandatory(true);
        version.setMandatory(false);
        assertThat(ClosureEventMappings.isMandatory(attemptTrue, version)).isTrue();
    }

    @Test
    @DisplayName("toInstant handles null LocalDateTime or converts to instant")
    void toInstantConvertsProperly() {
        assertThat(ClosureEventMappings.toInstant(null, clock)).isNull();

        LocalDateTime ldt = LocalDateTime.of(2026, 10, 20, 12, 0, 0);
        assertThat(ClosureEventMappings.toInstant(ldt, clock)).isEqualTo(Instant.parse("2026-10-20T12:00:00Z"));
    }

    @Test
    @DisplayName("blankToNull trims or nullifies strings")
    void blankToNullBehaviors() {
        assertThat(ClosureEventMappings.blankToNull(null)).isNull();
        assertThat(ClosureEventMappings.blankToNull("")).isNull();
        assertThat(ClosureEventMappings.blankToNull("   ")).isNull();
        assertThat(ClosureEventMappings.blankToNull("  valid  ")).isEqualTo("valid");
    }
}
