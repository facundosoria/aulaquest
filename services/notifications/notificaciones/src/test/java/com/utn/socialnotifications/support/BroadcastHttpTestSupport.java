package com.utn.socialnotifications.support;

import com.utn.socialnotifications.chat.broadcast.ChatBroadcastService;
import com.utn.socialnotifications.chat.teacher.broadcast.BroadcastBatchService;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Base of the tests that call the diffusion endpoints over real HTTP with the services replaced.
 *
 * <p>Every test class that declares its own {@code @MockitoBean} set or its own properties gets a
 * Spring context of its own in the shared test cache. All the contexts use the same in-memory
 * database ({@code jdbc:h2:mem:test}), so when the cache evicts or closes one of them its
 * {@code create-drop} drops the tables the others still use, and an unrelated test later fails with
 * a table that "is not found". The HTTP tests of both diffusion endpoints therefore declare the
 * same mocks here, so they share one context instead of adding one each.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@SuppressWarnings("PMD.CommentSize")
public abstract class BroadcastHttpTestSupport {

    /** Diffusion campaigns (the current endpoint). Used by the tests of that endpoint. */
    @MockitoBean
    protected ChatBroadcastService service;

    /** Teacher batch broadcast (the old endpoint). Used by the tests of that endpoint. */
    @MockitoBean
    protected BroadcastBatchService broadcastService;
}
