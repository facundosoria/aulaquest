package com.utn.tpi.roadmap.layout;

import com.utn.tpi.roadmap.common.web.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LayoutPreconditionsTest {

    @Test
    void rejectsWildcardTag() {
        assertFalse(LayoutPreconditions.matchesTag("*", "\"rev-1\""));
        assertFalse(LayoutPreconditions.matchesTag("*, \"rev-old\"", "\"rev-1\""));
        ApiException ex = assertThrows(ApiException.class,
                () -> LayoutPreconditions.requireMatch("*", "\"rev-1\""));
        assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.PRECONDITION_FAILED);
        assertThat(ex.getMessageKey()).isEqualTo("layout.precondition-failed");
    }

    @Test
    void acceptsWeakAndCommaSeparatedTags() {
        assertTrue(LayoutPreconditions.matchesTag("W/\"rev-1\"", "\"rev-1\""));
        assertTrue(LayoutPreconditions.matchesTag("\"rev-old\", \"rev-1\"", "\"rev-1\""));
        assertTrue(LayoutPreconditions.matchesTag("\"rev-old\", W/\"rev-1\"", "\"rev-1\""));
        assertTrue(LayoutPreconditions.matchesTag("*, \"rev-1\"", "\"rev-1\""));
        assertDoesNotThrow(() -> LayoutPreconditions.requireMatch("W/\"rev-1\"", "\"rev-1\""));
    }

    @Test
    void requiresMatchThrowsPreconditionRequiredWhenBlankOrNull() {
        ApiException exNull = assertThrows(ApiException.class,
                () -> LayoutPreconditions.requireMatch(null, "\"rev-1\""));
        assertThat(exNull.getStatusCode()).isEqualTo(HttpStatus.PRECONDITION_REQUIRED);
        assertThat(exNull.getMessageKey()).isEqualTo("layout.precondition-required");

        ApiException exBlank = assertThrows(ApiException.class,
                () -> LayoutPreconditions.requireMatch("   ", "\"rev-1\""));
        assertThat(exBlank.getStatusCode()).isEqualTo(HttpStatus.PRECONDITION_REQUIRED);
        assertThat(exBlank.getMessageKey()).isEqualTo("layout.precondition-required");
    }

    @Test
    void requiresMatchThrowsPreconditionFailedWhenMismatch() {
        ApiException ex = assertThrows(ApiException.class,
                () -> LayoutPreconditions.requireMatch("\"rev-2\"", "\"rev-1\""));
        assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.PRECONDITION_FAILED);
        assertThat(ex.getMessageKey()).isEqualTo("layout.precondition-failed");
    }

    @Test
    void normalizeTagStripsWeakPrefixAndQuotes() {
        assertThat(LayoutPreconditions.normalizeTag(null)).isEmpty();
        assertThat(LayoutPreconditions.normalizeTag("")).isEmpty();
        assertThat(LayoutPreconditions.normalizeTag("  \"tag\"  ")).isEqualTo("tag");
        assertThat(LayoutPreconditions.normalizeTag("W/\"tag\"")).isEqualTo("tag");
        assertThat(LayoutPreconditions.normalizeTag("w/\"tag\"")).isEqualTo("tag");
        assertThat(LayoutPreconditions.normalizeTag("tag")).isEqualTo("tag");
    }
}
