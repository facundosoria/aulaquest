package ar.edu.utn.frc.tup.p4.common.dtos;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests of {@link PageDto}: in-memory slicing, canonical totals and the
 * snake_case wire names.
 */
@Tag("unit")
@DisplayName("PageDto")
class PageDtoTest {

    private static List<Integer> numbers(int count) {
        return IntStream.rangeClosed(1, count).boxed().toList();
    }

    @Test
    @DisplayName("of walks every page of every list up to 60 items and size up to 15 without loss")
    void of_exhaustiveSizesAndPages_concatenationRebuildsTheList() {
        for (int count = 0; count <= 60; count++) {
            List<Integer> all = numbers(count);
            for (int size = 1; size <= 15; size++) {
                // GIVEN
                int expectedPages = (count + size - 1) / size;
                List<Integer> joined = new ArrayList<>();

                // WHEN: one page beyond the last is read too
                for (int page = 0; page <= expectedPages; page++) {
                    PageDto<Integer> result = PageDto.of(all, page, size);

                    // THEN
                    assertTrue(result.getContent().size() <= size, "page larger than size");
                    assertEquals(count, result.getTotalElements());
                    assertEquals(expectedPages, result.getTotalPages());
                    assertEquals(page, result.getPage());
                    assertEquals(size, result.getSize());
                    joined.addAll(result.getContent());
                }
                assertEquals(all, joined, "count=" + count + " size=" + size);
            }
        }
    }

    @ParameterizedTest(name = "size {0}")
    @ValueSource(ints = {10, 15, 20, 25, 50, 100})
    @DisplayName("of serves every size of the front selector over 237 items")
    void of_frontSelectorSizes_lastPageHoldsTheRemainder(int size) {
        // GIVEN
        List<Integer> all = numbers(237);
        int lastPage = (237 - 1) / size;

        // WHEN
        PageDto<Integer> first = PageDto.of(all, 0, size);
        PageDto<Integer> last = PageDto.of(all, lastPage, size);

        // THEN
        assertEquals(size, first.getContent().size());
        assertEquals(1, first.getContent().get(0));
        assertEquals(237 - lastPage * size, last.getContent().size());
        assertEquals(237, last.getContent().get(last.getContent().size() - 1));
        assertEquals(lastPage + 1, last.getTotalPages());
    }

    @Test
    @DisplayName("of on an exact multiple has no trailing empty page and the next one is empty")
    void of_exactMultiple_hasNoTrailingPage() {
        // GIVEN
        List<Integer> all = numbers(20);

        // WHEN
        PageDto<Integer> second = PageDto.of(all, 1, 10);
        PageDto<Integer> third = PageDto.of(all, 2, 10);

        // THEN
        assertEquals(2, second.getTotalPages());
        assertEquals(10, second.getContent().size());
        assertTrue(third.getContent().isEmpty());
        assertEquals(20L, third.getTotalElements());
    }

    @Test
    @DisplayName("of returns an immutable slice detached from the source list")
    void of_sourceChangesAfterwards_sliceIsUnaffected() {
        // GIVEN
        List<Integer> all = new ArrayList<>(numbers(5));

        // WHEN
        PageDto<Integer> result = PageDto.of(all, 0, 3);
        all.clear();

        // THEN
        assertEquals(List.of(1, 2, 3), result.getContent());
        assertThrows(UnsupportedOperationException.class, () -> result.getContent().add(9));
    }

    @Test
    @DisplayName("of with the maximum page and size answers empty content without overflow")
    void of_maxPageTimesMaxSize_returnsEmptyContent() {
        // GIVEN
        List<Integer> all = numbers(3);

        // WHEN
        PageDto<Integer> result = PageDto.of(all, PageQueryDto.MAX_PAGE, PageQueryDto.MAX_SIZE);

        // THEN
        assertTrue(result.getContent().isEmpty());
        assertEquals(1, result.getTotalPages());
    }

    @Test
    @DisplayName("of slices three items on the first page with the default-like size")
    void of_threeItemsSizeTen_returnsAllOnePage() {
        // GIVEN
        List<Integer> all = numbers(3);

        // WHEN
        PageDto<Integer> result = PageDto.of(all, 0, 10);

        // THEN
        assertEquals(all, result.getContent());
        assertEquals(0, result.getPage());
        assertEquals(10, result.getSize());
        assertEquals(3L, result.getTotalElements());
        assertEquals(1, result.getTotalPages());
    }

    @Test
    @DisplayName("of with size 1 returns a single element and one page per item")
    void of_sizeOne_returnsSingleElementPerPage() {
        // GIVEN
        List<Integer> all = numbers(3);

        // WHEN
        PageDto<Integer> result = PageDto.of(all, 1, 1);

        // THEN
        assertEquals(List.of(2), result.getContent());
        assertEquals(3, result.getTotalPages());
    }

    @Test
    @DisplayName("of returns the last partial page of 25 items with size 10")
    void of_lastPartialPage_returnsRemainingItems() {
        // GIVEN
        List<Integer> all = numbers(25);

        // WHEN
        PageDto<Integer> result = PageDto.of(all, 2, 10);

        // THEN
        assertEquals(List.of(21, 22, 23, 24, 25), result.getContent());
        assertEquals(25L, result.getTotalElements());
        assertEquals(3, result.getTotalPages());
    }

    @Test
    @DisplayName("of returns empty content with the real totals past the last page")
    void of_pagePastEnd_returnsEmptyContentWithRealTotals() {
        // GIVEN
        List<Integer> all = numbers(25);

        // WHEN
        PageDto<Integer> result = PageDto.of(all, 3, 10);

        // THEN
        assertTrue(result.getContent().isEmpty());
        assertEquals(3, result.getPage());
        assertEquals(25L, result.getTotalElements());
        assertEquals(3, result.getTotalPages());
    }

    @Test
    @DisplayName("of treats a null list as an empty source")
    void of_nullList_returnsEmptyPageWithZeroTotals() {
        // GIVEN
        List<Integer> all = null;

        // WHEN
        PageDto<Integer> result = PageDto.of(all, 0, 10);

        // THEN
        assertNotNull(result.getContent());
        assertTrue(result.getContent().isEmpty());
        assertEquals(0L, result.getTotalElements());
        assertEquals(0, result.getTotalPages());
        assertEquals(10, result.getSize());
    }

    @Test
    @DisplayName("of treats an empty list as an empty source")
    void of_emptyList_returnsEmptyPageWithZeroTotals() {
        // GIVEN
        List<Integer> all = List.of();

        // WHEN
        PageDto<Integer> result = PageDto.of(all, 0, 10);

        // THEN
        assertTrue(result.getContent().isEmpty());
        assertEquals(0L, result.getTotalElements());
        assertEquals(0, result.getTotalPages());
    }

    @Test
    @DisplayName("of does not overflow with the largest page index")
    void of_maxIntPage_returnsEmptyContentWithoutOverflow() {
        // GIVEN
        List<Integer> all = numbers(5);

        // WHEN
        PageDto<Integer> result = PageDto.of(all, Integer.MAX_VALUE, 100);

        // THEN
        assertTrue(result.getContent().isEmpty());
        assertEquals(5L, result.getTotalElements());
        assertEquals(1, result.getTotalPages());
    }

    @Test
    @DisplayName("of rejects a negative page")
    void of_negativePage_throwsIllegalArgument() {
        // GIVEN
        List<Integer> all = numbers(3);

        // WHEN
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> PageDto.of(all, -1, 10));

        // THEN
        assertEquals("page must be greater than or equal to 0", thrown.getMessage());
    }

    @Test
    @DisplayName("of rejects a size below one")
    void of_sizeZero_throwsIllegalArgument() {
        // GIVEN
        List<Integer> all = numbers(3);

        // WHEN
        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> PageDto.of(all, 0, 0));

        // THEN
        assertEquals("size must be greater than or equal to 1", thrown.getMessage());
    }

    @Test
    @DisplayName("of with a known total computes total_pages as the ceiling")
    void of_knownTotal_computesCeilingOfPages() {
        // GIVEN
        List<Integer> content = List.of(1, 2);

        // WHEN
        PageDto<Integer> result = PageDto.of(content, 0, 2, 5L);

        // THEN
        assertEquals(3, result.getTotalPages());
        assertEquals(5L, result.getTotalElements());
        assertEquals(content, result.getContent());
    }

    @Test
    @DisplayName("of with a known total and size below one yields zero pages")
    void of_knownTotalSizeZero_returnsZeroPages() {
        // GIVEN
        List<Integer> content = List.of();

        // WHEN
        PageDto<Integer> result = PageDto.of(content, 0, 0, 5L);

        // THEN
        assertEquals(0, result.getTotalPages());
    }

    @Test
    @DisplayName("of with a known total never keeps a null content")
    void of_knownTotalNullContent_returnsEmptyContent() {
        // GIVEN
        List<Integer> content = null;

        // WHEN
        PageDto<Integer> result = PageDto.of(content, 0, 10, 0L);

        // THEN
        assertNotNull(result.getContent());
        assertTrue(result.getContent().isEmpty());
    }

    @Test
    @DisplayName("The no-args constructor leaves content empty and never null")
    void noArgsConstructor_defaultContent_isEmptyList() {
        // GIVEN / WHEN
        PageDto<String> result = new PageDto<>();

        // THEN
        assertNotNull(result.getContent());
        assertTrue(result.getContent().isEmpty());
    }

    @Test
    @DisplayName("from maps a Spring Data page keeping number, size and totals")
    void from_springDataPage_mapsElementsAndTotals() {
        // GIVEN
        Page<Integer> source = new PageImpl<>(List.of(3, 4), PageRequest.of(1, 2), 5L);

        // WHEN
        PageDto<String> result = PageDto.from(source, value -> "v" + value);

        // THEN
        assertEquals(List.of("v3", "v4"), result.getContent());
        assertEquals(1, result.getPage());
        assertEquals(2, result.getSize());
        assertEquals(5L, result.getTotalElements());
        assertEquals(3, result.getTotalPages());
    }

    @Test
    @DisplayName("Page 0 plus page 1 equal the first 2 * size items of the full list")
    void of_consecutivePages_concatenateWithoutOverlap() {
        // GIVEN
        List<Integer> all = numbers(25);

        // WHEN
        List<Integer> joined = new ArrayList<>(PageDto.of(all, 0, 10).getContent());
        joined.addAll(PageDto.of(all, 1, 10).getContent());

        // THEN
        assertEquals(all.subList(0, 20), joined);
    }

    @Test
    @DisplayName("Jackson 3 writes total_elements and total_pages and never the camelCase names")
    void jackson3_pageDto_roundTripWithSnakeCaseNames() {
        // GIVEN
        JsonMapper mapper = JsonMapper.builder().build();
        PageDto<Integer> page = PageDto.of(List.of(1, 2), 0, 2, 5L);

        // WHEN
        String written = mapper.writeValueAsString(page);
        PageDto<?> read = mapper.readValue(written, PageDto.class);

        // THEN
        assertTrue(written.contains("\"total_elements\":5"), written);
        assertTrue(written.contains("\"total_pages\":3"), written);
        assertFalse(written.contains("totalElements"), written);
        assertFalse(written.contains("totalPages"), written);
        assertEquals(5L, read.getTotalElements());
        assertEquals(3, read.getTotalPages());
    }
}
