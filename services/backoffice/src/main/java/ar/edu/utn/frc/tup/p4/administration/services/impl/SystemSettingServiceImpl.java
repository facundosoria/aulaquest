package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.audit.AdministrativeAuditEventDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.UpdateParameterRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.settings.SystemSettingResponseDto;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationSystemSetting;
import ar.edu.utn.frc.tup.p4.administration.entities.SystemSetting;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationSystemSettingRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.SystemSettingRepository;
import ar.edu.utn.frc.tup.p4.administration.services.AdministrativeAuditPublisher;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.ReportLimits;
import ar.edu.utn.frc.tup.p4.administration.services.SystemSettingService;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActions;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditEntityTypes;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * System settings SYS-01..07 (HU19, S3-10): lists them, saves a value checked
 * by {@link SystemSettingRules} and audits the change through the outbox.
 * SYS-06 is an alias of PAR-26, the domains users-service enforces.
 */
@Service
@RequiredArgsConstructor
public class SystemSettingServiceImpl implements SystemSettingService {

    /** Logger instance. */
    private static final Logger LOG = LoggerFactory.getLogger(SystemSettingServiceImpl.class);

    /** Header the gateway injects with the acting user; the audit event needs it. */
    static final String ACTOR_HEADER = "X-User-Id";

    /** Longest actor id that fits the updated_by column. */
    static final int ACTOR_MAX_LENGTH = 100;

    /** Audit target of a system setting change. */
    static final String AUDIT_TARGET = "SystemSetting";

    /** Role of the actor: only ADMIN can change a setting. */
    private static final String ACTOR_ROLE = "ADMIN";

    /** Reason in the PAR-26 history when SYS-06 changes it. */
    static final String SYS06_CHANGE_REASON = "Changed from system setting SYS-06";

    /** Snapshot key of a text value in the audit event. */
    private static final String SNAPSHOT_VALUE = "value";

    /** Settings repository. */
    private final SystemSettingRepository systemSettingRepository;

    /** Organization-specific system-setting values. */
    private final OrganizationSystemSettingRepository organizationSystemSettingRepository;

    /** Publisher of the cross-team audit event. */
    private final AdministrativeAuditPublisher administrativeAuditPublisher;

    /** Global parameters, where PAR-26 (the SYS-06 domains) lives. */
    private final GlobalParameterService globalParameterService;

    /** Reads the JSON values stored as text. */
    private final ObjectMapper objectMapper;

    /** Append-only audit entries sharing the caller transaction. */
    private final AuditRecorder auditRecorder;

    /**
     * Lists every system setting in key order.
     *
     * @return the current value and version of each setting, never null
     */
    @Override
    @Transactional(readOnly = true)
    public List<SystemSettingResponseDto> findAll() {
        UUID organizationId = OrganizationContext.requireOrganizationId();
        Map<String, OrganizationSystemSetting> overrides = new LinkedHashMap<>();
        for (OrganizationSystemSetting override : organizationSystemSettingRepository
                .findAllByOrganizationId(organizationId)) {
            overrides.put(override.getSettingKey(), override);
        }
        return systemSettingRepository.findAllByOrderBySettingKeyAsc().stream()
                .map(setting -> toDto(setting, overrides.get(setting.getSettingKey())))
                .toList();
    }

    /**
     * Saves a value checked by its rule and audits it; a repeat is a no-op.
     *
     * @param key setting key, e.g. SYS-03
     * @param value new value as it arrived on the wire
     * @param actorId identifier of the acting user
     * @return the setting with its current version
     */
    @Override
    @Transactional
    public SystemSettingResponseDto update(String key, Object value, String actorId) {
        UUID organizationId = OrganizationContext.requireOrganizationId();
        String actor = requireActor(actorId);
        if (SystemSettingRules.INSTITUTIONAL_DOMAIN.equals(key)) {
            return updateInstitutionalDomains(SystemSettingRules.toStoredValue(key, value), actor);
        }
        SystemSetting setting = systemSettingRepository.findForUpdate(key)
                .orElseThrow(() -> new ResourceNotFoundException("System setting not found with key: " + key));
        String stored = SystemSettingRules.toStoredValue(key, value);
        OrganizationSystemSetting override = organizationSystemSettingRepository
                .findForUpdate(organizationId, key).orElse(null);
        String previousStored = override == null ? setting.getValue() : override.getValue();
        if (stored.equals(previousStored)) {
            // Same value: no new version and nothing to audit, so a repeated save is harmless.
            return toDto(setting, override);
        }

        Object previousValue = readValue(setting, previousStored);
        LocalDateTime updatedAt = LocalDateTime.now(ZoneOffset.UTC);
        OrganizationSystemSetting savedOverride = override == null
                ? OrganizationSystemSetting.builder()
                        .organizationId(organizationId)
                        .settingKey(key)
                        .value(stored)
                        .version(setting.getVersion() + 1)
                        .updatedBy(actor)
                        .updatedAt(updatedAt)
                        .build()
                : updateOverride(override, stored, actor, updatedAt);
        try {
            savedOverride = organizationSystemSettingRepository.saveAndFlush(savedOverride);
        } catch (ObjectOptimisticLockingFailureException ex) {
            throw new BusinessConflictException(
                    "System setting " + key + " was modified by another user; reload and try again", ex);
        }

        publishAuditEvent(key, previousValue, readValue(setting, savedOverride.getValue()), actor, organizationId);
        auditRecorder.record(AuditRecord.builder()
                .organizationId(organizationId)
                .eventType(AuditActions.SYSTEM_SETTING_CHANGED)
                .entityType(AuditEntityTypes.SYSTEM_SETTING)
                .entityKey(key).entityLabel(setting.getName())
                .actorId(actor).actorRole(ACTOR_ROLE)
                .actorKind(AdministrativeAuditActorKind.resolve(actor))
                .oldValue(previousValue).newValue(readValue(setting, savedOverride.getValue()))
                .build());
        return toDto(setting, savedOverride);
    }

    /**
     * Saves the SYS-06 domains in PAR-26. PAR-26 versions, records and audits
     * the change itself, so nothing is written to the SYS-06 row.
     *
     * @param stored the checked and normalized domains, as a JSON array
     * @param actor the acting user
     * @return SYS-06 with the domains and the version of PAR-26
     */
    private SystemSettingResponseDto updateInstitutionalDomains(String stored, String actor) {
        List<String> domains = readDomains(stored);
        ParameterResponseDto current =
                globalParameterService.findByKey(GlobalParameterService.INSTITUTIONAL_DOMAINS_PARAMETER);
        if (domains.equals(current.getValue())) {
            // Same domains: no new version, so a repeated save is harmless.
            return toInstitutionalDomainsDto(current);
        }
        UpdateParameterRequestDto request = UpdateParameterRequestDto.builder()
                .value(domains)
                .reason(SYS06_CHANGE_REASON)
                .build();
        return toInstitutionalDomainsDto(
                globalParameterService.update(
                        GlobalParameterService.INSTITUTIONAL_DOMAINS_PARAMETER, request, null, actor));
    }

    private List<String> readDomains(String stored) {
        try {
            return objectMapper.readValue(stored, new TypeReference<>() { });
        } catch (JsonProcessingException ex) {
            // SystemSettingRules just built this text, so it cannot be broken.
            throw new IllegalStateException("SYS-06 domains are not a JSON array", ex);
        }
    }

    private static SystemSettingResponseDto toInstitutionalDomainsDto(ParameterResponseDto parameter) {
        return SystemSettingResponseDto.builder()
                .key(SystemSettingRules.INSTITUTIONAL_DOMAIN)
                .value(parameter.getValue())
                .version(parameter.getVersion())
                .build();
    }

    /**
     * Checks the acting user the gateway sent (the header is optional upstream).
     *
     * @param actorId raw value of the actor header
     * @return the actor id without surrounding blanks
     */
    private static String requireActor(String actorId) {
        // A missing role answers 403 first, so the header stays optional upstream;
        // here a blank or oversized id would fail later as a 500 on audit or flush.
        String actor = actorId == null ? "" : actorId.trim();
        if (actor.isEmpty()) {
            throw new IllegalArgumentException("Missing required header " + ACTOR_HEADER);
        }
        if (actor.length() > ACTOR_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "Header " + ACTOR_HEADER + " must be at most " + ACTOR_MAX_LENGTH + " characters");
        }
        return actor;
    }

    /**
     * Reads SYS-05, falling back to {@link ReportLimits#DEFAULTS}
     * when it is missing or invalid.
     *
     * @return the current report day limits
     */
    @Override
    @Transactional(readOnly = true)
    public ReportLimits findReportLimits() {
        Optional<OrganizationSystemSetting> override = OrganizationContext.currentOrganizationId()
                .flatMap(organizationId -> organizationSystemSettingRepository
                        .findByOrganizationIdAndSettingKey(organizationId, SystemSettingRules.REPORT_LIMITS));
        Optional<Object> stored = override.isPresent()
                ? Optional.of(readValue(systemSettingRepository.findById(SystemSettingRules.REPORT_LIMITS)
                        .orElseThrow(), override.get().getValue()))
                : systemSettingRepository.findById(SystemSettingRules.REPORT_LIMITS).map(this::readValue);
        // The warnings name the key but never the stored value.
        if (stored.isEmpty() || !(stored.get() instanceof Map<?, ?> limits)) {
            LOG.warn("System setting {} is missing or unreadable; using the default report limits",
                    SystemSettingRules.REPORT_LIMITS);
            return ReportLimits.DEFAULTS;
        }
        try {
            SystemSettingRules.toStoredValue(SystemSettingRules.REPORT_LIMITS, limits);
        } catch (InvalidParameterValueException ex) {
            LOG.warn("System setting {} breaks its rule; using the default report limits",
                    SystemSettingRules.REPORT_LIMITS);
            return ReportLimits.DEFAULTS;
        }
        return new ReportLimits(
                days(limits, SystemSettingRules.MIN_DAYS),
                days(limits, SystemSettingRules.DEFAULT_DAYS),
                days(limits, SystemSettingRules.MAX_DAYS));
    }

    /**
     * Reads SYS-07 for an organization: its override or the catalog value.
     * A missing, null or unreadable value means no logo, never a failure.
     *
     * @param organizationId organization whose logo is asked for
     * @return the logo as a base64 data URL, or empty
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<String> findOrganizationLogo(UUID organizationId) {
        return findSettingValueForOrganization(SystemSettingRules.ORGANIZATION_LOGO, organizationId);
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(readOnly = true)
    public Optional<String> findSettingValueForOrganization(String settingKey, UUID organizationId) {
        return new SystemSettingOrganizationLookup(
                systemSettingRepository,
                organizationSystemSettingRepository,
                objectMapper).findTextValue(settingKey, organizationId);
    }

    private SystemSettingResponseDto toDto(SystemSetting setting) {
        if (SystemSettingRules.INSTITUTIONAL_DOMAIN.equals(setting.getSettingKey())) {
            return institutionalDomainsDto();
        }
        return SystemSettingResponseDto.builder()
                .key(setting.getSettingKey())
                .value(readValue(setting))
                .version(setting.getVersion())
                .build();
    }

    private SystemSettingResponseDto toDto(SystemSetting setting, OrganizationSystemSetting override) {
        if (SystemSettingRules.INSTITUTIONAL_DOMAIN.equals(setting.getSettingKey())) {
            return institutionalDomainsDto();
        }
        if (override == null) {
            return toDto(setting);
        }
        return SystemSettingResponseDto.builder()
                .key(setting.getSettingKey())
                .value(readValue(setting, override.getValue()))
                .version(override.getVersion())
                .build();
    }

    /**
     * SYS-06 as PAR-26 holds it for the organization in the request context.
     *
     * @return SYS-06 with the domains and the version users-service enforces
     */
    private SystemSettingResponseDto institutionalDomainsDto() {
        return toInstitutionalDomainsDto(
                globalParameterService.findByKey(GlobalParameterService.INSTITUTIONAL_DOMAINS_PARAMETER));
    }

    /**
     * Answers the value as it travels: the text itself, or the object a JSON
     * value holds. A JSON value that cannot be read travels as its raw text.
     *
     * @param setting the stored setting
     * @return the value as it travels on the wire
     */
    private Object readValue(SystemSetting setting) {
        return readValue(setting, setting.getValue());
    }

    private Object readValue(SystemSetting setting, String rawValue) {
        return SystemSettingOrganizationLookup.decodeValue(setting, rawValue, objectMapper);
    }

    private void publishAuditEvent(String key, Object previousValue, Object newValue, String actorId,
                                   UUID organizationId) {
        AdministrativeAuditEventDto event = AdministrativeAuditEventDto.builder()
                .action(AuditActions.SYSTEM_SETTING_CHANGED)
                .target(AUDIT_TARGET)
                .targetKey(key)
                .oldValue(toSnapshot(previousValue))
                .newValue(toSnapshot(newValue))
                .actorId(actorId)
                .actorRole(ACTOR_ROLE)
                .build();
        administrativeAuditPublisher.publish(event, organizationId);
    }

    private OrganizationSystemSetting updateOverride(OrganizationSystemSetting override, String value,
                                                      String actorId, LocalDateTime updatedAt) {
        override.setValue(value);
        override.setVersion(override.getVersion() + 1);
        override.setUpdatedBy(actorId);
        override.setUpdatedAt(updatedAt);
        return override;
    }

    private static Map<String, Object> toSnapshot(Object value) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        if (value instanceof Map<?, ?> map) {
            map.forEach((field, fieldValue) -> snapshot.put(String.valueOf(field), fieldValue));
        } else {
            snapshot.put(SNAPSHOT_VALUE, value);
        }
        return snapshot;
    }

    private static int days(Map<?, ?> limits, String field) {
        return ((Number) limits.get(field)).intValue();
    }
}
