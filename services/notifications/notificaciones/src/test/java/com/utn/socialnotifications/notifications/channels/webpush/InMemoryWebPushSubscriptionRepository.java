package com.utn.socialnotifications.notifications.channels.webpush;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Test helper: Mockito-backed in-memory {@link WebPushSubscriptionRepository}.
 */
final class InMemoryWebPushSubscriptionRepository {

    private InMemoryWebPushSubscriptionRepository() {
    }

    static WebPushSubscriptionRepository create() {
        Map<UUID, WebPushSubscriptionEntity> store = new ConcurrentHashMap<>();
        WebPushSubscriptionRepository repo = mock(WebPushSubscriptionRepository.class);

        when(repo.save(any(WebPushSubscriptionEntity.class))).thenAnswer(inv -> {
            WebPushSubscriptionEntity e = inv.getArgument(0);
            store.put(e.getId(), e);
            return e;
        });
        when(repo.findById(any(UUID.class))).thenAnswer(inv -> Optional.ofNullable(store.get(inv.<UUID>getArgument(0))));
        when(repo.findByUserIdAndEndpoint(any(), any())).thenAnswer(inv -> store.values().stream()
                .filter(e -> e.getUserId().equals(inv.getArgument(0)) && e.getEndpoint().equals(inv.getArgument(1)))
                .findFirst());
        when(repo.findByUserIdOrderByCreatedAtAsc(any())).thenAnswer(inv -> store.values().stream()
                .filter(e -> e.getUserId().equals(inv.getArgument(0)))
                .sorted(Comparator.comparing(WebPushSubscriptionEntity::getCreatedAt))
                .toList());
        when(repo.deleteByUserIdAndEndpoint(any(), any())).thenAnswer(inv -> {
            long before = store.size();
            store.values().removeIf(e -> e.getUserId().equals(inv.getArgument(0))
                    && e.getEndpoint().equals(inv.getArgument(1)));
            return before - store.size();
        });
        return repo;
    }
}
