package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.dtos.CourseContentCreatedResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentDownloadResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentRepositoryFileResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentRepositoryTreeResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseContentResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.ReplaceCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.RepositoryPreviewResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.RepositorySelectionDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCourseContentRequestDto;
import ar.edu.utn.frc.tup.p4.mappers.CourseContentMapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Builds the responses of the Course Contents endpoints so the controller
 * never handles entities. Each call keeps the transaction of the service it
 * delegates to.
 */
@Service
public class CourseContentResponseService {

    /** Content business operations. */
    private final CourseContentService contentService;

    /** Browses the saved tree of GitHub repositories. */
    private final RepositoryFiles repositoryFiles;

    /** Maps contents and repository trees into their responses. */
    private final CourseContentMapper contentMapper;

    /**
     * @param service content business operations
     * @param files saved repository tree browser
     * @param mapper content response mapper
     */
    public CourseContentResponseService(CourseContentService service, RepositoryFiles files,
                                        CourseContentMapper mapper) {
        this.contentService = service;
        this.repositoryFiles = files;
        this.contentMapper = mapper;
    }

    /**
     * @param courseContentId content identifier
     * @param path folder to list; blank for the root
     * @return the folder of the saved repository tree
     */
    public CourseContentRepositoryTreeResponseDto repositoryTree(UUID courseContentId, String path) {
        return contentMapper.mapFolder(
                repositoryFiles.folder(contentService.requireReadableRepository(courseContentId), path));
    }

    /**
     * @param courseContentId content identifier
     * @param path file to read
     * @return the file of the saved repository tree
     */
    public CourseContentRepositoryFileResponseDto repositoryFile(UUID courseContentId, String path) {
        return contentMapper.mapFile(
                repositoryFiles.file(contentService.requireReadableRepository(courseContentId), path));
    }

    /**
     * @param courseContentId content identifier
     * @param token GitHub token for a private repository, or null
     * @return the content with its refreshed repository
     */
    public CourseContentResponseDto refreshRepository(UUID courseContentId, String token) {
        return contentMapper.mapToDto(contentService.refreshRepository(courseContentId, token), true);
    }

    /**
     * @param courseContentId content identifier
     * @return the content the caller can see
     */
    public CourseContentResponseDto get(UUID courseContentId) {
        return contentMapper.mapToDto(contentService.get(courseContentId));
    }

    /**
     * @param courseContentId content identifier
     * @param request what to change
     * @param ifMatch quoted revision the caller read
     * @return the edited content
     */
    public CourseContentResponseDto update(UUID courseContentId, UpdateCourseContentRequestDto request,
                                           String ifMatch) {
        return contentMapper.mapToDto(contentService.update(courseContentId, request.getTitle(),
                request.getDescription(), ifMatch));
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param courseSectionId section to keep, or null
     * @param allSections whether to list the contents of every section
     * @return the contents
     */
    public List<CourseContentResponseDto> list(UUID courseCohortId, UUID courseSectionId, Boolean allSections) {
        boolean includeFailureDetail = contentService.isTeacherViewer(courseCohortId);
        return contentService.list(courseCohortId, courseSectionId, allSections).stream()
                .map(content -> contentMapper.mapToDto(content, includeFailureDetail))
                .toList();
    }

    /**
     * Lists the content a service reader with the read scope may see.
     *
     * @param courseCohortId Course Cohort identifier
     * @param courseSectionId section to keep, or null
     * @param allSections whether to list the contents of every section
     * @return the contents without person-only indexing detail
     */
    public List<CourseContentResponseDto> listForService(UUID courseCohortId, UUID courseSectionId,
                                                         Boolean allSections) {
        return contentService.listForService(courseCohortId, courseSectionId, allSections).stream()
                .map(content -> contentMapper.mapToDto(content, false))
                .toList();
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param request creation request
     * @return the created content and, for a file, its upload slot
     */
    public CourseContentCreatedResponseDto create(UUID courseCohortId, CreateCourseContentRequestDto request) {
        return contentMapper.mapCreated(contentService.create(courseCohortId, request));
    }

    /**
     * @param courseContentId content identifier
     * @param request replacement request
     * @return the replaced content and, for a file, its upload slot
     */
    public CourseContentCreatedResponseDto replace(UUID courseContentId, ReplaceCourseContentRequestDto request) {
        return contentMapper.mapCreated(contentService.replace(courseContentId, request));
    }

    /**
     * @param courseContentId content identifier
     * @return the content with its upload confirmed
     */
    public CourseContentResponseDto confirm(UUID courseContentId) {
        return contentMapper.mapToDto(contentService.confirm(courseContentId));
    }

    /**
     * @param courseContentId content identifier
     * @param disposition inline or attachment
     * @return the signed download link
     */
    public CourseContentDownloadResponseDto downloadLink(UUID courseContentId, String disposition) {
        return contentMapper.mapDownload(contentService.downloadLink(courseContentId, disposition));
    }

    /**
     * @param courseContentId content identifier
     */
    public void delete(UUID courseContentId) {
        contentService.delete(courseContentId);
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param externalUrl GitHub repository URL
     * @param token GitHub token for a private repository, or null
     * @return the repository read before saving it
     */
    public RepositoryPreviewResponseDto previewRepository(UUID courseCohortId, String externalUrl, String token) {
        return contentMapper.mapPreview(contentService.previewRepository(courseCohortId, externalUrl, token));
    }

    /**
     * @param courseContentId content identifier
     * @return the include and exclude paths
     */
    public RepositorySelectionDto repositorySelection(UUID courseContentId) {
        return contentMapper.mapSelection(contentService.repositorySelection(courseContentId));
    }

    /**
     * @param courseContentId content identifier
     * @param includes paths to include
     * @param excludes paths to exclude
     * @param token GitHub token for a private repository, or null
     * @return the content with its new selection
     */
    public CourseContentResponseDto updateRepositorySelection(UUID courseContentId, List<String> includes,
                                                              List<String> excludes, String token) {
        return contentMapper.mapToDto(
                contentService.updateRepositorySelection(courseContentId, includes, excludes, token), true);
    }
}
