package com.utn.socialnotifications.chat.course.listener;

import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.chat.course.event.CourseProjectionChangedEvent;
import com.utn.socialnotifications.chat.course.service.CourseEligibilityService;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit test of {@link CourseProjectionCacheListener} (HU3/12, T08): a projection change clears the
 * eligibility cache.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU3/12 / T08 — Cache eviction on projection change")
class CourseProjectionCacheListenerTest {

    @Mock
    private CourseEligibilityService eligibility;

    @InjectMocks
    private CourseProjectionCacheListener listener;

    @Test
    @DisplayName("A projection change empties the cache")
    void aProjectionChangeEvictsTheCache() {
        listener.onProjectionChanged(new CourseProjectionChangedEvent(UUID.randomUUID(), Instant.now()));

        verify(eligibility).evictAll();
    }
}
