package ar.edu.utn.frc.tup.p4.administration.repositories;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests of the offset/limit Pageable used by GET /audit (FX-03).
 */
@Tag("unit")
class OffsetLimitRequestTest {

    private static final Sort SORT = Sort.by("updatedAt");

    @Test
    @DisplayName("An offset that is not a multiple of the limit is kept as is")
    void getOffset_offsetNotMultipleOfLimit_keepsTheOffset() {
        // GIVEN
        OffsetLimitRequest request = new OffsetLimitRequest(7, 5, SORT);

        // WHEN
        long offset = request.getOffset();

        // THEN
        assertThat(offset).isEqualTo(7);
        assertThat(request.getPageSize()).isEqualTo(5);
        assertThat(request.getPageNumber()).isEqualTo(1);
        assertThat(request.getSort()).isEqualTo(SORT);
    }

    @Test
    @DisplayName("next, previousOrFirst, first and withPage move the window by the limit")
    void navigation_fromAnOffset_movesByTheLimit() {
        // GIVEN
        OffsetLimitRequest request = new OffsetLimitRequest(7, 5, SORT);

        // WHEN
        Pageable next = request.next();
        Pageable previous = request.previousOrFirst();
        Pageable first = request.first();
        Pageable third = request.withPage(2);

        // THEN
        assertThat(next.getOffset()).isEqualTo(12);
        assertThat(previous.getOffset()).isEqualTo(2);
        assertThat(first.getOffset()).isZero();
        assertThat(third.getOffset()).isEqualTo(10);
        assertThat(request.hasPrevious()).isTrue();
    }

    @Test
    @DisplayName("previousOrFirst never goes below zero and the first window has no previous one")
    void previousOrFirst_nearTheStart_staysAtZero() {
        // GIVEN
        OffsetLimitRequest nearStart = new OffsetLimitRequest(3, 5, SORT);
        OffsetLimitRequest start = new OffsetLimitRequest(0, 5, SORT);

        // WHEN
        Pageable previous = nearStart.previousOrFirst();
        Pageable fromStart = start.previousOrFirst();

        // THEN
        assertThat(previous.getOffset()).isZero();
        assertThat(fromStart.getOffset()).isZero();
        assertThat(start.hasPrevious()).isFalse();
    }

    @Test
    @DisplayName("Invalid bounds are rejected")
    void constructor_invalidBounds_throws() {
        // GIVEN / WHEN / THEN
        assertThatThrownBy(() -> new OffsetLimitRequest(-1, 5, SORT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("offset must be zero or positive");
        assertThatThrownBy(() -> new OffsetLimitRequest(0, 0, SORT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("limit must be at least 1");
        assertThatThrownBy(() -> new OffsetLimitRequest(0, 5, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("sort is required");
    }
}
