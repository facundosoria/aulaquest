package com.utn.socialnotifications.chat.channel;

import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.chat.course.event.CourseProjectionChangedEvent;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit test of {@link CourseChannelProvisioningListener} (HU3/1, T01): a committed projection
 * change provisions the affected course channel.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU3/1 / T01 — Provisioning on projection change")
class CourseChannelProvisioningListenerTest {

    @Mock
    private CourseChannelProvisioningService provisioning;

    @InjectMocks
    private CourseChannelProvisioningListener listener;

    @Test
    @DisplayName("A committed projection change provisions the course channel")
    void aProjectionChangeProvisionsTheChannel() {
        UUID courseId = UUID.randomUUID();

        listener.onProjectionChanged(new CourseProjectionChangedEvent(courseId, Instant.now()));

        verify(provisioning).provision(courseId);
    }
}
