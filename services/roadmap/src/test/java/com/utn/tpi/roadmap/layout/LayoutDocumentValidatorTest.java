package com.utn.tpi.roadmap.layout;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.layout.LayoutDocument.Basis;
import com.utn.tpi.roadmap.layout.LayoutDocument.Edge;
import com.utn.tpi.roadmap.layout.LayoutDocument.Point;
import com.utn.tpi.roadmap.layout.LayoutDocument.Rectangle;
import com.utn.tpi.roadmap.layout.LayoutDocument.Region;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Collections;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LayoutDocumentValidatorTest {
    private final LayoutDocumentValidator validator = new LayoutDocumentValidator();
    private final UUID source = UUID.randomUUID();
    private final UUID target = UUID.randomUUID();
    private final Rectangle rectangle = new Rectangle(0d, 0d, 10d, 10d);

    private Edge edge(String key, List<Point> points) {
        return new Edge(key, "REQUIRES", "node", source, "section", target, null,
                "right", "left", points, new Point(0d, 0d), new Point(10d, 10d),
                new Basis(rectangle, rectangle));
    }

    private String key() {
        return "REQUIRES:" + source + "->" + target + ":node->section";
    }

    @Test
    void acceptsOrthogonalRouteAndOffsets() {
        Edge edge = edge(key(), List.of(new Point(10d, 0d)));
        assertDoesNotThrow(() -> validator.validate(new LayoutDocument(
                List.of(new Region(target, -2d, 1d)), List.of(edge))));
    }

    @Test
    void acceptsOrthogonalRouteWithinEpsilonTolerance() {
        Edge edge = edge(key(), List.of(new Point(10.00001d, 0d)));
        assertDoesNotThrow(() -> validator.validate(new LayoutDocument(
                List.of(new Region(target, 0d, 0d)), List.of(edge))));
    }

    @Test
    void rejectsDuplicateKeysAndRegions() {
        Edge edge = edge(key(), List.of(new Point(10d, 0d)));
        assertInvalid(new LayoutDocument(List.of(), List.of(edge, edge)));
        Region region = new Region(target, 0d, 0d);
        assertInvalid(new LayoutDocument(List.of(region, region), List.of()));
    }

    @Test
    void rejectsBadKeyDiagonalAndNonFiniteValues() {
        assertInvalid(new LayoutDocument(List.of(), List.of(edge("incorrecta", List.of(new Point(10d, 0d))))));
        assertInvalid(new LayoutDocument(List.of(), List.of(edge(key(), List.of()))));
        assertInvalid(new LayoutDocument(List.of(new Region(target, Double.NaN, 0d)), List.of()));
    }

    @Test
    void validatesInformativeIdentityAndSizeLimit() {
        UUID relationId = UUID.randomUUID();
        Edge info = new Edge("RELATED_TO:" + relationId, "RELATED_TO", "node", source, "node", target,
                relationId, "right", "left", List.of(new Point(10d, 0d)),
                new Point(0d, 0d), new Point(10d, 10d), new Basis(rectangle, rectangle));
        assertDoesNotThrow(() -> validator.validate(new LayoutDocument(List.of(), List.of(info))));
        assertInvalid(new LayoutDocument(List.of(), Collections.nCopies(501, info)));
        assertInvalid(new LayoutDocument(List.of(), List.of(edge(key(),
                Collections.nCopies(25, new Point(10d, 0d))))));
    }

    private void assertInvalid(LayoutDocument doc) {
        ApiException error = assertThrows(ApiException.class, () -> validator.validate(doc));
        assertEquals(422, error.getStatusCode().value());
        assertEquals("layout.invalid", error.getMessageKey());
    }
}
