package com.utn.tpi.roadmap.common.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pruebas unitarias del enum de códigos de error (#214).
 */
class RoadmapErrorCodeTest {

    @Test
    void businessCodeKeepsItsMessagesKey() {
        assertThat(RoadmapErrorCode.ROADMAP_NODE_NOT_FOUND.messagesKey()).isEqualTo("node.not-found");
    }

    @Test
    void genericCodeHasNoMessagesKey() {
        assertThat(RoadmapErrorCode.SERVICE_UNAVAILABLE.messagesKey()).isNull();
    }

    @Test
    void resolvesBusinessCodeByMessageKey() {
        assertThat(RoadmapErrorCode.byMessageKey("node.not-found"))
                .isEqualTo(RoadmapErrorCode.ROADMAP_NODE_NOT_FOUND);
        assertThat(RoadmapErrorCode.byMessageKey("courses.catalog-unavailable")).isNull();
        assertThat(RoadmapErrorCode.byMessageKey(null)).isNull();
    }
}
