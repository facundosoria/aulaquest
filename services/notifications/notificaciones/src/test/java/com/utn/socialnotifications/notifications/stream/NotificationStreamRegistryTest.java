package com.utn.socialnotifications.notifications.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class NotificationStreamRegistryTest {

    private static final long TIMEOUT = 1_800_000L;

    private static final long HEARTBEAT = 25_000L;

    private final List<RecordingEmitter> created = new ArrayList<>();

    private final NotificationStreamRegistry registry = new NotificationStreamRegistry(
            new NotificationStreamProperties(TIMEOUT, HEARTBEAT), timeout -> {
                RecordingEmitter emitter = new RecordingEmitter(timeout);
                created.add(emitter);
                return emitter;
            });

    @Test
    void subscribeRegistersTheCallerAndWritesAConnectionEvent() {
        UUID userId = UUID.randomUUID();

        SseEmitter emitter = registry.subscribe(Organizations.ORG_A, userId);

        assertEquals(TIMEOUT, emitter.getTimeout());
        assertTrue(created.get(0).frames().contains("connected"));
        assertEquals(1, created.size());
    }

    @Test
    void sendEventReachesOnlyTheTargetUser() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        registry.subscribe(Organizations.ORG_A, first);
        registry.subscribe(Organizations.ORG_A, second);
        created.forEach(RecordingEmitter::clear);

        registry.sendEvent(Organizations.ORG_A, first, event(NotificationStreamEventType.NOTIFICATION_READ));

        assertTrue(created.get(0).frames().contains("NOTIFICATION_READ"));
        assertTrue(created.get(1).frames().isEmpty());
    }

    @Test
    void sendEventReachesEveryOpenTabOfTheSameUser() {
        UUID userId = UUID.randomUUID();
        registry.subscribe(Organizations.ORG_A, userId);
        registry.subscribe(Organizations.ORG_A, userId);
        created.forEach(RecordingEmitter::clear);

        registry.sendEvent(Organizations.ORG_A, userId, event(NotificationStreamEventType.ALL_NOTIFICATIONS_READ));

        assertTrue(created.get(0).frames().contains("ALL_NOTIFICATIONS_READ"));
        assertTrue(created.get(1).frames().contains("ALL_NOTIFICATIONS_READ"));
    }

    @Test
    void aFailedEmitterIsRemovedAndTheOtherTabKeepsReceiving() {
        UUID userId = UUID.randomUUID();
        registry.subscribe(Organizations.ORG_A, userId);
        registry.subscribe(Organizations.ORG_A, userId);
        created.forEach(RecordingEmitter::clear);
        created.get(0).failNextSend();

        registry.sendEvent(Organizations.ORG_A, userId, event(NotificationStreamEventType.NOTIFICATION_RECEIVED));
        registry.sendEvent(Organizations.ORG_A, userId, event(NotificationStreamEventType.NOTIFICATION_READ));

        assertTrue(created.get(0).frames().isEmpty());
        assertTrue(created.get(1).frames().contains("NOTIFICATION_RECEIVED"));
        assertTrue(created.get(1).frames().contains("NOTIFICATION_READ"));
    }

    @Test
    void evictsOldestEmitterWhenExceedingMaxEmittersPerUser() {
        NotificationStreamProperties customProps = new NotificationStreamProperties(TIMEOUT, HEARTBEAT, 2);
        List<RecordingEmitter> customCreated = new ArrayList<>();
        NotificationStreamRegistry customRegistry = new NotificationStreamRegistry(customProps, timeout -> {
            RecordingEmitter emitter = new RecordingEmitter(timeout);
            customCreated.add(emitter);
            return emitter;
        });

        UUID userId = UUID.randomUUID();
        customRegistry.subscribe(Organizations.ORG_A, userId);
        customRegistry.subscribe(Organizations.ORG_A, userId);
        assertEquals(2, customCreated.size());

        customCreated.forEach(RecordingEmitter::clear);

        customRegistry.subscribe(Organizations.ORG_A, userId);
        assertEquals(3, customCreated.size());
        customCreated.get(2).clear();

        customRegistry.sendEvent(Organizations.ORG_A, userId, event(NotificationStreamEventType.NOTIFICATION_READ));

        assertTrue(customCreated.get(0).frames().isEmpty(), "1st emitter should have been evicted");
        assertTrue(customCreated.get(1).frames().contains("NOTIFICATION_READ"));
        assertTrue(customCreated.get(2).frames().contains("NOTIFICATION_READ"));

        customCreated.forEach(RecordingEmitter::clear);

        customRegistry.subscribe(Organizations.ORG_A, userId);
        assertEquals(4, customCreated.size());
        customCreated.get(3).clear();

        customRegistry.sendEvent(Organizations.ORG_A, userId, event(NotificationStreamEventType.NOTIFICATION_READ));

        assertTrue(customCreated.get(0).frames().isEmpty(), "1st emitter was evicted earlier");
        assertTrue(customCreated.get(1).frames().isEmpty(), "2nd emitter should now be evicted");
        assertTrue(customCreated.get(2).frames().contains("NOTIFICATION_READ"), "3rd emitter remains");
        assertTrue(customCreated.get(3).frames().contains("NOTIFICATION_READ"), "4th emitter remains");
    }

    @Test
    void completionTimeoutAndHeartbeatDropOrKeepTheConnection() throws Exception {
        UUID completedUser = UUID.randomUUID();
        UUID timedOutUser = UUID.randomUUID();
        UUID liveUser = UUID.randomUUID();
        registry.subscribe(Organizations.ORG_A, completedUser);
        registry.subscribe(Organizations.ORG_A, timedOutUser);
        registry.subscribe(Organizations.ORG_A, liveUser);
        fireCallback(created.get(0), "completionCallback");
        fireCallback(created.get(1), "timeoutCallback");
        created.forEach(RecordingEmitter::clear);

        registry.sendEvent(Organizations.ORG_A, completedUser, event(NotificationStreamEventType.NOTIFICATION_READ));
        registry.sendEvent(Organizations.ORG_A, timedOutUser, event(NotificationStreamEventType.NOTIFICATION_READ));
        registry.heartbeat();

        assertTrue(created.get(0).frames().isEmpty());
        assertTrue(created.get(1).frames().isEmpty());
        assertTrue(created.get(2).frames().contains("keep-alive"));
    }

    @Test
    void anEmitterErrorDropsThatConnection() throws Exception {
        UUID userId = UUID.randomUUID();
        registry.subscribe(Organizations.ORG_A, userId);
        Field field = ResponseBodyEmitter.class.getDeclaredField("errorCallback");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        Consumer<Throwable> errorCallback = (Consumer<Throwable>) field.get(created.get(0));
        errorCallback.accept(new IOException("boom"));
        created.get(0).clear();

        registry.sendEvent(Organizations.ORG_A, userId, event(NotificationStreamEventType.NOTIFICATION_READ));

        assertTrue(created.get(0).frames().isEmpty());
    }

    @Test
    void suspensionClosesOnlyThatOrganizationsStreamsUntilReactivation() {
        UUID userId = UUID.randomUUID();
        UUID organizationA = UUID.randomUUID();
        UUID organizationB = UUID.randomUUID();
        registry.subscribe(organizationA, userId);
        registry.subscribe(organizationB, userId);
        created.forEach(RecordingEmitter::clear);

        registry.suspendOrganization(organizationA);

        assertTrue(created.get(0).completed());
        assertTrue(!created.get(1).completed());
        assertThrows(RuntimeException.class, () -> registry.subscribe(organizationA, userId));
        registry.sendEvent(organizationA, userId, event(NotificationStreamEventType.NOTIFICATION_READ));
        registry.sendEvent(organizationB, userId, event(NotificationStreamEventType.NOTIFICATION_READ));
        assertTrue(created.get(0).frames().isEmpty());
        assertTrue(created.get(1).frames().contains("NOTIFICATION_READ"));

        registry.reactivateOrganization(organizationA);
        registry.subscribe(organizationA, userId);
        assertEquals(3, created.size());
    }

    private static NotificationStreamEvent event(final NotificationStreamEventType type) {
        return new NotificationStreamEvent(type, Instant.parse("2026-09-27T00:00:00Z"), 1L, null);
    }

    private static void fireCallback(final SseEmitter emitter, final String callbackField) throws Exception {
        Field field = ResponseBodyEmitter.class.getDeclaredField(callbackField);
        field.setAccessible(true);
        ((Runnable) field.get(emitter)).run();
    }

    private static final class RecordingEmitter extends SseEmitter {

        private final List<String> frames = new ArrayList<>();

        private boolean failNext;

        private boolean completed;

        private RecordingEmitter(final long timeout) {
            super(timeout);
        }

        @Override
        public void send(final SseEventBuilder builder) throws IOException {
            if (failNext) {
                failNext = false;
                throw new IOException("client gone");
            }
            StringBuilder text = new StringBuilder();
            for (ResponseBodyEmitter.DataWithMediaType item : builder.build()) {
                text.append(item.getData());
            }
            frames.add(text.toString());
        }

        @Override
        public void complete() {
            completed = true;
            super.complete();
        }

        private String frames() {
            return String.join(" ", frames);
        }

        private void clear() {
            frames.clear();
        }

        private void failNextSend() {
            failNext = true;
        }

        private boolean completed() {
            return completed;
        }
    }
}
