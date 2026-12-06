package ar.edu.utn.frc.tup.p4.dtos.goals;

import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.RestWire;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("GoalResponseDto: professor view serialization and hasContributions computation")
class GoalResponseDtoTest {

    private final ObjectMapper mapper = RestWire.requestMapper();

    @Test
    @DisplayName("hasContributions defaults to true when committedAmount > 0 and false when 0 or null")
    void hasContributionsDefaultLogic() {
        GoalResponseDto withCommitted = GoalResponseDto.builder()
                .committedAmount(new BigDecimal("100.00"))
                .build();
        assertThat(withCommitted.hasContributions()).isTrue();

        GoalResponseDto zeroCommitted = GoalResponseDto.builder()
                .committedAmount(BigDecimal.ZERO)
                .build();
        assertThat(zeroCommitted.hasContributions()).isFalse();

        GoalResponseDto nullCommitted = GoalResponseDto.builder()
                .committedAmount(null)
                .build();
        assertThat(nullCommitted.hasContributions()).isFalse();

        GoalResponseDto explicitFalse = GoalResponseDto.builder()
                .committedAmount(new BigDecimal("100.00"))
                .hasContributions(false)
                .build();
        assertThat(explicitFalse.hasContributions()).isFalse();
    }

    @Test
    @DisplayName("JSON round-trip serializes all fields in explicit snake_case and preserves data")
    void jsonRoundTrip() throws Exception {
        LocalDateTime closesAt = LocalDateTime.of(2026, 12, 1, 23, 59, 59);
        LocalDateTime publishedAt = LocalDateTime.of(2026, 10, 16, 12, 0, 0);

        GoalResponseDto dto = GoalResponseDto.builder()
                .goalId(101L)
                .title("Meta Servidor")
                .description("Fondos para nuevo servidor")
                .benefitType(GoalBenefitType.ITEM)
                .rewardItem(GoalRewardItemDto.builder()
                        .sourceOfferId(7L)
                        .templateId("tpl-shield")
                        .itemType(ItemType.SHIELD)
                        .customName("Escudo")
                        .customDescription("Desc")
                        .build())
                .externalBenefit(null)
                .targetAmount(new BigDecimal("2000.00"))
                .contributionMode(GoalContributionMode.FREE)
                .minContribution(new BigDecimal("50.00"))
                .maxPerStudent(new BigDecimal("500.00"))
                .fixedAmount(null)
                .closesAt(closesAt)
                .onFailure(GoalFailurePolicy.REFUND)
                .status(GoalStatus.OPEN)
                .committedAmount(new BigDecimal("600.00"))
                .confirmedAmount(new BigDecimal("550.00"))
                .contributorsCount(4)
                .publishedAt(publishedAt)
                .hasContributions(true)
                .build();

        String json = mapper.writeValueAsString(dto);

        assertThat(json)
                .contains("\"goal_id\":101")
                .contains("\"title\":\"Meta Servidor\"")
                .contains("\"description\":\"Fondos para nuevo servidor\"")
                .contains("\"benefit_type\":\"ITEM\"")
                .contains("\"reward_item\":")
                .contains("\"target_amount\":2000.00")
                .contains("\"contribution_mode\":\"FREE\"")
                .contains("\"min_contribution\":50.00")
                .contains("\"max_per_student\":500.00")
                .contains("\"closes_at\":\"2026-12-01T23:59:59\"")
                .contains("\"on_failure\":\"REFUND\"")
                .contains("\"status\":\"OPEN\"")
                .contains("\"committed_amount\":600.00")
                .contains("\"confirmed_amount\":550.00")
                .contains("\"contributors_count\":4")
                .contains("\"published_at\":\"2026-10-16T12:00:00\"")
                .contains("\"has_contributions\":true")
                .doesNotContain("goalId", "benefitType", "rewardItem", "externalBenefit", "targetAmount",
                        "contributionMode", "minContribution", "maxPerStudent", "fixedAmount",
                        "closesAt", "onFailure", "committedAmount", "confirmedAmount", "contributorsCount",
                        "publishedAt", "hasContributions");

        GoalResponseDto read = mapper.readValue(json, GoalResponseDto.class);
        assertThat(read.goalId()).isEqualTo(101L);
        assertThat(read.title()).isEqualTo("Meta Servidor");
        assertThat(read.benefitType()).isEqualTo(GoalBenefitType.ITEM);
        assertThat(read.status()).isEqualTo(GoalStatus.OPEN);
        assertThat(read.targetAmount()).isEqualByComparingTo("2000.00");
        assertThat(read.committedAmount()).isEqualByComparingTo("600.00");
        assertThat(read.confirmedAmount()).isEqualByComparingTo("550.00");
        assertThat(read.contributorsCount()).isEqualTo(4);
        assertThat(read.hasContributions()).isTrue();
    }
}
