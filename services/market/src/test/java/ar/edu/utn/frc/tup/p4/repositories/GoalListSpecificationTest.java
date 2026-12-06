package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.GoalListQuery;
import ar.edu.utn.frc.tup.p4.models.GoalListQuery.Order;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionMode;
import ar.edu.utn.frc.tup.p4.models.enums.GoalFailurePolicy;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class GoalListSpecificationTest {
    private static final UUID ORG = TestOrganizations.ORG_A;

    @Autowired
    private GoalRepository repository;

    private GoalEntity save(String title, GoalStatus status) {
        return save(ORG, title, status);
    }

    private GoalEntity save(UUID organizationId, String title, GoalStatus status) {
        return repository.saveAndFlush(GoalEntity.builder()
                .organizationId(organizationId).courseId("course").professorId("professor").title(title)
                .benefitType(GoalBenefitType.EXTERNAL).contributionMode(GoalContributionMode.FREE)
                .targetAmount(new BigDecimal("1000.00")).confirmedAmount(BigDecimal.ZERO)
                .committedAmount(BigDecimal.ZERO).contributorsCount(0)
                .onFailure(GoalFailurePolicy.REFUND).closesAt(LocalDateTime.of(2026, 12, 1, 0, 0))
                .status(status).deleted(false).build());
    }

    private Page<GoalEntity> find(GoalListQuery query, int page, int size) {
        return repository.findAll(GoalListSpecification.matching(ORG, "course", query, true), PageRequest.of(page, size));
    }

    @Test
    void pagesBeyondOneHundredWithStableTiesAndScopedTotals() {
        for (int index = 0; index < 107; index++) {
            save("Goal " + index, index % 2 == 0 ? GoalStatus.OPEN : GoalStatus.SETTLING);
        }
        save("Draft", GoalStatus.DRAFT);
        save("Finished", GoalStatus.FUNDED);
        GoalEntity deleted = save("Deleted", GoalStatus.OPEN);
        deleted.setDeleted(true);
        repository.saveAndFlush(deleted);
        GoalEntity foreign = save("Foreign", GoalStatus.OPEN);
        foreign.setCourseId("other");
        repository.saveAndFlush(foreign);
        GoalListQuery query = new GoalListQuery(List.of(GoalStatus.OPEN, GoalStatus.SETTLING, GoalStatus.DRAFT),
                null, null, null, Order.CLOSES_AT);

        Page<GoalEntity> previous = find(query, 34, 3);
        Page<GoalEntity> last = find(query, 35, 3);
        assertThat(last.getTotalElements()).isEqualTo(107);
        assertThat(last.getTotalPages()).isEqualTo(36);
        assertThat(last.getContent()).extracting(GoalEntity::getTitle).containsExactly("Goal 105", "Goal 106");
        assertThat(previous.getContent()).extracting(GoalEntity::getId)
                .doesNotContainAnyElementsOf(last.map(GoalEntity::getId).getContent());
    }

    @Test
    void excludesGoalsOfAnotherOrganization() {
        save("Mine", GoalStatus.OPEN);
        save(TestOrganizations.ORG_B, "Foreign org", GoalStatus.OPEN);
        GoalListQuery query = new GoalListQuery(List.of(GoalStatus.OPEN), null, null, null, Order.NAME);
        assertThat(find(query, 0, 10).getContent()).extracting(GoalEntity::getTitle).containsExactly("Mine");
    }

    @Test
    void combinesSearchBenefitAndModeBeforePagingAndEscapesWildcards() {
        save("Escudo", GoalStatus.OPEN);
        GoalEntity wanted = save("Árbol 100%_!", GoalStatus.FORFEITING);
        wanted.setContributionMode(GoalContributionMode.FIXED);
        wanted.setFixedAmount(new BigDecimal("10"));
        repository.saveAndFlush(wanted);
        GoalListQuery query = new GoalListQuery(List.of(GoalStatus.FORFEITING), GoalBenefitType.EXTERNAL,
                List.of(GoalContributionMode.FIXED), "  arbol 100%_! ", Order.NAME);
        assertThat(find(query, 0, 1).getContent()).extracting(GoalEntity::getId).containsExactly(wanted.getId());
        assertThat(find(query, 0, 1).getTotalElements()).isEqualTo(1);
        GoalListQuery noMatch = new GoalListQuery(query.statuses(), GoalBenefitType.ITEM,
                query.contributionModes(), query.search(), query.order());
        assertThat(find(noMatch, 0, 1).getTotalElements()).isZero();
    }

    @Test
    void searchMatchesAccentsOutsideSpanishWithThemselves() {
        GoalEntity wanted = save("Crème brûlée", GoalStatus.OPEN);
        save("Creme", GoalStatus.OPEN);
        GoalListQuery query = new GoalListQuery(List.of(GoalStatus.OPEN), null, null, "CRÈME", null);
        assertThat(find(query, 0, 5).getContent()).extracting(GoalEntity::getId).containsExactly(wanted.getId());
    }

    @Test
    void searchMadeOfControlCharactersIsNoSearch() {
        save("Escudo", GoalStatus.OPEN);
        save("Cofre", GoalStatus.OPEN);
        GoalListQuery query = new GoalListQuery(List.of(GoalStatus.OPEN), null, null, "\u0000", null);
        assertThat(find(query, 0, 5).getTotalElements()).isEqualTo(2);
    }

    @Test
    void searchMatchesStoredDecomposedSpanishAccents() {
        GoalEntity wanted = save("Pra\u0301ctica N\u0303andu\u0301", GoalStatus.OPEN);
        GoalListQuery query = new GoalListQuery(List.of(GoalStatus.OPEN), null, null, "practica ñandu", null);

        assertThat(find(query, 0, 5).getContent()).extracting(GoalEntity::getId).containsExactly(wanted.getId());
    }

    @Test
    void sortsByWholeProgressGloballyWithIdTiebreaker() {
        GoalEntity low = save("Low", GoalStatus.OPEN);
        GoalEntity high = save("High", GoalStatus.OPEN);
        high.setCommittedAmount(new BigDecimal("510"));
        high.setConfirmedAmount(new BigDecimal("510"));
        repository.saveAndFlush(high);
        GoalListQuery query = new GoalListQuery(List.of(GoalStatus.OPEN), null, null, null, Order.PROGRESS);
        assertThat(find(query, 0, 1).getContent()).extracting(GoalEntity::getId).containsExactly(high.getId());
        assertThat(find(query, 1, 1).getContent()).extracting(GoalEntity::getId).containsExactly(low.getId());
    }

    @Test
    void sortsNamesBeforePagingAndExcludesDraftOnlyRequests() {
        save("Zeta", GoalStatus.OPEN);
        GoalEntity first = save("Árbol", GoalStatus.OPEN);
        GoalListQuery names = new GoalListQuery(List.of(GoalStatus.OPEN), null, null, null, Order.NAME);
        assertThat(find(names, 0, 1).getContent()).extracting(GoalEntity::getId).containsExactly(first.getId());
        save("Draft", GoalStatus.DRAFT);
        assertThat(find(new GoalListQuery(List.of(GoalStatus.DRAFT), null, null, null, null), 0, 3)).isEmpty();
    }

    @Test
    void professorDefaultOrderingPutsFinishedGoalsLastAndNewestFirstInsideEachGroup() {
        GoalEntity cancelled = save("Cancelled", GoalStatus.CANCELLED);
        GoalEntity open = save("Open", GoalStatus.OPEN);
        GoalEntity failed = save("Failed", GoalStatus.FAILED);
        GoalEntity draft = save("Draft", GoalStatus.DRAFT);
        GoalEntity settling = save("Settling", GoalStatus.SETTLING);
        GoalEntity funded = save("Funded", GoalStatus.FUNDED);
        GoalListQuery query = new GoalListQuery(List.of(GoalStatus.values()), null, null, null, null);

        Page<GoalEntity> page = repository.findAll(GoalListSpecification.matching(ORG, "course", query, false),
                PageRequest.of(0, 10));

        assertThat(page.getContent()).extracting(GoalEntity::getId).containsExactly(
                funded.getId(), draft.getId(), open.getId(),
                settling.getId(), failed.getId(), cancelled.getId());
    }

    @Test
    void professorDefaultOrderingOverridesClosingDateAndIncludesDrafts() {
        GoalEntity older = save("Older", GoalStatus.OPEN);
        GoalEntity draft = save("New draft", GoalStatus.DRAFT);
        GoalListQuery query = new GoalListQuery(List.of(GoalStatus.values()), null, null, null, null);
        Page<GoalEntity> latest = repository.findAll(GoalListSpecification.matching(ORG, "course", query, false),
                PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "createdAt", "id")));
        assertThat(latest.getTotalElements()).isEqualTo(2);
        assertThat(latest.getContent()).extracting(GoalEntity::getId).containsExactly(draft.getId());
        assertThat(latest.getContent()).extracting(GoalEntity::getId).doesNotContain(older.getId());
    }
}
