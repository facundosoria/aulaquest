package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.BaseTemplateEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.RobotSkins;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Creates, idempotently, the three robot skin offers of a course from their
 * templates: active, at the template price and with unlimited stock. Nobody
 * is notified: they are not a publication of the professor.
 *
 * <p>Each offer is inserted in its own new transaction, so a race between
 * two simultaneous requests is settled by the partial unique index
 * {@code uk_offers_robot_skin_per_course} (V60): the loser gets an integrity
 * violation and treats it as "already exists".</p>
 *
 * <p>While {@code market.robot-skins.enabled} is off no offer is created, so a
 * course without them neither lists nor sells skins. Offers created before the
 * flag was turned off stay as they are.</p>
 */
@Component
public class RobotSkinOfferSeeder {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(RobotSkinOfferSeeder.class);

    /** Offers of the course. */
    private final CourseCatalogOfferRepository offerRepository;

    /** Base templates of the skins. */
    private final BaseTemplateRepository templateRepository;

    /** Transaction manager, to open a new transaction per offer. */
    private final PlatformTransactionManager transactionManager;

    /** Whether skin offers are created ({@code market.robot-skins.enabled}). */
    private final boolean enabled;

    /**
     * Constructs the seeder.
     *
     * @param offers offers of the course
     * @param templates base templates of the skins
     * @param transactions transaction manager
     * @param robotSkinsEnabled value of {@code market.robot-skins.enabled}
     */
    public RobotSkinOfferSeeder(CourseCatalogOfferRepository offers,
                                BaseTemplateRepository templates,
                                PlatformTransactionManager transactions,
                                @Value("${market.robot-skins.enabled:true}") boolean robotSkinsEnabled) {
        this.offerRepository = offers;
        this.templateRepository = templates;
        this.transactionManager = transactions;
        this.enabled = robotSkinsEnabled;
    }

    /**
     * Makes sure the course has the three skin offers. Cheap when they exist:
     * a single read. Does nothing while the flag is off.
     *
     * @param organizationId organization of the caller
     * @param courseId course
     */
    public void ensureOffers(UUID organizationId, String courseId) {
        if (!enabled) {
            return;
        }
        Set<String> missing = new HashSet<>(RobotSkins.templateIds());
        missing.removeAll(offerRepository.findRobotSkinTemplateIdsByCourse(organizationId, courseId));
        if (missing.isEmpty()) {
            return;
        }
        List<BaseTemplateEntity> templates = templateRepository.findByTemplateIdIn(missing).stream()
                .filter(template -> Boolean.TRUE.equals(template.getActive())
                        && !Boolean.TRUE.equals(template.getDeleted()))
                .toList();
        TransactionTemplate isolated = new TransactionTemplate(transactionManager);
        isolated.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        templates.forEach(template -> insertIgnoringDuplicate(isolated, organizationId, courseId, template));
    }

    /**
     * Inserts an offer; if another request already created it, that is fine.
     *
     * @param isolated template of a new transaction
     * @param organizationId organization of the caller
     * @param courseId course
     * @param template template of the skin
     */
    private void insertIgnoringDuplicate(TransactionTemplate isolated, UUID organizationId, String courseId,
                                         BaseTemplateEntity template) {
        try {
            isolated.executeWithoutResult(status -> offerRepository.saveAndFlush(
                    offerOf(organizationId, courseId, template)));
        } catch (DataIntegrityViolationException ex) {
            LOGGER.debug("Robot skin offer already created by a concurrent request: course={}, template={}",
                    courseId, template.getTemplateId());
        }
    }

    /**
     * Builds the offer of a skin with the values of its template.
     *
     * @param organizationId organization of the caller
     * @param courseId course
     * @param template template of the skin
     * @return the offer, not persisted
     */
    static CourseCatalogOfferEntity offerOf(UUID organizationId, String courseId, BaseTemplateEntity template) {
        return CourseCatalogOfferEntity.builder()
                .organizationId(organizationId)
                .courseId(courseId)
                .templateId(template.getTemplateId())
                .itemType(ItemType.ROBOT_SKIN)
                .customName(template.getName())
                .customDescription(template.getDescription())
                .coinPrice(template.getDefaultCoinPrice())
                .totalStock(null)
                .availableStock(null)
                .active(Boolean.TRUE)
                .deleted(Boolean.FALSE)
                .usableInExams(false)
                .unitsSold(0)
                .iconShape(ItemIcon.DEFAULT_SHAPE)
                .iconVariant(ItemIcon.DEFAULT_VARIANT)
                .build();
    }
}
