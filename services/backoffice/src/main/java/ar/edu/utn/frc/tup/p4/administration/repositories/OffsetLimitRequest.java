package ar.edu.utn.frc.tup.p4.administration.repositories;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Pageable that starts at any row offset, not only at a multiple of the page
 * size, as the offset/limit pagination of GET /audit needs.
 *
 * @param offset index of the first row, zero or positive
 * @param limit maximum number of rows, at least one
 * @param sort order of the rows
 */
public record OffsetLimitRequest(long offset, int limit, Sort sort) implements Pageable {

    /** Smallest page size. */
    private static final int MIN_LIMIT = 1;

    /**
     * Validates the bounds of the request.
     *
     * @param offset index of the first row
     * @param limit maximum number of rows
     * @param sort order of the rows
     */
    public OffsetLimitRequest {
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be zero or positive");
        }
        if (limit < MIN_LIMIT) {
            throw new IllegalArgumentException("limit must be at least 1");
        }
        if (sort == null) {
            throw new IllegalArgumentException("sort is required");
        }
    }

    @Override
    public int getPageNumber() {
        return (int) (offset / limit);
    }

    @Override
    public int getPageSize() {
        return limit;
    }

    @Override
    public long getOffset() {
        return offset;
    }

    @Override
    public Sort getSort() {
        return sort;
    }

    @Override
    public Pageable next() {
        return new OffsetLimitRequest(offset + limit, limit, sort);
    }

    @Override
    public Pageable previousOrFirst() {
        return hasPrevious() ? new OffsetLimitRequest(Math.max(0, offset - limit), limit, sort) : first();
    }

    @Override
    public Pageable first() {
        return new OffsetLimitRequest(0, limit, sort);
    }

    @Override
    public Pageable withPage(int pageNumber) {
        return new OffsetLimitRequest((long) pageNumber * limit, limit, sort);
    }

    @Override
    public boolean hasPrevious() {
        return offset > 0;
    }
}
