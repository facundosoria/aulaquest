package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCapabilityDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCatalogEventDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCatalogResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.RejectedCatalogEntryDto;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterCapability;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterCatalogSnapshot;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterCapabilityRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterCatalogProducerRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterCatalogSnapshotRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterCatalogService;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Validates catalog declarations and reconciles them with stored definitions. */
@Service
@RequiredArgsConstructor
@Slf4j
@SuppressWarnings("checkstyle:MagicNumber")
public class ParameterCatalogServiceImpl implements ParameterCatalogService {
    /** Stores or describes capabilityRepository. */
    private final ParameterCapabilityRepository capabilityRepository;
    /** Stores or describes snapshotRepository. */
    private final ParameterCatalogSnapshotRepository snapshotRepository;
    /** Stores or describes producerRepository. */
    private final ParameterCatalogProducerRepository producerRepository;
    /** Stores or describes definitionRepository. */
    private final ParameterDefinitionRepository definitionRepository;
    /** Validates owner, metadata, rules, and default values in catalog entries. */
    private final ParameterCatalogEntryValidator entryValidator;

    /**
     * {@inheritDoc}
     *
     * <p>A rejected catalog does not roll back: a rollback would mark the
     * consumer's shared transaction rollback-only, so its commit would fail
     * after the record reaches the DLT and Kafka would redeliver it. Checks
     * that throw run before the first write: nothing is left half done.</p>
     */
    @Override
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public void receive(ParameterCatalogEventDto event, String kafkaKey, String sourceTopic) {
        ParameterCatalogEventDto.Payload payload = event.getPayload();
        String owner = payload.getOwnerMicroservice();
        long version = payload.getCatalogVersion();
        if (!producerRepository.existsByOwnerMicroserviceAndProducer(owner, event.getProducer())) {
            throw new IllegalArgumentException("producer does not own catalog");
        }
        if (!entryValidator.isOwnerAllowed(owner) || !owner.equals(kafkaKey)) {
            throw new IllegalArgumentException("owner does not match catalog key");
        }
        if (!entryValidator.isTopicOfOwner(owner, sourceTopic)) {
            throw new IllegalArgumentException("owner does not match topic");
        }
        ParameterCatalogSnapshot previous = snapshotRepository.findById(owner).orElse(null);
        if (previous != null && version <= previous.getCatalogVersion()) {
            log.debug("Ignored stale catalog owner={} version={} current={}", owner, version, previous.getCatalogVersion());
            return;
        }
        List<RejectedCatalogEntryDto> rejected = new ArrayList<>();
        List<ParameterCatalogEventDto.Entry> entries = payload.getParameters();
        Set<String> seen = new HashSet<>();
        capabilityRepository.findByOwnerMicroserviceOrderByParamKeyAsc(owner).forEach(capability -> {
            capability.setStatus("DEPRECATED");
            capability.setCatalogVersion(version);
        });
        for (ParameterCatalogEventDto.Entry entry : entries) {
            String rejection = entryValidator.validate(owner, entry, seen);
            if (rejection != null) {
                rejected.add(RejectedCatalogEntryDto.builder().paramKey(entry.getParamKey()).code(rejection).build());
                continue;
            }
            ParameterDefinition definition = definitionRepository.findById(entry.getParamKey()).orElse(null);
            boolean drift = definition != null && (!equalsJson(definition.getValueType(), entry.getValueType())
                    || !equalsJson(definition.getValidationRules(), entry.getValidationRules()));
            if (drift) {
                log.warn("Parameter catalog drift owner={} key={} definition remains unchanged", owner, entry.getParamKey());
            }
            ParameterCapability capability = ParameterCapability.builder()
                    .ownerMicroservice(owner).paramKey(entry.getParamKey()).name(entry.getName())
                    .description(entry.getDescription()).parameterType(entry.getParameterType())
                    .scope(scopeOf(entry))
                    .valueType(entry.getValueType()).defaultValue(entry.getDefaultValue())
                    .validationRules(entry.getValidationRules()).readiness(entry.getReadiness())
                    .status("OFFERED").drift(drift).catalogVersion(version).build();
            capabilityRepository.save(capability);
        }
        snapshotRepository.save(ParameterCatalogSnapshot.builder().ownerMicroservice(owner)
                .catalogVersion(version).rejected(rejected).build());
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public ParameterCatalogResponseDto findCapabilities(String ownerMicroservice) {
        ParameterCatalogSnapshot snapshot = snapshotRepository.findById(ownerMicroservice).orElse(null);
        List<ParameterCapabilityDto> parameters = capabilityRepository
                .findByOwnerMicroserviceOrderByParamKeyAsc(ownerMicroservice).stream()
                .map(capability -> ParameterCapabilityDto.builder().paramKey(capability.getParamKey())
                        .name(capability.getName()).description(capability.getDescription())
                        .parameterType(capability.getParameterType()).valueType(capability.getValueType())
                        .scope(capability.getScope())
                        .defaultValue(capability.getDefaultValue()).validationRules(capability.getValidationRules())
                        .readiness(capability.getReadiness()).status(capability.getStatus()).drift(capability.isDrift())
                        .build()).toList();
        List<RejectedCatalogEntryDto> rejected = rejectedEntries(snapshot);
        return ParameterCatalogResponseDto.builder().ownerMicroservice(ownerMicroservice)
                .catalogVersion(snapshot == null ? null : snapshot.getCatalogVersion())
                .parameters(parameters).rejected(rejected).build();
    }

    private boolean equalsJson(Object left, Object right) {
        return Objects.equals(left, right);
    }

    private List<RejectedCatalogEntryDto> rejectedEntries(ParameterCatalogSnapshot snapshot) {
        if (snapshot == null || !(snapshot.getRejected() instanceof List<?> values)) {
            return List.of();
        }
        return values.stream().filter(Map.class::isInstance).map(Map.class::cast)
                .map(value -> RejectedCatalogEntryDto.builder()
                        .paramKey(value.get("paramKey") == null ? (String) value.get("param_key")
                                : String.valueOf(value.get("paramKey")))
                        .code(String.valueOf(value.get("code"))).build())
                .toList();
    }

    /**
     * Scope a producer declares; an absent one is ORGANIZATION.
     *
     * @param entry declared catalog entry
     * @return PLATFORM or ORGANIZATION
     */
    private static String scopeOf(ParameterCatalogEventDto.Entry entry) {
        return entry.getScope() == null ? "ORGANIZATION" : entry.getScope();
    }
}
