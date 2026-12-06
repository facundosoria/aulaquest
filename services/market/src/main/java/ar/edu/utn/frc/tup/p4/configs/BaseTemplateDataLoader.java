package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Loads the platform-wide base templates from a JSON seed file on startup.
 * Only templates whose business key does not exist yet are inserted, so the
 * load is idempotent and never overwrites later changes (e.g. deactivation).
 */
@Component
@RequiredArgsConstructor
public class BaseTemplateDataLoader implements CommandLineRunner, Ordered {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(BaseTemplateDataLoader.class);

    /**
     * Parameter name used in validation messages for coin price.
     */
    private static final String COIN_PRICE = "defaultCoinPrice";
    /**
     * Quantity multiple required for AI credits.
     */
    private static final int CREDITS_STEP = 10;


    /**
     * Repository for base template persistence.
     */
    private final BaseTemplateRepository baseTemplateRepository;

    /**
     * JSON mapper used to read the seed file.
     */
    private final ObjectMapper objectMapper;

    /**
     * Seed file containing the base template definitions.
     */
    @Value("${app.seed.base-templates:classpath:seed/base-templates.json}")
    private Resource seedResource;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void run(String... args) {
        List<BaseTemplateEntity> templates = readSeed();
        validate(templates);

        List<String> templateIds = templates.stream().map(BaseTemplateEntity::getTemplateId).toList();
        Set<String> existing = baseTemplateRepository.findByTemplateIdIn(templateIds).stream()
                .map(BaseTemplateEntity::getTemplateId)
                .collect(Collectors.toSet());
        List<BaseTemplateEntity> missing = templates.stream()
                .filter(template -> !existing.contains(template.getTemplateId()))
                .toList();

        if (!missing.isEmpty()) {
            baseTemplateRepository.saveAll(missing);
        }
        LOGGER.info("[SEED] Base templates: {} inserted, {} already present.",
                missing.size(), templates.size() - missing.size());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getOrder() {
        return HIGHEST_PRECEDENCE;
    }

    /**
     * Reads the template definitions from the seed resource.
     *
     * @return parsed template definitions
     */
    private List<BaseTemplateEntity> readSeed() {
        try (InputStream input = seedResource.getInputStream()) {
            return objectMapper.readValue(input,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, BaseTemplateEntity.class));
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to read base template seed: " + seedResource.getDescription(), ex);
        }
    }

    /**
     * Validates the whole seed before persisting anything. Every template must
     * define the defaults its item type needs. Values are left to the
     * professor's judgment; only nonsensical ones are rejected: numeric
     * defaults must be positive and multipliers at least x1.10.
     *
     * @param templates parsed template definitions
     */
    private void validate(List<BaseTemplateEntity> templates) {
        Set<String> templateIds = new HashSet<>();
        for (BaseTemplateEntity template : templates) {
            String templateId = template.getTemplateId();
            require(templateId != null && !templateId.isBlank(), "<unknown>", "templateId is required");
            require(templateIds.add(templateId), templateId, "templateId is duplicated");
            require(template.getItemType() != null, templateId, "itemType is required");
            require(template.getName() != null && !template.getName().isBlank(), templateId, "name is required");
            require(template.getDefaultCoinPrice() != null, templateId, COIN_PRICE + " is required");
            requireTypeDefaults(template);

            requirePositive(templateId, COIN_PRICE, template.getDefaultCoinPrice());
            requirePositive(templateId, "defaultCharges", template.getDefaultCharges());
            requirePositive(templateId, "defaultDurationMinutes", template.getDefaultDurationMinutes());
            requirePositive(templateId, "defaultAttempts", template.getDefaultAttempts());
            requirePositive(templateId, "defaultLivesGranted", template.getDefaultLivesGranted());
            requirePositive(templateId, "defaultCreditsQuantity", template.getDefaultCreditsQuantity());
            require(template.getDefaultCreditsQuantity() == null
                            || template.getDefaultCreditsQuantity() % CREDITS_STEP == 0,
                    templateId, "defaultCreditsQuantity must be a multiple of 10");
            require(template.getDefaultCreditsQuantity() == null
                            || template.getDefaultCreditsQuantity() <= CourseCatalogOfferEntity.MAX_CREDITS_QUANTITY,
                    templateId, "defaultCreditsQuantity must be at most "
                            + CourseCatalogOfferEntity.MAX_CREDITS_QUANTITY);
            require(template.getDefaultMultiplier() == null
                            || template.getDefaultMultiplier().compareTo(BaseTemplateEntity.MIN_MULTIPLIER) >= 0,
                    templateId, "defaultMultiplier must be at least " + BaseTemplateEntity.MIN_MULTIPLIER);
        }
    }

    /**
     * Ensures the template defines every default its item type needs, following
     * the same per-type rules as {@code ValidOfferConfigurationValidator}, so a
     * seeded template is always a valid starting point for an offer.
     *
     * @param template template being validated, with a known item type
     */
    private static void requireTypeDefaults(BaseTemplateEntity template) {
        List<String> missing = switch (template.getItemType()) {
            case SHIELD -> missingShieldDefaults(template);
            case BOOST_XP, BOOST_COINS -> missingBoostDefaults(template);
            case LIFE -> missingLifeDefaults(template);
            case AI_CREDITS -> missingAiCreditsDefaults(template);
            case ROBOT_SKIN -> List.of();
        };
        require(missing.isEmpty(), template.getTemplateId(),
                "defaults required for " + template.getItemType() + " are missing: " + String.join(", ", missing));
    }

    /**
     * Resolves the SHIELD defaults missing from the template.
     *
     * @param template template being validated
     * @return names of missing defaults, empty when complete
     */
    private static List<String> missingShieldDefaults(BaseTemplateEntity template) {
        List<String> missing = new ArrayList<>();
        addIfMissing(missing, "defaultCharges", template.getDefaultCharges());
        addIfMissing(missing, "defaultApplicableChallenges", template.getDefaultApplicableChallenges());
        return missing;
    }

    /**
     * Resolves the boost defaults missing from the template: multiplier,
     * mode and scope, plus the duration for TTL boosts or the attempts and
     * consumption rule for PER_EXAM boosts.
     *
     * @param template template being validated
     * @return names of missing defaults, empty when complete
     */
    private static List<String> missingBoostDefaults(BaseTemplateEntity template) {
        List<String> missing = new ArrayList<>();
        addIfMissing(missing, "defaultMultiplier", template.getDefaultMultiplier());
        addIfMissing(missing, "defaultBoostMode", template.getDefaultBoostMode());
        addIfMissing(missing, "defaultApplicableChallenges", template.getDefaultApplicableChallenges());
        if (template.getDefaultBoostMode() == BoostMode.TTL) {
            addIfMissing(missing, "defaultDurationMinutes", template.getDefaultDurationMinutes());
        } else if (template.getDefaultBoostMode() == BoostMode.PER_EXAM) {
            addIfMissing(missing, "defaultAttempts", template.getDefaultAttempts());
            addIfMissing(missing, "defaultConsumptionRule", template.getDefaultConsumptionRule());
        }
        return missing;
    }

    /**
     * Resolves the LIFE defaults missing from the template.
     *
     * @param template template being validated
     * @return names of missing defaults, empty when complete
     */
    private static List<String> missingLifeDefaults(BaseTemplateEntity template) {
        List<String> missing = new ArrayList<>();
        addIfMissing(missing, "defaultLivesGranted", template.getDefaultLivesGranted());
        return missing;
    }

    /**
     * Resolves the AI_CREDITS defaults missing from the template.
     *
     * @param template template being validated
     * @return names of missing defaults, empty when complete
     */
    private static List<String> missingAiCreditsDefaults(BaseTemplateEntity template) {
        List<String> missing = new ArrayList<>();
        addIfMissing(missing, "defaultCreditsQuantity", template.getDefaultCreditsQuantity());
        return missing;
    }

    /**
     * Records a parameter as missing when its default is null.
     *
     * @param missing names of missing defaults collected so far
     * @param parameter parameter name
     * @param value default value, may be null
     */
    private static void addIfMissing(List<String> missing, String parameter, Object value) {
        if (value == null) {
            missing.add(parameter);
        }
    }

    /**
     * Ensures an optional numeric default is greater than zero when present.
     *
     * @param templateId template being validated
     * @param parameter parameter name
     * @param value default value, may be null
     */
    private static void requirePositive(String templateId, String parameter, Integer value) {
        require(value == null || value > 0, templateId, parameter + " must be greater than zero");
    }

    /**
     * Throws an IllegalStateException when the condition does not hold.
     *
     * @param condition condition that must be true
     * @param templateId template being validated
     * @param message failure description
     */
    private static void require(boolean condition, String templateId, String message) {
        if (!condition) {
            throw new IllegalStateException("Invalid base template seed '" + templateId + "': " + message);
        }
    }
}
