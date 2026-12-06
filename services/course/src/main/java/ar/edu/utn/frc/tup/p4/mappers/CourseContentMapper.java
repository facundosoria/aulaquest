package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentCreatedResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentDownloadResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentRepositoryDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentRepositoryEntryDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentRepositoryFileResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentRepositoryTreeResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentUploadDto;
import ar.edu.utn.frc.tup.p4.dtos.RepositoryPreviewResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.RepositorySelectionDto;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryEntry;
import ar.edu.utn.frc.tup.p4.entities.RepositoryVersion;
import ar.edu.utn.frc.tup.p4.services.content.ContentUpload;
import ar.edu.utn.frc.tup.p4.services.content.CreatedContent;
import ar.edu.utn.frc.tup.p4.services.content.FileDownloadLink;
import ar.edu.utn.frc.tup.p4.services.content.RepositoryFileView;
import ar.edu.utn.frc.tup.p4.services.content.RepositoryFolder;
import ar.edu.utn.frc.tup.p4.services.content.RepositorySelection;
import ar.edu.utn.frc.tup.p4.services.content.RepositorySnapshot;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Maps course contents, their GitHub repository trees and their file links
 * into the Course Contents API responses. Instants are sent in UTC.
 */
@Component
@NoArgsConstructor
public class CourseContentMapper {

    /**
     * @param content the course content
     * @return the content response, without the failure detail
     */
    public CourseContentResponseDto mapToDto(CourseContent content) {
        return mapToDto(content, false);
    }

    /**
     * @param content the course content
     * @param includeFailureDetail whether to expose the failure sub-reason and hint
     * @return the content response
     */
    public CourseContentResponseDto mapToDto(CourseContent content, boolean includeFailureDetail) {
        return new CourseContentResponseDto()
                .id(content.getId())
                .courseCohortId(content.getCourseCohort().getId())
                .courseSectionId(content.getCourseSection() == null ? null : content.getCourseSection().getId())
                .type(CourseContentTypeDto.valueOf(content.getType().name()))
                .title(content.getTitle())
                .description(content.getDescription())
                .rowVersion(content.getEditRevision())
                .externalUrl(content.getExternalUrl())
                .repository(mapRepository(content.getRepository()))
                .transcriptUrl(content.getTranscriptUrl())
                .fileName(content.getOriginalName())
                .contentType(content.getContentType())
                .size(content.getSizeBytes())
                .status(CourseContentResponseDto.StatusEnum.valueOf(content.getStatus().name()))
                .indexingStatus(content.getIndexingStatus() == null ? null
                        : CourseContentResponseDto.IndexingStatusEnum.valueOf(content.getIndexingStatus().name()))
                .indexingFailureReason(content.getIndexingFailureReason())
                .indexingFailureSubReason(includeFailureDetail ? content.getIndexingFailureSubReason() : null)
                .indexingFailureHint(includeFailureDetail ? content.getIndexingFailureHint() : null)
                .createdDatetime(content.getCreatedDatetime().atZone(ZoneId.systemDefault()).toOffsetDateTime());
    }

    /**
     * @param created the content and, for a file, its upload slot
     * @return the creation response
     */
    public CourseContentCreatedResponseDto mapCreated(CreatedContent created) {
        CourseContentCreatedResponseDto body = new CourseContentCreatedResponseDto()
                .content(mapToDto(created.content(), true));
        ContentUpload upload = created.upload();
        if (upload != null) {
            body.upload(new CourseContentUploadDto()
                    .uploadUrl(upload.uploadUrl())
                    .contentType(upload.contentType())
                    .expiresAt(utc(upload.expiresAt())));
        }
        return body;
    }

    /**
     * @param link the signed download link
     * @return the download response
     */
    public CourseContentDownloadResponseDto mapDownload(FileDownloadLink link) {
        return new CourseContentDownloadResponseDto().url(link.url()).expiresAt(utc(link.expiresAt()));
    }

    /**
     * @param folder a folder of the saved repository tree
     * @return the tree response
     */
    public CourseContentRepositoryTreeResponseDto mapFolder(RepositoryFolder folder) {
        return new CourseContentRepositoryTreeResponseDto()
                .path(folder.path())
                .readmePath(folder.readmePath())
                .repository(mapRepository(folder.version()))
                .entries(folder.entries().stream().map(CourseContentMapper::mapEntry).toList());
    }

    /**
     * @param file a file of the saved repository tree
     * @return the file response, with its content when previewable
     */
    public CourseContentRepositoryFileResponseDto mapFile(RepositoryFileView file) {
        return new CourseContentRepositoryFileResponseDto()
                .path(file.path())
                .size(file.size())
                .previewable(file.previewable())
                .reason(file.reason() == null ? null
                        : CourseContentRepositoryFileResponseDto.ReasonEnum.valueOf(file.reason().name()))
                .content(file.content())
                .htmlUrl(file.htmlUrl());
    }

    /**
     * @param snapshot the repository read before saving it
     * @return the preview response
     */
    public RepositoryPreviewResponseDto mapPreview(RepositorySnapshot snapshot) {
        return new RepositoryPreviewResponseDto()
                .repository(mapRepository(snapshot.version()))
                .entries(snapshot.entries().stream().map(CourseContentMapper::mapEntry).toList());
    }

    /**
     * @param selection the include and exclude paths
     * @return the selection response
     */
    public RepositorySelectionDto mapSelection(RepositorySelection selection) {
        return new RepositorySelectionDto()
                .includePaths(selection.includes())
                .excludePaths(selection.excludes());
    }

    private static CourseContentRepositoryEntryDto mapEntry(CourseContentRepositoryEntry entry) {
        String path = entry.getPath();
        return new CourseContentRepositoryEntryDto()
                .name(path.substring(path.lastIndexOf('/') + 1))
                .path(path)
                .type(CourseContentRepositoryEntryDto.TypeEnum.valueOf(entry.getEntryType().name()))
                .size(entry.getSizeBytes());
    }

    private static CourseContentRepositoryEntryDto mapEntry(GitHubTree.Entry entry) {
        String path = entry.path();
        return new CourseContentRepositoryEntryDto()
                .name(path.substring(path.lastIndexOf('/') + 1))
                .path(path)
                .type(entry.directory() ? CourseContentRepositoryEntryDto.TypeEnum.DIRECTORY
                        : CourseContentRepositoryEntryDto.TypeEnum.FILE)
                .size(entry.size());
    }

    private static CourseContentRepositoryDto mapRepository(RepositoryVersion version) {
        if (version == null) {
            return null;
        }
        return new CourseContentRepositoryDto()
                .owner(version.owner())
                .name(version.name())
                .ref(version.ref())
                .commitSha(version.commitSha())
                .description(version.description())
                .treeTruncated(version.treeTruncated())
                .visibility(version.isPrivate() ? CourseContentRepositoryDto.VisibilityEnum.PRIVATE
                        : CourseContentRepositoryDto.VisibilityEnum.PUBLIC);
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
