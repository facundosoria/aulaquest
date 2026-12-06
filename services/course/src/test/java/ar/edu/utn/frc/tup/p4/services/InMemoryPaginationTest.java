package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemoryPaginationTest {

    @Test
    void slicesNormalPagesCorrectly() {
        List<String> items = List.of("A", "B", "C", "D", "E");

        List<String> page0 = InMemoryPagination.slice(items, PageRequest.of(0, 2));
        assertEquals(List.of("A", "B"), page0);

        List<String> page1 = InMemoryPagination.slice(items, PageRequest.of(1, 2));
        assertEquals(List.of("C", "D"), page1);

        List<String> page2 = InMemoryPagination.slice(items, PageRequest.of(2, 2));
        assertEquals(List.of("E"), page2);

        List<String> page3 = InMemoryPagination.slice(items, PageRequest.of(3, 2));
        assertTrue(page3.isEmpty());
    }

    @Test
    void handlesHugePageIndexWithoutIntegerOverflow() {
        List<String> items = List.of("A", "B", "C");

        // When page is Integer.MAX_VALUE and size is 20, (long) page * size overflows int to negative (-20).
        // InMemoryPagination must handle it safely and return an empty list without IndexOutOfBoundsException.
        Pageable hugePage = PageRequest.of(Integer.MAX_VALUE, 20);

        List<String> sliced = InMemoryPagination.slice(items, hugePage);
        assertTrue(sliced.isEmpty());

        Page<String> paged = InMemoryPagination.paginate(items, hugePage);
        assertTrue(paged.getContent().isEmpty());
        assertEquals(3, paged.getTotalElements());
    }

    @Test
    void handlesNullOrEmptyList() {
        assertTrue(InMemoryPagination.slice(null, PageRequest.of(0, 10)).isEmpty());
        assertTrue(InMemoryPagination.slice(List.of(), PageRequest.of(0, 10)).isEmpty());

        Page<String> nullPage = InMemoryPagination.paginate(null, PageRequest.of(0, 10));
        assertTrue(nullPage.getContent().isEmpty());
        assertEquals(0, nullPage.getTotalElements());
    }

    @Test
    void handlesUnpaged() {
        List<String> items = List.of("X", "Y");
        assertEquals(items, InMemoryPagination.slice(items, Pageable.unpaged()));
    }

    @Test
    void calculatesTotalPages() {
        assertEquals(0, InMemoryPagination.calculateTotalPages(0, 10));
        assertEquals(0, InMemoryPagination.calculateTotalPages(10, 0));
        assertEquals(0, InMemoryPagination.calculateTotalPages(-5, 10));
        assertEquals(1, InMemoryPagination.calculateTotalPages(5, 10));
        assertEquals(2, InMemoryPagination.calculateTotalPages(11, 10));
        assertEquals(3, InMemoryPagination.calculateTotalPages(30, 10));
    }
}
