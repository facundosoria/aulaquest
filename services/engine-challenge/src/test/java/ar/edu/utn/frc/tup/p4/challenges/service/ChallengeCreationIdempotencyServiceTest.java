package ar.edu.utn.frc.tup.p4.challenges.service;

import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeCreationIdempotencyEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeCreationIdempotencyRepository;
import ar.edu.utn.frc.tup.p4.shared.error.IdempotencyKeyConflictException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.util.UUID;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChallengeCreationIdempotencyServiceTest {
    @Mock ChallengeCreationIdempotencyRepository repository;
    @Mock Supplier<ChallengeResponse> creation;
    private ChallengeCreationIdempotencyService service;
    private final UUID organization = UUID.randomUUID();
    private final UUID author = UUID.randomUUID();
    private final String key = "key-1234";
    private final String fingerprint = "f".repeat(64);
    private ChallengeResponse response;

    @BeforeEach
    void setUp() {
        service = new ChallengeCreationIdempotencyService(repository, JsonMapper.builder().findAndAddModules().build());
        response = new ChallengeResponse(UUID.randomUUID(), author, "THEORETICAL", "DRAFT", true, 1,
                "Title", null, "BASIC", null, 1, 50, null, null, null, null, null, true, null, null, null);
    }

    @Test
    void claimsAndStoresNewCreation() {
        ChallengeCreationIdempotencyEntity row = row(fingerprint);
        when(repository.claim(organization, author, key, fingerprint)).thenReturn(1);
        when(repository.findForUpdate(organization, author, key)).thenReturn(Optional.of(row));
        when(creation.get()).thenReturn(response);

        assertThat(service.create(organization, author, key, fingerprint, creation)).isEqualTo(response);
        verify(creation).get();
        verify(repository).save(row);
        assertThat(row.getChallengeId()).isEqualTo(response.id());
        assertThat(row.getResponseBody()).contains(response.id().toString());
    }

    @Test
    void replaysStoredResponseWithoutCallingCreation() throws Exception {
        ChallengeCreationIdempotencyEntity row = row(fingerprint);
        row.setResponseBody(new JsonMapper().writeValueAsString(response));
        when(repository.claim(organization, author, key, fingerprint)).thenReturn(0);
        when(repository.findForUpdate(organization, author, key)).thenReturn(Optional.of(row));

        assertThat(service.create(organization, author, key, fingerprint, creation)).isEqualTo(response);
        verifyNoInteractions(creation);
        verify(repository, never()).save(any());
    }

    @Test
    void rejectsFingerprintMismatchBeforeCallingCreation() {
        ChallengeCreationIdempotencyEntity row = row("different");
        when(repository.claim(organization, author, key, fingerprint)).thenReturn(0);
        when(repository.findForUpdate(organization, author, key)).thenReturn(Optional.of(row));
        assertThatThrownBy(() -> service.create(organization, author, key, fingerprint, creation))
                .isInstanceOf(IdempotencyKeyConflictException.class);
        verifyNoInteractions(creation);
        verify(repository, never()).save(any());
    }

    @Test
    void rejectsClaimedRowWithoutResponse() {
        ChallengeCreationIdempotencyEntity row = row(fingerprint);
        when(repository.claim(organization, author, key, fingerprint)).thenReturn(0);
        when(repository.findForUpdate(organization, author, key)).thenReturn(Optional.of(row));
        assertThatThrownBy(() -> service.create(organization, author, key, fingerprint, creation))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Idempotency claim has no stored response");
        verifyNoInteractions(creation);
        verify(repository, never()).save(any());
    }

    @Test
    void propagatesSupplierFailureAndDoesNotSave() {
        RuntimeException failure = new RuntimeException("boom");
        ChallengeCreationIdempotencyEntity row = row(fingerprint);
        when(repository.claim(organization, author, key, fingerprint)).thenReturn(1);
        when(repository.findForUpdate(organization, author, key)).thenReturn(Optional.of(row));
        when(creation.get()).thenThrow(failure);
        assertThatThrownBy(() -> service.create(organization, author, key, fingerprint, creation)).isSameAs(failure);
        verify(repository, never()).save(any());
    }

    @Test
    void rejectsInvalidStoredJson() {
        ChallengeCreationIdempotencyEntity row = row(fingerprint);
        row.setResponseBody("not-json");
        when(repository.claim(organization, author, key, fingerprint)).thenReturn(0);
        when(repository.findForUpdate(organization, author, key)).thenReturn(Optional.of(row));
        assertThatThrownBy(() -> service.create(organization, author, key, fingerprint, creation))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(creation);
    }

    private ChallengeCreationIdempotencyEntity row(String storedFingerprint) {
        ChallengeCreationIdempotencyEntity row = new ChallengeCreationIdempotencyEntity();
        row.setOrganizationId(organization); row.setAuthorId(author); row.setIdempotencyKey(key);
        row.setRequestFingerprint(storedFingerprint);
        return row;
    }
}
