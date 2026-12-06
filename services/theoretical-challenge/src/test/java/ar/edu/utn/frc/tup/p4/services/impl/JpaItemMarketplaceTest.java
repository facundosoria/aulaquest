package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.SharingScope;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ItemSharingResponse;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.MarketplaceItemResponse;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.services.ItemMarketplace;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU107-CA1 - Tests unitarios de {@link JpaItemMarketplace} (HU89).
 *
 * <p>Los colaboradores se mockean. Cada test afirma lo que se guarda o se devuelve y lo que no se
 * guarda; una pregunta ajena y una inexistente responden lo mismo (404, HU11/D8).</p>
 */
@ExtendWith(MockitoExtension.class)
class JpaItemMarketplaceTest {

    /** Instante fijo de la publicacion. */
    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");

    /** La pregunta de prueba. */
    private static final Long ITEM_ID = 42L;

    /** El profesor dueno. */
    private static final String AUTHOR = "prof-1";

    /** Preguntas del banco. */
    @Mock
    private ItemRepository items;

    /** Copia de cada intento en su transaccion. */
    @Mock
    private ItemMarketplaceCopier copier;

    @Mock
    private BankItemAccess bankAccess;

    /** Servicio bajo prueba. */
    private JpaItemMarketplace marketplace;

    @BeforeEach
    void setUp() {
        marketplace = new JpaItemMarketplace(new ShuffleSeed("test-shuffle-secret"), items, copier, JsonMapper.builder().build(),
                Clock.fixed(NOW, ZoneOffset.UTC), bankAccess);
    }

    private static ItemEntity bankItem() {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, AUTHOR, Instant.parse("2026-09-01T00:00:00Z"));
        item.setId(ITEM_ID);
        return item;
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: publicar una pregunta del banco la guarda con una publicacion nueva y la hora del reloj")
    void share_publishesTheItemWithANewSharing() {
        final ItemEntity item = bankItem();
        when(items.findByIdAndOrganizationIdAndAuthorIdAndDeletedAtIsNull(ITEM_ID, TestOrganizations.PRIMARY, AUTHOR)).thenReturn(Optional.of(item));
        when(items.save(item)).thenReturn(item);

        final ItemSharingResponse response = marketplace.share(TestOrganizations.PRIMARY, ITEM_ID, AUTHOR, SharingScope.ORGANIZATION);

        assertThat(response.itemId()).isEqualTo(ITEM_ID);
        assertThat(response.sharingId()).isNotNull().isEqualTo(item.getSharingId());
        assertThat(response.sharedAt()).isEqualTo(NOW);
        assertThat(item.isShared()).isTrue();
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: publicar dos veces deja la publicacion que ya tenia")
    void share_anAlreadySharedItem_keepsItsSharing() {
        final ItemEntity item = bankItem();
        final UUID sharing = UUID.randomUUID();
        item.share(sharing, SharingScope.ORGANIZATION, Instant.parse("2026-10-01T00:00:00Z"));
        when(items.findByIdAndOrganizationIdAndAuthorIdAndDeletedAtIsNull(ITEM_ID, TestOrganizations.PRIMARY, AUTHOR)).thenReturn(Optional.of(item));
        when(items.save(item)).thenReturn(item);

        final ItemSharingResponse response = marketplace.share(TestOrganizations.PRIMARY, ITEM_ID, AUTHOR, SharingScope.ORGANIZATION);

        assertThat(response.sharingId()).isEqualTo(sharing);
        assertThat(response.sharedAt()).isEqualTo(Instant.parse("2026-10-01T00:00:00Z"));
    }

    @Test
    @DisplayName("HU107-CA1 · HU89 / HU50: la copia de un contenido no esta en el banco de nadie y no se publica")
    void share_theCopyOfAContent_isNotFoundAndNothingIsSaved() {
        final ItemEntity copyOfContent = bankItem();
        copyOfContent.setSourceItemId(7L);
        when(items.findByIdAndOrganizationIdAndAuthorIdAndDeletedAtIsNull(ITEM_ID, TestOrganizations.PRIMARY, AUTHOR)).thenReturn(Optional.of(copyOfContent));
        when(items.existsById(ITEM_ID)).thenReturn(true);
        when(items.existsByIdAndOrganizationIdAndAuthorId(ITEM_ID, TestOrganizations.PRIMARY, AUTHOR)).thenReturn(true);

        assertThatThrownBy(() -> marketplace.share(TestOrganizations.PRIMARY, ITEM_ID, AUTHOR, SharingScope.ORGANIZATION))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex).isNotInstanceOf(OwnershipDeniedException.class);
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getReason()).isEqualTo("no existe la pregunta 42");
                });
        verify(items, never()).save(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU89 / HU11-D8: la pregunta de otro profesor responde 404, sin revelar que existe")
    void share_anotherProfessorsItem_isNotFoundAsAnOwnershipDenial() {
        when(items.findByIdAndOrganizationIdAndAuthorIdAndDeletedAtIsNull(ITEM_ID, TestOrganizations.PRIMARY, AUTHOR)).thenReturn(Optional.empty());
        when(items.existsById(ITEM_ID)).thenReturn(true);
        when(items.existsByIdAndOrganizationIdAndAuthorId(ITEM_ID, TestOrganizations.PRIMARY, AUTHOR)).thenReturn(false);

        assertThatThrownBy(() -> marketplace.share(TestOrganizations.PRIMARY, ITEM_ID, AUTHOR, SharingScope.ORGANIZATION))
                .isInstanceOfSatisfying(OwnershipDeniedException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getReason()).isEqualTo("no existe la pregunta 42");
                });
        verify(items, never()).save(any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU89 / HU11-D8: una pregunta que no existe responde el mismo 404")
    void share_anItemThatDoesNotExist_isNotFound() {
        when(items.findByIdAndOrganizationIdAndAuthorIdAndDeletedAtIsNull(ITEM_ID, TestOrganizations.PRIMARY, AUTHOR)).thenReturn(Optional.empty());
        when(items.existsById(ITEM_ID)).thenReturn(false);

        assertThatThrownBy(() -> marketplace.share(TestOrganizations.PRIMARY, ITEM_ID, AUTHOR, SharingScope.ORGANIZATION))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex).isNotInstanceOf(OwnershipDeniedException.class);
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(ex.getReason()).isEqualTo("no existe la pregunta 42");
                });
        verify(items, never()).existsByIdAndOrganizationIdAndAuthorId(any(), any(), any());
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: retirar una pregunta publicada la saca del catalogo y la guarda")
    void withdraw_aSharedItem_removesTheSharingAndSaves() {
        final ItemEntity item = bankItem();
        item.share(UUID.randomUUID(), SharingScope.ORGANIZATION, Instant.parse("2026-10-01T00:00:00Z"));
        when(items.findByIdAndOrganizationIdAndAuthorIdAndDeletedAtIsNull(ITEM_ID, TestOrganizations.PRIMARY, AUTHOR)).thenReturn(Optional.of(item));

        marketplace.withdraw(TestOrganizations.PRIMARY, ITEM_ID, AUTHOR);

        assertThat(item.isShared()).isFalse();
        assertThat(item.getSharedAt()).isNull();
        verify(items).save(item);
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: retirar una pregunta que no estaba publicada no guarda nada")
    void withdraw_anItemThatWasNotShared_savesNothing() {
        final ItemEntity item = bankItem();
        when(items.findByIdAndOrganizationIdAndAuthorIdAndDeletedAtIsNull(ITEM_ID, TestOrganizations.PRIMARY, AUTHOR)).thenReturn(Optional.of(item));

        marketplace.withdraw(TestOrganizations.PRIMARY, ITEM_ID, AUTHOR);

        verify(items, never()).save(any());
    }

    @ParameterizedTest(name = "[{index}] autor=''{0}'' -> filtro {1}")
    @CsvSource(value = {"NIL,NIL", "'',NIL", "'   ',NIL", "'  prof-2 ',prof-2"}, nullValues = "NIL")
    @DisplayName("HU107-CA1 · HU89: el filtro de autor del catalogo ignora el vacio y recorta los espacios")
    void search_normalizesTheAuthorFilter(final String author, final String expectedFilter) {
        when(items.searchMarketplace(any(), any(), any(), any(), any())).thenReturn(new PageImpl<>(List.of()));

        marketplace.search(TestOrganizations.PRIMARY, null, null, author, 0, 10);

        verify(items).searchMarketplace(TestOrganizations.PRIMARY, null, expectedFilter, null, PageRequest.of(0, 10));
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: el catalogo muestra cada pregunta como la veria un alumno, sin la clave de correccion")
    void search_returnsThePageWithoutTheAnswerKey() {
        final ItemEntity item = bankItem();
        final UUID sharing = UUID.randomUUID();
        item.share(sharing, SharingScope.ORGANIZATION, Instant.parse("2026-10-01T00:00:00Z"));
        final ItemVersionEntity version = new ItemVersionEntity();
        version.setId(420L);
        version.setItem(item);
        version.setType(ItemType.TRUE_FALSE);
        version.setStatement("La tierra es redonda");
        version.setPayload("{\"hint\":\"pista\"}");
        version.setCriterion("{\"value\":true}");
        when(items.searchMarketplace(TestOrganizations.PRIMARY, ItemType.TRUE_FALSE, null, "%tierra%", PageRequest.of(1, 5)))
                .thenReturn(new PageImpl<>(List.of(version), PageRequest.of(1, 5), 6));

        final PageResponseDto<MarketplaceItemResponse> page =
                marketplace.search(TestOrganizations.PRIMARY, ItemType.TRUE_FALSE, "Tierra", null, 1, 5);

        assertThat(page.page()).isEqualTo(1);
        assertThat(page.size()).isEqualTo(5);
        assertThat(page.totalElements()).isEqualTo(6);
        final MarketplaceItemResponse row = page.content().get(0);
        assertThat(row.itemId()).isEqualTo(ITEM_ID);
        assertThat(row.itemVersionId()).isEqualTo(420L);
        assertThat(row.type()).isEqualTo(ItemType.TRUE_FALSE);
        assertThat(row.statement()).isEqualTo("La tierra es redonda");
        assertThat(row.authorId()).isEqualTo(AUTHOR);
        assertThat(row.sharingId()).isEqualTo(sharing);
        assertThat(row.sharedAt()).isEqualTo(Instant.parse("2026-10-01T00:00:00Z"));
        assertThat(row.payload().isEmpty()).isTrue();
        assertThat(row.payload().has("value")).isFalse();
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: copiar delega en el copiador y devuelve su resultado")
    void copy_delegatesToTheCopier() {
        final UUID cohort = UUID.randomUUID();
        final ItemMarketplace.Copy created = new ItemMarketplace.Copy(new ItemResponseDto(), true);
        when(copier.copy(TestOrganizations.PRIMARY, ITEM_ID, "prof-2", cohort)).thenReturn(created);

        assertThat(marketplace.copy(TestOrganizations.PRIMARY, ITEM_ID, "prof-2", cohort)).isSameAs(created);

        verify(copier).copy(TestOrganizations.PRIMARY, ITEM_ID, "prof-2", cohort);
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: si un doble clic pierde contra el indice, se devuelve la copia que gano")
    void copy_whenTheCopyRaces_returnsTheWinner() {
        final UUID cohort = UUID.randomUUID();
        final ItemMarketplace.Copy winner = new ItemMarketplace.Copy(new ItemResponseDto(), false);
        when(copier.copy(TestOrganizations.PRIMARY, ITEM_ID, "prof-2", cohort))
                .thenThrow(new DataIntegrityViolationException("indice unico"))
                .thenReturn(winner);

        final ItemMarketplace.Copy copy = marketplace.copy(TestOrganizations.PRIMARY, ITEM_ID, "prof-2", cohort);

        assertThat(copy).isSameAs(winner);
        assertThat(copy.created()).isFalse();
        verify(copier, times(2)).copy(TestOrganizations.PRIMARY, ITEM_ID, "prof-2", cohort);
    }

    @Test
    @DisplayName("HU107-CA1 · HU89: si el choque fue con otra regla, el reintento falla igual y el error sale")
    void copy_whenTheRetryFailsToo_propagatesTheViolation() {
        final UUID cohort = UUID.randomUUID();
        final DataIntegrityViolationException other = new DataIntegrityViolationException("otra regla");
        when(copier.copy(TestOrganizations.PRIMARY, ITEM_ID, "prof-2", cohort)).thenThrow(other);

        assertThatThrownBy(() -> marketplace.copy(TestOrganizations.PRIMARY, ITEM_ID, "prof-2", cohort)).isSameAs(other);

        verify(copier, times(2)).copy(TestOrganizations.PRIMARY, ITEM_ID, "prof-2", cohort);
    }
}
