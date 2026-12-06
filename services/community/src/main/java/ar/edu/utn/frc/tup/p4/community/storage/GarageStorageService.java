package ar.edu.utn.frc.tup.p4.community.storage;

import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/**
 * Servicio de almacenamiento S3 compatible con Garage.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class GarageStorageService implements StoragePort {

    /** Codigo HTTP con el que S3 informa que el objeto no existe. */
    private static final int HTTP_NOT_FOUND = 404;

    /** Mensaje de clave de objeto en blanco o nula. */
    private static final String BLANK_KEY_MSG = "La clave del objeto no puede ser nula ni vacia";

    /** Cliente S3 para operaciones internas. */
    private final S3Client s3Client;

    /** Firmador S3 para generación de URLs públicas. */
    private final S3Presigner s3Presigner;

    /** Nombre del bucket de almacenamiento. */
    private final String bucketName;

    /**
     * Constructor con inyeccion de dependencias.
     *
     * @param pClient cliente interno para operaciones del servidor
     * @param pPresigner cliente firmador para URLs públicas
     * @param pBucketName nombre del bucket en Garage
     */
    public GarageStorageService(S3Client pClient,
                                S3Presigner pPresigner,
                                @Value("${app.storage.s3.bucket}") String pBucketName) {
        this.s3Client = pClient;
        this.s3Presigner = pPresigner;
        this.bucketName = pBucketName;
    }

    /**
     * Genera una URL prefirmada de lectura para un objeto.
     *
     * @param objectKey clave del objeto dentro del bucket
     * @param duration tiempo de validez de la firma
     * @return DTO con la URL y fecha de expiracion
     */
    @Override
    public PresignedUrlDto presignGet(String objectKey, Duration duration) {
        return presignGet(objectKey, duration, null);
    }

    /**
     * Genera una URL prefirmada de lectura para un objeto con nombre de descarga.
     *
     * @param objectKey clave del objeto dentro del bucket
     * @param duration tiempo de validez de la firma
     * @param filename nombre original del archivo para Content-Disposition
     * @return DTO con la URL y fecha de expiracion
     */
    @Override
    public PresignedUrlDto presignGet(String objectKey, Duration duration, String filename) {
        if (objectKey == null || objectKey.isBlank()) {
            throw new IllegalArgumentException(BLANK_KEY_MSG);
        }
        GetObjectRequest.Builder getObjectRequestBuilder = GetObjectRequest.builder()
                .bucket(bucketName)
                .key(objectKey);

        if (filename != null && !filename.isBlank()) {
            getObjectRequestBuilder.responseContentDisposition(
                    "attachment; filename=\"" + filename.replace("\"", "\\\"") + "\"");
        }

        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(duration)
                .getObjectRequest(getObjectRequestBuilder.build())
                .build();

        try {
            PresignedGetObjectRequest presigned = s3Presigner.presignGetObject(presignRequest);
            return new PresignedUrlDto(presigned.url().toString(), presigned.expiration());
        } catch (SdkException ex) {
            throw storageUnavailable(ex);
        }
    }

    /**
     * URL prefirmada para visualizacion inline mediante GET.
     *
     * @param objectKey clave del objeto
     * @param duration validez
     * @param filename nombre original
     * @param contentType tipo MIME
     * @return DTO con URL y expiracion
     */
    @Override
    public PresignedUrlDto presignGetInline(String objectKey, Duration duration, String filename, String contentType) {
        if (objectKey == null || objectKey.isBlank()) {
            throw new IllegalArgumentException(BLANK_KEY_MSG);
        }
        GetObjectRequest.Builder getObjectRequestBuilder = GetObjectRequest.builder()
                .bucket(bucketName)
                .key(objectKey);

        if (filename != null && !filename.isBlank()) {
            getObjectRequestBuilder.responseContentDisposition(
                    "inline; filename=\"" + filename.replace("\"", "\\\"") + "\"");
        } else {
            getObjectRequestBuilder.responseContentDisposition("inline");
        }

        if (contentType != null && !contentType.isBlank()) {
            getObjectRequestBuilder.responseContentType(contentType);
        }

        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(duration)
                .getObjectRequest(getObjectRequestBuilder.build())
                .build();

        try {
            PresignedGetObjectRequest presigned = s3Presigner.presignGetObject(presignRequest);
            return new PresignedUrlDto(presigned.url().toString(), presigned.expiration());
        } catch (SdkException ex) {
            throw storageUnavailable(ex);
        }
    }

    /**
     * Genera una URL prefirmada de subida con tipo y tamano firmados.
     * @param objectKey clave del objeto dentro del bucket
     * @param contentType tipo MIME que debe enviar el cliente
     * @param size tamano exacto en bytes que debe enviar el cliente
     * @param duration tiempo de validez de la firma
     * @return DTO con la URL y fecha de expiracion
     */
    @Override
    public PresignedUrlDto presignPut(String objectKey, String contentType, long size, Duration duration) {
        requireKey(objectKey);
        PutObjectRequest putRequest = PutObjectRequest.builder()
                .bucket(bucketName)
                .key(objectKey)
                .contentType(contentType)
                .contentLength(size)
                .build();
        PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .signatureDuration(duration)
                .putObjectRequest(putRequest)
                .build();
        try {
            PresignedPutObjectRequest presigned = s3Presigner.presignPutObject(presignRequest);
            return new PresignedUrlDto(presigned.url().toString(), presigned.expiration());
        } catch (SdkException ex) {
            throw storageUnavailable(ex);
        }
    }

    /**
     * Lee tamano y tipo de un objeto con HEAD.
     *
     * @param objectKey clave del objeto dentro del bucket
     * @return los metadatos, o vacio si el objeto no existe
     */
    @Override
    public Optional<StoredObject> head(String objectKey) {
        requireKey(objectKey);
        try {
            HeadObjectResponse head = s3Client.headObject(
                    HeadObjectRequest.builder().bucket(bucketName).key(objectKey).build());
            Long length = head.contentLength();
            return Optional.of(new StoredObject(length == null ? 0 : length, head.contentType()));
        } catch (S3Exception ex) {
            if (ex.statusCode() == HTTP_NOT_FOUND) {
                return Optional.empty();
            }
            throw storageUnavailable(ex);
        } catch (SdkException ex) {
            throw storageUnavailable(ex);
        }
    }

    /**
     * Copia el objeto a la clave de destino y borra el original.
     *
     * @param sourceKey clave actual del objeto
     * @param targetKey clave de destino
     */
    @Override
    public void move(String sourceKey, String targetKey) {
        requireKey(sourceKey);
        requireKey(targetKey);
        try {
            s3Client.copyObject(CopyObjectRequest.builder()
                    .sourceBucket(bucketName).sourceKey(sourceKey)
                    .destinationBucket(bucketName).destinationKey(targetKey)
                    .build());
        } catch (SdkException ex) {
            throw storageUnavailable(ex);
        }
        delete(sourceKey);
    }

    /**
     * Promueve un objeto de pending a su clave definitiva:
     * lo copia y borra el original.
     *
     * @param pendingKey clave actual del objeto en pending/
     * @param finalKey clave definitiva de destino
     */
    @Override
    public void promote(String pendingKey, String finalKey) {
        move(pendingKey, finalKey);
    }

    /**
     * Elimina un objeto del bucket.
     *
     * @param objectKey clave del objeto a eliminar
     */
    @Override
    public void delete(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            throw new IllegalArgumentException(BLANK_KEY_MSG);
        }
        DeleteObjectRequest deleteRequest = DeleteObjectRequest.builder()
                .bucket(bucketName)
                .key(objectKey)
                .build();
        try {
            s3Client.deleteObject(deleteRequest);
        } catch (SdkException ex) {
            throw storageUnavailable(ex);
        }
    }

    private static void requireKey(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            throw new IllegalArgumentException(BLANK_KEY_MSG);
        }
    }

    private static CommunityException storageUnavailable(SdkException cause) {
        CommunityException exception = CommunityException.serviceUnavailable(
                "El almacenamiento de adjuntos no esta disponible", null, "storage");
        exception.initCause(cause);
        return exception;
    }
}
