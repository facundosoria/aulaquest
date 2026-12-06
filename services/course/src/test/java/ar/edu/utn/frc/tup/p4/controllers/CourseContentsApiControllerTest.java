package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.GitHubArchiveClient;
import ar.edu.utn.frc.tup.p4.clients.GitHubRawClient;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryClient;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryException;
import ar.edu.utn.frc.tup.p4.clients.GitHubRepositoryInfo;
import ar.edu.utn.frc.tup.p4.clients.GitHubToken;
import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryEntry;
import ar.edu.utn.frc.tup.p4.entities.CourseContentType;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.ExternalLink;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepositoryEntryRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import ar.edu.utn.frc.tup.p4.services.storage.PresignedUpload;
import ar.edu.utn.frc.tup.p4.services.storage.StoredObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The content endpoints end to end over HTTP and the H2 database, with the
 * object storage mocked. The storage itself is covered against a real Garage in
 * ObjectStorageGarageTest.
 */
@SpringBootTest(properties = "app.content.reject-github-links=true")
@Transactional
class CourseContentsApiControllerTest {

    /** Professor with write access. */
    private static final UUID PROFESSOR_ID = UUID.fromString("2db91e4f-a408-4b4f-85ec-a68804984cad");

    /** Professor assigned to the cohort with read-only access. */
    private static final UUID READ_ONLY_ID = UUID.fromString("5a1c7b44-91d2-4e0a-8f63-9c1d3a5e7f10");

    /** Enrolled student. */
    private static final UUID STUDENT_ID = UUID.fromString("7b0d2f9e-3f5a-4a6e-9a43-2b8f6a6d1c11");

    /** A student of nothing. */
    private static final UUID OUTSIDER_ID = UUID.fromString("0c6c3d3e-8a52-4c60-8d3c-0f5e6f9d2a22");

    /** Manager assigned to the cohort. */
    private static final UUID GESTOR_ID = UUID.fromString("3f7c2a51-6d84-4b19-9e2a-1c5d8b7f0a33");

    /** Platform administrator. */
    private static final UUID ADMIN_ID = UUID.fromString("9a4e6d2b-7c31-4f58-8b0a-2d6e9f1c3a44");

    /** Role header of a professor. */
    private static final String PROFESSOR = "PROFESSOR";

    /** Role header of a student. */
    private static final String STUDENT = "STUDENT";

    /** Body of a valid PDF of 1000 bytes. */
    private static final String PDF_BODY = "{\"type\":\"FILE\",\"title\":\"Informe\",\"file_name\":\"informe.pdf\","
            + "\"content_type\":\"application/pdf\",\"size\":1000}";

    /** Body of a valid link. */
    private static final String LINK_BODY = "{\"type\":\"LINK\",\"title\":\"Guia\","
            + "\"external_url\":\"https://example.com/guia\"}";

    /** Body of a valid GitHub repository. */
    private static final String REPO_BODY = "{\"type\":\"GITHUB_REPO\",\"title\":\"Repo\","
            + "\"external_url\":\"https://github.com/utn/tp-final\"}";

    /** Body of a GitHub repository sent as a generic link. */
    private static final String GITHUB_LINK_BODY = "{\"type\":\"LINK\",\"title\":\"Repo como link\","
            + "\"external_url\":\"https://github.com/utn/tp-final\"}";

    /** Commit a published repository is pinned to. */
    private static final String COMMIT = "0123456789abcdef0123456789abcdef01234567";

    /** Application context. */
    @Autowired
    private WebApplicationContext webApplicationContext;

    /** Content under test. */
    @Autowired
    private CourseContentRepository contentRepository;

    /** Sections. */
    @Autowired
    private CourseSectionRepository sectionRepository;

    /** Cohorts. */
    @Autowired
    private CourseCohortRepository cohortRepository;

    /** Cohort staff. */
    @Autowired
    private CourseCohortProfessorRepository professorRepository;

    /** Enrollments. */
    @Autowired
    private EnrollmentRepository enrollmentRepository;

    /** Course bases. */
    @Autowired
    private CourseBaseRepository baseRepository;

    /** Institutions. */
    @Autowired
    private InstitutionRepository institutionRepository;

    /** The storage is replaced: no network in this test. */
    @MockitoBean
    private ObjectStorageService storage;

    /** GitHub is replaced too. */
    @MockitoBean
    private GitHubRepositoryClient github;

    /** And its raw file host. */
    @MockitoBean
    private GitHubRawClient raw;

    /** And the download of private repositories. */
    @MockitoBean
    private GitHubArchiveClient archives;

    /** Saved trees of GitHub repositories. */
    @Autowired
    private CourseContentRepositoryEntryRepository entryRepository;

    /** Cohort the tests work on. */
    private CourseCohort cohort;

    /** Visible section of that cohort. */
    private CourseSection section;

    @BeforeEach
    void setUp() {
        removeEverything();

        Institution institution = institutionRepository.save(new Institution("UTN " + UUID.randomUUID(), true));
        CourseBase base = baseRepository.save(TestOrganization.courseBase(institution, "Programacion IV", "Desc"));
        CourseCohort created = new CourseCohort(base, LocalDate.of(2026, 4, 1), LocalDate.of(2026, 7, 31));
        created.setStatus(CohortStatus.ACTIVE);
        cohort = cohortRepository.save(created);
        assign(PROFESSOR_ID, CohortProfessorRole.PROFESSOR);
        assign(READ_ONLY_ID, CohortProfessorRole.PROFESSOR_READ_ONLY);
        assign(GESTOR_ID, CohortProfessorRole.GESTOR);
        enrollmentRepository.save(new Enrollment(cohort, STUDENT_ID,
                "INVITATION_CODE", EnrollmentStatus.VALIDATED, STUDENT_ID));
        section = persistSection(true);
        when(storage.presignUpload(anyString(), anyString(), anyLong(), any(Duration.class)))
                .thenReturn(new PresignedUpload("https://s3.example.com/signed", "k", Instant.now().plusSeconds(300)));
    }

    // ---------------------------------------------------------------- publishing

    @Test
    void aProfessorPublishesAFileInTheCohortAndItStaysPendingUntilConfirmed() throws Exception {
        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(PDF_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content.id", notNullValue()))
                .andExpect(jsonPath("$.content.type", is("FILE")))
                .andExpect(jsonPath("$.content.title", is("Informe")))
                .andExpect(jsonPath("$.content.status", is("PENDING")))
                .andExpect(jsonPath("$.content.file_name", is("informe.pdf")))
                .andExpect(jsonPath("$.content.course_cohort_id", is(cohort.getId().toString())))
                .andExpect(jsonPath("$.content.course_section_id", nullValue()))
                .andExpect(jsonPath("$.upload.upload_url", is("https://s3.example.com/signed")))
                .andExpect(jsonPath("$.upload.content_type", is("application/pdf")))
                .andExpect(jsonPath("$.upload.expires_at", notNullValue()));

        assertThat(contentRepository.findAll()).singleElement().satisfies(content -> {
            assertThat(content.isReady()).isFalse();
            assertThat(content.getCourseSection()).isNull();
            assertThat(content.getObjectKey()).startsWith("cohorts/" + cohort.getId() + "/").endsWith(".pdf");
        });
    }

    @Test
    void aProfessorPublishesALinkThatIsAvailableAtOnce() throws Exception {
        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(LINK_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content.type", is("LINK")))
                .andExpect(jsonPath("$.content.status", is("READY")))
                .andExpect(jsonPath("$.content.external_url", is("https://example.com/guia")))
                .andExpect(jsonPath("$.content.file_name", nullValue()))
                .andExpect(jsonPath("$.upload").doesNotExist());

        verify(storage, never()).presignUpload(anyString(), anyString(), anyLong(), any());
    }

    @Test
    void aGithubRepositoryUrlCannotBePublishedAsALink() throws Exception {
        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(GITHUB_LINK_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("GITHUB_REPO")));

        assertThat(contentRepository.count()).isZero();
    }

    @Test
    void aProfessorPublishesAnExternalVideoInASection() throws Exception {
        String body = "{\"type\":\"VIDEO_EXTERNAL\",\"title\":\"Clase 1\",\"course_section_id\":\""
                + section.getId() + "\",\"external_url\":\"https://youtu.be/abc123\"}";

        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content.type", is("VIDEO_EXTERNAL")))
                .andExpect(jsonPath("$.content.course_section_id", is(section.getId().toString())))
                .andExpect(jsonPath("$.content.external_url", is("https://youtu.be/abc123")));
    }

    @Test
    void aProfessorPublishesAnExternalVideoWithTranscriptUrl() throws Exception {
        String body = "{\"type\":\"VIDEO_EXTERNAL\",\"title\":\"Clase 1\",\"course_section_id\":\""
                + section.getId() + "\",\"external_url\":\"https://youtu.be/abc123\",\"transcript_url\":\"https://example.com/transcript.vtt\"}";

        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content.type", is("VIDEO_EXTERNAL")))
                .andExpect(jsonPath("$.content.course_section_id", is(section.getId().toString())))
                .andExpect(jsonPath("$.content.external_url", is("https://youtu.be/abc123")))
                .andExpect(jsonPath("$.content.transcript_url", is("https://example.com/transcript.vtt")));
    }

    @Test
    void aProfessorPublishesAGithubRepositoryPinnedToItsCommitAndItsTreeIsSaved() throws Exception {
        when(github.repository("utn", "tp-final", null))
                .thenReturn(new GitHubRepositoryInfo("UTN", "tp-final", "main", "Trabajo final"));
        when(github.commitSha("UTN", "tp-final", "main", null)).thenReturn(COMMIT);
        when(github.tree("UTN", "tp-final", COMMIT, null)).thenReturn(new GitHubTree(List.of(
                new GitHubTree.Entry("src", true, null),
                new GitHubTree.Entry("src/Main.java", false, 120L),
                new GitHubTree.Entry("README.md", false, 40L)), false));
        String body = "{\"type\":\"GITHUB_REPO\",\"title\":\"Repo del TP\",\"course_section_id\":\""
                + section.getId() + "\",\"external_url\":\"https://github.com/utn/tp-final\"}";

        String created = client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content.type", is("GITHUB_REPO")))
                .andExpect(jsonPath("$.content.status", is("READY")))
                .andExpect(jsonPath("$.content.external_url",
                        is("https://github.com/UTN/tp-final/tree/" + COMMIT)))
                .andExpect(jsonPath("$.content.repository.owner", is("UTN")))
                .andExpect(jsonPath("$.content.repository.name", is("tp-final")))
                .andExpect(jsonPath("$.content.repository.ref", is("main")))
                .andExpect(jsonPath("$.content.repository.commit_sha", is(COMMIT)))
                .andExpect(jsonPath("$.content.repository.description", is("Trabajo final")))
                .andExpect(jsonPath("$.content.repository.tree_truncated", is(false)))
                .andExpect(jsonPath("$.upload").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        UUID contentId = UUID.fromString(com.jayway.jsonpath.JsonPath.read(created, "$.content.id"));
        assertThat(entryRepository.findByCourseContentIdOrderByPathAsc(contentId))
                .extracting(CourseContentRepositoryEntry::getPath)
                .containsExactly("README.md", "src", "src/Main.java");
        // A link has no repository block.
        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(LINK_BODY))
                .andExpect(jsonPath("$.content.repository").doesNotExist());
    }

    @Test
    void deletingAGithubRepositoryDeletesItsTree() throws Exception {
        when(github.repository(anyString(), anyString(), isNull()))
                .thenReturn(new GitHubRepositoryInfo("utn", "tp-final", "main", null));
        when(github.commitSha(anyString(), anyString(), anyString(), isNull())).thenReturn(COMMIT);
        when(github.tree(anyString(), anyString(), anyString(), isNull())).thenReturn(new GitHubTree(List.of(
                new GitHubTree.Entry("README.md", false, 40L)), false));
        String created = client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath())
                        .contentType(MediaType.APPLICATION_JSON).content(REPO_BODY))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID contentId = UUID.fromString(com.jayway.jsonpath.JsonPath.read(created, "$.content.id"));

        client(PROFESSOR_ID, PROFESSOR).perform(delete("/api/course/course-contents/" + contentId))
                .andExpect(status().isNoContent());

        contentRepository.flush();
        assertThat(entryRepository.findByCourseContentIdOrderByPathAsc(contentId)).isEmpty();
    }

    @Test
    void aStudentBrowsesARepositoryFolderByFolderAndReadsItsFiles() throws Exception {
        UUID contentId = publishRepository(COMMIT, List.of(
                new GitHubTree.Entry("src", true, null),
                new GitHubTree.Entry("src/Main.java", false, 13L),
                new GitHubTree.Entry("README.md", false, 6L)));
        when(raw.file("utn", "tp-final", COMMIT, "README.md"))
                .thenReturn("# Hola".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        client(STUDENT_ID, STUDENT).perform(get(repositoryPath(contentId, "tree")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.path", is("")))
                .andExpect(jsonPath("$.readme_path", is("README.md")))
                .andExpect(jsonPath("$.repository.commit_sha", is(COMMIT)))
                .andExpect(jsonPath("$.entries", hasSize(2)))
                .andExpect(jsonPath("$.entries[0].name", is("src")))
                .andExpect(jsonPath("$.entries[0].type", is("DIRECTORY")))
                .andExpect(jsonPath("$.entries[1].path", is("README.md")))
                .andExpect(jsonPath("$.entries[1].size", is(6)));
        client(STUDENT_ID, STUDENT).perform(get(repositoryPath(contentId, "tree")).param("path", "src"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries[0].name", is("Main.java")));
        client(STUDENT_ID, STUDENT).perform(get(repositoryPath(contentId, "file")).param("path", "README.md"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.previewable", is(true)))
                .andExpect(jsonPath("$.content", is("# Hola")))
                .andExpect(jsonPath("$.reason").doesNotExist())
                .andExpect(jsonPath("$.html_url",
                        is("https://github.com/utn/tp-final/blob/" + COMMIT + "/README.md")));

        verify(storage).put(eq("repositories/utn/tp-final/" + COMMIT + "/README.md"), any(), anyString());
    }

    @Test
    void aPrivateRepositoryIsPublishedWithATokenAndReadOnlyFromTheStorage() throws Exception {
        String token = "github_pat_" + "a".repeat(40);
        GitHubToken expected = new GitHubToken(token);
        when(github.repository("utn", "tp-privado", expected))
                .thenReturn(new GitHubRepositoryInfo("utn", "tp-privado", "main", null, true));
        when(github.commitSha("utn", "tp-privado", "main", expected)).thenReturn(COMMIT);
        when(github.tree("utn", "tp-privado", COMMIT, expected))
                .thenReturn(new GitHubTree(List.of(new GitHubTree.Entry("README.md", false, 6L)), false));
        doAnswer(call -> {
            call.<GitHubArchiveClient.ArchiveReader>getArgument(2)
                    .read(new ByteArrayInputStream(zip("utn-tp-privado-0123456/README.md", "# Hola")));
            return null;
        }).when(archives).read(any(), eq(expected), any());
        String body = "{\"type\":\"GITHUB_REPO\",\"title\":\"Repo privado\",\"course_section_id\":\""
                + section.getId() + "\",\"external_url\":\"https://github.com/utn/tp-privado\","
                + "\"repository_token\":\"" + token + "\"}";

        String created = client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content.repository.visibility", is("PRIVATE")))
                .andExpect(jsonPath("$.content.indexing_status").doesNotExist())
                .andExpect(jsonPath("$.content.repository_token").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        verify(storage).put(eq("repositories/utn/tp-privado/" + COMMIT + "/README.md"), any(), anyString());
        UUID contentId = UUID.fromString(com.jayway.jsonpath.JsonPath.read(created, "$.content.id"));
        when(storage.read(anyString())).thenReturn(Optional.empty());
        client(STUDENT_ID, STUDENT).perform(get(repositoryPath(contentId, "file")).param("path", "README.md"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code", is("COURSE_REPOSITORY_PRIVATE_FILE_UNAVAILABLE")));
        verify(raw, never()).file(anyString(), anyString(), anyString(), anyString());

        // Refreshing it needs the token again, and stores its files again.
        client(PROFESSOR_ID, PROFESSOR).perform(post(repositoryPath(contentId, "refresh")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code", is("COURSE_REPOSITORY_TOKEN_REQUIRED")));
        client(PROFESSOR_ID, PROFESSOR).perform(post(repositoryPath(contentId, "refresh"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"repository_token\":\"" + token + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repository.visibility", is("PRIVATE")))
                .andExpect(jsonPath("$.repository.commit_sha", is(COMMIT)));
        verify(storage, org.mockito.Mockito.times(2))
                .put(eq("repositories/utn/tp-privado/" + COMMIT + "/README.md"), any(), anyString());
    }

    @Test
    void aProfessorPreviewsTheWholeTreeOfARepositoryWithoutSavingIt() throws Exception {
        when(github.repository("utn", "tp-final", null))
                .thenReturn(new GitHubRepositoryInfo("utn", "tp-final", "main", null));
        when(github.commitSha("utn", "tp-final", "main", null)).thenReturn(COMMIT);
        when(github.tree("utn", "tp-final", COMMIT, null)).thenReturn(new GitHubTree(List.of(
                new GitHubTree.Entry("src", true, null),
                new GitHubTree.Entry("src/Main.java", false, 120L),
                new GitHubTree.Entry("soluciones/tp1.java", false, 80L)), false));
        String body = "{\"external_url\":\"https://github.com/utn/tp-final\"}";

        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath() + "/repository-preview")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repository.commit_sha", is(COMMIT)))
                .andExpect(jsonPath("$.repository.visibility", is("PUBLIC")))
                .andExpect(jsonPath("$.entries", hasSize(3)))
                .andExpect(jsonPath("$.entries[0].path", is("soluciones/tp1.java")))
                .andExpect(jsonPath("$.entries[0].name", is("tp1.java")))
                .andExpect(jsonPath("$.entries[1].type", is("DIRECTORY")));

        assertThat(contentRepository.findAll()).isEmpty();
        client(STUDENT_ID, STUDENT).perform(post(contentsPath() + "/repository-preview")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void aProfessorPublishesOnlyWhatTheySelectedAndTheRestCannotBeRead() throws Exception {
        when(github.repository("utn", "tp-final", null))
                .thenReturn(new GitHubRepositoryInfo("utn", "tp-final", "main", null));
        when(github.commitSha("utn", "tp-final", "main", null)).thenReturn(COMMIT);
        when(github.tree("utn", "tp-final", COMMIT, null)).thenReturn(new GitHubTree(List.of(
                new GitHubTree.Entry("README.md", false, 6L),
                new GitHubTree.Entry("soluciones", true, null),
                new GitHubTree.Entry("soluciones/tp1.java", false, 80L)), false));
        String body = "{\"type\":\"GITHUB_REPO\",\"title\":\"TP\",\"course_section_id\":\""
                + section.getId() + "\",\"external_url\":\"https://github.com/utn/tp-final\","
                + "\"exclude_paths\":[\"soluciones\"]}";

        String created = client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content.repository.tree_truncated", is(false)))
                .andReturn().getResponse().getContentAsString();

        UUID contentId = UUID.fromString(com.jayway.jsonpath.JsonPath.read(created, "$.content.id"));
        assertThat(entryRepository.findByCourseContentIdOrderByPathAsc(contentId))
                .extracting(CourseContentRepositoryEntry::getPath).containsExactly("README.md");
        client(STUDENT_ID, STUDENT).perform(get(repositoryPath(contentId, "file")).param("path", "soluciones/tp1.java"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code", is("COURSE_REPOSITORY_PATH_NOT_FOUND")));
        verify(raw, never()).file(anyString(), anyString(), anyString(), eq("soluciones/tp1.java"));
    }

    @Test
    void aProfessorChangesWhatStudentsSeeOfAPublishedRepository() throws Exception {
        UUID contentId = publishRepository(COMMIT, List.of(
                new GitHubTree.Entry("README.md", false, 6L),
                new GitHubTree.Entry("soluciones", true, null),
                new GitHubTree.Entry("soluciones/tp1.java", false, 80L)));
        String path = repositoryPath(contentId, "selection");
        client(PROFESSOR_ID, PROFESSOR).perform(get(path))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.include_paths", hasSize(0)))
                .andExpect(jsonPath("$.exclude_paths", hasSize(0)));

        client(PROFESSOR_ID, PROFESSOR).perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put(path).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"exclude_paths\":[\"soluciones\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repository.commit_sha", is(COMMIT)));

        assertThat(entryRepository.findByCourseContentIdOrderByPathAsc(contentId))
                .extracting(CourseContentRepositoryEntry::getPath).containsExactly("README.md");
        client(PROFESSOR_ID, PROFESSOR).perform(get(path))
                .andExpect(jsonPath("$.exclude_paths[0]", is("soluciones")));
        client(STUDENT_ID, STUDENT).perform(get(path)).andExpect(status().isForbidden());
        client(STUDENT_ID, STUDENT).perform(get(repositoryPath(contentId, "file")).param("path", "soluciones/tp1.java"))
                .andExpect(status().isNotFound());
    }

    @Test
    void aSelectionThatLeavesNoFileIsRejected() throws Exception {
        when(github.repository("utn", "tp-final", null))
                .thenReturn(new GitHubRepositoryInfo("utn", "tp-final", "main", null));
        when(github.commitSha("utn", "tp-final", "main", null)).thenReturn(COMMIT);
        when(github.tree("utn", "tp-final", COMMIT, null)).thenReturn(new GitHubTree(List.of(
                new GitHubTree.Entry("README.md", false, 6L)), false));
        String body = "{\"type\":\"GITHUB_REPO\",\"title\":\"TP\",\"external_url\":"
                + "\"https://github.com/utn/tp-final\",\"include_paths\":[\"docs\"]}";

        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code", is("COURSE_REPOSITORY_SELECTION_EMPTY")));
        assertThat(contentRepository.findAll()).isEmpty();
    }

    @Test
    void aRepositoryTokenThatIsNotAGitHubTokenIsRejected() throws Exception {
        String body = "{\"type\":\"GITHUB_REPO\",\"title\":\"Repo\",\"external_url\":"
                + "\"https://github.com/utn/tp-final\",\"repository_token\":\"mi-clave\"}";

        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("COURSE_REPOSITORY_TOKEN_INVALID")));
        verify(github, never()).repository(anyString(), anyString(), any());
    }

    @Test
    void aPathOutsideTheSavedTreeIsNotFound() throws Exception {
        UUID contentId = publishRepository(COMMIT, List.of(new GitHubTree.Entry("README.md", false, 6L)));

        client(STUDENT_ID, STUDENT).perform(get(repositoryPath(contentId, "file")).param("path", "../secret"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code", is("COURSE_REPOSITORY_PATH_NOT_FOUND")));
        client(STUDENT_ID, STUDENT).perform(get(repositoryPath(contentId, "tree")).param("path", "README.md"))
                .andExpect(status().isNotFound());
        verify(raw, never()).file(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void aStudentOutsideTheCohortCannotBrowseItsRepository() throws Exception {
        UUID contentId = publishRepository(COMMIT, List.of(new GitHubTree.Entry("README.md", false, 6L)));

        client(OUTSIDER_ID, STUDENT).perform(get(repositoryPath(contentId, "tree")))
                .andExpect(status().isForbidden());
    }

    @Test
    void refreshingAFailedRepositoryOnTheSameCommitRetriesItsIndexing() throws Exception {
        UUID contentId = publishRepository(COMMIT, List.of(new GitHubTree.Entry("README.md", false, 6L)));
        int failedVersion = failIndexing(contentId);

        client(PROFESSOR_ID, PROFESSOR).perform(post(repositoryPath(contentId, "refresh")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repository.commit_sha", is(COMMIT)))
                .andExpect(jsonPath("$.indexing_status", is("PENDING")))
                .andExpect(jsonPath("$.indexing_failure_reason").doesNotExist());

        assertThat(contentRepository.findById(contentId).orElseThrow().getMaterialVersion())
                .isEqualTo(failedVersion + 1);
    }

    @Test
    void savingTheSameSelectionOfAFailedRepositoryRetriesItsIndexing() throws Exception {
        UUID contentId = publishRepository(COMMIT, List.of(new GitHubTree.Entry("README.md", false, 6L)));
        int failedVersion = failIndexing(contentId);

        client(PROFESSOR_ID, PROFESSOR).perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put(repositoryPath(contentId, "selection")).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.indexing_status", is("PENDING")))
                .andExpect(jsonPath("$.indexing_failure_reason").doesNotExist());

        assertThat(contentRepository.findById(contentId).orElseThrow().getMaterialVersion())
                .isEqualTo(failedVersion + 1);
    }

    @Test
    void refreshingAnIndexedRepositoryOnTheSameCommitChangesNothing() throws Exception {
        UUID contentId = publishRepository(COMMIT, List.of(new GitHubTree.Entry("README.md", false, 6L)));
        CourseContent indexed = contentRepository.findById(contentId).orElseThrow();
        indexed.markIndexed();
        int version = contentRepository.saveAndFlush(indexed).getMaterialVersion();

        client(PROFESSOR_ID, PROFESSOR).perform(post(repositoryPath(contentId, "refresh")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.indexing_status", is("INDEXED")));

        assertThat(contentRepository.findById(contentId).orElseThrow().getMaterialVersion()).isEqualTo(version);
    }

    @Test
    void aProfessorRefreshesARepositoryToTheNewCommitOfItsRef() throws Exception {
        UUID contentId = publishRepository(COMMIT, List.of(new GitHubTree.Entry("OLD.md", false, 1L)));
        String newCommit = "fedcba9876543210fedcba9876543210fedcba98";
        when(github.commitSha("utn", "tp-final", "main", null)).thenReturn(newCommit);
        when(github.tree("utn", "tp-final", newCommit, null)).thenReturn(new GitHubTree(List.of(
                new GitHubTree.Entry("NEW.md", false, 1L)), false));

        client(READ_ONLY_ID, PROFESSOR).perform(post(repositoryPath(contentId, "refresh")))
                .andExpect(status().isForbidden());
        // legacyRoles lets STUDENT through for student TAs; the cohort write check is what stops this student.
        client(STUDENT_ID, STUDENT).perform(post(repositoryPath(contentId, "refresh")))
                .andExpect(status().isForbidden());
        client(PROFESSOR_ID, PROFESSOR).perform(post(repositoryPath(contentId, "refresh")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repository.commit_sha", is(newCommit)))
                .andExpect(jsonPath("$.external_url", is("https://github.com/utn/tp-final/tree/" + newCommit)));
        client(PROFESSOR_ID, PROFESSOR).perform(post(repositoryPath(contentId, "refresh")))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code", is("COURSE_REPOSITORY_REFRESH_TOO_SOON")))
                .andExpect(jsonPath("$.params.retry_after_seconds", notNullValue()));

        contentRepository.flush();
        assertThat(entryRepository.findByCourseContentIdOrderByPathAsc(contentId))
                .extracting(CourseContentRepositoryEntry::getPath).containsExactly("NEW.md");
        verify(storage).deletePrefix("repositories/utn/tp-final/" + COMMIT + "/");
    }

    @Test
    void aRepositoryThatIsNotPublicIsRejectedWithItsCodeAndNothingIsSaved() throws Exception {
        when(github.repository(anyString(), anyString(), isNull()))
                .thenThrow(new GitHubRepositoryException(GitHubRepositoryException.Reason.NOT_FOUND));

        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(REPO_BODY))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code", is("COURSE_REPOSITORY_NOT_FOUND")));

        assertThat(contentRepository.count()).isZero();
    }

    @Test
    void aSpentGitHubQuotaAnswers503WithWhenToRetry() throws Exception {
        when(github.repository(anyString(), anyString(), isNull())).thenThrow(new GitHubRepositoryException(
                GitHubRepositoryException.Reason.RATE_LIMITED, 120L, null));

        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(REPO_BODY))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code", is("COURSE_GITHUB_RATE_LIMITED")))
                .andExpect(jsonPath("$.params.retry_after_seconds", is(120)));
    }

    @Test
    void aUrlThatIsNotAGithubRepositoryIsRejectedWithoutCallingGitHub() throws Exception {
        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"GITHUB_REPO\",\"title\":\"Repo\","
                                + "\"external_url\":\"https://gitlab.com/utn/tp-final\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("COURSE_REPOSITORY_URL_INVALID")));

        verify(github, never()).repository(anyString(), anyString(), isNull());
    }

    @Test
    void aReadOnlyProfessorCannotPublishAFileALinkOrAVideo() throws Exception {
        for (String body : new String[] {PDF_BODY, LINK_BODY,
                "{\"type\":\"VIDEO_EXTERNAL\",\"title\":\"V\",\"external_url\":\"https://youtu.be/a\"}"}) {
            client(READ_ONLY_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isForbidden());
        }

        assertThat(contentRepository.count()).isZero();
        verify(storage, never()).presignUpload(anyString(), anyString(), anyLong(), any());
    }

    @Test
    void aStudentCannotPublish() throws Exception {
        client(STUDENT_ID, STUDENT).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(LINK_BODY))
                .andExpect(status().isForbidden());

        assertThat(contentRepository.count()).isZero();
    }

    @Test
    void anAnonymousCallerIsRejected() throws Exception {
        MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build()
                .perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON).content(LINK_BODY))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aFileOverTwentyMegabytesIsRejectedAndNothingIsStored() throws Exception {
        String body = "{\"type\":\"FILE\",\"title\":\"Grande\",\"file_name\":\"grande.pdf\","
                + "\"content_type\":\"application/pdf\",\"size\":" + (20L * 1024 * 1024 + 1) + "}";

        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        assertThat(contentRepository.count()).isZero();
        verify(storage, never()).presignUpload(anyString(), anyString(), anyLong(), any());
    }

    @Test
    void aFileOfExactlyTwentyMegabytesIsAccepted() throws Exception {
        String body = "{\"type\":\"FILE\",\"title\":\"Justo\",\"file_name\":\"justo.pdf\","
                + "\"content_type\":\"application/pdf\",\"size\":" + (20L * 1024 * 1024) + "}";

        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());
    }

    @Test
    void aTypeOrExtensionThatIsNotAllowedIsRejected() throws Exception {
        String[] bodies = {
                "{\"type\":\"FILE\",\"title\":\"V\",\"file_name\":\"virus.exe\","
                        + "\"content_type\":\"application/x-msdownload\",\"size\":10}",
                "{\"type\":\"FILE\",\"title\":\"P\",\"file_name\":\"informe.exe\","
                        + "\"content_type\":\"application/pdf\",\"size\":10}",
                "{\"type\":\"FILE\",\"title\":\"Sin tipo\",\"file_name\":\"a.pdf\",\"size\":10}",
                "{\"type\":\"FILE\",\"title\":\"Sin tamano\",\"file_name\":\"a.pdf\","
                        + "\"content_type\":\"application/pdf\"}"};
        for (String body : bodies) {
            client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }

        assertThat(contentRepository.count()).isZero();
    }

    @Test
    void aLinkWithAnInvalidUrlOrWithoutTitleOrTypeIsRejected() throws Exception {
        String[] bodies = {
                "{\"type\":\"LINK\",\"title\":\"X\",\"external_url\":\"javascript:alert(1)\"}",
                "{\"type\":\"LINK\",\"title\":\"X\",\"external_url\":\"ftp://example.com/a\"}",
                "{\"type\":\"LINK\",\"title\":\"X\"}",
                "{\"type\":\"LINK\",\"title\":\"  \",\"external_url\":\"https://example.com\"}",
                "{\"title\":\"X\",\"external_url\":\"https://example.com\"}"};
        for (String body : bodies) {
            client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }

        assertThat(contentRepository.count()).isZero();
    }

    @Test
    void aSectionOfAnotherCohortIsNotFound() throws Exception {
        CourseCohort other = cohortRepository.save(new CourseCohort(cohort.getCourseBase(),
                LocalDate.of(2026, 8, 1), LocalDate.of(2026, 12, 1)));
        CourseSection foreign = sectionRepository.saveAndFlush(newSection(other, true));
        String body = "{\"type\":\"LINK\",\"title\":\"X\",\"course_section_id\":\"" + foreign.getId()
                + "\",\"external_url\":\"https://example.com\"}";

        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().is4xxClientError());

        assertThat(contentRepository.count()).isZero();
    }

    // ---------------------------------------------------------------- confirming and listing

    @Test
    void confirmingAVerifiedUploadMakesItReadyAndListedForStudents() throws Exception {
        CourseContent file = persistFile(null, false);
        when(storage.head(file.getObjectKey())).thenReturn(Optional.of(new StoredObject(1000, "application/pdf")));
        when(storage.sha256(file.getObjectKey())).thenReturn("e".repeat(64));

        client(PROFESSOR_ID, PROFESSOR).perform(post(confirmPath(file)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("READY")))
                .andExpect(jsonPath("$.indexing_status", is("PENDING")))
                .andExpect(jsonPath("$.file_name", is("informe.pdf")));

        client(STUDENT_ID, STUDENT).perform(get(contentsPath()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id", is(file.getId().toString())));
    }

    @Test
    void aProfessorReplacesALinkImmediately() throws Exception {
        CourseContent link = persistLink(null, CourseContentType.LINK);
        String body = "{\"external_url\":\"https://example.com/nueva-url\",\"title\":\"Nuevo Titulo\"}";

        client(PROFESSOR_ID, PROFESSOR).perform(post(replacePath(link))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.id", is(link.getId().toString())))
                .andExpect(jsonPath("$.content.external_url", is("https://example.com/nueva-url")))
                .andExpect(jsonPath("$.content.title", is("Nuevo Titulo")))
                .andExpect(jsonPath("$.upload").doesNotExist());
    }

    @Test
    void aProfessorReplacesAFileReceivingSignedUpload() throws Exception {
        CourseContent file = persistFile(null, true);
        when(storage.presignUpload(anyString(), anyString(), anyLong(), any()))
                .thenReturn(new PresignedUpload("https://storage.local/upload-slot", "k", Instant.now().plusSeconds(300)));
        String body = "{\"file_name\":\"nuevo.pdf\",\"content_type\":\"application/pdf\",\"size\":2048,\"title\":\"PDF V2\"}";

        client(PROFESSOR_ID, PROFESSOR).perform(post(replacePath(file))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.id", is(file.getId().toString())))
                .andExpect(jsonPath("$.content.status", is("READY")))
                .andExpect(jsonPath("$.upload.upload_url", is("https://storage.local/upload-slot")));
    }

    @Test
    void theCohortListHoldsFilesLinksAndVideosButNotPendingUploadsNorSectionContent() throws Exception {
        persistFile(null, true);
        persistLink(null, CourseContentType.LINK);
        persistLink(null, CourseContentType.VIDEO_EXTERNAL);
        persistFile(null, false);
        persistLink(section, CourseContentType.LINK);

        client(PROFESSOR_ID, PROFESSOR).perform(get(contentsPath()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)));
    }

    @Test
    void theSectionListHoldsOnlyTheContentOfThatSection() throws Exception {
        persistLink(null, CourseContentType.LINK);
        CourseContent inSection = persistLink(section, CourseContentType.VIDEO_EXTERNAL);

        client(STUDENT_ID, STUDENT).perform(get(contentsPath()).param("course_section_id",
                        section.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id", is(inSection.getId().toString())))
                .andExpect(jsonPath("$[0].course_section_id", is(section.getId().toString())));
    }

    @Test
    void listingWithAllSectionsReturnsAllMaterialsAcrossSections() throws Exception {
        persistFile(null, true);
        persistLink(section, CourseContentType.LINK);

        client(PROFESSOR_ID, PROFESSOR).perform(get(contentsPath()).param("all_sections", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void studentCannotListContentAcrossAllSections() throws Exception {
        persistFile(null, true);

        client(STUDENT_ID, STUDENT).perform(get(contentsPath()).param("all_sections", "true"))
                .andExpect(status().isForbidden());
    }

    @Test
    void publishingContentWithSourceContentIdReusesFileWithoutStoragePresign() throws Exception {
        CourseContent source = persistFile(null, true);
        String body = "{\"type\":\"FILE\",\"title\":\"Reused\",\"source_content_id\":\""
                + source.getId() + "\"}";

        client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content.status", is("READY")))
                .andExpect(jsonPath("$.content.file_name", is("informe.pdf")))
                .andExpect(jsonPath("$.upload", nullValue()));
    }

    @Test
    void aStudentOutsideTheCohortCannotListItsContent() throws Exception {
        persistLink(null, CourseContentType.LINK);

        client(OUTSIDER_ID, STUDENT).perform(get(contentsPath())).andExpect(status().isForbidden());
    }

    @Test
    void aGestorAProfessorAndAStudentKeepListingTheContent() throws Exception {
        persistLink(null, CourseContentType.LINK);

        List<MockMvc> readers = List.of(
                client(GESTOR_ID, "GESTOR"),
                client(PROFESSOR_ID, PROFESSOR),
                client(STUDENT_ID, STUDENT));
        for (MockMvc reader : readers) {
            reader.perform(get(contentsPath()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(1)));
        }
    }

    @Test
    void aPersonWithoutAnyRoleCannotListTheContent() throws Exception {
        persistLink(null, CourseContentType.LINK);

        MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", OUTSIDER_ID.toString()))
                .build()
                .perform(get(contentsPath()))
                .andExpect(status().isForbidden());
    }

    @Test
    void aServiceWithTheContentsScopeListsTheCohortContent() throws Exception {
        persistFile(null, true);
        persistLink(null, CourseContentType.LINK);

        service("MS,course.contents.read").perform(get(contentsPath()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].id", notNullValue()));
    }

    @Test
    void aServiceWithTheContentsScopeListsTheContentOfASection() throws Exception {
        CourseSection section = persistSection(true);
        persistLink(section, CourseContentType.LINK);

        service("MS,course.contents.read").perform(get(contentsPath())
                        .param("course_section_id", section.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void anAdminKeepsListingTheCohortContent() throws Exception {
        persistLink(null, CourseContentType.LINK);

        client(ADMIN_ID, "ADMIN").perform(get(contentsPath()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void aServiceWithTheContentsScopeListsEverySectionWhenAskedFor() throws Exception {
        CourseSection hidden = persistSection(false);
        persistLink(null, CourseContentType.LINK);
        persistLink(section, CourseContentType.LINK);
        persistLink(hidden, CourseContentType.LINK);

        service("MS,course.contents.read").perform(get(contentsPath()).param("all_sections", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)));
    }

    @Test
    void aServiceReadsTheContentOfAHiddenOrLockedSection() throws Exception {
        CourseSection hidden = persistSection(false);
        persistLink(hidden, CourseContentType.LINK);
        MockMvc reader = service("MS,course.contents.read");

        // Approved contract point: the service read bypasses section visibility, as sections listForService does.
        reader.perform(get(contentsPath()).param("course_section_id", hidden.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
        client(STUDENT_ID, STUDENT).perform(get(contentsPath()).param("course_section_id", hidden.getId().toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void aServiceCannotListASectionOfAnotherCohort() throws Exception {
        CourseCohort other = cohortRepository.save(new CourseCohort(cohort.getCourseBase(),
                LocalDate.of(2026, 8, 1), LocalDate.of(2026, 12, 1)));
        CourseSection foreign = sectionRepository.saveAndFlush(newSection(other, true));

        service("MS,course.contents.read").perform(get(contentsPath())
                        .param("course_section_id", foreign.getId().toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void aServiceCannotListAnUnknownOrInactiveCohort() throws Exception {
        MockMvc reader = service("MS,course.contents.read");

        reader.perform(get("/api/course/course-cohorts/" + UUID.randomUUID() + "/contents"))
                .andExpect(status().isNotFound());

        cohort.setActive(false);
        cohortRepository.saveAndFlush(cohort);
        reader.perform(get(contentsPath())).andExpect(status().isNotFound());
    }

    @Test
    void theContentsScopeWithoutTheServiceRoleIsNotEnough() throws Exception {
        persistLink(null, CourseContentType.LINK);

        // Without the MS role the principal is not authenticated as a service at all.
        service("course.contents.read").perform(get(contentsPath()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aServiceOfAnotherOrganizationCannotListTheCohortContent() throws Exception {
        persistLink(null, CourseContentType.LINK);

        service("MS,course.contents.read", UUID.randomUUID()).perform(get(contentsPath()))
                .andExpect(status().isNotFound());
    }

    @Test
    void onlyAServiceWithTheContentsScopeGetsThrough() throws Exception {
        persistLink(null, CourseContentType.LINK);

        // authz-starter 0.2.0 also checks the token scopes against serviceScopes (403 when one is missing); the method
        // @PreAuthorize is what decides which services pass here.
        service("MS,course.contents.read").perform(get(contentsPath())).andExpect(status().isOk());
        service("MS,course.sections.read").perform(get(contentsPath())).andExpect(status().isForbidden());
    }

    @Test
    void aServiceWithoutTheContentsScopeCannotListTheCohortContent() throws Exception {
        persistLink(null, CourseContentType.LINK);

        service("MS,course.activities.read").perform(get(contentsPath()))
                .andExpect(status().isForbidden());
        service("MS").perform(get(contentsPath()))
                .andExpect(status().isForbidden());
    }

    @Test
    void theContentsScopeDoesNotOpenPublishingDownloadConfirmOrDelete() throws Exception {
        CourseContent file = persistFile(null, true);
        CourseContent link = persistLink(null, CourseContentType.LINK);
        MockMvc serviceClient = service("MS,course.contents.read");

        serviceClient.perform(post(contentsPath()).contentType(MediaType.APPLICATION_JSON).content(LINK_BODY))
                .andExpect(status().isForbidden());
        serviceClient.perform(get(downloadPath(file))).andExpect(status().isForbidden());
        serviceClient.perform(post(confirmPath(file))).andExpect(status().isForbidden());
        serviceClient.perform(delete(contentPath(link))).andExpect(status().isForbidden());

        assertThat(contentRepository.findById(file.getId())).isPresent();
        assertThat(contentRepository.findById(link.getId())).isPresent();
    }

    @Test
    void aStudentCannotSeeTheContentOfAHiddenSectionButItsStaffCan() throws Exception {
        CourseSection hidden = persistSection(false);
        persistLink(hidden, CourseContentType.LINK);

        client(STUDENT_ID, STUDENT).perform(get(contentsPath()).param("course_section_id",
                hidden.getId().toString())).andExpect(status().isNotFound());
        client(PROFESSOR_ID, PROFESSOR).perform(get(contentsPath()).param("course_section_id",
                        hidden.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void teachingStaffReceivesIndexingFailureDetailInContentsList() throws Exception {
        UUID contentId = publishRepository(COMMIT, List.of(new GitHubTree.Entry("README.md", false, 6L)));
        CourseContent content = contentRepository.findById(contentId).orElseThrow();
        content.markIndexingFailed("HASH_MISMATCH", "DECLARED_HASH_DIFFERS", "Vuelve a subir");
        contentRepository.saveAndFlush(content);

        client(PROFESSOR_ID, PROFESSOR).perform(get(contentsPath()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].indexing_status", is("FAILED")))
                .andExpect(jsonPath("$[0].indexing_failure_reason", is("HASH_MISMATCH")))
                .andExpect(jsonPath("$[0].indexing_failure_sub_reason", is("DECLARED_HASH_DIFFERS")))
                .andExpect(jsonPath("$[0].indexing_failure_hint", is("Vuelve a subir")));
    }

    @Test
    void studentsDoNotReceiveIndexingFailureDetailInContentsList() throws Exception {
        UUID contentId = publishRepository(COMMIT, List.of(new GitHubTree.Entry("README.md", false, 6L)));
        CourseContent content = contentRepository.findById(contentId).orElseThrow();
        content.markIndexingFailed("HASH_MISMATCH", "DECLARED_HASH_DIFFERS", "Vuelve a subir");
        contentRepository.saveAndFlush(content);

        client(STUDENT_ID, STUDENT).perform(get(contentsPath()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].indexing_status", is("FAILED")))
                .andExpect(jsonPath("$[0].indexing_failure_reason", is("HASH_MISMATCH")))
                .andExpect(jsonPath("$[0].indexing_failure_sub_reason").doesNotExist())
                .andExpect(jsonPath("$[0].indexing_failure_hint").doesNotExist());
    }

    @Test
    void aReadOnlyProfessorCanReadButNotConfirm() throws Exception {
        CourseContent file = persistFile(null, true);
        persistLink(null, CourseContentType.LINK);

        client(READ_ONLY_ID, PROFESSOR).perform(get(contentsPath()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
        client(READ_ONLY_ID, PROFESSOR).perform(post(confirmPath(file))).andExpect(status().isForbidden());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void confirmingAnObjectThatDoesNotMatchRemovesTheRecordAndTheObject() throws Exception {
        try {
            CourseContent file = persistFile(null, false);
            when(storage.head(file.getObjectKey())).thenReturn(Optional.of(new StoredObject(5, "application/pdf")));

            client(PROFESSOR_ID, PROFESSOR).perform(post(confirmPath(file))).andExpect(status().isBadRequest());

            verify(storage).deleteQuietly(file.getObjectKey());
            assertThat(contentRepository.findById(file.getId())).isEmpty();
        } finally {
            // Without a test transaction the rows are committed; later classes share the database.
            removeEverything();
        }
    }

    @Test
    void confirmingAFileThatWasNeverUploadedIsRejectedAndKept() throws Exception {
        CourseContent file = persistFile(null, false);
        when(storage.head(file.getObjectKey())).thenReturn(Optional.empty());

        client(PROFESSOR_ID, PROFESSOR).perform(post(confirmPath(file))).andExpect(status().isBadRequest());

        assertThat(contentRepository.findById(file.getId())).isPresent();
    }

    // ---------------------------------------------------------------- reading a file

    @Test
    void anEnrolledStudentGetsAnInlineLinkOfAReadyFile() throws Exception {
        CourseContent file = persistFile(null, true);
        when(storage.presignDownload(eq(file.getObjectKey()), eq("informe.pdf"), eq(true), any(Duration.class)))
                .thenReturn("https://s3.example.com/read");

        client(STUDENT_ID, STUDENT).perform(get(downloadPath(file)).param("disposition", "inline"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url", is("https://s3.example.com/read")))
                .andExpect(jsonPath("$.expires_at", notNullValue()));
    }

    @Test
    void downloadDefaultsToAttachment() throws Exception {
        CourseContent file = persistFile(null, true);
        when(storage.presignDownload(anyString(), anyString(), anyBoolean(), any(Duration.class)))
                .thenReturn("https://s3.example.com/read");

        client(STUDENT_ID, STUDENT).perform(get(downloadPath(file))).andExpect(status().isOk());

        verify(storage).presignDownload(eq(file.getObjectKey()), eq("informe.pdf"), eq(false), any(Duration.class));
    }

    @Test
    void aLinkHasNoFileToDownloadAndAPendingFileCannotBeRead() throws Exception {
        CourseContent link = persistLink(null, CourseContentType.LINK);
        CourseContent pending = persistFile(null, false);

        client(STUDENT_ID, STUDENT).perform(get(downloadPath(link))).andExpect(status().isBadRequest());
        client(STUDENT_ID, STUDENT).perform(get(downloadPath(pending))).andExpect(status().isNotFound());
        client(STUDENT_ID, STUDENT).perform(get(downloadPath(pending)).param("disposition", "evil"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aStudentOfAnotherCohortCannotReadTheFile() throws Exception {
        CourseContent file = persistFile(null, true);

        client(OUTSIDER_ID, STUDENT).perform(get(downloadPath(file))).andExpect(status().isForbidden());

        verify(storage, never()).presignDownload(anyString(), anyString(), anyBoolean(), any());
    }

    @Test
    void aStudentCannotReadAFileOfAHiddenSection() throws Exception {
        CourseSection hidden = persistSection(false);
        CourseContent file = persistFile(hidden, true);

        client(STUDENT_ID, STUDENT).perform(get(downloadPath(file))).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- deleting

    @Test
    void aProfessorDeletesAFileFromTheStorageAndTheDatabase() throws Exception {
        CourseContent file = persistFile(null, true);

        client(PROFESSOR_ID, PROFESSOR).perform(delete(contentPath(file))).andExpect(status().isNoContent());

        assertThat(contentRepository.findById(file.getId())).isEmpty();
        // The object goes only once the row is gone for good.
        verify(storage, never()).deleteQuietly(anyString());
        runAfterCommitCallbacks();
        verify(storage).deleteQuietly(file.getObjectKey());
    }

    @Test
    void aProfessorDeletesALinkWithoutTouchingTheStorage() throws Exception {
        CourseContent link = persistLink(null, CourseContentType.LINK);

        client(PROFESSOR_ID, PROFESSOR).perform(delete(contentPath(link))).andExpect(status().isNoContent());

        runAfterCommitCallbacks();
        verify(storage, never()).delete(anyString());
        verify(storage, never()).deleteQuietly(anyString());
        assertThat(contentRepository.findById(link.getId())).isEmpty();
    }

    @Test
    void theStoredFileIsKeptWhenTheDeleteDoesNotCommit() throws Exception {
        CourseContent file = persistFile(null, true);

        client(PROFESSOR_ID, PROFESSOR).perform(delete(contentPath(file))).andExpect(status().isNoContent());

        // No commit ran (the test transaction rolls back): a rolled back delete leaves the object
        // in place, so the row that comes back still points to its file.
        verify(storage, never()).delete(anyString());
        verify(storage, never()).deleteQuietly(anyString());
    }

    /**
     * The test transaction never commits, so the work the service left for after the commit is
     * run here, as the commit would.
     */
    private static void runAfterCommitCallbacks() {
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
    }

    @Test
    void aStudentAndAReadOnlyProfessorCannotDelete() throws Exception {
        CourseContent file = persistFile(null, true);

        client(STUDENT_ID, STUDENT).perform(delete(contentPath(file))).andExpect(status().isForbidden());
        client(READ_ONLY_ID, PROFESSOR).perform(delete(contentPath(file))).andExpect(status().isForbidden());

        verify(storage, never()).delete(anyString());
    }

    @Test
    void anUnknownContentIsNotFound() throws Exception {
        client(PROFESSOR_ID, PROFESSOR).perform(get("/api/course/course-contents/" + UUID.randomUUID()
                + "/download-url")).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- reading and editing one content

    @Test
    void aContentIsReadWithItsRevisionAsETag() throws Exception {
        CourseContent link = persistLink(null, CourseContentType.LINK);

        client(PROFESSOR_ID, PROFESSOR).perform(get(contentPath(link)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(link.getId().toString())))
                .andExpect(jsonPath("$.title", is("Material")))
                .andExpect(jsonPath("$.description").doesNotExist())
                .andExpect(jsonPath("$.row_version", is((int) link.getRowVersion())))
                .andExpect(header().string("ETag", "\"" + link.getRowVersion() + "\""));
        client(STUDENT_ID, STUDENT).perform(get(contentPath(link))).andExpect(status().isOk());
    }

    @Test
    void whoIsOutsideTheCohortCannotReadAContentAndAnUnverifiedFileIsNotFound() throws Exception {
        CourseContent link = persistLink(null, CourseContentType.LINK);
        CourseContent pending = persistFile(null, false);

        client(OUTSIDER_ID, STUDENT).perform(get(contentPath(link))).andExpect(status().isForbidden());
        client(PROFESSOR_ID, PROFESSOR).perform(get(contentPath(pending))).andExpect(status().isNotFound());
        client(PROFESSOR_ID, PROFESSOR).perform(get("/api/course/course-contents/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void aProfessorRenamesAFileWithoutTouchingItsObjectOrTellingTheTutor() throws Exception {
        CourseContent file = persistFile(null, true);
        String key = file.getObjectKey();
        String body = "{\"title\":\"Informe corregido\",\"description\":\"Leer antes de la clase 3\"}";

        client(PROFESSOR_ID, PROFESSOR).perform(patch(contentPath(file))
                        .header("If-Match", "\"" + file.getRowVersion() + "\"")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(file.getId().toString())))
                .andExpect(jsonPath("$.title", is("Informe corregido")))
                .andExpect(jsonPath("$.description", is("Leer antes de la clase 3")))
                .andExpect(jsonPath("$.file_name", is("informe.pdf")))
                .andExpect(jsonPath("$.status", is("READY")));

        contentRepository.flush();
        CourseContent stored = contentRepository.findById(file.getId()).orElseThrow();
        assertThat(stored.getTitle()).isEqualTo("Informe corregido");
        assertThat(stored.getObjectKey()).isEqualTo(key);
        assertThat(stored.getMaterialVersion()).isEqualTo(1);
        verify(storage, never()).delete(anyString());
        verify(storage, never()).copy(anyString(), anyString());
        client(STUDENT_ID, STUDENT).perform(get(contentsPath()))
                .andExpect(jsonPath("$[0].title", is("Informe corregido")))
                .andExpect(jsonPath("$[0].description", is("Leer antes de la clase 3")));
    }

    @Test
    void editingNeedsTheRevisionAndAStaleOneFailsItsPrecondition() throws Exception {
        CourseContent link = persistLink(null, CourseContentType.LINK);
        String body = "{\"title\":\"Otro\"}";

        client(PROFESSOR_ID, PROFESSOR).perform(patch(contentPath(link))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionRequired());
        client(PROFESSOR_ID, PROFESSOR).perform(patch(contentPath(link)).header("If-Match", "*")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        client(PROFESSOR_ID, PROFESSOR).perform(patch(contentPath(link))
                        .header("If-Match", "\"999\"")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isPreconditionFailed());

        contentRepository.flush();
        assertThat(contentRepository.findById(link.getId()).orElseThrow().getTitle()).isEqualTo("Otro");
    }

    @Test
    void editingRejectsAnEmptyBodyAndInvalidValues() throws Exception {
        CourseContent link = persistLink(null, CourseContentType.LINK);
        String revision = "\"" + link.getRowVersion() + "\"";

        for (String body : List.of("{}", "{\"title\":\"  \"}", "{\"title\":\"" + "x".repeat(201) + "\"}",
                "{\"description\":\"" + "x".repeat(2001) + "\"}")) {
            client(PROFESSOR_ID, PROFESSOR).perform(patch(contentPath(link)).header("If-Match", revision)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void aStudentAndAReadOnlyProfessorCannotEdit() throws Exception {
        CourseContent link = persistLink(null, CourseContentType.LINK);
        String revision = "\"" + link.getRowVersion() + "\"";
        String body = "{\"title\":\"Otro\"}";

        client(STUDENT_ID, STUDENT).perform(patch(contentPath(link)).header("If-Match", revision)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        client(READ_ONLY_ID, PROFESSOR).perform(patch(contentPath(link)).header("If-Match", revision)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        client(PROFESSOR_ID, PROFESSOR).perform(patch("/api/course/course-contents/" + UUID.randomUUID())
                .header("If-Match", revision)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
    }

    @Test
    void anArchivedCohortCannotBeEdited() throws Exception {
        CourseContent link = persistLink(null, CourseContentType.LINK);
        cohort.setStatus(CohortStatus.ARCHIVED);
        cohortRepository.saveAndFlush(cohort);

        client(PROFESSOR_ID, PROFESSOR).perform(patch(contentPath(link))
                        .header("If-Match", "\"" + link.getRowVersion() + "\"")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Otro\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void everyEditAdvancesTheRevisionSoTheSecondTabReloads() throws Exception {
        try {
            CourseContent link = persistLink(null, CourseContentType.LINK);
            String first = "\"" + link.getRowVersion() + "\"";

            String second = client(PROFESSOR_ID, PROFESSOR).perform(patch(contentPath(link)).header("If-Match", first)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Primera\"}"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getHeader("ETag");

            assertThat(second).isNotNull().isNotEqualTo(first);
            // The other tab still holds the first revision: it must reload before saving again.
            client(PROFESSOR_ID, PROFESSOR).perform(patch(contentPath(link)).header("If-Match", first)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Segunda\"}"))
                    .andExpect(status().isPreconditionFailed());
            client(PROFESSOR_ID, PROFESSOR).perform(patch(contentPath(link)).header("If-Match", second)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Segunda\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.title", is("Segunda")));
        } finally {
            removeEverything();
        }
    }

    // ---------------------------------------------------------------- helpers

    private MockMvc client(UUID userId, String role) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "user")
                        .header("X-User-Id", userId.toString())
                        .header("X-User-Roles", role))
                .build();
    }

    private MockMvc service(String scopes) {
        return service(scopes, TestOrganization.ID);
    }

    private MockMvc service(String scopes, UUID organizationId) {
        return MockMvcBuilders.webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .defaultRequest(get("/")
                        .header("X-Principal-Type", "service")
                        .header("X-Organization-Id", organizationId.toString())
                        .param("organization_id", organizationId.toString())
                        .header("X-Service-Id", "roadmap-service")
                        .header("X-Service-Scopes", scopes))
                .build();
    }

    private void assign(UUID professorId, CohortProfessorRole role) {
        professorRepository.save(CourseCohortProfessor.builder().courseCohort(cohort)
                .professorId(professorId).role(role).active(true).build());
    }

    private CourseSection newSection(CourseCohort owner, boolean visible) {
        CourseSection created = new CourseSection(owner, "Section", "d", 0);
        created.markCreatedBy(PROFESSOR_ID);
        created.setVisible(visible);
        return created;
    }

    private void removeEverything() {
        contentRepository.deleteAll();
        sectionRepository.deleteAll();
        enrollmentRepository.deleteAll();
        professorRepository.deleteAll();
        cohortRepository.deleteAll();
        baseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    private CourseSection persistSection(boolean visible) {
        return sectionRepository.saveAndFlush(newSection(cohort, visible));
    }

    private CourseContent persistFile(CourseSection inSection, boolean ready) {
        CourseContent file = CourseContent.pendingFile(cohort, inSection, "Informe",
                new StoredFileInfo("cohorts/" + cohort.getId() + "/" + UUID.randomUUID() + ".pdf",
                        "informe.pdf", "application/pdf", 1000), PROFESSOR_ID);
        if (ready) {
            file.markReady(PROFESSOR_ID);
        }
        return contentRepository.saveAndFlush(file);
    }

    private CourseContent persistLink(CourseSection inSection, CourseContentType type) {
        return contentRepository.saveAndFlush(CourseContent.external(cohort, inSection, "Material",
                new ExternalLink(type, "https://example.com/" + UUID.randomUUID()), PROFESSOR_ID));
    }

    // Publishes utn/tp-final on main, pinned to the commit, with that tree.
    private UUID publishRepository(String commit, List<GitHubTree.Entry> tree) throws Exception {
        when(github.repository("utn", "tp-final", null))
                .thenReturn(new GitHubRepositoryInfo("utn", "tp-final", "main", null));
        when(github.commitSha("utn", "tp-final", "main", null)).thenReturn(commit);
        when(github.tree("utn", "tp-final", commit, null)).thenReturn(new GitHubTree(tree, false));
        String created = client(PROFESSOR_ID, PROFESSOR).perform(post(contentsPath())
                        .contentType(MediaType.APPLICATION_JSON).content(REPO_BODY))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(com.jayway.jsonpath.JsonPath.read(created, "$.content.id"));
    }

    // Records that llm-service gave up on the announced version and returns that version.
    private int failIndexing(UUID contentId) {
        CourseContent content = contentRepository.findById(contentId).orElseThrow();
        content.markIndexingFailed("EMBEDDING_UNAVAILABLE");
        return contentRepository.saveAndFlush(content).getMaterialVersion();
    }

    private static String repositoryPath(UUID contentId, String action) {
        return "/api/course/course-contents/" + contentId + "/repository/" + action;
    }

    private String contentsPath() {
        return "/api/course/course-cohorts/" + cohort.getId() + "/contents";
    }

    private String contentPath(CourseContent content) {
        return "/api/course/course-contents/" + content.getId();
    }

    private String confirmPath(CourseContent content) {
        return contentPath(content) + "/confirm";
    }

    private String replacePath(CourseContent content) {
        return contentPath(content) + "/replace";
    }

    private String downloadPath(CourseContent content) {
        return contentPath(content) + "/download-url";
    }

    private static byte[] zip(String name, String text) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            out.putNextEntry(new ZipEntry(name));
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        return bytes.toByteArray();
    }
}
