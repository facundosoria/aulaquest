package ar.edu.utn.frc.tup.p4.administration.testsupport;

import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationParameterHistory;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationParameterHistoryRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Deterministic legacy rows shared by golden capture and backfill replay. */
@RequiredArgsConstructor
public final class AuditGoldenDataset {

    /** Organization whose audit pages are captured. */
    public static final UUID ORGANIZATION_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000001");
    /** Organization with overlapping keys that must remain invisible. */
    public static final UUID OTHER_ORGANIZATION_ID =
            UUID.fromString("10000000-0000-0000-0000-000000000002");
    /** All fixture timestamps are interpreted as UTC by the legacy mapper. */
    public static final LocalDateTime BASE = LocalDateTime.parse("2026-10-01T12:00:00");
    /** Number of history rows visible to the captured organization. */
    public static final int OWN_HISTORY_COUNT = 120;
    /** Number of visible definition creations. */
    public static final int OWN_DEFINITION_COUNT = 4;
    /** Versions for each key of the captured organization. */
    private static final int OWN_VERSIONS = 24;
    /** Versions for each key of the isolation organization. */
    private static final int OTHER_VERSIONS = 4;
    /** Definition count for the isolation organization. */
    private static final int OTHER_DEFINITIONS = 2;
    /** Fixed namespace for history identifiers. */
    private static final long HISTORY_NAMESPACE = 0x2000000000000000L;
    /** Fixed namespace for definition identifiers. */
    private static final long DEFINITION_NAMESPACE = 0x3000000000000000L;
    /** Disjoint identifier range for the other organization. */
    private static final int OTHER_ID_OFFSET = 1000;
    /** Actor rotation includes two people, two system actors and null. */
    private static final int ACTOR_VARIANTS = 5;
    /** Rotation slot of the first person. */
    private static final int PERSON_A_SLOT = 2;
    /** Rotation slot of the second person. */
    private static final int PERSON_B_SLOT = 3;
    /** First fixed person identifier. */
    private static final String PERSON_A = "40000000-0000-0000-0000-000000000001";
    /** Second fixed person identifier. */
    private static final String PERSON_B = "40000000-0000-0000-0000-000000000002";
    /** Matches GlobalParameterServiceImpl.REASON_OVERRIDE_REMOVED. */
    private static final String OVERRIDE_REMOVED = "OVERRIDE_REMOVED";
    /** Legacy reason for organization definition deprecation. */
    private static final String PARAMETER_DELETED = "ORGANIZATION_PARAMETER_DELETED";
    /** Four named keys and one orphan exercise name precedence and fallback. */
    private static final List<String> KEYS = List.of(
            "org.golden.alpha", "org.golden.beta", "org.golden.gamma",
            "org.golden.delta", "org.golden.orphan");
    /** Names intentionally have a different order from their keys. */
    private static final List<String> NAMES = List.of(
            "Zulu golden limit", "Alpha golden threshold",
            "Mike golden duration", "Bravo golden retries");
    /** Repository responsible for every history insert. */
    private final OrganizationParameterHistoryRepository historyRepository;
    /** Repository responsible for every definition insert. */
    private final OrganizationParameterDefinitionRepository definitionRepository;
    /** Detaches generated identifiers before fixture-only normalization. */
    private final EntityManager entityManager;
    /** Replaces generated UUIDs with fixed IDs after repository inserts. */
    private final JdbcTemplate jdbc;

    /**
     * Seeds 140 history rows and six definitions in an existing transaction.
     * Both fixture organizations must be empty; no existing data is deleted.
     * Hibernate owns UUID generation, so flushed, detached rows receive fixed
     * IDs through SQL updates before any audit read or later backfill.
     */
    public void seed() {
        seedOrganization(ORGANIZATION_ID, OWN_VERSIONS, OWN_DEFINITION_COUNT, 0);
        seedOrganization(OTHER_ORGANIZATION_ID, OTHER_VERSIONS,
                OTHER_DEFINITIONS, OTHER_ID_OFFSET);
    }

    /** Seeds one isolated organization using the same parameter keys.
     * @param organization organization identifier
     * @param versions history length per key
     * @param definitions number of named keys
     * @param idOffset disjoint deterministic identifier range
     */
    private void seedOrganization(UUID organization, int versions,
                                  int definitions, int idOffset) {
        for (int index = 0; index < definitions; index++) {
            saveDefinition(organization, index, idOffset);
        }
        for (int version = 1; version <= versions; version++) {
            for (int index = 0; index < KEYS.size(); index++) {
                saveHistory(organization, index, version, idOffset);
            }
        }
    }

    /**
     * Creates fixed definition metadata, including a deprecated definition.
     * @param organization owning organization
     * @param index key slot
     * @param idOffset identifier range
     */
    private void saveDefinition(UUID organization, int index, int idOffset) {
        OrganizationParameterDefinition definition = new OrganizationParameterDefinition();
        definition.setOrganizationId(organization);
        definition.setParamKey(KEYS.get(index));
        definition.setName((idOffset == 0 ? "" : "Other ") + NAMES.get(index));
        definition.setDescription("Golden audit parameter " + index);
        definition.setOwnerMicroservice("backoffice-service");
        definition.setParameterType("COURSE");
        definition.setValueType("INTEGER");
        definition.setDefaultValue(1);
        definition.setStatus("org.golden.gamma".equals(KEYS.get(index))
                ? "DEPRECATED" : "ACTIVE");
        definition.setOrigin("MANUAL");
        definition.setCreatedBy(index == 0 ? "SYSTEM_SEED" : PERSON_A);
        definition.setCreatedAt(BASE.minusMinutes(OWN_DEFINITION_COUNT - index));
        OrganizationParameterDefinition saved = definitionRepository.saveAndFlush(definition);
        entityManager.detach(saved);
        requireSingleUpdate(jdbc.update(
                "UPDATE administration.organization_parameter_definition SET id = ? WHERE id = ?",
                new UUID(DEFINITION_NAMESPACE, idOffset + index + 1L), saved.getId()));
    }

    /** Inserts a version, then fixes its generated identifier for exact replay.
     * @param organization owning organization
     * @param index key slot
     * @param version organization-local version
     * @param idOffset identifier range
     */
    private void saveHistory(UUID organization, int index, int version, int idOffset) {
        String key = KEYS.get(index);
        int slot = (version - 1) * KEYS.size() + index;
        boolean terminal = version == OWN_VERSIONS;
        String reason = terminal && "org.golden.beta".equals(key) ? OVERRIDE_REMOVED
                : terminal && "org.golden.gamma".equals(key) ? PARAMETER_DELETED
                : "Golden change " + version;
        int value = OVERRIDE_REMOVED.equals(reason) ? 1
                : PARAMETER_DELETED.equals(reason) ? version - 1 : version;
        OrganizationParameterHistory saved = historyRepository.saveAndFlush(
                OrganizationParameterHistory.builder().organizationId(organization)
                        .paramKey(key).version(version).value(value).reason(reason)
                        .updatedBy(actor(slot)).updatedAt(BASE.plusMinutes(slot)).build());
        entityManager.detach(saved);
        requireSingleUpdate(jdbc.update(
                "UPDATE administration.organization_parameter_history SET id = ? WHERE id = ?",
                new UUID(HISTORY_NAMESPACE, idOffset + slot + 1L), saved.getId()));
    }

    /**
     * Rotates synthetic actors without requiring an external user directory.
     * @param slot stable row position
     * @return person, system identifier or null
     */
    private static String actor(int slot) {
        return switch (slot % ACTOR_VARIANTS) {
            case 0 -> "SYSTEM_SEED";
            case 1 -> "SYSTEM_CONFIG";
            case PERSON_A_SLOT -> PERSON_A;
            case PERSON_B_SLOT -> PERSON_B;
            default -> null;
        };
    }

    /**
     * Fails rather than silently capturing a row with a generated UUID.
     * @param updated affected row count
     */
    private static void requireSingleUpdate(int updated) {
        if (updated != 1) {
            throw new IllegalStateException("Expected one deterministic audit ID update");
        }
    }
}
