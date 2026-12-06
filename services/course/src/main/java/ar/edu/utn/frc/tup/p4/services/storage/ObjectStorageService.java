package ar.edu.utn.frc.tup.p4.services.storage;

import ar.edu.utn.frc.tup.p4.configs.StorageProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;

/**
 * Thin, domain-agnostic access to the object storage (Garage). It knows
 * nothing about courses or file kinds: callers decide the key, the limits and
 * who may read what. Files travel browser to storage through presigned URLs,
 * so they never go through this service, nginx or the gateway.
 */
// The method docs state the contract of each operation, so they run long.
@Service
public class ObjectStorageService {

    /** Logger; never receives keys, URLs or credentials. */
    private static final Logger LOG = LoggerFactory.getLogger(ObjectStorageService.class);

    /** Bytes read at a time when fingerprinting an object. */
    private static final int READ_BUFFER_BYTES = 8192;

    /** Storage settings. */
    private final StorageProperties props;

    /** Client for put, head and delete (internal endpoint). */
    private final S3Client s3;

    /** Signer for URLs the browser calls (public endpoint). */
    private final S3Presigner presigner;

    /**
     * @param storageProperties storage settings
     * @param s3Client client for put, head and delete
     * @param s3Presigner signer for browser-facing URLs
     */
    public ObjectStorageService(StorageProperties storageProperties, S3Client s3Client,
                                S3Presigner s3Presigner) {
        this.props = storageProperties;
        this.s3 = s3Client;
        this.presigner = s3Presigner;
    }

    /**
     * Signs a PUT; the storage refuses an upload of another type or length.
     * @param key object key chosen by the caller
     * @param contentType MIME type that will be uploaded
     * @param size size in bytes that will be uploaded
     * @param ttl how long the URL stays valid
     * @return the URL, the key and the expiry
     */
    public PresignedUpload presignUpload(String key, String contentType, long size, Duration ttl) {
        requireConfigured();
        PutObjectRequest put = PutObjectRequest.builder().bucket(props.bucket()).key(key)
                .contentType(contentType).contentLength(size).build();
        try {
            PresignedPutObjectRequest signed = presigner.presignPutObject(PutObjectPresignRequest.builder()
                    .signatureDuration(ttl).putObjectRequest(put).build());
            return new PresignedUpload(signed.url().toString(), key, signed.expiration());
        } catch (SdkException e) {
            throw unavailable("presign upload", e);
        }
    }

    /**
     * Signs a GET that downloads the object under a chosen file name.
     * Supports HTTP range requests, so a video can be played and sought.
     * @param key object key
     * @param fileName name the browser saves the file as; {@code null} keeps the key's
     * @param ttl how long the URL stays valid
     * @return the signed URL
     */
    public String presignDownload(String key, String fileName, Duration ttl) {
        return presignDownload(key, fileName, false, ttl);
    }

    /**
     * Signs a GET that downloads the object or shows it in the page (a PDF).
     * @param key object key
     * @param fileName name for the file; {@code null} sends no disposition at all
     * @param inline {@code true} to show it in the page, {@code false} to download it
     * @param ttl how long the URL stays valid
     * @return the signed URL
     */
    public String presignDownload(String key, String fileName, boolean inline, Duration ttl) {
        requireConfigured();
        // Any caller: an HTML page is never rendered on the app's origin.
        boolean page = isHtmlPage(key);
        GetObjectRequest.Builder get = GetObjectRequest.builder().bucket(props.bucket()).key(key);
        if (fileName != null && !fileName.isBlank()) {
            get.responseContentDisposition((inline && !page ? "inline" : "attachment")
                    + "; filename=\"" + safeFileName(fileName) + "\"");
        }
        if (page) {
            // Not text/html either, in case a proxy rewrites the disposition.
            get.responseContentType("application/octet-stream");
        }
        try {
            return presigner.presignGetObject(GetObjectPresignRequest.builder()
                    .signatureDuration(ttl).getObjectRequest(get.build()).build()).url().toString();
        } catch (SdkException e) {
            throw unavailable("presign download", e);
        }
    }

    /**
     * Whether the object is an HTML page. Keys are ours and end with the
     * extension of their kind, so the key alone tells it.
     *
     * @param key object key
     * @return true for an .html or .htm object
     */
    private static boolean isHtmlPage(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        return lower.endsWith(".html") || lower.endsWith(".htm");
    }

    /**
     * Looks an object up, to verify what the browser really uploaded.
     *
     * @param key object key
     * @return what the storage reports, or empty when the object does not exist
     */
    public Optional<StoredObject> head(String key) {
        requireConfigured();
        try {
            HeadObjectResponse head = s3.headObject(
                    HeadObjectRequest.builder().bucket(props.bucket()).key(key).build());
            return Optional.of(new StoredObject(
                    head.contentLength() == null ? -1 : head.contentLength(),
                    head.contentType() == null ? "" : head.contentType()));
        } catch (S3Exception e) {
            if (e.statusCode() == HttpStatus.NOT_FOUND.value()) {
                return Optional.empty();
            }
            throw unavailable("head", e);
        } catch (SdkException e) {
            throw unavailable("head", e);
        }
    }

    /**
     * Reads an object once to fingerprint it, so the AI tutor can check its download.
     *
     * @param key object key
     * @return the SHA-256 of the stored bytes, in hex
     */
    public String sha256(String key) {
        requireConfigured();
        try (ResponseInputStream<GetObjectResponse> in = s3.getObject(
                GetObjectRequest.builder().bucket(props.bucket()).key(key).build())) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[READ_BUFFER_BYTES];
            for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (SdkException e) {
            throw unavailable("hash", e);
        } catch (IOException | NoSuchAlgorithmException e) {
            LOG.warn("Object storage failed on hash: {}", e.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "File storage is not available", e);
        }
    }

    /**
     * @return the bucket that holds every file of this service
     */
    public String bucket() {
        return props.bucket();
    }

    /**
     * Stores bytes the server itself produced (for example a generated CSV),
     * without going through a presigned URL.
     *
     * @param key object key chosen by the caller
     * @param content bytes to store
     * @param contentType MIME type to store them with
     */
    public void put(String key, byte[] content, String contentType) {
        requireConfigured();
        try {
            s3.putObject(PutObjectRequest.builder().bucket(props.bucket()).key(key)
                    .contentType(contentType).contentLength((long) content.length).build(),
                    RequestBody.fromBytes(content));
        } catch (SdkException e) {
            throw unavailable("put", e);
        }
    }

    /**
     * Copies an object inside the configured bucket without loading its bytes
     * into the application. Metadata is copied by the storage service.
     * @param sourceKey existing object key
     * @param targetKey new object key
     */
    public void copy(String sourceKey, String targetKey) {
        requireConfigured();
        try {
            s3.copyObject(CopyObjectRequest.builder()
                    .sourceBucket(props.bucket())
                    .sourceKey(sourceKey)
                    .bucket(props.bucket())
                    .key(targetKey)
                    .metadataDirective("COPY")
                    .build());
        } catch (SdkException e) {
            throw unavailable("copy", e);
        }
    }

    /**
     * Reads a small object the server itself stored, such as a cached file.
     *
     * @param key object key
     * @return its bytes, or empty when the object does not exist
     */
    public Optional<byte[]> read(String key) {
        requireConfigured();
        try {
            return Optional.of(s3.getObjectAsBytes(
                    GetObjectRequest.builder().bucket(props.bucket()).key(key).build()).asByteArray());
        } catch (S3Exception e) {
            if (e.statusCode() == HttpStatus.NOT_FOUND.value()) {
                return Optional.empty();
            }
            throw unavailable("read", e);
        } catch (SdkException e) {
            throw unavailable("read", e);
        }
    }

    /**
     * Deletes every object whose key starts with a prefix, page by page.
     *
     * @param prefix key prefix; it must end with a slash so it names a folder
     */
    public void deletePrefix(String prefix) {
        requireConfigured();
        if (prefix == null || !prefix.endsWith("/") || prefix.length() == 1) {
            throw new IllegalArgumentException("The prefix must name a folder");
        }
        try {
            ListObjectsV2Request request = ListObjectsV2Request.builder()
                    .bucket(props.bucket()).prefix(prefix).build();
            ListObjectsV2Response page;
            do {
                page = s3.listObjectsV2(request);
                for (S3Object object : page.contents()) {
                    s3.deleteObject(DeleteObjectRequest.builder().bucket(props.bucket()).key(object.key()).build());
                }
                request = request.toBuilder().continuationToken(page.nextContinuationToken()).build();
            } while (Boolean.TRUE.equals(page.isTruncated()));
        } catch (SdkException e) {
            throw unavailable("delete prefix", e);
        }
    }

    /**
     * Deletes an object. Deleting one that does not exist is not an error.
     *
     * @param key object key
     */
    public void delete(String key) {
        requireConfigured();
        try {
            s3.deleteObject(DeleteObjectRequest.builder().bucket(props.bucket()).key(key).build());
        } catch (SdkException e) {
            throw unavailable("delete", e);
        }
    }

    /**
     * Deletes an object and only logs a failure. For cleanup that must not
     * turn a request that already succeeded into an error.
     *
     * @param key object key
     */
    public void deleteQuietly(String key) {
        try {
            delete(key);
        } catch (ResponseStatusException e) {
            LOG.warn("Could not delete a stored object");
        }
    }

    // A quote, a backslash or a line break would break out of the header value.
    private static String safeFileName(String fileName) {
        return fileName.replaceAll("[\\r\\n\"\\\\]", "_");
    }

    private void requireConfigured() {
        if (!props.configured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "File storage is not available");
        }
    }

    // The cause is logged by class only and must not reach the client.
    private static ResponseStatusException unavailable(String operation, SdkException e) {
        LOG.warn("Object storage failed on {}: {}", operation, e.getClass().getSimpleName());
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "File storage is not available");
    }
}
