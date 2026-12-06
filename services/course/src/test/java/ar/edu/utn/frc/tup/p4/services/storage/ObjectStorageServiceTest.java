package ar.edu.utn.frc.tup.p4.services.storage;

import ar.edu.utn.frc.tup.p4.configs.StorageConfig;
import ar.edu.utn.frc.tup.p4.configs.StorageProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Covers the storage facade. Presigning is offline (it only signs), so a real
 * presigner is used; the S3 client is mocked.
 */
class ObjectStorageServiceTest {

    /** Key used by every test. */
    private static final String KEY = "documents/1/abc.pdf";

    /** Settings with credentials. */
    private final StorageProperties withKeys = new StorageProperties("http://garage:3900",
            "https://s3.example.com", "garage", "course-files", "ak", "sk");

    /** Mocked client for head, put and delete. */
    private S3Client s3;

    /** Real presigner, signs against the public endpoint. */
    private S3Presigner presigner;

    /** Service under test, with credentials. */
    private ObjectStorageService service;

    @BeforeEach
    void setUp() {
        s3 = mock(S3Client.class);
        presigner = new StorageConfig().s3Presigner(withKeys);
        service = new ObjectStorageService(withKeys, s3, presigner);
    }

    @AfterEach
    void tearDown() {
        presigner.close();
    }

    @Test
    void presignsAnUploadAgainstThePublicEndpointAndSignsTypeAndLength() {
        PresignedUpload upload = service.presignUpload(KEY, "application/pdf", 1234, Duration.ofMinutes(5));

        assertThat(upload.key()).isEqualTo(KEY);
        assertThat(upload.url()).startsWith("https://s3.example.com/course-files/" + KEY)
                .contains("X-Amz-Signature=");
        assertThat(URLDecoder.decode(upload.url(), StandardCharsets.UTF_8))
                .contains("content-length").contains("content-type");
        assertThat(upload.expiresAt()).isAfter(java.time.Instant.now());
    }

    @Test
    void presignsADownloadWithASanitizedFileName() {
        String url = service.presignDownload(KEY, "inf\"orme\r\n.pdf", Duration.ofHours(1));

        String decoded = URLDecoder.decode(url, StandardCharsets.UTF_8);
        assertThat(url).startsWith("https://s3.example.com/course-files/" + KEY);
        assertThat(decoded).contains("response-content-disposition=attachment; filename=\"inf_orme__.pdf\"");
    }

    @Test
    void presignsADownloadWithoutDispositionWhenThereIsNoFileName() {
        assertThat(service.presignDownload(KEY, null, Duration.ofHours(1)))
                .doesNotContain("response-content-disposition");
    }

    @Test
    void headReturnsWhatTheStorageReports() {
        when(s3.headObject(any(HeadObjectRequest.class))).thenReturn(
                HeadObjectResponse.builder().contentLength(99L).contentType("application/pdf").build());

        assertThat(service.head(KEY)).contains(new StoredObject(99, "application/pdf"));
    }

    @Test
    void headFillsInMissingLengthAndType() {
        when(s3.headObject(any(HeadObjectRequest.class))).thenReturn(HeadObjectResponse.builder().build());

        assertThat(service.head(KEY)).contains(new StoredObject(-1, ""));
    }

    @Test
    void headReturnsEmptyWhenTheObjectDoesNotExist() {
        when(s3.headObject(any(HeadObjectRequest.class)))
                .thenThrow(S3Exception.builder().statusCode(404).build());

        assertThat(service.head(KEY)).isEqualTo(Optional.empty());
    }

    @Test
    void headAnswers503WhenTheStorageFails() {
        when(s3.headObject(any(HeadObjectRequest.class)))
                .thenThrow(S3Exception.builder().statusCode(500).build());

        assertUnavailable(() -> service.head(KEY));
    }

    @Test
    void headAnswers503WhenTheStorageIsUnreachable() {
        when(s3.headObject(any(HeadObjectRequest.class)))
                .thenThrow(SdkClientException.create("no route"));

        assertUnavailable(() -> service.head(KEY));
    }

    @Test
    void putStoresTheBytes() {
        assertThatCode(() -> service.put(KEY, new byte[] {1, 2, 3}, "text/csv")).doesNotThrowAnyException();
    }

    @Test
    void putAnswers503WhenTheStorageFails() {
        when(s3.putObject(any(software.amazon.awssdk.services.s3.model.PutObjectRequest.class),
                any(software.amazon.awssdk.core.sync.RequestBody.class)))
                .thenThrow(SdkClientException.create("down"));

        assertUnavailable(() -> service.put(KEY, new byte[] {1}, "text/csv"));
    }

    @Test
    void deleteAnswers503WhenTheStorageFailsButDeleteQuietlyDoesNot() {
        when(s3.deleteObject(any(DeleteObjectRequest.class))).thenThrow(SdkClientException.create("down"));

        assertUnavailable(() -> service.delete(KEY));
        assertThatCode(() -> service.deleteQuietly(KEY)).doesNotThrowAnyException();
    }

    @Test
    void readReturnsTheStoredBytes() {
        when(s3.getObjectAsBytes(any(software.amazon.awssdk.services.s3.model.GetObjectRequest.class)))
                .thenReturn(software.amazon.awssdk.core.ResponseBytes.fromByteArray(
                        software.amazon.awssdk.services.s3.model.GetObjectResponse.builder().build(),
                        new byte[] {1, 2, 3}));

        assertThat(service.read(KEY)).hasValueSatisfying(bytes -> assertThat(bytes).containsExactly(1, 2, 3));
    }

    @Test
    void readReturnsEmptyWhenTheObjectDoesNotExistAndAnswers503OnAnyOtherFailure() {
        when(s3.getObjectAsBytes(any(software.amazon.awssdk.services.s3.model.GetObjectRequest.class)))
                .thenThrow(S3Exception.builder().statusCode(404).build())
                .thenThrow(S3Exception.builder().statusCode(500).build())
                .thenThrow(SdkClientException.create("down"));

        assertThat(service.read(KEY)).isEmpty();
        assertUnavailable(() -> service.read(KEY));
        assertUnavailable(() -> service.read(KEY));
    }

    @Test
    void deletePrefixDeletesEveryObjectOfEveryPage() {
        when(s3.listObjectsV2(any(ListObjectsV2Request.class))).thenReturn(
                ListObjectsV2Response.builder().isTruncated(true).nextContinuationToken("next")
                        .contents(S3Object.builder().key("repos/a/1").build(),
                                S3Object.builder().key("repos/a/2").build()).build(),
                ListObjectsV2Response.builder().isTruncated(false)
                        .contents(S3Object.builder().key("repos/a/3").build()).build());

        service.deletePrefix("repos/a/");

        org.mockito.ArgumentCaptor<ListObjectsV2Request> lists = org.mockito.ArgumentCaptor.forClass(
                ListObjectsV2Request.class);
        org.mockito.Mockito.verify(s3, org.mockito.Mockito.times(2)).listObjectsV2(lists.capture());
        assertThat(lists.getAllValues()).extracting(ListObjectsV2Request::prefix).containsOnly("repos/a/");
        assertThat(lists.getAllValues().get(1).continuationToken()).isEqualTo("next");
        org.mockito.ArgumentCaptor<DeleteObjectRequest> deletes = org.mockito.ArgumentCaptor.forClass(
                DeleteObjectRequest.class);
        org.mockito.Mockito.verify(s3, org.mockito.Mockito.times(3)).deleteObject(deletes.capture());
        assertThat(deletes.getAllValues()).extracting(DeleteObjectRequest::key)
                .containsExactly("repos/a/1", "repos/a/2", "repos/a/3");
    }

    @Test
    void deletePrefixOnlyAcceptsAFolderAndAnswers503WhenTheStorageFails() {
        assertThatThrownBy(() -> service.deletePrefix("repos")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.deletePrefix("/")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.deletePrefix(null)).isInstanceOf(IllegalArgumentException.class);
        when(s3.listObjectsV2(any(ListObjectsV2Request.class))).thenThrow(SdkClientException.create("down"));

        assertUnavailable(() -> service.deletePrefix("repos/a/"));
    }

    @Test
    void bucketReturnsConfiguredBucket() {
        assertThat(service.bucket()).isEqualTo("course-files");
    }

    @Test
    void deleteAndQuietlySucceedsNormally() {
        assertThatCode(() -> service.delete(KEY)).doesNotThrowAnyException();
        assertThatCode(() -> service.deleteQuietly(KEY)).doesNotThrowAnyException();
    }

    @Test
    void presignsADownloadInline() {
        String url = service.presignDownload(KEY, "document.pdf", true, Duration.ofMinutes(10));
        String decoded = URLDecoder.decode(url, StandardCharsets.UTF_8);
        assertThat(decoded).contains("response-content-disposition=inline; filename=\"document.pdf\"");
        assertThat(decoded).doesNotContain("response-content-type");
    }

    @Test
    void neverPresignsAnHtmlPageInlineWhoeverAsks() {
        String url = service.presignDownload("cohorts/1/abc.html", "pagina.html", true, Duration.ofMinutes(10));
        String decoded = URLDecoder.decode(url, StandardCharsets.UTF_8);
        assertThat(decoded).contains("response-content-disposition=attachment; filename=\"pagina.html\"");
        assertThat(decoded).contains("response-content-type=application/octet-stream");
    }

    @Test
    void anHtmlPageWithoutFileNameIsStillNotServedAsHtml() {
        String url = service.presignDownload("cohorts/1/OLD.HTM", null, true, Duration.ofMinutes(10));
        String decoded = URLDecoder.decode(url, StandardCharsets.UTF_8);
        assertThat(decoded).doesNotContain("response-content-disposition");
        assertThat(decoded).contains("response-content-type=application/octet-stream");
    }

    @Test
    void sha256ComputesHexHashOfStoredBytes() {
        byte[] content = "test content".getBytes(StandardCharsets.UTF_8);
        software.amazon.awssdk.core.ResponseInputStream<software.amazon.awssdk.services.s3.model.GetObjectResponse> stream =
                new software.amazon.awssdk.core.ResponseInputStream<>(
                        software.amazon.awssdk.services.s3.model.GetObjectResponse.builder().build(),
                        new java.io.ByteArrayInputStream(content));
        when(s3.getObject(any(software.amazon.awssdk.services.s3.model.GetObjectRequest.class)))
                .thenReturn(stream);

        String hash = service.sha256(KEY);
        assertThat(hash).isEqualTo("6ae8a75555209fd6c44157c0aed8016e763ff435a19cf186f76863140143ff72");
    }

    @Test
    void sha256Answers503WhenStorageFails() {
        when(s3.getObject(any(software.amazon.awssdk.services.s3.model.GetObjectRequest.class)))
                .thenThrow(SdkClientException.create("error"));

        assertUnavailable(() -> service.sha256(KEY));
    }

    @Test
    void everyOperationAnswers503WithoutCredentials() {
        StorageProperties noKeys = new StorageProperties("http://garage:3900",
                "https://s3.example.com", "garage", "course-files", "", "");
        ObjectStorageService disabled = new ObjectStorageService(noKeys, s3, presigner);

        assertUnavailable(() -> disabled.presignUpload(KEY, "application/pdf", 1, Duration.ofMinutes(1)));
        assertUnavailable(() -> disabled.presignDownload(KEY, "a.pdf", Duration.ofMinutes(1)));
        assertUnavailable(() -> disabled.head(KEY));
        assertUnavailable(() -> disabled.put(KEY, new byte[] {1}, "text/csv"));
        assertUnavailable(() -> disabled.delete(KEY));
        assertUnavailable(() -> disabled.sha256(KEY));
        assertUnavailable(() -> disabled.read(KEY));
        assertUnavailable(() -> disabled.deletePrefix("repos/a/"));
    }

    @Test
    void presignUploadAnswers503WhenSignerFails() {
        S3Presigner mockPresigner = mock(S3Presigner.class);
        when(mockPresigner.presignPutObject(any(software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest.class)))
                .thenThrow(SdkClientException.create("presign fail"));
        ObjectStorageService failService = new ObjectStorageService(withKeys, s3, mockPresigner);

        assertUnavailable(() -> failService.presignUpload(KEY, "application/pdf", 100, Duration.ofMinutes(1)));
    }

    @Test
    void presignDownloadAnswers503WhenSignerFails() {
        S3Presigner mockPresigner = mock(S3Presigner.class);
        when(mockPresigner.presignGetObject(any(software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest.class)))
                .thenThrow(SdkClientException.create("presign fail"));
        ObjectStorageService failService = new ObjectStorageService(withKeys, s3, mockPresigner);

        assertUnavailable(() -> failService.presignDownload(KEY, "test.pdf", Duration.ofMinutes(1)));
    }

    @Test
    void sha256Answers503WhenStreamThrowsIOException() {
        java.io.InputStream brokenStream = new java.io.InputStream() {
            @Override
            public int read() throws java.io.IOException {
                throw new java.io.IOException("disk error");
            }
        };
        software.amazon.awssdk.core.ResponseInputStream<software.amazon.awssdk.services.s3.model.GetObjectResponse> stream =
                new software.amazon.awssdk.core.ResponseInputStream<>(
                        software.amazon.awssdk.services.s3.model.GetObjectResponse.builder().build(),
                        brokenStream);
        when(s3.getObject(any(software.amazon.awssdk.services.s3.model.GetObjectRequest.class)))
                .thenReturn(stream);

        assertUnavailable(() -> service.sha256(KEY));
    }

    private static void assertUnavailable(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }
}
