package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ActivityType;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentType;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.ExternalLink;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.entities.RestrictionConditionType;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOnUnmet;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOperator;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import ar.edu.utn.frc.tup.p4.services.content.CourseMaterialEvents;
import ar.edu.utn.frc.tup.p4.services.content.InteractiveHtmlPermission;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.doThrow;

@ExtendWith(MockitoExtension.class)
class CourseCohortContentClonerTest {

    @Mock
    private CourseSectionRepository sectionRepository;

    @Mock
    private CourseActivityRepository activityRepository;

    @Mock
    private ContentRestrictionSetRepository restrictionSetRepository;

    @Mock
    private CourseContentRepository contentRepository;

    @Mock
    private ObjectStorageService storage;

    @Mock
    private CourseMaterialEvents materialEvents;

    @Mock
    private InteractiveHtmlPermission interactiveHtmlPermission;

    private CourseCohortContentCloner cloner;

    private final UUID originCohortId = UUID.randomUUID();
    private final UUID targetCohortId = UUID.randomUUID();
    private final UUID actingUserId = UUID.randomUUID();
    private CourseCohort originCohort;
    private CourseCohort targetCohort;

    @BeforeEach
    void setUp() {
        cloner = new CourseCohortContentCloner(sectionRepository, activityRepository,
                restrictionSetRepository, contentRepository, storage, materialEvents, interactiveHtmlPermission);

        originCohort = new CourseCohort();
        originCohort.setId(originCohortId);

        targetCohort = new CourseCohort();
        targetCohort.setId(targetCohortId);
    }

    @Test
    void cloneContentReturnsImmediatelyWhenInheritSectionsIsFalse() {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto();
        request.setInheritSections(false);

        cloner.cloneContent(originCohort, targetCohort, request, actingUserId);

        verify(sectionRepository, never()).findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(any());
    }

    @Test
    void cloneContentClonesSectionsHierarchicallyWithActivitiesAndRestrictions() {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto();
        request.setInheritSections(true);
        request.setInheritRestrictions(true);

        CourseSection parentSection = new CourseSection(originCohort, "Parent Section", "Parent Desc", 1);
        parentSection.setId(UUID.randomUUID());
        parentSection.setSettings(Map.of("color", "blue"));

        CourseSection childSection = new CourseSection(originCohort, "Child Section", "Child Desc", 2);
        childSection.setId(UUID.randomUUID());
        childSection.setParentSection(parentSection);

        when(sectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(originCohortId))
                .thenReturn(List.of(parentSection, childSection));

        when(sectionRepository.save(any(CourseSection.class))).thenAnswer(invocation -> {
            CourseSection s = invocation.getArgument(0);
            s.setId(UUID.randomUUID());
            return s;
        });

        // Restrictions for parent
        ContentRestrictionSet restrictionSet = new ContentRestrictionSet(parentSection, actingUserId);
        restrictionSet.setOperator(RestrictionOperator.ALL);
        restrictionSet.setOnUnmet(RestrictionOnUnmet.HIDDEN);

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        ContentRestrictionCondition dateCond = ContentRestrictionCondition.date(now, now.plusDays(7), 1, actingUserId);

        ContentRestrictionCondition inactiveCond = ContentRestrictionCondition.date(now, now.plusDays(3), 2, actingUserId);
        inactiveCond.setActive(false);

        ContentRestrictionCondition groupCond = ContentRestrictionCondition.group(null, 3, actingUserId);

        restrictionSet.addCondition(dateCond);
        restrictionSet.addCondition(inactiveCond);
        restrictionSet.addCondition(groupCond);

        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(parentSection.getId()))
                .thenReturn(Optional.of(restrictionSet));
        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(childSection.getId()))
                .thenReturn(Optional.empty());

        // Activities for parent
        CourseActivity activity = new CourseActivity();
        activity.setTitle("Activity 1");
        activity.setDescription("Desc 1");
        activity.setActivityType(ActivityType.FILE);
        activity.setCompletionTrackingMode("MANUAL");
        activity.setOrderIndex(1);
        activity.setContentVersion(1);
        activity.setSettings(Map.of("k", "v"));
        when(activityRepository.findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(parentSection.getId()))
                .thenReturn(List.of(activity));
        when(activityRepository.findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(childSection.getId()))
                .thenReturn(List.of());

        cloner.cloneContent(originCohort, targetCohort, request, actingUserId);

        verify(sectionRepository).findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(originCohortId);
        ArgumentCaptor<CourseActivity> actCaptor = ArgumentCaptor.forClass(CourseActivity.class);
        verify(activityRepository).save(actCaptor.capture());
        CourseActivity savedAct = actCaptor.getValue();
        assertThat(savedAct.getTitle()).isEqualTo("Activity 1");
        assertThat(savedAct.getSettings()).containsEntry("k", "v");
        assertThat(savedAct.getCreatedUser()).isEqualTo(actingUserId);

        ArgumentCaptor<ContentRestrictionSet> restCaptor = ArgumentCaptor.forClass(ContentRestrictionSet.class);
        verify(restrictionSetRepository).save(restCaptor.capture());
        ContentRestrictionSet savedSet = restCaptor.getValue();
        assertThat(savedSet.getOperator()).isEqualTo(RestrictionOperator.ALL);
        assertThat(savedSet.getOnUnmet()).isEqualTo(RestrictionOnUnmet.HIDDEN);
        assertThat(savedSet.getConditions()).hasSize(1);
        assertThat(savedSet.getConditions().get(0).getType()).isEqualTo(RestrictionConditionType.DATE);
        verify(materialEvents).sectionAvailabilityChanged(
                org.mockito.ArgumentMatchers.eq(targetCohortId),
                any(UUID.class),
                any(java.time.Instant.class),
                any(java.time.Instant.class));
    }

    @Test
    void anAgentCloneHidesEverySectionAndActivityThatWasVisible() {
        CourseActivity activity = cloneVisibleSectionWithVisibleActivity(true);

        ArgumentCaptor<CourseSection> sectionCaptor = ArgumentCaptor.forClass(CourseSection.class);
        verify(sectionRepository).save(sectionCaptor.capture());
        assertThat(sectionCaptor.getValue().isVisible()).isFalse();
        assertThat(sectionCaptor.getValue().getSettings()).containsEntry("color", "blue");
        assertThat(activity.isVisible()).isFalse();
        assertThat(activity.getSettings()).containsEntry("k", "v");
    }

    @Test
    void aHumanCloneKeepsTheVisibilityOfTheOrigin() {
        CourseActivity activity = cloneVisibleSectionWithVisibleActivity(false);

        ArgumentCaptor<CourseSection> sectionCaptor = ArgumentCaptor.forClass(CourseSection.class);
        verify(sectionRepository).save(sectionCaptor.capture());
        assertThat(sectionCaptor.getValue().isVisible()).isTrue();
        assertThat(activity.isVisible()).isTrue();
    }

    private CourseActivity cloneVisibleSectionWithVisibleActivity(boolean agent) {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto();
        request.setInheritRestrictions(false);
        CourseSection section = new CourseSection(originCohort, "Visible", "Desc", 1);
        section.setId(UUID.randomUUID());
        section.setSettings(Map.of("color", "blue", "visible", true));
        CourseActivity activity = new CourseActivity();
        activity.setTitle("Quiz");
        activity.setActivityType(ActivityType.FILE);
        activity.setSettings(Map.of("k", "v", "visible", true));
        when(sectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(originCohortId))
                .thenReturn(List.of(section));
        when(sectionRepository.save(any(CourseSection.class))).thenAnswer(inv -> inv.getArgument(0));
        when(activityRepository.findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(section.getId()))
                .thenReturn(List.of(activity));
        if (agent) {
            AgentContext.set("claude-code");
        }
        try {
            cloner.cloneContent(originCohort, targetCohort, request, actingUserId);
        } finally {
            AgentContext.clear();
        }
        ArgumentCaptor<CourseActivity> activityCaptor = ArgumentCaptor.forClass(CourseActivity.class);
        verify(activityRepository).save(activityCaptor.capture());
        return activityCaptor.getValue();
    }

    @Test
    void cloneContentOmitsRestrictionsWhenInheritRestrictionsIsFalse() {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto();
        request.setInheritSections(true);
        request.setInheritRestrictions(false);

        CourseSection section = new CourseSection(originCohort, "Sec", "Desc", 1);
        section.setId(UUID.randomUUID());

        when(sectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(originCohortId))
                .thenReturn(List.of(section));
        when(sectionRepository.save(any(CourseSection.class))).thenAnswer(inv -> inv.getArgument(0));
        when(activityRepository.findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(section.getId()))
                .thenReturn(List.of());

        cloner.cloneContent(originCohort, targetCohort, request, actingUserId);

        verify(restrictionSetRepository, never()).findByCourseSectionIdAndActiveTrue(any());
    }

    @Test
    void cloneContentHandlesEmptyOrNullConditionsInRestrictionSet() {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto();
        // default inheritSections & inheritRestrictions are null (which means true)

        CourseSection section = new CourseSection(originCohort, "Sec", "Desc", 1);
        section.setId(UUID.randomUUID());

        when(sectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(originCohortId))
                .thenReturn(List.of(section));
        when(sectionRepository.save(any(CourseSection.class))).thenAnswer(inv -> inv.getArgument(0));

        ContentRestrictionSet emptySet = new ContentRestrictionSet(section, actingUserId);
        emptySet.setConditions(null);
        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(section.getId()))
                .thenReturn(Optional.of(emptySet));

        when(activityRepository.findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(section.getId()))
                .thenReturn(List.of());

        cloner.cloneContent(originCohort, targetCohort, request, actingUserId);

        verify(restrictionSetRepository).save(any(ContentRestrictionSet.class));
    }

    @Test
    void cloneContentClonesNestedSubsectionsUpToFiveLevels() {
        CourseCohort originCohort = new CourseCohort();
        originCohort.setId(UUID.randomUUID());
        CourseCohort targetCohort = new CourseCohort();
        targetCohort.setId(UUID.randomUUID());
        UUID actingUserId = UUID.randomUUID();
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto();

        CourseSection root = new CourseSection(originCohort, "Root", null, 0);
        root.setId(UUID.randomUUID());
        java.util.List<CourseSection> originSections = new java.util.ArrayList<>(java.util.List.of(root));
        for (int i = 1; i <= 5; i++) {
            CourseSection child = new CourseSection(originCohort, "Child " + i, null, 0);
            child.setId(UUID.randomUUID());
            child.setParentSection(originSections.get(i - 1));
            originSections.add(child);
        }

        when(sectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(originCohort.getId()))
                .thenReturn(originSections);
        when(sectionRepository.save(any(CourseSection.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        cloner.cloneContent(originCohort, targetCohort, request, actingUserId);

        org.mockito.Mockito.verify(sectionRepository, org.mockito.Mockito.times(6)).save(any(CourseSection.class));
    }

    @Test
    void cloneContentCopiesMaterialsWithNewRowsAndFileObjects() {
        cloner = new CourseCohortContentCloner(sectionRepository, activityRepository,
                restrictionSetRepository, contentRepository, storage, materialEvents, interactiveHtmlPermission);
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto().inheritMaterials(true);
        CourseSection section = new CourseSection(originCohort, "Sec", "Desc", 1);
        section.setId(UUID.randomUUID());
        UUID clonedSectionId = UUID.randomUUID();
        UUID clonedFileId = UUID.randomUUID();
        UUID clonedLinkId = UUID.randomUUID();
        when(sectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(originCohortId))
                .thenReturn(List.of(section));
        when(sectionRepository.save(any(CourseSection.class))).thenAnswer(invocation -> {
            CourseSection saved = invocation.getArgument(0);
            saved.setId(clonedSectionId);
            return saved;
        });
        when(activityRepository.findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(section.getId()))
                .thenReturn(List.of());
        CourseContent file = CourseContent.readyFile(originCohort, section, "file",
                new StoredFileInfo("cohorts/source/file.pdf", "file.pdf", "application/pdf", 4),
                "abc", actingUserId);
        UUID sourceFileId = UUID.randomUUID();
        ReflectionTestUtils.setField(file, "id", sourceFileId);
        CourseContent link = CourseContent.external(originCohort, section, "link",
                new ExternalLink(CourseContentType.LINK, "https://example.test"), actingUserId);
        UUID sourceLinkId = UUID.randomUUID();
        ReflectionTestUtils.setField(link, "id", sourceLinkId);
        when(contentRepository.findByCourseSectionIdInOrderByCreatedDatetimeAsc(List.of(section.getId())))
                .thenReturn(List.of(file, link));
        when(contentRepository.save(any(CourseContent.class))).thenAnswer(invocation -> {
            CourseContent saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", saved.isFile() ? clonedFileId : clonedLinkId);
            return saved;
        });

        CourseCohortContentCloner.CloneMappings mappings =
                cloner.cloneContent(originCohort, targetCohort, request, actingUserId);

        verify(storage).copy(org.mockito.ArgumentMatchers.eq("cohorts/source/file.pdf"),
                anyString());
        ArgumentCaptor<CourseContent> captor = ArgumentCaptor.forClass(CourseContent.class);
        verify(contentRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues()).extracting(CourseContent::getType)
                .containsExactly(CourseContentType.FILE, CourseContentType.LINK);
        assertThat(mappings.sectionIdMap()).containsEntry(section.getId(), clonedSectionId);
        assertThat(mappings.materialIdMap())
                .containsEntry(sourceFileId, clonedFileId)
                .containsEntry(sourceLinkId, clonedLinkId);
    }

    @Test
    void cloneContentCopiesInteractiveHtmlWhenPermissionIsGranted() {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto().inheritMaterials(true);
        CourseSection section = new CourseSection(originCohort, "Sec", "Desc", 1);
        section.setId(UUID.randomUUID());
        UUID clonedSectionId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID clonedId = UUID.randomUUID();
        when(sectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(originCohortId))
                .thenReturn(List.of(section));
        when(sectionRepository.save(any(CourseSection.class))).thenAnswer(invocation -> {
            CourseSection saved = invocation.getArgument(0);
            saved.setId(clonedSectionId);
            return saved;
        });
        when(activityRepository.findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(section.getId()))
                .thenReturn(List.of());
        CourseContent html = CourseContent.readyFile(originCohort, section, "Interactive",
                new StoredFileInfo("cohorts/source/index.html", "index.html", "text/html", 4L),
                "hash", actingUserId, CourseContentType.HTML_INTERACTIVE);
        ReflectionTestUtils.setField(html, "id", sourceId);
        when(contentRepository.findByCourseSectionIdInOrderByCreatedDatetimeAsc(List.of(section.getId())))
                .thenReturn(List.of(html));
        when(contentRepository.save(any(CourseContent.class))).thenAnswer(invocation -> {
            CourseContent saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", clonedId);
            return saved;
        });

        CourseCohortContentCloner.CloneMappings mappings =
                cloner.cloneContent(originCohort, targetCohort, request, actingUserId);

        verify(interactiveHtmlPermission).require();
        verify(storage).copy(org.mockito.ArgumentMatchers.eq("cohorts/source/index.html"), anyString());
        ArgumentCaptor<CourseContent> captor = ArgumentCaptor.forClass(CourseContent.class);
        verify(contentRepository).save(captor.capture());
        assertThat(captor.getValue().getType()).isEqualTo(CourseContentType.HTML_INTERACTIVE);
        assertThat(mappings.materialIdMap()).containsEntry(sourceId, clonedId);
    }

    @Test
    void cloneContentDoesNotReadMaterialsWhenDisabled() {
        cloner = new CourseCohortContentCloner(sectionRepository, activityRepository,
                restrictionSetRepository, contentRepository, storage, materialEvents, interactiveHtmlPermission);
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto().inheritMaterials(false);
        request.setInheritSections(false);
        cloner.cloneContent(originCohort, targetCohort, request, actingUserId);
        verifyNoInteractions(contentRepository, storage);
    }

    @Test
    void cloneContentFailsInsteadOfSilentlyOmittingUnauthorizedInteractiveHtml() {
        CourseSection section = new CourseSection(originCohort, "Sec", "Desc", 1);
        section.setId(UUID.randomUUID());
        when(sectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(originCohortId))
                .thenReturn(List.of(section));
        when(sectionRepository.save(any(CourseSection.class))).thenAnswer(inv -> inv.getArgument(0));
        when(activityRepository.findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(section.getId()))
                .thenReturn(List.of());
        CourseContent interactive = CourseContent.readyFile(originCohort, section, "Interactive",
                new StoredFileInfo("cohorts/source/index.html", "index.html", "text/html", 4L),
                "abc", actingUserId, CourseContentType.HTML_INTERACTIVE);
        when(contentRepository.findByCourseSectionIdInOrderByCreatedDatetimeAsc(List.of(section.getId())))
                .thenReturn(List.of(interactive));

        doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "denied"))
                .when(interactiveHtmlPermission).require();
        assertThatThrownBy(() -> cloner.cloneContent(originCohort, targetCohort,
                new CloneCourseCohortRequestDto().inheritMaterials(true), actingUserId))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(failure -> ((ResponseStatusException) failure).getStatusCode())
                .isEqualTo(org.springframework.http.HttpStatus.FORBIDDEN);

        verify(contentRepository, never()).save(any(CourseContent.class));
        verify(storage, never()).copy(anyString(), anyString());
        verify(interactiveHtmlPermission).require();
    }

    @Test
    void cloneContentDeletesCopiedObjectsWhenPersistenceFails() {
        cloner = new CourseCohortContentCloner(sectionRepository, activityRepository,
                restrictionSetRepository, contentRepository, storage, materialEvents, interactiveHtmlPermission);
        CourseSection section = new CourseSection(originCohort, "Sec", "Desc", 1);
        section.setId(UUID.randomUUID());
        when(sectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(originCohortId))
                .thenReturn(List.of(section));
        when(sectionRepository.save(any(CourseSection.class))).thenAnswer(inv -> inv.getArgument(0));
        when(activityRepository.findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(section.getId()))
                .thenReturn(List.of());
        CourseContent file = CourseContent.readyFile(originCohort, section, "file",
                new StoredFileInfo("cohorts/source/file.pdf", "file.pdf", "application/pdf", 4),
                "abc", actingUserId);
        when(contentRepository.findByCourseSectionIdInOrderByCreatedDatetimeAsc(List.of(section.getId())))
                .thenReturn(List.of(file));
        when(contentRepository.save(any(CourseContent.class)))
                .thenThrow(new IllegalStateException("database failure"));

        assertThatThrownBy(() -> cloner.cloneContent(originCohort, targetCohort,
                new CloneCourseCohortRequestDto().inheritMaterials(true), actingUserId))
                .isInstanceOf(IllegalStateException.class);
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(storage).copy(org.mockito.ArgumentMatchers.eq("cohorts/source/file.pdf"), anyString());
        verify(storage).deleteQuietly(key.capture());
        assertThat(key.getValue()).isNotEqualTo("cohorts/source/file.pdf");
    }

    @Test
    void cloneContentDoesNotEmitAvailabilityWhenSectionHasNoDateRestriction() {
        CloneCourseCohortRequestDto request = new CloneCourseCohortRequestDto();
        request.setInheritSections(true);
        request.setInheritRestrictions(true);

        CourseSection section = new CourseSection(originCohort, "Sec", "Desc", 1);
        section.setId(UUID.randomUUID());
        when(sectionRepository.findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(originCohortId))
                .thenReturn(List.of(section));
        when(sectionRepository.save(any(CourseSection.class))).thenAnswer(inv -> inv.getArgument(0));
        when(activityRepository.findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(section.getId()))
                .thenReturn(List.of());
        when(restrictionSetRepository.findByCourseSectionIdAndActiveTrue(section.getId()))
                .thenReturn(Optional.empty());

        cloner.cloneContent(originCohort, targetCohort, request, actingUserId);

        verify(materialEvents, never()).sectionAvailabilityChanged(any(), any(), any(), any());
    }
}
