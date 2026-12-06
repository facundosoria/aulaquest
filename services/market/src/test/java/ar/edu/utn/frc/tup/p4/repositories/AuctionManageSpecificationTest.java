package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionDraftSort;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The professor's auction list, every state of the course filtered, ordered
 * and paged by the database.
 */
@DataJpaTest
@DisplayName("Staff auction list specification")
class AuctionManageSpecificationTest {

    /** Own course: the H2 database is shared with tests that commit auctions. */
    private static final String COURSE = "cohort-auction-manage";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 9, 22, 12, 0);
    private static final EnumSet<AuctionStatus> ALL = EnumSet.allOf(AuctionStatus.class);
    private static final CourseCatalogOfferEntity SHIELD = CourseCatalogOfferEntity.builder()
            .organizationId(TestOrganizations.ORG_A).id(1L).courseId(COURSE).templateId("tpl-shield")
            .itemType(ItemType.SHIELD).customName("Shield").coinPrice(100).active(true).deleted(false)
            .charges(6).applicableChallenges(ChallengeApplicability.ALL).build();

    @Autowired
    private AuctionRepository repository;

    /** Database id to the name the scenario uses. */
    private final Map<UUID, String> names = new HashMap<>();

    @BeforeEach
    void setUp() {
        save(auction("Escudo largo", AuctionStatus.OPEN, AuctionMode.VISIBLE, NOW.plusHours(2), null));
        save(auction("Elixir", AuctionStatus.OPEN, AuctionMode.BLIND, NOW.plusHours(1), null));
        save(auction("Árbol", AuctionStatus.SCHEDULED, AuctionMode.VISIBLE, null, NOW.plusDays(1)));
        save(auction("Dragón", AuctionStatus.DRAFT, AuctionMode.VISIBLE, null, null));
        save(auction("Escudo cerrado", AuctionStatus.CLOSED, AuctionMode.VISIBLE, NOW.minusHours(1), null));
        save(auction("Cancelada", AuctionStatus.CANCELLED, AuctionMode.VISIBLE, NOW.minusDays(1), null));
        save(auction("Vida", AuctionStatus.MARKED_DESERTED, AuctionMode.BLIND, NOW.minusDays(2), null));
        AuctionEntity foreign = auction("Escudo ajeno", AuctionStatus.OPEN, AuctionMode.VISIBLE, NOW, null);
        foreign.setCourseId("other-cohort");
        save(foreign);
    }

    @Test
    @DisplayName("El orden por defecto: abiertas por cierre, programadas, borradores y terminadas más recientes")
    void scheduleOrder() {
        assertThat(names(find(ALL, null, null, AuctionDraftSort.SCHEDULE, 0, 20))).containsExactly(
                "Elixir", "Escudo largo", "Árbol", "Dragón", "Escudo cerrado", "Cancelada", "Vida");
    }

    @Test
    @DisplayName("Estado, modo y búsqueda sin acentos filtran y los totales cuentan lo filtrado")
    void filtersAndTotals() {
        assertThat(names(find(List.of(AuctionStatus.OPEN), null, null, AuctionDraftSort.SCHEDULE, 0, 20)))
                .containsExactly("Elixir", "Escudo largo");
        assertThat(names(find(ALL, AuctionMode.BLIND, null, AuctionDraftSort.SCHEDULE, 0, 20)))
                .containsExactly("Elixir", "Vida");
        assertThat(names(find(ALL, null, "ARBOL", AuctionDraftSort.SCHEDULE, 0, 20))).containsExactly("Árbol");
        assertThat(names(find(ALL, null, "escudo", AuctionDraftSort.SCHEDULE, 0, 20)))
                .containsExactly("Escudo largo", "Escudo cerrado");
    }

    @Test
    @DisplayName("Una subasta sin fecha va después de las fechadas, igual en H2 y en PostgreSQL")
    void undatedAuctionsGoLast() {
        save(auction("Borrador fechado", AuctionStatus.DRAFT, AuctionMode.VISIBLE, NOW.plusDays(3), null));

        assertThat(names(find(List.of(AuctionStatus.DRAFT), null, null, AuctionDraftSort.SCHEDULE, 0, 20)))
                .containsExactly("Borrador fechado", "Dragón");
    }

    @Test
    @DisplayName("La página trae solo su porción y conserva el total")
    void paging() {
        Page<AuctionEntity> second = find(ALL, null, null, AuctionDraftSort.SCHEDULE, 1, 3);

        assertThat(names(second)).containsExactly("Dragón", "Escudo cerrado", "Cancelada");
        assertThat(second.getTotalElements()).isEqualTo(7);
        assertThat(second.getTotalPages()).isEqualTo(3);
    }

    private Page<AuctionEntity> find(Collection<AuctionStatus> statuses, AuctionMode mode, String search,
                                     AuctionDraftSort sort, int page, int size) {
        return repository.findAll(AuctionManageSpecification.matching(TestOrganizations.ORG_A, COURSE,
                statuses, mode, search, sort), PageRequest.of(page, size));
    }

    private List<String> names(Page<AuctionEntity> page) {
        return page.getContent().stream().map(auction -> names.get(auction.getId())).toList();
    }

    private void save(AuctionEntity auction) {
        AuctionEntity saved = repository.save(auction);
        names.put(saved.getId(), saved.getItemSnapshot().getItemName());
    }

    private static AuctionEntity auction(String name, AuctionStatus status, AuctionMode mode,
                                         LocalDateTime endsAt, LocalDateTime scheduledStartAt) {
        AuctionEntity auction = new AuctionEntity();
        auction.setOrganizationId(TestOrganizations.ORG_A);
        auction.setCourseId(COURSE);
        auction.setCreatedBy("professor-a");
        auction.setMode(mode);
        auction.setStatus(status);
        auction.setScheduledStartAt(scheduledStartAt);
        auction.setStartsAt(endsAt == null ? null : endsAt.minusHours(3));
        auction.setEndsAt(endsAt);
        auction.setItemSnapshot(AuctionItemSnapshot.fromOffer(SHIELD).toBuilder().itemName(name).build());
        return auction;
    }
}
