package com.utn.socialnotifications.notifications.terms;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads one page of {@code GET /api/users/active-ids}: {@code content}, {@code page}, {@code size},
 * {@code total_elements} and {@code total_pages}. The body is parsed here, as text, so the result does
 * not depend on the message converters of the HTTP client.
 */
@SuppressWarnings("PMD.CommentSize")
final class ActiveUserIdsPageParser {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ActiveUserIdsPageParser.class);

    /** JSON reader. */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ActiveUserIdsPageParser() {
    }

    /**
     * Maps a response body to a page. The page is the last one when its number reaches
     * {@code total_pages}, or when it comes back empty. {@code content} holds UUID strings; objects with
     * an {@code id} or {@code user_id} field are accepted too, and ids that are not UUIDs are skipped.
     * {@code items} (and {@code content} objects) may name the {@code organization_id} of each id.
     *
     * @param body response body.
     * @param requestedPage page that was asked for, used when the body has no {@code page}.
     * @return the page.
     */
    static ActiveUserDirectory.ActiveUserPage parse(final String body, final int requestedPage) {
        final JsonNode root = readTree(body);
        final JsonNode content = root.path("content");
        final List<UUID> ids = new ArrayList<>(content.size());
        for (final JsonNode item : content) {
            final UUID id = idOf(item);
            if (id != null) {
                ids.add(id);
            }
        }
        final Map<UUID, UUID> organizations = new HashMap<>();
        collectOrganizations(content, organizations);
        collectOrganizations(root.path("items"), organizations);
        final JsonNode totalPages = root.path("total_pages");
        final int current = root.path("page").asInt(requestedPage);
        final boolean last = content.isEmpty()
                || totalPages.isNumber() && current + 1 >= totalPages.asInt();
        return new ActiveUserDirectory.ActiveUserPage(List.copyOf(ids), last, organizations);
    }

    private static void collectOrganizations(final JsonNode items, final Map<UUID, UUID> organizations) {
        for (final JsonNode item : items) {
            if (!item.isObject()) {
                continue;
            }
            final UUID id = idOf(item);
            final UUID organizationId = uuidOrNull(item.get("organization_id"));
            if (id != null && organizationId != null) {
                organizations.put(id, organizationId);
            }
        }
    }

    private static UUID uuidOrNull(final JsonNode value) {
        if (value == null || !value.isTextual()) {
            return null;
        }
        try {
            return UUID.fromString(value.asText());
        } catch (IllegalArgumentException ex) {
            LOGGER.warn("Ignoring an organization id that is not a UUID: {}", value.asText());
            return null;
        }
    }

    private static JsonNode readTree(final String body) {
        try {
            return MAPPER.readTree(body);
        } catch (JsonProcessingException ex) {
            throw new ActiveUserDirectoryException("tpi-users active-ids answered a body that is not JSON", ex);
        }
    }

    private static UUID idOf(final JsonNode item) {
        final JsonNode value = item.isObject() ? first(item.get("id"), item.get("user_id")) : item;
        if (value == null || !value.isTextual()) {
            return null;
        }
        try {
            return UUID.fromString(value.asText());
        } catch (IllegalArgumentException ex) {
            LOGGER.warn("Ignoring an active user id that is not a UUID: {}", value.asText());
            return null;
        }
    }

    private static JsonNode first(final JsonNode preferred, final JsonNode fallback) {
        return preferred == null ? fallback : preferred;
    }
}
