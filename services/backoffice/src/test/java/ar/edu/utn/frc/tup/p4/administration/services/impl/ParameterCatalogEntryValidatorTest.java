package ar.edu.utn.frc.tup.p4.administration.services.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

import ar.edu.utn.frc.tup.p4.administration.dtos.catalog.ParameterCatalogEventDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.services.ParameterValidationService;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("ParameterCatalogEntryValidator")
class ParameterCatalogEntryValidatorTest {
    private static final String OWNER = "T08_ACCOUNTING";
    private static final String LEGACY_OWNER = "T08_BANK";

    @Mock
    private ParameterValidationService validationService;
    private ParameterCatalogEntryValidator validator;

    @BeforeEach
    void setUp() {
        validator = new ParameterCatalogEntryValidator(validationService);
        lenient().when(validationService.validate(any(ParameterDefinition.class), any())).thenReturn(ValidationResult.valid());
    }

    @Test
    @DisplayName("accepts T08_ACCOUNTING as an owner and reads it from accounting.events")
    void isOwnerAllowed_accountingOwner_acceptedWithItsDomainTopic() {
        // GIVEN / WHEN
        boolean allowed = validator.isOwnerAllowed(OWNER);
        boolean ownTopic = validator.isTopicOfOwner(OWNER, "accounting.events");
        boolean foreignTopic = validator.isTopicOfOwner(OWNER, "market.events");

        // THEN
        assertTrue(allowed);
        assertTrue(ownTopic);
        assertFalse(foreignTopic);
    }

    @Test
    @DisplayName("no longer recognizes the legacy T08_BANK owner")
    void isOwnerAllowed_legacyBankOwner_rejected() {
        // GIVEN / WHEN
        boolean allowed = validator.isOwnerAllowed(LEGACY_OWNER);
        boolean topic = validator.isTopicOfOwner(LEGACY_OWNER, "accounting.events");

        // THEN
        assertFalse(allowed);
        assertFalse(topic);
    }

    @Test
    @DisplayName("accepts the three planned Accounting hold TTL capabilities")
    void validate_accountingHoldTtlCapabilities_noRejections() {
        // GIVEN
        Set<String> seen = new HashSet<>();
        List<ParameterCatalogEventDto.Entry> entries = List.of(
                ttl("t08.holds.direct_purchase_ttl_seconds", 300, 60, 86400),
                ttl("t08.holds.auction_max_ttl_seconds", 1382400, 300, 2592000),
                ttl("t08.holds.collective_max_ttl_seconds", 5443200, 300, 7776000));

        // WHEN / THEN
        for (ParameterCatalogEventDto.Entry entry : entries) {
            assertNull(validator.validate(OWNER, entry, seen), entry.getParamKey());
        }
    }

    @Test
    @DisplayName("requires the t08. prefix for Accounting keys")
    void validate_accountingKeyWithOtherPrefix_prefixMismatch() {
        // GIVEN
        ParameterCatalogEventDto.Entry entry = ttl("t09.holds.ttl", 300, 60, 86400);

        // WHEN
        String code = validator.validate(OWNER, entry, new HashSet<>());

        // THEN
        assertEquals("KEY_PREFIX_MISMATCH", code);
    }

    private ParameterCatalogEventDto.Entry ttl(String key, int defaultValue, int min, int max) {
        ParameterCatalogEventDto.Entry entry = new ParameterCatalogEventDto.Entry();
        entry.setParamKey(key);
        entry.setName("Hold TTL");
        entry.setDescription("Seconds a hold stays reserved");
        entry.setParameterType("SYSTEM");
        entry.setValueType("INTEGER");
        entry.setDefaultValue(defaultValue);
        entry.setValidationRules(Map.of("min", min, "max", max));
        entry.setReadiness("PLANNED");
        return entry;
    }
}
