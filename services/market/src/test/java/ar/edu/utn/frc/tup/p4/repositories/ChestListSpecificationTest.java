package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The professor's chest list with its name search (US #14145, Task #14157), shared by H2 and the
 * PostgreSQL subclass: both engines must fold and escape the same way.
 */
@DataJpaTest
@DisplayName("Chest list specification with name search")
public class ChestListSpecificationTest {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "updatedAt")
            .and(Sort.by(Sort.Direction.DESC, "id"));

    private static final EnumSet<ChestStatus> ALL = EnumSet.allOf(ChestStatus.class);

    private static final String COURSE = "cohort-a";

    @Autowired
    private ChestRepository chestRepository;

    @Autowired
    private EntityManager entityManager;

    @ParameterizedTest
    @ValueSource(strings = {"practica", "PRÁCTICA", "Práctica", "prÁctica", "PRACTICA"})
    void search_should_ignoreCaseAndSpanishAccents(String search) {
        ChestEntity accented = save("Práctica final", ChestStatus.DRAFT);
        ChestEntity upper = save("PRACTICA 2", ChestStatus.PUBLISHED);
        save("Teoría", ChestStatus.DRAFT);

        Page<ChestEntity> page = find(ALL, search, 0, 20);

        assertThat(ids(page)).containsExactlyInAnyOrder(accented.getId(), upper.getId());
        assertThat(page.getTotalElements()).isEqualTo(2);
    }

    @Test
    void search_should_foldEveryAccentedSpanishVowel_andTheDiaeresis() {
        ChestEntity vowels = save("ÁÉÍÓÚ áéíóú Pingüino PINGÜINO", ChestStatus.DRAFT);

        assertThat(ids(find(ALL, "aeiou aeiou pinguino pinguino", 0, 20))).containsExactly(vowels.getId());
        assertThat(ids(find(ALL, "ÁÉÍÓÚ ÁÉÍÓÚ PINGÜINO pingüino", 0, 20))).containsExactly(vowels.getId());
    }

    @ParameterizedTest
    @ValueSource(strings = {"practica", "PRÁCTICA", "Pra\u0301ctica"})
    void search_should_findExistingDecomposedNames(String search) {
        ChestEntity wanted = save("Pra\u0301ctica final", ChestStatus.DRAFT);
        save("Otro", ChestStatus.DRAFT);

        assertThat(ids(find(ALL, search, 0, 20))).containsExactly(wanted.getId());
    }

    @Test
    void search_should_foldDecomposedVowels_andPreserveDecomposedEnye() {
        ChestEntity wanted = save("A\u0301E\u0301I\u0301O\u0301U\u0301 U\u0308 N\u0303andu\u0301", ChestStatus.DRAFT);
        save("aeiou u nandu", ChestStatus.DRAFT);

        assertThat(ids(find(ALL, "aeiou u ñandu", 0, 20))).containsExactly(wanted.getId());
        assertThat(ids(find(ALL, wanted.getName(), 0, 20))).containsExactly(wanted.getId());
    }

    @Test
    void search_should_findCopiedNonSpanishDecomposedAccents() {
        ChestEntity wanted = save("Cre\u0300me", ChestStatus.DRAFT);

        assertThat(ids(find(ALL, wanted.getName(), 0, 20))).containsExactly(wanted.getId());
    }

    @Test
    void search_should_keepTheEnye_distinctFromN() {
        ChestEntity enye = save("Ñandú dorado", ChestStatus.DRAFT);
        ChestEntity plain = save("Nandu plateado", ChestStatus.DRAFT);

        assertThat(ids(find(ALL, "ñandu", 0, 20))).containsExactly(enye.getId());
        assertThat(ids(find(ALL, "ÑANDÚ", 0, 20))).containsExactly(enye.getId());
        assertThat(ids(find(ALL, "nandu", 0, 20))).containsExactly(plain.getId());
    }

    @Test
    void search_should_matchOtherAccents_withThemselves() {
        ChestEntity grave = save("Crème brûlée", ChestStatus.DRAFT);
        ChestEntity plain = save("Creme simple", ChestStatus.DRAFT);

        assertThat(ids(find(ALL, "CRÈME", 0, 20))).containsExactly(grave.getId());
        assertThat(ids(find(ALL, "brûlée", 0, 20))).containsExactly(grave.getId());
        assertThat(ids(find(ALL, "creme", 0, 20))).containsExactly(plain.getId());
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
        "% o|100% oro",
        "_|a_b",
        "a!|¡Hola!",
        "'|O'Brien",
        "\\|C:\\temp",
        "\"|Cofre \"grande\"",
        "0% o|100% oro",
        "a_|a_b",
        "!!|Doble!!",
        "!%|Raro!%",
        "o%|Raro%"
    })
    void search_should_matchWildcardsAndSpecialCharacters_literally(String search, String expected) {
        for (String name : List.of("100% oro", "100 oro", "a_b", "axb", "¡Hola!", "Hola", "O'Brien", "OBrien",
                "C:\\temp", "C:temp", "Cofre \"grande\"", "Cofre grande", "Doble!!", "Doble!", "Raro!%",
                "Raro%", "Plata")) {
            save(name, ChestStatus.DRAFT);
        }

        assertThat(find(ALL, search, 0, 50).getContent()).extracting(ChestEntity::getName).containsExactly(expected);
    }

    @Test
    void search_should_stripOuterSpaces_andKeepInnerOnes() {
        ChestEntity wanted = save("Cofre de oro", ChestStatus.DRAFT);
        save("Cofre  de plata", ChestStatus.DRAFT);

        assertThat(ids(find(ALL, "   cofre de ", 0, 20))).containsExactly(wanted.getId());
        assertThat(ids(find(ALL, "\u2003de oro\t", 0, 20))).containsExactly(wanted.getId());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "\t"})
    void blankSearch_should_beNoSearch(String search) {
        save("Cofre de oro", ChestStatus.DRAFT);
        save("Otro", ChestStatus.PUBLISHED);

        assertThat(find(ALL, search, 0, 20).getTotalElements()).isEqualTo(2);
    }

    @Test
    void search_should_ignoreControlCharacters_insteadOfFailingOnPostgres() {
        ChestEntity wanted = save("Cofre de oro", ChestStatus.DRAFT);
        save("Plata", ChestStatus.DRAFT);

        assertThat(find(ALL, "\u0000", 0, 20).getTotalElements()).isEqualTo(2);
        assertThat(ids(find(ALL, "co\u0000fre", 0, 20))).containsExactly(wanted.getId());
        assertThat(ids(find(ALL, "\u001Boro\u0000", 0, 20))).containsExactly(wanted.getId());
    }

    @Test
    void search_should_combineWithStatus() {
        save("Cofre azul", ChestStatus.PUBLISHED);
        ChestEntity red = save("Cofre rojo", ChestStatus.DRAFT);
        save("Otro borrador", ChestStatus.DRAFT);

        assertThat(ids(find(EnumSet.of(ChestStatus.DRAFT), "cofre", 0, 20))).containsExactly(red.getId());
    }

    @Test
    void search_should_filterBeforePaging_andCountOnlyTheMatches() {
        for (int i = 0; i < 25; i++) {
            save("Cofre " + i, ChestStatus.DRAFT);
        }
        for (int i = 0; i < 10; i++) {
            save("Otro " + i, ChestStatus.DRAFT);
        }

        Page<ChestEntity> last = find(ALL, "cofre", 2, 10);
        Page<ChestEntity> beyond = find(ALL, "cofre", 3, 10);

        assertThat(last.getContent()).hasSize(5).allMatch(chest -> chest.getName().startsWith("Cofre "));
        assertThat(last.getTotalElements()).isEqualTo(25);
        assertThat(last.getTotalPages()).isEqualTo(3);
        assertThat(beyond.getContent()).isEmpty();
        assertThat(beyond.getTotalElements()).isEqualTo(25);
    }

    @Test
    void search_should_neverFindDeletedChests_orChestsOfAnotherCourse() {
        ChestEntity wanted = save("Cofre", ChestStatus.DRAFT);
        ChestEntity deleted = chest(COURSE, "Cofre", ChestStatus.DRAFT);
        deleted.setDeleted(true);
        chestRepository.save(deleted);
        chestRepository.save(chest("cohort-b", "Cofre", ChestStatus.DRAFT));
        entityManager.flush();

        Page<ChestEntity> page = find(ALL, "cofre", 0, 20);

        assertThat(ids(page)).containsExactly(wanted.getId());
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    void search_should_keepTheNewestUpdateFirst_withTheNewestIdOnATie() {
        ChestEntity older = save("Cofre A", ChestStatus.DRAFT);
        ChestEntity tieFirst = save("Cofre B", ChestStatus.DRAFT);
        ChestEntity tieSecond = save("Cofre C", ChestStatus.DRAFT);
        save("Otro", ChestStatus.DRAFT);
        touch(older.getId(), LocalDateTime.of(2026, 10, 20, 10, 0));
        touch(tieFirst.getId(), LocalDateTime.of(2026, 10, 21, 10, 0));
        touch(tieSecond.getId(), LocalDateTime.of(2026, 10, 21, 10, 0));

        assertThat(ids(find(ALL, "cofre", 0, 20)))
                .containsExactly(tieSecond.getId(), tieFirst.getId(), older.getId());
    }

    @Test
    void coursePage_should_listOnlyTheCourse_withoutDeleted_byStatus_newestUpdateFirst() {
        ChestEntity draft = save("Cofre de bronce", ChestStatus.DRAFT);
        ChestEntity published = save("Cofre de bronce", ChestStatus.PUBLISHED);
        ChestEntity sameTimeAsDraft = save("Cofre de bronce", ChestStatus.DRAFT);
        ChestEntity discarded = chest(COURSE, "Cofre de bronce", ChestStatus.DRAFT);
        discarded.setDeleted(true);
        chestRepository.save(discarded);
        chestRepository.save(chest("cohort-b", "Cofre de bronce", ChestStatus.DRAFT));
        entityManager.flush();
        touch(draft.getId(), LocalDateTime.of(2026, 10, 20, 10, 0));
        touch(sameTimeAsDraft.getId(), LocalDateTime.of(2026, 10, 20, 10, 0));
        touch(published.getId(), LocalDateTime.of(2026, 10, 21, 10, 0));

        Page<ChestEntity> all = find(ALL, null, 0, 20);
        Page<ChestEntity> onlyPublished = find(List.of(ChestStatus.PUBLISHED), null, 0, 20);

        assertThat(ids(all)).containsExactly(published.getId(), sameTimeAsDraft.getId(), draft.getId());
        assertThat(all.getTotalElements()).isEqualTo(3);
        assertThat(ids(onlyPublished)).containsExactly(published.getId());
    }

    @Test
    void coursePage_should_splitInPages() {
        for (int i = 0; i < 3; i++) {
            save("Cofre de bronce", ChestStatus.DRAFT);
        }

        Page<ChestEntity> second = find(ALL, null, 1, 2);

        assertThat(second.getContent()).hasSize(1);
        assertThat(second.getTotalElements()).isEqualTo(3);
        assertThat(second.getTotalPages()).isEqualTo(2);
    }

    @Test
    void list_should_excludeChestsOfAnotherOrganization() {
        ChestEntity own = save("Cofre propio", ChestStatus.DRAFT);
        ChestEntity foreign = chest(COURSE, "Cofre ajeno", ChestStatus.DRAFT);
        foreign.setOrganizationId(TestOrganizations.ORG_B);
        chestRepository.saveAndFlush(foreign);

        assertThat(ids(find(ALL, null, 0, 20))).containsExactly(own.getId());
        assertThat(ids(chestRepository.findAll(
                ChestListSpecification.matching(TestOrganizations.ORG_B, COURSE, ALL, null),
                PageRequest.of(0, 20, NEWEST_FIRST)))).containsExactly(foreign.getId());
    }

    private Page<ChestEntity> find(Collection<ChestStatus> statuses, String search, int page, int size) {
        return chestRepository.findAll(ChestListSpecification.matching(TestOrganizations.ORG_A, COURSE, statuses, search),
                PageRequest.of(page, size, NEWEST_FIRST));
    }

    private ChestEntity save(String name, ChestStatus status) {
        return chestRepository.saveAndFlush(chest(COURSE, name, status));
    }

    private void touch(Long chestId, LocalDateTime updatedAt) {
        entityManager.createQuery("update ChestEntity c set c.updatedAt = :at where c.id = :id")
                .setParameter("at", updatedAt).setParameter("id", chestId).executeUpdate();
        entityManager.clear();
    }

    private static List<Long> ids(Page<ChestEntity> page) {
        return page.map(ChestEntity::getId).getContent();
    }

    private static ChestEntity chest(String courseId, String name, ChestStatus status) {
        ChestEntity chest = ChestEntity.builder()
                .courseId(courseId).createdBy("professor-a").name(name).coinPrice(100)
                .build();
        chest.setOrganizationId(TestOrganizations.ORG_A);
        chest.setStatus(status);
        return chest;
    }
}
