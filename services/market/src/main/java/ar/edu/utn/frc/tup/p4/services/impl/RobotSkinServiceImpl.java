package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.RobotSkinAlreadyOwnedException;
import ar.edu.utn.frc.tup.p4.models.RobotSkins;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.RobotSkinService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Implementation of {@link RobotSkinService}: read-only over the orders.
 */
@Service
@RequiredArgsConstructor
public class RobotSkinServiceImpl implements RobotSkinService {

    /** A skin is owned once its order is confirmed. */
    private static final Set<OrderStatus> OWNED = Set.copyOf(EnumSet.of(OrderStatus.CONFIRMED));

    /** Orders that can still confirm: they block a second purchase. */
    private static final Set<OrderStatus> IN_FLIGHT = Set.copyOf(EnumSet.of(
            OrderStatus.CREATED, OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED,
            OrderStatus.ITEM_PROVISION_REQUESTED, OrderStatus.ITEM_PROVISIONED));

    /** Orders of the student. */
    private final OrderRepository orderRepository;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<String> ownedSkins(UUID organizationId, String studentId) {
        // Orders keep the trimmed requester id (normalizeRequesterId).
        Set<String> templates = Set.copyOf(orderRepository.findRobotSkinTemplateIds(
                organizationId, studentId == null ? null : studentId.trim(), OWNED, RobotSkins.templateIds()));
        return RobotSkins.ALL.stream()
                .filter(skin -> templates.contains(skin.templateId()))
                .map(RobotSkins.Skin::skinId)
                .toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public void requireNotOwnedNorInFlight(UUID organizationId, String studentId, String templateId) {
        RobotSkins.skinIdOfTemplate(templateId).ifPresent(skinId -> {
            Set<OrderStatus> statuses = EnumSet.copyOf(OWNED);
            statuses.addAll(IN_FLIGHT);
            if (!orderRepository.findRobotSkinTemplateIds(organizationId, studentId, statuses,
                    List.of(templateId)).isEmpty()) {
                throw new RobotSkinAlreadyOwnedException(skinId);
            }
        });
    }
}
