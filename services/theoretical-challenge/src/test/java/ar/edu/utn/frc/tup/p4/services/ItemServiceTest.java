package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.ItemBankQuery;
import jakarta.persistence.EntityManager;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemOriginDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemSummaryResponse;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.ItemBankRow;
import ar.edu.utn.frc.tup.p4.models.ItemCategoryFilter;
import ar.edu.utn.frc.tup.p4.models.ItemOriginSource;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.services.impl.RecalculationImpactEstimator;
import ar.edu.utn.frc.tup.p4.services.impl.ItemEditClassifier;
import ar.edu.utn.frc.tup.p4.services.impl.ItemEditGuards;
import ar.edu.utn.frc.tup.p4.services.impl.BankItemAccess;
import ar.edu.utn.frc.tup.p4.services.impl.ItemEditAccess;
import ar.edu.utn.frc.tup.p4.services.impl.OpenAttemptTypeGuard;
import ar.edu.utn.frc.tup.p4.services.impl.ItemServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemServiceTest {

    /** HU111: el curso del banco en el que se cargan las preguntas del test. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");
    @Mock
    private ItemRepository itemRepository;

    @Mock
    private ItemVersionRepository itemVersionRepository;

    @Mock
    private ItemAuditRepository itemAuditRepository;

    /** Real: desde HU48 la edicion lee las versiones anteriores para clasificarse. */
    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @Spy
    private ItemEditClassifier editClassifier = new ItemEditClassifier();

    /** Los rechazos de la edicion se prueban en ItemEditGuards y en los tests HTTP de HU48, HU51 y HU52. */
    @Mock
    private ItemEditGuards editGuards;

    /** D23: el cambio de tipo con intentos abiertos se prueba en ContentEditTest. */
    @Mock
    private OpenAttemptTypeGuard openAttemptTypeGuard;

    @Mock
    private RecalculationImpactEstimator impactEstimator;

    @Mock
    private ApplicationEventPublisher events;

    /** Quien edita una copia se prueba en los tests HTTP por curso. */
    @Mock
    private ItemEditAccess editAccess;

    /** Quien lee o da de baja una pregunta del banco se prueba en BankItemAccessTest. */
    @Mock
    private BankItemAccess bankAccess;

    /** HU110: sin categorias; el mock devuelve un mapa vacio. */
    @Mock
    private ItemCategoryService itemCategoryService;

    /** BAN-03: la relectura despues del lock; el mock deja la pregunta como estaba. */
    @Mock
    private EntityManager entityManager;

    @Spy
    private Clock clock = Clock.fixed(Instant.parse("2026-09-27T12:00:00Z"), ZoneOffset.UTC);

    @InjectMocks
    private ItemServiceImpl itemService;

    private static final String AUTHOR_ID = "prof-42";
    private static final String INITIAL_STATEMENT = "What is Encapsulation?";
    private static final ObjectMapper FIXTURE_MAPPER = new ObjectMapper();

    @BeforeEach
    void setUp() {
    }

    /** Un request valido de opcion multiple con el enunciado que se le pida (HU12). */
    private static ItemRequestDto requestWith(final String statement) {
        return ItemRequestDto.builder()
                .statement(statement)
                .type(ItemType.MULTIPLE_CHOICE)
                .payload(tree("{\"options\":[\"a\",\"b\"]}"))
                .criterion(tree("{\"correct_index\":0}"))
                .build();
    }

    /** Una version de opcion multiple valida, para tests que no ejercitan HU12 puntualmente. */
    private static ItemVersionEntity addSimpleVersion(final ItemEntity item, final String statement) {
        return item.addVersion(statement, ItemType.MULTIPLE_CHOICE,
                "{\"options\":[\"a\",\"b\"]}", "{\"correct_index\":0}", Instant.now());
    }

    private static JsonNode tree(final String json) {
        return FIXTURE_MAPPER.readTree(json);
    }

    @Test
    @DisplayName("CA1 - createItem creates an Item and its first version returning itemId and itemVersionId")
    void createItem_shouldCreateItemAndFirstVersion_withStableIds() {
        ItemRequestDto request = requestWith(INITIAL_STATEMENT);

        when(itemRepository.save(any(ItemEntity.class))).thenAnswer(invocation -> {
            ItemEntity entity = invocation.getArgument(0);
            entity.setId(100L);
            entity.getVersions().get(0).setId(1L);
            return entity;
        });

        ItemResponseDto response = itemService.createItem(TestOrganizations.PRIMARY, request, AUTHOR_ID, COURSE);

        assertNotNull(response);
        assertEquals(100L, response.getItemId());
        assertEquals(1L, response.getItemVersionId());
        assertEquals(1, response.getVersionNumber());
        assertEquals(INITIAL_STATEMENT, response.getStatement());
        assertEquals(ItemType.MULTIPLE_CHOICE, response.getType());
        assertEquals(AUTHOR_ID, response.getAuthorId());
        assertEquals(1, response.getTotalVersions());
        assertNotNull(response.getCreatedAt());

        verify(itemRepository).save(any(ItemEntity.class));
    }

    @Test
    @DisplayName("CA2 - updateItem creates a new version keeping itemId unchanged and previous version intact")
    void updateItem_shouldCreateNewVersion_keepingSameItemIdAndPreservingPreviousVersion() {
        Long itemId = 100L;
        String updatedStatement = "What is OOP Encapsulation?";
        ItemRequestDto updateRequest = requestWith(updatedStatement);

        ItemEntity existingItem = new ItemEntity(TestOrganizations.PRIMARY, AUTHOR_ID, Instant.now());
        existingItem.setId(itemId);
        ItemVersionEntity v1 = addSimpleVersion(existingItem, INITIAL_STATEMENT);
        v1.setId(1L);

        when(itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(itemId, TestOrganizations.PRIMARY)).thenReturn(Optional.of(existingItem));
        when(itemRepository.saveAndFlush(any(ItemEntity.class))).thenAnswer(invocation -> {
            ItemEntity saved = invocation.getArgument(0);
            saved.getVersions().get(1).setId(2L);
            return saved;
        });

        ItemResponseDto response = itemService.updateItem(TestOrganizations.PRIMARY, itemId, updateRequest, AUTHOR_ID);

        assertNotNull(response);
        assertEquals(itemId, response.getItemId());
        assertEquals(2L, response.getItemVersionId());
        assertEquals(2, response.getVersionNumber());
        assertEquals(updatedStatement, response.getStatement());
        assertEquals(2, response.getTotalVersions());

        // Verify previous version remained intact
        assertEquals(2, existingItem.getVersions().size());
        assertEquals(1L, existingItem.getVersions().get(0).getId());
        assertEquals(INITIAL_STATEMENT, existingItem.getVersions().get(0).getStatement());
        assertEquals(1, existingItem.getVersions().get(0).getVersionNumber());
    }

    @Test
    @DisplayName("HU11 - Dos ediciones simultaneas: la segunda recibe un conflicto, no un 500")
    void concurrentEdit_isAConflict() {
        Long itemId = 300L;
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, AUTHOR_ID, Instant.now());
        item.setId(itemId);
        addSimpleVersion(item, "Version 1").setId(30L);
        when(itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(itemId, TestOrganizations.PRIMARY)).thenReturn(Optional.of(item));
        when(itemRepository.saveAndFlush(any(ItemEntity.class)))
                .thenThrow(new DataIntegrityViolationException("uq_item_version"));

        ResponseStatusException conflict = assertThrows(ResponseStatusException.class,
                () -> itemService.updateItem(TestOrganizations.PRIMARY, itemId, requestWith("Version 2"), AUTHOR_ID));

        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
        verify(itemAuditRepository, never()).save(any());
    }

    @Test
    @DisplayName("CA3 - Three successive edits result in 1 item and 3 versions with distinct stable IDs")
    void threeSuccessiveEdits_shouldResultInOneItemAndThreeVersionsWithDistinctStableIds() {
        Long itemId = 200L;
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, AUTHOR_ID, Instant.now());
        item.setId(itemId);
        ItemVersionEntity v1 = addSimpleVersion(item, "Version 1");
        v1.setId(10L);

        when(itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(itemId, TestOrganizations.PRIMARY)).thenReturn(Optional.of(item));
        when(itemRepository.saveAndFlush(any(ItemEntity.class))).thenAnswer(invocation -> {
            ItemEntity saved = invocation.getArgument(0);
            int lastIndex = saved.getVersions().size() - 1;
            saved.getVersions().get(lastIndex).setId(10L + lastIndex);
            return saved;
        });

        // First edit -> v2
        ItemResponseDto edit1 = itemService.updateItem(TestOrganizations.PRIMARY, itemId, requestWith("Version 2"), AUTHOR_ID);
        assertEquals(itemId, edit1.getItemId());
        assertEquals(11L, edit1.getItemVersionId());
        assertEquals(2, edit1.getVersionNumber());

        // Second edit -> v3
        ItemResponseDto edit2 = itemService.updateItem(TestOrganizations.PRIMARY, itemId, requestWith("Version 3"), AUTHOR_ID);
        assertEquals(itemId, edit2.getItemId());
        assertEquals(12L, edit2.getItemVersionId());
        assertEquals(3, edit2.getVersionNumber());

        // Assert 1 item and 3 versions with distinct IDs
        assertEquals(3, item.getVersions().size());
        assertEquals(10L, item.getVersions().get(0).getId());
        assertEquals(11L, item.getVersions().get(1).getId());
        assertEquals(12L, item.getVersions().get(2).getId());
    }

    @Test
    @DisplayName("CA4 - listItems devuelve la pagina que arma la consulta, con el patron sin acentos")
    void listItems_returnsTheProjectedPageAndFoldsTheSearchTerm() {
        final ItemBankRow row = new ItemBankRow(1L, 102L, 2, "Item 1 V2 (Active)",
                ItemType.TRUE_FALSE, AUTHOR_ID, 2, Instant.now(), 0L, null, null, null);
        when(itemRepository.searchBankSummaries(eq(TestOrganizations.PRIMARY), eq(AUTHOR_ID), isNull(), eq("%opcion%"),
                eq(ItemCategoryFilter.NONE), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(row)));

        PageResponseDto<ItemSummaryResponse> result = itemService.listItems(TestOrganizations.PRIMARY, AUTHOR_ID,
                new ItemBankQuery(null, " Opción ", null, ItemCategoryFilter.NONE, null, 0, 10));

        assertEquals(1, result.content().size());
        assertEquals(1, result.totalElements());
        assertEquals(ItemSummaryResponse.of(row, List.of()), result.content().get(0));
    }

    @Test
    @DisplayName("getItem returns active version and total version count")
    void getItem_shouldReturnActiveVersionAndTotalCount() {
        Long itemId = 50L;
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, AUTHOR_ID, Instant.now());
        item.setId(itemId);
        addSimpleVersion(item, "V1").setId(1L);
        addSimpleVersion(item, "V2").setId(2L);

        when(itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(itemId, TestOrganizations.PRIMARY)).thenReturn(Optional.of(item));

        ItemResponseDto response = itemService.getItem(TestOrganizations.PRIMARY, itemId, AUTHOR_ID);

        assertNotNull(response);
        assertEquals(itemId, response.getItemId());
        assertEquals(2L, response.getItemVersionId());
        assertEquals(2, response.getVersionNumber());
        assertEquals("V2", response.getStatement());
        assertEquals(2, response.getTotalVersions());
    }

    @Test
    @DisplayName("getItem throws 404 when item does not exist")
    void getItem_shouldThrowNotFound_whenItemDoesNotExist() {
        when(itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(999L, TestOrganizations.PRIMARY)).thenReturn(Optional.empty());

        assertThrows(ResponseStatusException.class, () -> itemService.getItem(TestOrganizations.PRIMARY, 999L, AUTHOR_ID));
    }

    @Test
    @DisplayName("getItem throws 404 when the item exists but has no versions")
    void getItem_shouldThrowNotFound_whenItemHasNoVersions() {
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, AUTHOR_ID, Instant.now());
        item.setId(77L);
        when(itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(77L, TestOrganizations.PRIMARY)).thenReturn(Optional.of(item));

        assertThrows(ResponseStatusException.class, () -> itemService.getItem(TestOrganizations.PRIMARY, 77L, AUTHOR_ID));
    }

    @Test
    @DisplayName("HU59 #3019 - normalizar camelCase a snake_case antes de guardar")
    void createItem_shouldNormalizeCamelCaseKeysBeforeSaving() {
        final ItemRequestDto request = ItemRequestDto.builder()
                .statement("Test snake")
                .type(ItemType.MULTIPLE_CHOICE)
                .payload(tree("{\"options\":[\"a\",\"b\"]}"))
                .criterion(tree("{\"correctIndex\":0}"))
                .build();

        when(itemRepository.save(any(ItemEntity.class))).thenAnswer(invocation -> {
            ItemEntity entity = invocation.getArgument(0);
            entity.setId(101L);
            entity.getVersions().get(0).setId(1L);
            return entity;
        });

        itemService.createItem(TestOrganizations.PRIMARY, request, AUTHOR_ID, COURSE);

        verify(itemRepository).save(argThat(entity -> {
            String savedCriterion = entity.getVersions().get(0).getCriterion();
            return savedCriterion.contains("correct_index") && !savedCriterion.contains("correctIndex");
        }));
    }

    @Test
    @DisplayName("Pregunta unica - in_bank=false la crea fuera del banco; ausente o true, en el banco")
    void createItem_shouldKeepTheQuestionOutOfTheBank_onlyWhenAskedTo() {
        when(itemRepository.save(any(ItemEntity.class))).thenAnswer(invocation -> {
            ItemEntity entity = invocation.getArgument(0);
            entity.setId(102L);
            entity.getVersions().get(0).setId(1L);
            return entity;
        });
        final ItemRequestDto unique = requestWith(INITIAL_STATEMENT);
        unique.setInBank(false);

        itemService.createItem(TestOrganizations.PRIMARY, unique, AUTHOR_ID, COURSE);
        itemService.createItem(TestOrganizations.PRIMARY, requestWith(INITIAL_STATEMENT), AUTHOR_ID, COURSE);

        final var saved = org.mockito.ArgumentCaptor.forClass(ItemEntity.class);
        verify(itemRepository, org.mockito.Mockito.times(2)).save(saved.capture());
        assertEquals(false, saved.getAllValues().get(0).isInBank());
        assertEquals(true, saved.getAllValues().get(1).isInBank());
    }

    /** HU123: una pregunta abierta valida, con la marca que se le pida (null = ausente). */
    private static ItemRequestDto openRequest(final Boolean aiCorrection) {
        return ItemRequestDto.builder()
                .statement("Explique el encapsulamiento")
                .type(ItemType.OPEN_ANSWER)
                .payload(tree("{\"instructions\":\"Explicar\"}"))
                .aiCorrection(aiCorrection)
                .build();
    }

    /** HU123: una pregunta abierta ya guardada con su version 1, con la marca que se le pida. */
    private ItemEntity storedOpenItem(final boolean aiCorrection) {
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, AUTHOR_ID, Instant.now());
        item.setId(500L);
        item.addVersion("Explique el encapsulamiento", ItemType.OPEN_ANSWER, "{\"instructions\":\"Explicar\"}", "{}",
                Instant.now(), aiCorrection).setId(50L);
        when(itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(500L, TestOrganizations.PRIMARY)).thenReturn(Optional.of(item));
        when(itemRepository.saveAndFlush(any(ItemEntity.class))).thenAnswer(invocation -> {
            final ItemEntity saved = invocation.getArgument(0);
            saved.getLatestVersion().setId(51L);
            return saved;
        });
        return item;
    }

    private void echoCreatedItem() {
        when(itemRepository.save(any(ItemEntity.class))).thenAnswer(invocation -> {
            final ItemEntity entity = invocation.getArgument(0);
            entity.setId(100L);
            entity.getVersions().get(0).setId(1L);
            return entity;
        });
    }

    @Test
    @DisplayName("HU123: una pregunta abierta nueva con ai_correction en true la guarda y la devuelve")
    void createItem_shouldStoreAiCorrectionOfAnOpenQuestion() {
        echoCreatedItem();

        final ItemResponseDto response = itemService.createItem(TestOrganizations.PRIMARY, openRequest(true), AUTHOR_ID,
                COURSE);

        assertTrue(response.isAiCorrection());
        verify(itemRepository).save(argThat(
                entity -> entity.getVersions().get(0).isAiCorrection()));
    }

    @Test
    @DisplayName("HU123: sin ai_correction, una pregunta nueva nace apagada")
    void createItem_shouldDefaultAiCorrectionToFalse() {
        echoCreatedItem();

        assertFalse(itemService.createItem(TestOrganizations.PRIMARY, openRequest(null), AUTHOR_ID, COURSE).isAiCorrection());
    }

    /** HU123: una pregunta abierta con el origen pedido (null = escrita a mano), sin la marca. */
    private static ItemRequestDto openRequestWithOrigin(final ItemOriginSource source, final Boolean aiCorrection) {
        final ItemRequestDto request = openRequest(aiCorrection);
        request.setOrigin(new ItemOriginDto(UUID.randomUUID(), 1, COURSE, source));
        return request;
    }

    @Test
    @DisplayName("HU123: sin ai_correction, una abierta del generador nace prendida (como antes de HU123)")
    void createItem_shouldDefaultAiCorrectionToTrueForGeneratorOrigin() {
        echoCreatedItem();

        assertTrue(itemService.createItem(TestOrganizations.PRIMARY, openRequestWithOrigin(null, null), AUTHOR_ID, COURSE)
                .isAiCorrection());
        assertTrue(itemService.createItem(TestOrganizations.PRIMARY,
                openRequestWithOrigin(ItemOriginSource.GENERATOR, null), AUTHOR_ID, COURSE).isAiCorrection());
    }

    @Test
    @DisplayName("HU123: ai_correction en false explicito se respeta aunque venga del generador")
    void createItem_shouldRespectExplicitFalseForGeneratorOrigin() {
        echoCreatedItem();

        assertFalse(itemService.createItem(TestOrganizations.PRIMARY, openRequestWithOrigin(null, false), AUTHOR_ID, COURSE)
                .isAiCorrection());
    }

    @Test
    @DisplayName("HU123: sin ai_correction, una abierta importada de un archivo nace apagada")
    void createItem_shouldDefaultAiCorrectionToFalseForFileOrigin() {
        echoCreatedItem();

        assertFalse(itemService.createItem(TestOrganizations.PRIMARY,
                openRequestWithOrigin(ItemOriginSource.FILE, null), AUTHOR_ID, COURSE)
                .isAiCorrection());
    }

    @Test
    @DisplayName("HU123: un tipo que no es abierta con origen del generador sigue apagado")
    void createItem_shouldKeepOtherTypesOffForGeneratorOrigin() {
        echoCreatedItem();
        final ItemRequestDto request = requestWith(INITIAL_STATEMENT);
        request.setOrigin(new ItemOriginDto(UUID.randomUUID(), 1, COURSE, null));

        assertFalse(itemService.createItem(TestOrganizations.PRIMARY, request, AUTHOR_ID, COURSE).isAiCorrection());
    }

    @Test
    @DisplayName("HU123: en un tipo que no es abierta el ai_correction se ignora y se guarda en false")
    void createItem_shouldIgnoreAiCorrectionOfOtherTypes() {
        echoCreatedItem();
        final ItemRequestDto request = requestWith(INITIAL_STATEMENT);
        request.setAiCorrection(true);

        assertFalse(itemService.createItem(TestOrganizations.PRIMARY, request, AUTHOR_ID, COURSE).isAiCorrection());
    }

    @Test
    @DisplayName("HU123: una edicion sin ai_correction conserva el de la version anterior")
    void updateItem_shouldKeepThePreviousAiCorrectionWhenAbsent() {
        storedOpenItem(true);
        final ItemRequestDto edit = openRequest(null);
        edit.setStatement("Explique el encapsulamiento en Java");

        final ItemResponseDto response = itemService.updateItem(TestOrganizations.PRIMARY, 500L, edit, AUTHOR_ID);

        assertTrue(response.isAiCorrection());
    }

    @Test
    @DisplayName("HU123: una edicion que solo cambia ai_correction se acepta como errata, guarda la version y no recalcula")
    void updateItem_flippingOnlyAiCorrectionIsAnErratumWithoutRecalculation() {
        final ItemEntity item = storedOpenItem(false);

        final ItemResponseDto response = itemService.updateItem(TestOrganizations.PRIMARY, 500L, openRequest(true),
                AUTHOR_ID);

        assertEquals(EditClassification.ERRATUM, response.getEditClassification());
        assertEquals(2, item.getVersions().size());
        assertFalse(item.getVersions().get(0).isAiCorrection(), "la version anterior no cambia");
        assertTrue(item.getVersions().get(1).isAiCorrection());
        assertTrue(response.isAiCorrection());
        verify(events, never()).publishEvent(any());
    }

    @Test
    @DisplayName("HU123: ai_correction en false explicito apaga la marca de la version anterior")
    void updateItem_shouldTurnAiCorrectionOffWhenSentFalse() {
        storedOpenItem(true);

        assertFalse(itemService.updateItem(TestOrganizations.PRIMARY, 500L, openRequest(false), AUTHOR_ID).isAiCorrection());
    }
}
