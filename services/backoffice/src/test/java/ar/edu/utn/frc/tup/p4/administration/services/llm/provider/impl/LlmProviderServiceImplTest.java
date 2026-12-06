package ar.edu.utn.frc.tup.p4.administration.services.llm.provider.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.CreateProviderCredentialRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.DiscoveredModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.TestModelResponseDto;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.provider.LlmProviderException;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActor;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditInvocationContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.llm.LlmCredentialAuditor;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderClient;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link LlmProviderServiceImpl}.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
public class LlmProviderServiceImplTest {

    /** Pre-captured audit context shared across mutation tests. */
    private static final AuditInvocationContext AUDIT_CONTEXT = AuditInvocationContext.builder()
            .organizationId(UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"))
            .actor(AuditActor.builder().actorId("admin-id").actorRole("ADMIN")
                    .actorKind(AuditActorKind.PERSON).build())
            .correlationId("request-1")
            .build();

    @Mock
    private LlmProviderClient client;

    /** Credential audit collaborator. */
    @Mock
    private LlmCredentialAuditor auditor;

    @InjectMocks
    private LlmProviderServiceImpl service;

    @Test
    @DisplayName("getProviders orders by provider key ascending and wraps the envelope")
    public void getProviders_whenProvidersUnordered_shouldReturnOrderedEnvelope() {
        // GIVEN
        List<ProviderSummaryDto> unordered = List.of(
                ProviderSummaryDto.builder().providerKey("openai").displayName("OpenAI").status("ACTIVE").build(),
                ProviderSummaryDto.builder().providerKey("anthropic").displayName("Anthropic").status("ACTIVE").build(),
                ProviderSummaryDto.builder().providerKey("google").displayName("Google").status("ACTIVE").build()
        );
        when(client.listInstalledProviders()).thenReturn(unordered);

        // WHEN
        PageDto<ProviderSummaryDto> actual = service.getProviders(new PageQueryDto());

        // THEN
        assertEquals(3, actual.getContent().size());
        assertEquals("anthropic", actual.getContent().get(0).getProviderKey());
        assertEquals("google", actual.getContent().get(1).getProviderKey());
        assertEquals("openai", actual.getContent().get(2).getProviderKey());
        assertEquals(0, actual.getPage());
        assertEquals(10, actual.getSize());
        assertEquals(3L, actual.getTotalElements());
        assertEquals(1, actual.getTotalPages());
        verify(client).listInstalledProviders();
    }

    @Test
    @DisplayName("getProviders puts a null provider key last")
    public void getProviders_whenProviderKeyIsNull_shouldPlaceItLast() {
        // GIVEN
        List<ProviderSummaryDto> providers = List.of(
                ProviderSummaryDto.builder().displayName("No key").build(),
                ProviderSummaryDto.builder().providerKey("openai").build()
        );
        when(client.listInstalledProviders()).thenReturn(providers);

        // WHEN
        PageDto<ProviderSummaryDto> actual = service.getProviders(new PageQueryDto());

        // THEN
        assertEquals("openai", actual.getContent().get(0).getProviderKey());
        assertNull(actual.getContent().get(1).getProviderKey());
    }

    @Test
    @DisplayName("getProviders returns an empty envelope when client returns null")
    public void getProviders_whenClientReturnsNull_shouldReturnEmptyEnvelope() {
        // GIVEN
        when(client.listInstalledProviders()).thenReturn(null);

        // WHEN
        PageDto<ProviderSummaryDto> actual = service.getProviders(new PageQueryDto());

        // THEN
        assertNotNull(actual);
        assertTrue(actual.getContent().isEmpty());
        assertEquals(0L, actual.getTotalElements());
        assertEquals(0, actual.getTotalPages());
        verify(client).listInstalledProviders();
    }

    @Test
    @DisplayName("getProviders propagates the upstream error with valid paging")
    public void getProviders_whenClientThrows_shouldPropagateException() {
        // GIVEN
        LlmProviderException failure = new LlmProviderException(HttpStatus.SERVICE_UNAVAILABLE, "upstream down");
        when(client.listInstalledProviders()).thenThrow(failure);

        // WHEN
        LlmProviderException thrown = assertThrows(LlmProviderException.class,
                () -> service.getProviders(new PageQueryDto()));

        // THEN
        assertEquals(failure, thrown);
    }

    @Test
    @DisplayName("getCredentials returns the envelope when credentials exist")
    public void getCredentials_whenCredentialsExist_shouldReturnEnvelope() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();
        List<ProviderCredentialSummaryDto> expected = List.of(
                ProviderCredentialSummaryDto.builder()
                        .credentialId(credentialId)
                        .providerKey("anthropic")
                        .displayName("Claude Production")
                        .status("ACTIVE")
                        .createdAt(Instant.now())
                        .build()
        );
        when(client.listProviderCredentials()).thenReturn(expected);

        // WHEN
        PageDto<ProviderCredentialSummaryDto> actual = service.getCredentials(new PageQueryDto());

        // THEN
        assertNotNull(actual);
        assertEquals(1, actual.getContent().size());
        assertEquals(credentialId, actual.getContent().get(0).getCredentialId());
        assertEquals(10, actual.getSize());
        assertEquals(1L, actual.getTotalElements());
        verify(client).listProviderCredentials();
    }

    @Test
    @DisplayName("getCredentials slices 12 credentials ordered by id: page 2 of size 5 has 2 items")
    public void getCredentials_whenTwelveCredentialsPageTwo_shouldReturnLastTwoOrderedById() {
        // GIVEN
        List<ProviderCredentialSummaryDto> credentials = twelveCredentialsDescendingById();
        when(client.listProviderCredentials()).thenReturn(credentials);
        PageQueryDto query = PageQueryDto.builder().page(2).size(5).build();

        // WHEN
        PageDto<ProviderCredentialSummaryDto> actual = service.getCredentials(query);

        // THEN
        assertEquals(2, actual.getContent().size());
        assertEquals(new UUID(0L, 10L), actual.getContent().get(0).getCredentialId());
        assertEquals(new UUID(0L, 11L), actual.getContent().get(1).getCredentialId());
        assertEquals(2, actual.getPage());
        assertEquals(5, actual.getSize());
        assertEquals(12L, actual.getTotalElements());
        assertEquals(3, actual.getTotalPages());
    }

    @Test
    @DisplayName("getCredentials returns empty content with real totals past the last page")
    public void getCredentials_whenPagePastEnd_shouldReturnEmptyContentWithTotals() {
        // GIVEN
        when(client.listProviderCredentials()).thenReturn(twelveCredentialsDescendingById());
        PageQueryDto query = PageQueryDto.builder().page(3).size(5).build();

        // WHEN
        PageDto<ProviderCredentialSummaryDto> actual = service.getCredentials(query);

        // THEN
        assertTrue(actual.getContent().isEmpty());
        assertEquals(12L, actual.getTotalElements());
        assertEquals(3, actual.getTotalPages());
    }

    @Test
    @DisplayName("getCredentials puts a null credential id last")
    public void getCredentials_whenCredentialIdIsNull_shouldPlaceItLast() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();
        List<ProviderCredentialSummaryDto> credentials = List.of(
                ProviderCredentialSummaryDto.builder().providerKey("no-id").build(),
                ProviderCredentialSummaryDto.builder().credentialId(credentialId).providerKey("with-id").build()
        );
        when(client.listProviderCredentials()).thenReturn(credentials);

        // WHEN
        PageDto<ProviderCredentialSummaryDto> actual = service.getCredentials(new PageQueryDto());

        // THEN
        assertEquals(credentialId, actual.getContent().get(0).getCredentialId());
        assertNull(actual.getContent().get(1).getCredentialId());
    }

    @Test
    @DisplayName("getCredentials keeps the secret masking: the summary has no secret material")
    public void getCredentials_whenCredentialsExist_shouldNotAlterSummaries() {
        // GIVEN
        ProviderCredentialSummaryDto summary = ProviderCredentialSummaryDto.builder()
                .credentialId(UUID.randomUUID())
                .providerKey("anthropic")
                .displayName("Masked")
                .status("ACTIVE")
                .build();
        when(client.listProviderCredentials()).thenReturn(List.of(summary));

        // WHEN
        PageDto<ProviderCredentialSummaryDto> actual = service.getCredentials(new PageQueryDto());

        // THEN
        assertSame(summary, actual.getContent().get(0));
    }

    @Test
    @DisplayName("getCredentials returns an empty envelope when client returns null")
    public void getCredentials_whenClientReturnsNull_shouldReturnEmptyEnvelope() {
        // GIVEN
        when(client.listProviderCredentials()).thenReturn(null);

        // WHEN
        PageDto<ProviderCredentialSummaryDto> actual = service.getCredentials(new PageQueryDto());

        // THEN
        assertNotNull(actual);
        assertTrue(actual.getContent().isEmpty());
        assertEquals(0L, actual.getTotalElements());
        assertEquals(0, actual.getTotalPages());
        verify(client).listProviderCredentials();
    }

    @Test
    @DisplayName("getCredentials propagates the upstream error with valid paging")
    public void getCredentials_whenClientThrows_shouldPropagateException() {
        // GIVEN
        LlmProviderException failure = new LlmProviderException(HttpStatus.BAD_GATEWAY, "upstream failure");
        when(client.listProviderCredentials()).thenThrow(failure);

        // WHEN
        LlmProviderException thrown = assertThrows(LlmProviderException.class,
                () -> service.getCredentials(new PageQueryDto()));

        // THEN
        assertEquals(failure, thrown);
    }

    private static List<ProviderCredentialSummaryDto> twelveCredentialsDescendingById() {
        List<ProviderCredentialSummaryDto> credentials = new ArrayList<>();
        for (long index = 11L; index >= 0L; index--) {
            credentials.add(ProviderCredentialSummaryDto.builder()
                    .credentialId(new UUID(0L, index))
                    .providerKey("anthropic")
                    .build());
        }
        return credentials;
    }

    @Test
    @DisplayName("createCredential creates credential successfully when request is valid")
    public void createCredential_whenRequestIsValid_shouldReturnCreatedCredential() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();
        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("anthropic")
                .displayName("Anthropic Primary")
                .configuration(Map.of("baseUrl", "https://api.anthropic.com"))
                .secrets(Map.of("apiKey", "sk-ant-test-secret-key-12345"))
                .build();

        ProviderCredentialSummaryDto expected = ProviderCredentialSummaryDto.builder()
                .credentialId(credentialId)
                .providerKey("anthropic")
                .displayName("Anthropic Primary")
                .status("ACTIVE")
                .createdAt(Instant.now())
                .build();

        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        when(client.createProviderCredential(request)).thenReturn(expected);

        // WHEN
        ProviderCredentialSummaryDto actual = service.createCredential(request);

        // THEN
        assertNotNull(actual);
        assertEquals(credentialId, actual.getCredentialId());
        assertEquals("anthropic", actual.getProviderKey());
        InOrder order = inOrder(client, auditor);
        order.verify(auditor).captureContext();
        order.verify(client).createProviderCredential(request);
        order.verify(auditor).created(AUDIT_CONTEXT, expected);
    }

    @Test
    @DisplayName("createCredential throws exception when request is null")
    public void createCredential_whenRequestIsNull_shouldThrowException() {
        // GIVEN
        CreateProviderCredentialRequestDto request = null;

        // WHEN & THEN
        LlmProviderException exception = assertThrows(LlmProviderException.class, () ->
                service.createCredential(request));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verifyNoInteractions(client, auditor);
    }

    @Test
    @DisplayName("createCredential throws exception when providerKey is blank")
    public void createCredential_whenProviderKeyIsBlank_shouldThrowException() {
        // GIVEN
        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("  ")
                .displayName("DisplayName")
                .build();

        // WHEN & THEN
        LlmProviderException exception = assertThrows(LlmProviderException.class, () ->
                service.createCredential(request));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("provider_key cannot be blank", exception.getReason());
        verifyNoInteractions(client, auditor);
    }

    @Test
    @DisplayName("createCredential throws exception when displayName is blank")
    public void createCredential_whenDisplayNameIsBlank_shouldThrowException() {
        // GIVEN
        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("anthropic")
                .displayName("")
                .build();

        // WHEN & THEN
        LlmProviderException exception = assertThrows(LlmProviderException.class, () ->
                service.createCredential(request));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("display_name cannot be blank", exception.getReason());
        verifyNoInteractions(client, auditor);
    }

    @Test
    @DisplayName("disableCredential delegates to client when ID is valid")
    public void disableCredential_whenIdIsValid_shouldDelegateToClient() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        doNothing().when(client).disableProviderCredential(credentialId);

        // WHEN
        service.disableCredential(credentialId);

        // THEN
        InOrder order = inOrder(client, auditor);
        order.verify(auditor).captureContext();
        order.verify(client).listProviderCredentials();
        order.verify(client).disableProviderCredential(credentialId);
        order.verify(auditor).deleted(AUDIT_CONTEXT, credentialId, null);
    }

    @Test
    @DisplayName("disableCredential throws exception when credentialId is null")
    public void disableCredential_whenIdIsNull_shouldThrowException() {
        // GIVEN
        UUID credentialId = null;

        // WHEN & THEN
        LlmProviderException exception = assertThrows(LlmProviderException.class, () ->
                service.disableCredential(credentialId));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("credential_id cannot be null", exception.getReason());
        verifyNoInteractions(client, auditor);
    }

    @Test
    @DisplayName("discoverModels returns list when credentialId is valid")
    public void discoverModels_whenIdIsValid_shouldReturnDiscoveredModels() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();
        List<DiscoveredModelDto> expected = List.of(
                DiscoveredModelDto.builder().modelId("claude-3-7-sonnet").name("Claude 3.7 Sonnet").contextWindow(200000).build()
        );
        when(client.discoverProviderModels(credentialId)).thenReturn(expected);

        // WHEN
        List<DiscoveredModelDto> actual = service.discoverModels(credentialId);

        // THEN
        assertNotNull(actual);
        assertEquals(1, actual.size());
        assertEquals("claude-3-7-sonnet", actual.get(0).getModelId());
        verify(client).discoverProviderModels(credentialId);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("discoverModels returns empty list when client returns null")
    public void discoverModels_whenClientReturnsNull_shouldReturnEmptyList() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();
        when(client.discoverProviderModels(credentialId)).thenReturn(null);

        // WHEN
        List<DiscoveredModelDto> actual = service.discoverModels(credentialId);

        // THEN
        assertNotNull(actual);
        assertTrue(actual.isEmpty());
        verify(client).discoverProviderModels(credentialId);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("discoverModels throws exception when credentialId is null")
    public void discoverModels_whenIdIsNull_shouldThrowException() {
        // GIVEN
        UUID credentialId = null;

        // WHEN & THEN
        LlmProviderException exception = assertThrows(LlmProviderException.class, () ->
                service.discoverModels(credentialId));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("credential_id cannot be null", exception.getReason());
        verifyNoInteractions(client, auditor);
    }

    @Test
    @DisplayName("testModel returns outcome when request is valid")
    public void testModel_whenRequestIsValid_shouldReturnOutcome() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();
        TestModelRequestDto request = TestModelRequestDto.builder()
                .modelId("claude-3-7-sonnet")
                .slot(1)
                .build();
        TestModelResponseDto expected = TestModelResponseDto.builder()
                .modelId("claude-3-7-sonnet")
                .success(true)
                .message("Model responded in 240 ms")
                .latencyMs(240L)
                .build();
        when(client.testProviderModel(credentialId, request)).thenReturn(expected);

        // WHEN
        TestModelResponseDto actual = service.testModel(credentialId, request);

        // THEN
        assertNotNull(actual);
        assertTrue(actual.isSuccess());
        assertEquals(240L, actual.getLatencyMs());
        verify(client).testProviderModel(credentialId, request);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("testModel throws exception when credentialId is null")
    public void testModel_whenIdIsNull_shouldThrowException() {
        // GIVEN
        UUID credentialId = null;
        TestModelRequestDto request = TestModelRequestDto.builder().modelId("claude").build();

        // WHEN & THEN
        LlmProviderException exception = assertThrows(LlmProviderException.class, () ->
                service.testModel(credentialId, request));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("credential_id cannot be null", exception.getReason());
        verifyNoInteractions(client, auditor);
    }

    @Test
    @DisplayName("testModel throws exception when modelId is blank")
    public void testModel_whenModelIdIsBlank_shouldThrowException() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();
        TestModelRequestDto request = TestModelRequestDto.builder().modelId("   ").build();

        // WHEN & THEN
        LlmProviderException exception = assertThrows(LlmProviderException.class, () ->
                service.testModel(credentialId, request));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("model_id cannot be blank", exception.getReason());
        verifyNoInteractions(client, auditor);
    }

    @Test
    @DisplayName("CreateProviderCredentialRequestDto toString masks secret material")
    public void createCredentialRequestDto_toString_shouldMaskSecrets() {
        // GIVEN
        String rawSecret = "sk-super-secret-api-key-value";
        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("anthropic")
                .displayName("Anthropic Key")
                .configuration(Map.of("baseUrl", "https://api.anthropic.com"))
                .secrets(Map.of("apiKey", rawSecret))
                .build();

        // WHEN
        String result = request.toString();

        // THEN
        assertNotNull(result);
        assertFalse(result.contains(rawSecret), "toString must never expose raw secrets");
        assertTrue(result.contains("[PROTECTED]"));
    }

    @Test
    @DisplayName("createCredential throws exception when providerKey is null")
    public void createCredential_whenProviderKeyIsNull_shouldThrowException() {
        // GIVEN
        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey(null)
                .displayName("DisplayName")
                .build();

        // WHEN & THEN
        LlmProviderException exception = assertThrows(LlmProviderException.class, () ->
                service.createCredential(request));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("provider_key cannot be blank", exception.getReason());
        verifyNoInteractions(client, auditor);
    }

    @Test
    @DisplayName("createCredential throws exception when displayName is null")
    public void createCredential_whenDisplayNameIsNull_shouldThrowException() {
        // GIVEN
        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("anthropic")
                .displayName(null)
                .build();

        // WHEN & THEN
        LlmProviderException exception = assertThrows(LlmProviderException.class, () ->
                service.createCredential(request));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("display_name cannot be blank", exception.getReason());
        verifyNoInteractions(client, auditor);
    }

    @Test
    @DisplayName("testModel throws exception when request is null")
    public void testModel_whenRequestIsNull_shouldThrowException() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();

        // WHEN & THEN
        LlmProviderException exception = assertThrows(LlmProviderException.class, () ->
                service.testModel(credentialId, null));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("model_id cannot be blank", exception.getReason());
        verifyNoInteractions(client, auditor);
    }

    @Test
    @DisplayName("testModel throws exception when modelId is null")
    public void testModel_whenModelIdIsNull_shouldThrowException() {
        // GIVEN
        UUID credentialId = UUID.randomUUID();
        TestModelRequestDto request = TestModelRequestDto.builder().modelId(null).build();

        // WHEN & THEN
        LlmProviderException exception = assertThrows(LlmProviderException.class, () ->
                service.testModel(credentialId, request));
        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("model_id cannot be blank", exception.getReason());
        verifyNoInteractions(client, auditor);
    }

    /** Upstream create failures must leave no audit record. */
    @Test
    @DisplayName("Create errors never reach the auditor")
    void createCredential_upstreamError_doesNotAudit() {
        // GIVEN
        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("openai").displayName("Primary").build();
        LlmProviderException failure = new LlmProviderException(HttpStatus.BAD_GATEWAY, "Upstream failure");
        when(client.createProviderCredential(request)).thenThrow(failure);
        // WHEN
        LlmProviderException thrown = assertThrows(LlmProviderException.class,
                () -> service.createCredential(request));
        // THEN
        assertSame(failure, thrown);
        verify(auditor).captureContext();
        verifyNoMoreInteractions(auditor);
    }

    /** Pre-read metadata is passed only after successful disabling. */
    @Test
    @DisplayName("Disable audits matching metadata after upstream success")
    void disableCredential_matchingSummary_auditsAfterSuccess() {
        // GIVEN
        UUID id = UUID.randomUUID();
        ProviderCredentialSummaryDto summary = ProviderCredentialSummaryDto.builder()
                .credentialId(id).providerKey("openai").displayName("Primary").status("ACTIVE").build();
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        when(client.listProviderCredentials()).thenReturn(List.of(
                ProviderCredentialSummaryDto.builder().credentialId(UUID.randomUUID()).build(), summary));
        // WHEN
        service.disableCredential(id);
        // THEN
        InOrder order = inOrder(client, auditor);
        order.verify(auditor).captureContext();
        order.verify(client).listProviderCredentials();
        order.verify(client).disableProviderCredential(id);
        order.verify(auditor).deleted(AUDIT_CONTEXT, id, summary);
    }

    /** Empty remote catalogues still allow the fallback audit identity. */
    @Test
    @DisplayName("Disable without matching metadata uses the fallback")
    void disableCredential_emptyCatalogue_auditsWithFallback() {
        // GIVEN
        UUID id = UUID.randomUUID();
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        when(client.listProviderCredentials()).thenReturn(List.of());
        // WHEN
        service.disableCredential(id);
        // THEN
        verify(auditor).captureContext();
        verify(client).disableProviderCredential(id);
        verify(auditor).deleted(AUDIT_CONTEXT, id, null);
    }

    /** Repeated disable calls must not produce duplicate rows. */
    @Test
    @DisplayName("Already disabled credentials are not audited again")
    void disableCredential_alreadyDisabled_doesNotAudit() {
        // GIVEN
        UUID id = UUID.randomUUID();
        when(client.listProviderCredentials()).thenReturn(List.of(ProviderCredentialSummaryDto.builder()
                .credentialId(id).status("DISABLED").build()));
        // WHEN
        service.disableCredential(id);
        // THEN
        verify(client).disableProviderCredential(id);
        verify(auditor).captureContext();
        verifyNoMoreInteractions(auditor);
    }

    /** Covers not-found and remote failure paths. */
    @ParameterizedTest
    @EnumSource(value = HttpStatus.class, names = {"NOT_FOUND", "BAD_GATEWAY"})
    @DisplayName("Disable errors never reach the auditor")
    void disableCredential_upstreamError_doesNotAudit(HttpStatus status) {
        // GIVEN
        UUID id = UUID.randomUUID();
        LlmProviderException failure = new LlmProviderException(status, "Upstream failure");
        doThrow(failure).when(client).disableProviderCredential(id);
        // WHEN
        LlmProviderException thrown = assertThrows(LlmProviderException.class, () -> service.disableCredential(id));
        // THEN
        assertSame(failure, thrown);
        verify(auditor).captureContext();
        verifyNoMoreInteractions(auditor);
    }

    /** Metadata failures cannot block disabling or leak sensitive diagnostics. */
    @Test
    @DisplayName("Metadata errors still disable and audit with a safe warning")
    void disableCredential_metadataError_disablesAndAuditsWithoutMetadata() {
        // GIVEN
        UUID id = UUID.randomUUID();
        LlmProviderException failure = new LlmProviderException(HttpStatus.BAD_GATEWAY, "sk-SECRET-123 " + id);
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        when(client.listProviderCredentials()).thenThrow(failure);
        Logger logger = (Logger) LoggerFactory.getLogger(LlmProviderServiceImpl.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            // WHEN
            service.disableCredential(id);
            // THEN
            InOrder order = inOrder(client, auditor);
            order.verify(auditor).captureContext();
            order.verify(client).listProviderCredentials();
            order.verify(client).disableProviderCredential(id);
            order.verify(auditor).deleted(AUDIT_CONTEXT, id, null);
            assertEquals(1, logs.list.size());
            ILoggingEvent event = logs.list.getFirst();
            assertEquals(Level.WARN, event.getLevel());
            assertEquals("Credential audit metadata unavailable; proceeding with disable", event.getFormattedMessage());
            assertNull(event.getArgumentArray());
            assertNull(event.getThrowableProxy());
        } finally {
            logger.detachAppender(logs);
            logs.stop();
        }
    }

    /** Fails fast before calling T07 when organization context is absent. */
    @Test
    @DisplayName("createCredential aborts before calling T07 when organization is missing")
    void createCredential_missingOrganization_abortsBeforeClient() {
        // GIVEN
        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("openai").displayName("Primary").build();
        BackofficeException failure = new BackofficeException(
                HttpStatus.FORBIDDEN, BackofficeErrorCode.ORGANIZATION_REQUIRED, Map.of(), "Missing organization");
        when(auditor.captureContext()).thenThrow(failure);
        // WHEN
        BackofficeException thrown = assertThrows(BackofficeException.class,
                () -> service.createCredential(request));
        // THEN
        assertSame(failure, thrown);
        verifyNoInteractions(client);
    }

    /** Fails fast before calling T07 when organization context is absent. */
    @Test
    @DisplayName("disableCredential aborts before calling T07 when organization is missing")
    void disableCredential_missingOrganization_abortsBeforeClient() {
        // GIVEN
        BackofficeException failure = new BackofficeException(
                HttpStatus.FORBIDDEN, BackofficeErrorCode.ORGANIZATION_REQUIRED, Map.of(), "Missing organization");
        when(auditor.captureContext()).thenThrow(failure);
        // WHEN
        BackofficeException thrown = assertThrows(BackofficeException.class,
                () -> service.disableCredential(UUID.randomUUID()));
        // THEN
        assertSame(failure, thrown);
        verifyNoInteractions(client);
    }

    /** Discovery is not a credential lifecycle mutation. */
    @Test
    @DisplayName("Discovery errors never reach the credential auditor")
    void discoverModels_upstreamError_doesNotAudit() {
        // GIVEN
        UUID id = UUID.randomUUID();
        LlmProviderException failure = new LlmProviderException(HttpStatus.BAD_GATEWAY, "Upstream failure");
        when(client.discoverProviderModels(id)).thenThrow(failure);
        // WHEN
        LlmProviderException thrown = assertThrows(LlmProviderException.class, () -> service.discoverModels(id));
        // THEN
        assertSame(failure, thrown);
        verifyNoInteractions(auditor);
    }

    /** Connectivity testing is not a credential lifecycle mutation. */
    @Test
    @DisplayName("Model test errors never reach the credential auditor")
    void testModel_upstreamError_doesNotAudit() {
        // GIVEN
        UUID id = UUID.randomUUID();
        TestModelRequestDto request = TestModelRequestDto.builder().modelId("model").build();
        LlmProviderException failure = new LlmProviderException(HttpStatus.BAD_GATEWAY, "Upstream failure");
        when(client.testProviderModel(id, request)).thenThrow(failure);
        // WHEN
        LlmProviderException thrown = assertThrows(LlmProviderException.class, () -> service.testModel(id, request));
        // THEN
        assertSame(failure, thrown);
        verifyNoInteractions(auditor);
    }
}
