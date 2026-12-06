package ar.edu.utn.frc.tup.p4.community.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

class GarageStorageServiceTest {

    private S3Client s3Client;
    private S3Presigner s3Presigner;
    private GarageStorageService storageService;

    private static final String BUCKET_NAME = "community-attachments";

    @BeforeEach
    void setUp() {
        s3Client = mock(S3Client.class);
        s3Presigner = mock(S3Presigner.class);
        storageService = new GarageStorageService(s3Client, s3Presigner, BUCKET_NAME);
    }

    @Test
    @DisplayName("presignGet genera una URL prefirmada valida con su expiracion")
    void presignGetGeneratesValidUrl() throws Exception {
        String key = "attachments/cohort-1/post-1/file-1.pdf";
        Duration duration = Duration.ofHours(1);
        URI expectedUri = new URI("http://localhost:3900/" + BUCKET_NAME + "/" + key + "?signature=abc");
        Instant expiration = Instant.now().plus(duration);

        PresignedGetObjectRequest presignedRequest = mock(PresignedGetObjectRequest.class);
        when(presignedRequest.url()).thenReturn(expectedUri.toURL());
        when(presignedRequest.expiration()).thenReturn(expiration);
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(presignedRequest);

        PresignedUrlDto result = storageService.presignGet(key, duration);

        assertThat(result).isNotNull();
        assertThat(result.url()).isEqualTo(expectedUri.toString());
        assertThat(result.expiresAt()).isEqualTo(expiration);
    }

    @Test
    @DisplayName("presignGet con filename genera URL prefirmada valida")
    void presignGetWithFilenameGeneratesValidUrl() throws Exception {
        String key = "attachments/cohort-1/post-1/file-1.pdf";
        Duration duration = Duration.ofHours(1);
        URI expectedUri = new URI("http://localhost:3900/" + BUCKET_NAME + "/" + key + "?signature=abc");
        Instant expiration = Instant.now().plus(duration);

        PresignedGetObjectRequest presignedRequest = mock(PresignedGetObjectRequest.class);
        when(presignedRequest.url()).thenReturn(expectedUri.toURL());
        when(presignedRequest.expiration()).thenReturn(expiration);
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(presignedRequest);

        PresignedUrlDto result = storageService.presignGet(key, duration, "original.pdf");

        assertThat(result).isNotNull();
        assertThat(result.url()).isEqualTo(expectedUri.toString());
        assertThat(result.expiresAt()).isEqualTo(expiration);
    }

    @Test
    @DisplayName("presignGetInline genera URL prefirmada valida con disposition inline y contentType")
    void presignGetInlineGeneratesValidUrl() throws Exception {
        String key = "attachments/cohort-1/post-1/file-1.pdf";
        Duration duration = Duration.ofHours(1);
        URI expectedUri = new URI("http://localhost:3900/" + BUCKET_NAME + "/" + key + "?signature=inline");
        Instant expiration = Instant.now().plus(duration);

        PresignedGetObjectRequest presignedRequest = mock(PresignedGetObjectRequest.class);
        when(presignedRequest.url()).thenReturn(expectedUri.toURL());
        when(presignedRequest.expiration()).thenReturn(expiration);
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(presignedRequest);

        PresignedUrlDto result = storageService.presignGetInline(key, duration, "original.pdf", "application/pdf");

        assertThat(result).isNotNull();
        assertThat(result.url()).isEqualTo(expectedUri.toString());
        assertThat(result.expiresAt()).isEqualTo(expiration);
    }

    @Test
    @DisplayName("presignGet lanza IllegalArgumentException cuando la key es nula o vacia")
    void presignGetThrowsOnBlankKey() {
        assertThatThrownBy(() -> storageService.presignGet(null, Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storageService.presignGet("   ", Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("presignGet traduce fallos del SDK a CommunityException 503")
    void presignGetTranslatesSdkFailure() {
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class)))
                .thenThrow(SdkClientException.create("S3 unavailable"));

        assertThatThrownBy(() -> storageService.presignGet("file.pdf", Duration.ofHours(1)))
                .isInstanceOfSatisfying(CommunityException.class, ex -> {
                    assertThat(ex.getStatus().value()).isEqualTo(503);
                    assertThat(ex.getType()).isEqualTo(ErrorTypes.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    @DisplayName("presignPut firma tipo y tamano y devuelve la URL con su expiracion")
    void presignPutSignsTypeAndSize() throws Exception {
        URI uri = new URI("http://localhost:3900/" + BUCKET_NAME + "/pending/k?signature=abc");
        Instant expiration = Instant.now().plusSeconds(60);
        PresignedPutObjectRequest presigned = mock(PresignedPutObjectRequest.class);
        when(presigned.url()).thenReturn(uri.toURL());
        when(presigned.expiration()).thenReturn(expiration);
        when(s3Presigner.presignPutObject(any(PutObjectPresignRequest.class))).thenReturn(presigned);

        PresignedUrlDto result = storageService.presignPut("pending/k", "application/pdf", 2048, Duration.ofMinutes(1));

        assertThat(result.url()).isEqualTo(uri.toString());
        assertThat(result.expiresAt()).isEqualTo(expiration);
        ArgumentCaptor<PutObjectPresignRequest> sent = ArgumentCaptor.forClass(PutObjectPresignRequest.class);
        verify(s3Presigner).presignPutObject(sent.capture());
        assertThat(sent.getValue().putObjectRequest().contentType()).isEqualTo("application/pdf");
        assertThat(sent.getValue().putObjectRequest().contentLength()).isEqualTo(2048L);
    }

    @Test
    @DisplayName("head devuelve tamano y tipo, y vacio cuando S3 responde 404")
    void headReturnsMetadataOrEmptyWhenMissing() {
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(10L).contentType("text/plain").build());
        assertThat(storageService.head("k")).contains(new StoredObject(10, "text/plain"));

        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenThrow(NoSuchKeyException.builder().statusCode(404).build());
        assertThat(storageService.head("k")).isEmpty();
    }

    @Test
    @DisplayName("head traduce fallos del SDK a CommunityException 503")
    void headTranslatesSdkFailure() {
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenThrow(SdkClientException.create("S3 unavailable"));

        assertThatThrownBy(() -> storageService.head("k"))
                .isInstanceOfSatisfying(CommunityException.class,
                        ex -> assertThat(ex.getStatus().value()).isEqualTo(503));
    }

    @Test
    @DisplayName("move copia al destino y recien despues borra el original")
    void moveCopiesThenDeletes() {
        storageService.move("pending/k", "attachments/k");

        InOrder order = inOrder(s3Client);
        order.verify(s3Client).copyObject(any(CopyObjectRequest.class));
        order.verify(s3Client).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    @DisplayName("promote delega en move copiando y borrando el origen")
    void promoteCopiesThenDeletes() {
        storageService.promote("pending/k", "attachments/k");

        InOrder order = inOrder(s3Client);
        order.verify(s3Client).copyObject(any(CopyObjectRequest.class));
        order.verify(s3Client).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    @DisplayName("move no borra el original si la copia falla")
    void moveKeepsTheSourceWhenTheCopyFails() {
        when(s3Client.copyObject(any(CopyObjectRequest.class)))
                .thenThrow(SdkClientException.create("S3 unavailable"));

        assertThatThrownBy(() -> storageService.move("pending/k", "attachments/k"))
                .isInstanceOf(CommunityException.class);
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    @DisplayName("presignPut valida que la clave no sea nula ni en blanco")
    void presignPutRejectsBlankKey() {
        assertThatThrownBy(() -> storageService.presignPut("", "text/plain", 10, Duration.ofMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("delete invoca S3Client deleteObject con el bucket y key correctos")
    void deleteCallsS3ClientSuccessfully() {
        String key = "attachments/cohort-1/post-1/file-1.pdf";

        storageService.delete(key);

        verify(s3Client).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    @DisplayName("delete lanza IllegalArgumentException cuando la key es nula o vacia")
    void deleteThrowsOnBlankKey() {
        assertThatThrownBy(() -> storageService.delete(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storageService.delete(""))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("delete traduce fallos del SDK a CommunityException 503")
    void deleteTranslatesSdkFailure() {
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenThrow(SdkClientException.create("S3 unavailable"));

        assertThatThrownBy(() -> storageService.delete("file.pdf"))
                .isInstanceOfSatisfying(CommunityException.class, ex -> {
                    assertThat(ex.getStatus().value()).isEqualTo(503);
                    assertThat(ex.getType()).isEqualTo(ErrorTypes.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    @DisplayName("head y move validan claves nulas o vacias y contentLength nulo")
    void headAndMoveValidateBlankKeysAndNullContentLength() {
        assertThatThrownBy(() -> storageService.head(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storageService.head("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storageService.move(null, "attachments/k"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storageService.move("pending/k", " "))
                .isInstanceOf(IllegalArgumentException.class);

        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(null).contentType("text/plain").build());
        assertThat(storageService.head("k")).contains(new StoredObject(0L, "text/plain"));
    }

    @Test
    @DisplayName("presignPut traduce fallos del SDK a CommunityException 503")
    void presignPutTranslatesSdkFailure() {
        when(s3Presigner.presignPutObject(any(PutObjectPresignRequest.class)))
                .thenThrow(SdkClientException.create("S3 presigner down"));

        assertThatThrownBy(() -> storageService.presignPut("pending/k", "text/plain", 10L, Duration.ofMinutes(1)))
                .isInstanceOfSatisfying(CommunityException.class, ex -> {
                    assertThat(ex.getStatus().value()).isEqualTo(503);
                    assertThat(ex.getType()).isEqualTo(ErrorTypes.SERVICE_UNAVAILABLE);
                });
    }
}
