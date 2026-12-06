package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;

/**
 * Integration tests for the G09-HU13 listing queries.
 *
 * <p>The service tests mock this repository, so nothing else executes the JPQL. These
 * tests run it against the database to keep the paging, the filters and the count honest.
 */
@SpringBootTest
@Transactional
class ChallengeRepositoryTest {

    private static final UUID AUTHOR = UUID.randomUUID();
    private static final UUID OTHER_AUTHOR = UUID.randomUUID();

    @Autowired
    private ChallengeRepository challengeRepository;
    @Autowired
    private ChallengeVersionRepository challengeVersionRepository;

    @BeforeEach
    void setUp() {
        // Scoped deletes keep the shared H2 context clean without touching rows
        // other test classes rely on.
        challengeVersionRepository.deleteAll();
        challengeRepository.deleteAll();
    }

    private ChallengeEntity challenge(UUID id, UUID author, ChallengeType type, ChallengeStatus status) {
        return challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(id)
                .authorId(author)
                .type(type)
                .status(status)
                .currentVersion(1)
                .createdAt(LocalDateTime.now())
                .build());
    }

    private ChallengeVersionEntity version(UUID challengeId, int number, ChallengeDifficulty difficulty) {
        return challengeVersionRepository.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(challengeId)
                .versionNumber(number)
                .title("Titulo " + number)
                .description("Descripcion")
                .difficulty(difficulty)
                .mandatory(true)
                .retries(1)
                .approvalThreshold(60)
                .contentReference("ref-" + challengeId)
                .build());
    }

    private Page<ChallengeEntity> list(UUID authorId, ChallengeStatus status, ChallengeType type,
                                       ChallengeDifficulty difficulty, boolean includeArchived, Pageable pageable) {
        return challengeRepository.findForList(
                identityFilter(TestOrganizations.TEST_ORGANIZATION, authorId, status, type, difficulty, includeArchived), pageable).map(ChallengeListing::challenge);
    }

    @Test
    void cadaFilaTraeLaVersionVigenteDeSuDesafioYNoUnaAnterior() {
        UUID revisado = UUID.randomUUID();
        UUID original = UUID.randomUUID();
        ChallengeEntity conDosVersiones = challenge(revisado, AUTHOR, ChallengeType.THEORETICAL, ChallengeStatus.DRAFT);
        version(revisado, 1, ChallengeDifficulty.BASIC);
        version(revisado, 2, ChallengeDifficulty.ADVANCED);
        conDosVersiones.setCurrentVersion(2);
        challengeRepository.saveAndFlush(conDosVersiones);
        challenge(original, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        version(original, 1, ChallengeDifficulty.MEDIUM);

        Page<ChallengeListing> page = challengeRepository.findForList(
                identityFilter(TestOrganizations.TEST_ORGANIZATION, AUTHOR, null, null, null, false), PageRequest.of(0, 10));

        assertThat(page.getContent())
                .extracting(listed -> listed.challenge().getId(), listed -> listed.currentVersion().getChallengeId(),
                        listed -> listed.currentVersion().getVersionNumber(), listed -> listed.currentVersion().getTitle())
                .containsExactlyInAnyOrder(
                        tuple(revisado, revisado, 2, "Titulo 2"),
                        tuple(original, original, 1, "Titulo 1"));
        assertThat(page.getTotalElements()).isEqualTo(2);
    }

    @Test
    void filtraPorAutorYNoDevuelveDesafiosDeOtroProfesor() {
        UUID propio = UUID.randomUUID();
        UUID ajeno = UUID.randomUUID();
        challenge(propio, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        version(propio, 1, ChallengeDifficulty.MEDIUM);
        challenge(ajeno, OTHER_AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        version(ajeno, 1, ChallengeDifficulty.MEDIUM);

        Page<ChallengeEntity> page = list(AUTHOR, null, null, null, false, PageRequest.of(0, 10));

        assertThat(page.getContent()).extracting(ChallengeEntity::getId).containsExactly(propio);
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    void autorNuloTraeDesafiosDeTodosLosProfesores() {
        UUID propio = UUID.randomUUID();
        UUID ajeno = UUID.randomUUID();
        challenge(propio, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        version(propio, 1, ChallengeDifficulty.MEDIUM);
        challenge(ajeno, OTHER_AUTHOR, ChallengeType.THEORETICAL, ChallengeStatus.DRAFT);
        version(ajeno, 1, ChallengeDifficulty.BASIC);

        Page<ChallengeEntity> page = list(null, null, null, null, false, PageRequest.of(0, 10));

        assertThat(page.getContent()).hasSize(2);
        assertThat(page.getTotalElements()).isEqualTo(2);
    }

    @Test
    void excluyeLosArchivadosSalvoQueSePidan() {
        UUID visible = UUID.randomUUID();
        UUID archivado = UUID.randomUUID();
        challenge(visible, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        version(visible, 1, ChallengeDifficulty.MEDIUM);
        challenge(archivado, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.ARCHIVED)
                .setArchivedAt(LocalDateTime.now());
        version(archivado, 1, ChallengeDifficulty.MEDIUM);
        challengeRepository.flush();

        Page<ChallengeEntity> sinArchivados = list(AUTHOR, null, null, null, false, PageRequest.of(0, 10));
        assertThat(sinArchivados.getContent()).extracting(ChallengeEntity::getId).containsExactly(visible);

        Page<ChallengeEntity> conArchivados = list(AUTHOR, null, null, null, true, PageRequest.of(0, 10));
        assertThat(conArchivados.getContent()).hasSize(2);
        assertThat(conArchivados.getTotalElements()).isEqualTo(2);
    }

    @Test
    void filtrarPorArchivadosSinElFlagDevuelvePaginaVacia() {
        UUID archivado = UUID.randomUUID();
        challenge(archivado, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.ARCHIVED)
                .setArchivedAt(LocalDateTime.now());
        version(archivado, 1, ChallengeDifficulty.MEDIUM);
        challengeRepository.flush();

        Page<ChallengeEntity> page = list(AUTHOR, ChallengeStatus.ARCHIVED, null, null, false,
                PageRequest.of(0, 10));

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    @Test
    void filtraPorEstadoYTipo() {
        UUID publicado = UUID.randomUUID();
        UUID borrador = UUID.randomUUID();
        challenge(publicado, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.PUBLISHED);
        version(publicado, 1, ChallengeDifficulty.MEDIUM);
        challenge(borrador, AUTHOR, ChallengeType.THEORETICAL, ChallengeStatus.DRAFT);
        version(borrador, 1, ChallengeDifficulty.MEDIUM);

        assertThat(list(AUTHOR, ChallengeStatus.PUBLISHED, null, null, false, PageRequest.of(0, 10))
                .getContent()).extracting(ChallengeEntity::getId).containsExactly(publicado);
        assertThat(list(AUTHOR, null, ChallengeType.THEORETICAL, null, false, PageRequest.of(0, 10))
                .getContent()).extracting(ChallengeEntity::getId).containsExactly(borrador);
    }

    @Test
    void filtraPorDificultadTomandoLaVersionVigente() {
        UUID avanzado = UUID.randomUUID();
        UUID medio = UUID.randomUUID();
        // The advanced challenge carries a second, older version that is easier. The
        // filter must follow currentVersion (2), not the history.
        challenge(avanzado, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT)
                .setCurrentVersion(2);
        version(avanzado, 1, ChallengeDifficulty.BASIC);
        version(avanzado, 2, ChallengeDifficulty.ADVANCED);
        challenge(medio, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        version(medio, 1, ChallengeDifficulty.MEDIUM);
        challengeRepository.flush();

        Page<ChallengeEntity> page = list(AUTHOR, null, null, ChallengeDifficulty.ADVANCED, false,
                PageRequest.of(0, 10));

        assertThat(page.getContent()).extracting(ChallengeEntity::getId).containsExactly(avanzado);
    }

    @Test
    void unDesafioConVariasVersionesNoApareceDuplicado() {
        UUID id = UUID.randomUUID();
        challenge(id, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT).setCurrentVersion(3);
        version(id, 1, ChallengeDifficulty.BASIC);
        version(id, 2, ChallengeDifficulty.MEDIUM);
        version(id, 3, ChallengeDifficulty.ADVANCED);
        challengeRepository.flush();

        Page<ChallengeEntity> page = list(AUTHOR, null, null, null, false, PageRequest.of(0, 10));

        assertThat(page.getContent()).hasSize(1);
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    void excluyeDesafiosSinVersionVigente() {
        UUID conVersion = UUID.randomUUID();
        UUID sinVersion = UUID.randomUUID();
        challenge(conVersion, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        version(conVersion, 1, ChallengeDifficulty.MEDIUM);
        ChallengeEntity huerfano = challenge(sinVersion, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        huerfano.setCurrentVersion(null);
        challengeRepository.flush();

        Page<ChallengeEntity> page = list(AUTHOR, null, null, null, false, PageRequest.of(0, 10));

        assertThat(page.getContent()).extracting(ChallengeEntity::getId).containsExactly(conVersion);
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    void elTotalCoincideConLoDevueltoEnCadaPagina() {
        List<UUID> ids = new ArrayList<>();
        // Deliberately identical timestamps: the ordering needs a tiebreaker for the page
        // boundaries to be reproducible.
        LocalDateTime base = LocalDateTime.of(2026, 1, 1, 8, 0);
        for (int i = 0; i < 5; i++) {
            UUID id = UUID.randomUUID();
            ids.add(id);
            challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                    .id(id).authorId(AUTHOR).type(ChallengeType.PRACTICAL)
                    .status(ChallengeStatus.DRAFT).currentVersion(1).createdAt(base).build());
            version(id, 1, ChallengeDifficulty.MEDIUM);
        }

        Page<ChallengeEntity> first = list(AUTHOR, null, null, null, false, PageRequest.of(0, 2));
        Page<ChallengeEntity> second = list(AUTHOR, null, null, null, false, PageRequest.of(1, 2));
        Page<ChallengeEntity> third = list(AUTHOR, null, null, null, false, PageRequest.of(2, 2));

        assertThat(first.getTotalElements()).isEqualTo(5);
        assertThat(first.getTotalPages()).isEqualTo(3);
        assertThat(first.getContent()).hasSize(2);
        assertThat(second.getContent()).hasSize(2);
        assertThat(third.getContent()).hasSize(1);

        List<UUID> seen = new ArrayList<>();
        first.getContent().forEach(c -> seen.add(c.getId()));
        second.getContent().forEach(c -> seen.add(c.getId()));
        third.getContent().forEach(c -> seen.add(c.getId()));
        assertThat(seen).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    void paginaFueraDeRangoVaciaSinRomperElTotal() {
        UUID id = UUID.randomUUID();
        challenge(id, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        version(id, 1, ChallengeDifficulty.MEDIUM);

        Page<ChallengeEntity> page = list(AUTHOR, null, null, null, false, PageRequest.of(9, 10));

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    void lasVersionesVigentesDeVariosDesafiosVienenEnUnaSolaConsulta() {
        UUID primero = UUID.randomUUID();
        UUID segundo = UUID.randomUUID();
        challenge(primero, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT).setCurrentVersion(2);
        version(primero, 1, ChallengeDifficulty.BASIC);
        version(primero, 2, ChallengeDifficulty.ADVANCED);
        challenge(segundo, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        version(segundo, 1, ChallengeDifficulty.MEDIUM);
        challengeRepository.flush();

        List<ChallengeVersionEntity> vigentes =
                challengeVersionRepository.findCurrentVersionsOf(List.of(primero, segundo));

        assertThat(vigentes).hasSize(2);
        assertThat(vigentes)
                .filteredOn(v -> v.getChallengeId().equals(primero))
                .extracting(ChallengeVersionEntity::getDifficulty)
                .containsExactly(ChallengeDifficulty.ADVANCED);
        assertThat(vigentes)
                .filteredOn(v -> v.getChallengeId().equals(segundo))
                .extracting(ChallengeVersionEntity::getDifficulty)
                .containsExactly(ChallengeDifficulty.MEDIUM);
    }

    private UUID challengeWith(String title, String description, Boolean mandatory, String contentReference) {
        UUID id = UUID.randomUUID();
        challenge(id, AUTHOR, ChallengeType.PRACTICAL, ChallengeStatus.DRAFT);
        challengeVersionRepository.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(id)
                .versionNumber(1)
                .title(title)
                .description(description)
                .difficulty(ChallengeDifficulty.MEDIUM)
                .mandatory(mandatory)
                .retries(1)
                .approvalThreshold(60)
                .contentReference(contentReference)
                .build());
        return id;
    }

    private List<UUID> ids(ChallengeListFilter filter) {
        return challengeRepository.findForList(filter, PageRequest.of(0, 10)).getContent().stream()
                .map(listed -> listed.challenge().getId())
                .toList();
    }

    private static ChallengeListFilter refined(String search, boolean mandatoryOnly, Boolean hasContent) {
        return new ChallengeListFilter(TestOrganizations.TEST_ORGANIZATION, AUTHOR, null, null, null, false, search, mandatoryOnly, hasContent,
                null);
    }

    private static ChallengeListFilter identityFilter(UUID organizationId, UUID authorId, ChallengeStatus status,
            ChallengeType type, ChallengeDifficulty difficulty, boolean includeArchived) {
        return new ChallengeListFilter(organizationId, authorId, status, type, difficulty, includeArchived, null,
                false, null, null);
    }

    @Test
    void laBusquedaIgnoraMayusculasYMiraTituloYDescripcion() {
        UUID porTitulo = challengeWith("Recursion basica", "Ejercicio", true, "ref-1");
        UUID porDescripcion = challengeWith("Arboles", "Practica de RECURSION", true, "ref-2");
        challengeWith("Grafos", null, true, "ref-3");

        assertThat(ids(refined("recursion", false, null)))
                .containsExactlyInAnyOrder(porTitulo, porDescripcion);
        assertThat(ids(refined("  RECURSION ", false, null)))
                .containsExactlyInAnyOrder(porTitulo, porDescripcion);
    }

    @Test
    void laBusquedaTrataLosComodinesComoTextoLiteral() {
        UUID conPorcentaje = challengeWith("Descuento 100% off", "x", true, "ref-1");
        challengeWith("Descuento 1000 off", "x", true, "ref-2");
        UUID conGuionBajo = challengeWith("snake_case", "x", true, "ref-3");
        challengeWith("snakeXcase", "x", true, "ref-4");

        assertThat(ids(refined("100%", false, null))).containsExactly(conPorcentaje);
        assertThat(ids(refined("snake_case", false, null))).containsExactly(conGuionBajo);
    }

    @Test
    void unaBusquedaEnBlancoNoRestringeNada() {
        challengeWith("Uno", "x", true, "ref-1");
        challengeWith("Dos", "x", true, "ref-2");

        assertThat(ids(refined("   ", false, null))).hasSize(2);
    }

    @Test
    void soloObligatoriosDescartaLosOpcionales() {
        UUID obligatorio = challengeWith("A", "x", true, "ref-1");
        challengeWith("B", "x", false, "ref-2");

        assertThat(ids(refined(null, true, null))).containsExactly(obligatorio);
        assertThat(ids(refined(null, false, null))).hasSize(2);
    }

    @Test
    void conContenidoDistingueReferenciaNulaVaciaYPresente() {
        UUID conContenido = challengeWith("A", "x", true, "ref-1");
        UUID sinContenido = challengeWith("B", "x", true, null);
        UUID contenidoVacio = challengeWith("C", "x", true, "");

        assertThat(ids(refined(null, false, true))).containsExactly(conContenido);
        assertThat(ids(refined(null, false, false)))
                .containsExactlyInAnyOrder(sinContenido, contenidoVacio);
        assertThat(ids(refined(null, false, null))).hasSize(3);
    }

    @Test
    void losRefinamientosSeAplicanAntesDePaginarYElTotalLosRefleja() {
        for (int i = 0; i < 12; i++) {
            challengeWith("Ejercicio " + i, "x", true, "ref-" + i);
        }
        UUID buscado = challengeWith("Aguja en el pajar", "x", true, "ref-aguja");

        Page<ChallengeListing> page = challengeRepository.findForList(
                refined("aguja", false, null), PageRequest.of(0, 5));

        assertThat(page.getContent()).extracting(listed -> listed.challenge().getId()).containsExactly(buscado);
        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getTotalPages()).isEqualTo(1);
    }

    // Issue #516: the course progress catalog pages with a stable order, newest first, id on ties.

    private ChallengeEntity catalogChallenge(UUID id, UUID organization, ChallengeStatus status,
            LocalDateTime createdAt, LocalDateTime archivedAt) {
        return challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(organization)
                .id(id)
                .authorId(AUTHOR)
                .type(ChallengeType.THEORETICAL)
                .status(status)
                .currentVersion(1)
                .createdAt(createdAt)
                .archivedAt(archivedAt)
                .build());
    }

    private Page<ChallengeEntity> catalogPage(UUID organization, int page, int size) {
        return challengeRepository.findByOrganizationIdAndStatusAndArchivedAtIsNullOrderByCreatedAtDescIdDesc(
                organization, ChallengeStatus.PUBLISHED, PageRequest.of(page, size));
    }

    private static List<UUID> idsOf(Page<ChallengeEntity> page) {
        return page.getContent().stream().map(ChallengeEntity::getId).toList();
    }

    @Test
    void catalogListsNewestChallengeFirst() {
        LocalDateTime base = LocalDateTime.of(2026, 11, 1, 10, 0);
        UUID oldest = catalogChallenge(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                ChallengeStatus.PUBLISHED, base, null).getId();
        UUID newest = catalogChallenge(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                ChallengeStatus.PUBLISHED, base.plusDays(2), null).getId();
        UUID middle = catalogChallenge(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                ChallengeStatus.PUBLISHED, base.plusDays(1), null).getId();

        assertThat(idsOf(catalogPage(TestOrganizations.TEST_ORGANIZATION, 0, 10)))
                .containsExactly(newest, middle, oldest);
    }

    @Test
    void catalogPagesSplitTheOrderWithoutOverlap() {
        LocalDateTime base = LocalDateTime.of(2026, 11, 2, 10, 0);
        List<UUID> newestFirst = new ArrayList<>();
        for (int index = 4; index >= 0; index--) {
            newestFirst.add(catalogChallenge(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                    ChallengeStatus.PUBLISHED, base.plusHours(index), null).getId());
        }

        Page<ChallengeEntity> first = catalogPage(TestOrganizations.TEST_ORGANIZATION, 0, 2);
        Page<ChallengeEntity> second = catalogPage(TestOrganizations.TEST_ORGANIZATION, 1, 2);
        Page<ChallengeEntity> third = catalogPage(TestOrganizations.TEST_ORGANIZATION, 2, 2);

        assertThat(idsOf(first)).containsExactly(newestFirst.get(0), newestFirst.get(1));
        assertThat(idsOf(second)).containsExactly(newestFirst.get(2), newestFirst.get(3));
        assertThat(idsOf(third)).containsExactly(newestFirst.get(4));
        assertThat(first.getTotalElements()).isEqualTo(5);
        assertThat(first.getTotalPages()).isEqualTo(3);
    }

    @Test
    void catalogBreaksCreationTiesByIdSoPagesNeverRepeatOrSkip() {
        LocalDateTime same = LocalDateTime.of(2026, 11, 3, 12, 0);
        UUID low = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID mid = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID high = UUID.fromString("00000000-0000-0000-0000-000000000003");
        catalogChallenge(mid, TestOrganizations.TEST_ORGANIZATION, ChallengeStatus.PUBLISHED, same, null);
        catalogChallenge(low, TestOrganizations.TEST_ORGANIZATION, ChallengeStatus.PUBLISHED, same, null);
        catalogChallenge(high, TestOrganizations.TEST_ORGANIZATION, ChallengeStatus.PUBLISHED, same, null);

        List<UUID> seen = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            seen.addAll(idsOf(catalogPage(TestOrganizations.TEST_ORGANIZATION, index, 1)));
        }

        assertThat(seen).containsExactly(high, mid, low);
    }

    @Test
    void catalogGivesTheSameOrderOnEveryRead() {
        LocalDateTime same = LocalDateTime.of(2026, 11, 3, 15, 0);
        for (int index = 0; index < 6; index++) {
            catalogChallenge(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                    ChallengeStatus.PUBLISHED, same, null);
        }

        List<UUID> wholeRead = idsOf(catalogPage(TestOrganizations.TEST_ORGANIZATION, 0, 6));
        List<UUID> paged = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            paged.addAll(idsOf(catalogPage(TestOrganizations.TEST_ORGANIZATION, index, 2)));
        }

        assertThat(paged).containsExactlyElementsOf(wholeRead).doesNotHaveDuplicates().hasSize(6);
    }

    @Test
    void catalogLeavesOutDraftsArchivedChallengesAndOtherOrganizations() {
        LocalDateTime base = LocalDateTime.of(2026, 11, 4, 9, 0);
        UUID published = catalogChallenge(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                ChallengeStatus.PUBLISHED, base, null).getId();
        catalogChallenge(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                ChallengeStatus.DRAFT, base.plusHours(1), null);
        catalogChallenge(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                ChallengeStatus.PUBLISHED, base.plusHours(2), base.plusHours(3));
        catalogChallenge(UUID.randomUUID(), TestOrganizations.OTHER,
                ChallengeStatus.PUBLISHED, base.plusHours(4), null);

        Page<ChallengeEntity> page = catalogPage(TestOrganizations.TEST_ORGANIZATION, 0, 10);

        assertThat(idsOf(page)).containsExactly(published);
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    void catalogPagePastTheEndIsEmptyButKeepsTheTotal() {
        LocalDateTime base = LocalDateTime.of(2026, 11, 4, 18, 0);
        catalogChallenge(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                ChallengeStatus.PUBLISHED, base, null);
        catalogChallenge(UUID.randomUUID(), TestOrganizations.TEST_ORGANIZATION,
                ChallengeStatus.PUBLISHED, base.plusMinutes(1), null);

        Page<ChallengeEntity> page = catalogPage(TestOrganizations.TEST_ORGANIZATION, 5, 2);

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getTotalPages()).isEqualTo(1);
    }
}
