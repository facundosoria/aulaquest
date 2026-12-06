package ar.edu.utn.frc.tup.p4.administration.services.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCatalogEventDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCatalogResponseDto;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterCatalogSnapshot;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterCapabilityRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterCatalogProducerRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterCatalogSnapshotRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionAttribute;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("ParameterCatalogServiceImpl")
class ParameterCatalogServiceImplTest {
    @Mock
    private ParameterCapabilityRepository capabilityRepository;
    @Mock
    private ParameterCatalogSnapshotRepository snapshotRepository;
    @Mock
    private ParameterCatalogProducerRepository producerRepository;
    @Mock
    private ParameterDefinitionRepository definitionRepository;
    @Mock
    private ParameterCatalogEntryValidator entryValidator;
    private ParameterCatalogServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ParameterCatalogServiceImpl(capabilityRepository, snapshotRepository, producerRepository,
                definitionRepository, entryValidator);
    }

    @Test
    @DisplayName("stores a valid declaration without creating a parameter definition")
    void receive_validDeclaration_persistsOfferedCapabilityOnly() {
        // GIVEN
        ParameterCatalogEventDto event = event(4L, entry("t10.limit", 10));
        when(producerRepository.existsByOwnerMicroserviceAndProducer("T10_ROADMAP", "tema-10-roadmap-service"))
                .thenReturn(true);
        when(entryValidator.isOwnerAllowed("T10_ROADMAP")).thenReturn(true);
        when(entryValidator.isTopicOfOwner("T10_ROADMAP", "roadmap.events")).thenReturn(true);
        when(snapshotRepository.findById("T10_ROADMAP")).thenReturn(Optional.empty());
        when(capabilityRepository.findByOwnerMicroserviceOrderByParamKeyAsc("T10_ROADMAP")).thenReturn(List.of());
        when(definitionRepository.findById("t10.limit")).thenReturn(Optional.empty());
        when(entryValidator.validate(any(), any(), any())).thenReturn(null);

        // WHEN
        service.receive(event, "T10_ROADMAP", "roadmap.events");

        // THEN
        verify(capabilityRepository).save(any());
        verify(snapshotRepository).save(any(ParameterCatalogSnapshot.class));
        verify(definitionRepository, never()).save(any());
    }

    @Test
    @DisplayName("ignores a catalog version that has already been processed")
    void receive_equalCatalogVersion_doesNotChangeCapabilities() {
        // GIVEN
        ParameterCatalogEventDto event = event(3L, entry("t10.limit", 10));
        when(producerRepository.existsByOwnerMicroserviceAndProducer("T10_ROADMAP", "tema-10-roadmap-service"))
                .thenReturn(true);
        when(entryValidator.isOwnerAllowed("T10_ROADMAP")).thenReturn(true);
        when(entryValidator.isTopicOfOwner("T10_ROADMAP", "roadmap.events")).thenReturn(true);
        when(snapshotRepository.findById("T10_ROADMAP")).thenReturn(Optional.of(ParameterCatalogSnapshot.builder()
                .ownerMicroservice("T10_ROADMAP").catalogVersion(3L).rejected(List.of()).build()));

        // WHEN
        service.receive(event, "T10_ROADMAP", "roadmap.events");

        // THEN
        verify(capabilityRepository, never()).save(any());
        verify(snapshotRepository, never()).save(any());
    }

    @Test
    @DisplayName("rejects a catalog sent by a producer not registered for its owner")
    void receive_unregisteredProducer_throwsForDeadLetterHandling() {
        // GIVEN
        ParameterCatalogEventDto event = event(4L, entry("t10.limit", 10));
        when(producerRepository.existsByOwnerMicroserviceAndProducer("T10_ROADMAP", "tema-10-roadmap-service"))
                .thenReturn(false);

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> service.receive(event, "T10_ROADMAP", "roadmap.events"));
        verify(snapshotRepository, never()).save(any());
    }

    @Test
    @DisplayName("rejects a catalog read from the domain topic of another owner")
    void receive_topicOfAnotherOwner_throwsForDeadLetterHandling() {
        // GIVEN
        ParameterCatalogEventDto event = event(4L, entry("t10.limit", 10));
        when(producerRepository.existsByOwnerMicroserviceAndProducer("T10_ROADMAP", "tema-10-roadmap-service"))
                .thenReturn(true);
        when(entryValidator.isOwnerAllowed("T10_ROADMAP")).thenReturn(true);
        when(entryValidator.isTopicOfOwner("T10_ROADMAP", "courses.events")).thenReturn(false);

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> service.receive(event, "T10_ROADMAP", "courses.events"));
        verify(snapshotRepository, never()).save(any());
    }

    @Test
    @DisplayName("does not roll back the consumer's transaction when it rejects a catalog")
    void receive_rejectedCatalog_doesNotMarkTheJoinedTransactionRollbackOnly() throws NoSuchMethodException {
        // GIVEN
        Method receive = ParameterCatalogServiceImpl.class.getMethod("receive",
                ParameterCatalogEventDto.class, String.class, String.class);

        // WHEN
        TransactionAttribute attribute = new AnnotationTransactionAttributeSource()
                .getTransactionAttribute(receive, ParameterCatalogServiceImpl.class);

        // THEN
        assertNotNull(attribute);
        assertFalse(attribute.rollbackOn(new IllegalArgumentException("owner does not match topic")));
        assertTrue(attribute.rollbackOn(new IllegalStateException("database down")));
    }

    @Test
    @DisplayName("returns the last processed catalog version in snake_case response DTO")
    void findCapabilities_snapshotExists_returnsOwnerAndVersion() {
        // GIVEN
        when(snapshotRepository.findById("T10_ROADMAP")).thenReturn(Optional.of(ParameterCatalogSnapshot.builder()
                .ownerMicroservice("T10_ROADMAP").catalogVersion(7L).rejected(List.of()).build()));
        when(capabilityRepository.findByOwnerMicroserviceOrderByParamKeyAsc("T10_ROADMAP")).thenReturn(List.of());

        // WHEN
        ParameterCatalogResponseDto response = service.findCapabilities("T10_ROADMAP");

        // THEN
        assertEquals("T10_ROADMAP", response.getOwnerMicroservice());
        assertEquals(7L, response.getCatalogVersion());
        assertEquals(List.of(), response.getParameters());
    }

    @Test
    @DisplayName("receive throws IllegalArgumentException when owner does not match kafka key")
    void receive_ownerNotMatchingKafkaKey_throwsIllegalArgumentException() {
        // GIVEN
        ParameterCatalogEventDto event = event(4L, entry("t10.limit", 10));
        when(producerRepository.existsByOwnerMicroserviceAndProducer("T10_ROADMAP", "tema-10-roadmap-service"))
                .thenReturn(true);
        when(entryValidator.isOwnerAllowed("T10_ROADMAP")).thenReturn(true);

        // WHEN
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.receive(event, "DIFFERENT_KEY", "roadmap.events"));

        // THEN
        assertEquals("owner does not match catalog key", ex.getMessage());
    }

    @Test
    @DisplayName("receive updates existing capabilities to DEPRECATED and detects drift when rules differ")
    void receive_existingCapabilitiesAndDrift_deprecatesOldAndMarksDrift() {
        // GIVEN
        ParameterCatalogEventDto event = event(5L, entry("t10.limit", 10));
        when(producerRepository.existsByOwnerMicroserviceAndProducer("T10_ROADMAP", "tema-10-roadmap-service"))
                .thenReturn(true);
        when(entryValidator.isOwnerAllowed("T10_ROADMAP")).thenReturn(true);
        when(entryValidator.isTopicOfOwner("T10_ROADMAP", "roadmap.events")).thenReturn(true);
        when(snapshotRepository.findById("T10_ROADMAP")).thenReturn(Optional.empty());

        ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability existingCap = ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability.builder()
                .paramKey("t10.old").status("OFFERED").build();
        when(capabilityRepository.findByOwnerMicroserviceOrderByParamKeyAsc("T10_ROADMAP"))
                .thenReturn(List.of(existingCap));

        ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition existingDef = ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition.builder()
                .paramKey("t10.limit").valueType("STRING").validationRules(Map.of("min", 5)).build();
        when(definitionRepository.findById("t10.limit")).thenReturn(Optional.of(existingDef));
        when(entryValidator.validate(any(), any(), any())).thenReturn(null);

        // WHEN
        service.receive(event, "T10_ROADMAP", "roadmap.events");

        // THEN
        assertEquals("DEPRECATED", existingCap.getStatus());
        assertEquals(5L, existingCap.getCatalogVersion());

        org.mockito.ArgumentCaptor<ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability> capCaptor =
                org.mockito.ArgumentCaptor.forClass(ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability.class);
        verify(capabilityRepository).save(capCaptor.capture());
        ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability savedCap = capCaptor.getValue();
        assertEquals("t10.limit", savedCap.getParamKey());
        assertEquals("OFFERED", savedCap.getStatus());
        assertTrue(savedCap.isDrift());
        assertEquals("ORGANIZATION", savedCap.getScope());
        assertEquals(5L, savedCap.getCatalogVersion());

        verify(snapshotRepository).save(any());
    }

    @Test
    @DisplayName("receive saves capability with drift false when rules and valueType match definition")
    void receive_matchingDefinition_savesCapabilityWithoutDrift() {
        // GIVEN
        ParameterCatalogEventDto event = event(5L, entry("t10.limit", 10));
        when(producerRepository.existsByOwnerMicroserviceAndProducer("T10_ROADMAP", "tema-10-roadmap-service"))
                .thenReturn(true);
        when(entryValidator.isOwnerAllowed("T10_ROADMAP")).thenReturn(true);
        when(entryValidator.isTopicOfOwner("T10_ROADMAP", "roadmap.events")).thenReturn(true);
        when(snapshotRepository.findById("T10_ROADMAP")).thenReturn(Optional.empty());
        when(capabilityRepository.findByOwnerMicroserviceOrderByParamKeyAsc("T10_ROADMAP")).thenReturn(List.of());

        ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition matchingDef = ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition.builder()
                .paramKey("t10.limit").valueType("INTEGER").validationRules(Map.of("min", 1, "max", 20)).build();
        when(definitionRepository.findById("t10.limit")).thenReturn(Optional.of(matchingDef));
        when(entryValidator.validate(any(), any(), any())).thenReturn(null);

        // WHEN
        service.receive(event, "T10_ROADMAP", "roadmap.events");

        // THEN
        org.mockito.ArgumentCaptor<ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability> capCaptor =
                org.mockito.ArgumentCaptor.forClass(ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability.class);
        verify(capabilityRepository).save(capCaptor.capture());
        ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability savedCap = capCaptor.getValue();
        assertEquals("t10.limit", savedCap.getParamKey());
        assertEquals("OFFERED", savedCap.getStatus());
        assertFalse(savedCap.isDrift());
    }

    @Test
    @DisplayName("receive accumulates rejected entries in snapshot when validator fails entry")
    void receive_validatorRejection_addsToRejectedList() {
        // GIVEN
        ParameterCatalogEventDto event = event(6L, entry("t10.invalid", 10));
        when(producerRepository.existsByOwnerMicroserviceAndProducer("T10_ROADMAP", "tema-10-roadmap-service"))
                .thenReturn(true);
        when(entryValidator.isOwnerAllowed("T10_ROADMAP")).thenReturn(true);
        when(entryValidator.isTopicOfOwner("T10_ROADMAP", "roadmap.events")).thenReturn(true);
        when(snapshotRepository.findById("T10_ROADMAP")).thenReturn(Optional.empty());
        when(capabilityRepository.findByOwnerMicroserviceOrderByParamKeyAsc("T10_ROADMAP")).thenReturn(List.of());
        when(entryValidator.validate(any(), any(), any())).thenReturn("INVALID_DEFAULT_VALUE");

        // WHEN
        service.receive(event, "T10_ROADMAP", "roadmap.events");

        // THEN
        verify(capabilityRepository, never()).save(any());
        org.mockito.ArgumentCaptor<ParameterCatalogSnapshot> snapshotCaptor =
                org.mockito.ArgumentCaptor.forClass(ParameterCatalogSnapshot.class);
        verify(snapshotRepository).save(snapshotCaptor.capture());
        ParameterCatalogSnapshot savedSnapshot = snapshotCaptor.getValue();
        assertEquals(6L, savedSnapshot.getCatalogVersion());
        assertEquals("T10_ROADMAP", savedSnapshot.getOwnerMicroservice());
        assertNotNull(savedSnapshot.getRejected());
        assertEquals(1, ((List<?>) savedSnapshot.getRejected()).size());
        ar.edu.utn.frc.tup.p4.administration.dtos.catalog.RejectedCatalogEntryDto rejectedDto =
                (ar.edu.utn.frc.tup.p4.administration.dtos.catalog.RejectedCatalogEntryDto) ((List<?>) savedSnapshot.getRejected()).get(0);
        assertEquals("t10.invalid", rejectedDto.getParamKey());
        assertEquals("INVALID_DEFAULT_VALUE", rejectedDto.getCode());
    }

    @Test
    @DisplayName("findCapabilities maps capabilities and rejected entries from snapshot")
    void findCapabilities_withParametersAndRejectedEntries_returnsMappedDtos() {
        // GIVEN
        ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability capability = ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability.builder()
                .paramKey("t10.limit").name("Limit").description("Desc")
                .parameterType("SYSTEM").valueType("INTEGER").scope("ORGANIZATION")
                .defaultValue(10).validationRules(Map.of()).readiness("READY")
                .status("OFFERED").drift(false).build();
        when(capabilityRepository.findByOwnerMicroserviceOrderByParamKeyAsc("T10_ROADMAP"))
                .thenReturn(List.of(capability));

        List<Map<String, Object>> rejectedList = List.of(
                Map.of("paramKey", "t10.bad1", "code", "BAD_CODE_1"),
                Map.of("param_key", "t10.bad2", "code", "BAD_CODE_2")
        );
        ParameterCatalogSnapshot snapshot = ParameterCatalogSnapshot.builder()
                .ownerMicroservice("T10_ROADMAP").catalogVersion(8L).rejected(rejectedList).build();
        when(snapshotRepository.findById("T10_ROADMAP")).thenReturn(Optional.of(snapshot));

        // WHEN
        ParameterCatalogResponseDto response = service.findCapabilities("T10_ROADMAP");

        // THEN
        assertNotNull(response);
        assertEquals("T10_ROADMAP", response.getOwnerMicroservice());
        assertEquals(8L, response.getCatalogVersion());
        assertEquals(1, response.getParameters().size());
        ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCapabilityDto paramDto = response.getParameters().get(0);
        assertEquals("t10.limit", paramDto.getParamKey());
        assertEquals("Limit", paramDto.getName());
        assertEquals("Desc", paramDto.getDescription());
        assertEquals("SYSTEM", paramDto.getParameterType());
        assertEquals("INTEGER", paramDto.getValueType());
        assertEquals("ORGANIZATION", paramDto.getScope());
        assertEquals(10, paramDto.getDefaultValue());
        assertEquals("READY", paramDto.getReadiness());
        assertEquals("OFFERED", paramDto.getStatus());
        assertFalse(paramDto.isDrift());

        assertEquals(2, response.getRejected().size());
        assertEquals("t10.bad1", response.getRejected().get(0).getParamKey());
        assertEquals("BAD_CODE_1", response.getRejected().get(0).getCode());
        assertEquals("t10.bad2", response.getRejected().get(1).getParamKey());
        assertEquals("BAD_CODE_2", response.getRejected().get(1).getCode());
    }

    @Test
    @DisplayName("findCapabilities returns empty rejected list when snapshot is null")
    void findCapabilities_nullSnapshot_returnsEmptyRejectedList() {
        // GIVEN
        when(snapshotRepository.findById("T10_ROADMAP")).thenReturn(Optional.empty());
        when(capabilityRepository.findByOwnerMicroserviceOrderByParamKeyAsc("T10_ROADMAP")).thenReturn(List.of());

        // WHEN
        ParameterCatalogResponseDto response = service.findCapabilities("T10_ROADMAP");

        // THEN
        assertNotNull(response);
        assertEquals(List.of(), response.getRejected());
    }

    private ParameterCatalogEventDto event(long version, ParameterCatalogEventDto.Entry... entries) {
        ParameterCatalogEventDto event = new ParameterCatalogEventDto();
        event.setEventId("evt-1");
        event.setEventType("PARAMETER_CATALOG_DECLARED");
        event.setProducer("tema-10-roadmap-service");
        ParameterCatalogEventDto.Payload payload = new ParameterCatalogEventDto.Payload();
        payload.setOwnerMicroservice("T10_ROADMAP");
        payload.setCatalogVersion(version);
        payload.setParameters(List.of(entries));
        event.setPayload(payload);
        return event;
    }

    private ParameterCatalogEventDto.Entry entry(String key, Object defaultValue) {
        ParameterCatalogEventDto.Entry entry = new ParameterCatalogEventDto.Entry();
        entry.setParamKey(key);
        entry.setName("Limit");
        entry.setDescription("A dynamic limit");
        entry.setParameterType("SYSTEM");
        entry.setValueType("INTEGER");
        entry.setDefaultValue(defaultValue);
        entry.setValidationRules(Map.of("min", 1, "max", 20));
        entry.setReadiness("READY");
        return entry;
    }
}
