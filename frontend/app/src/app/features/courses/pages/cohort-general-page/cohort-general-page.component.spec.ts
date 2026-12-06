import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { OverlayContainer } from '@angular/cdk/overlay';
import type { ResourceRef } from '@angular/core';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';

import { BehaviorSubject, Observable, of, Subject, throwError } from 'rxjs';
import { expect, vi } from 'vitest';

import { GenericIcon } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { withFragment } from '../../../../core/utils/with-fragment';
import { ResourceWizardHandoffService } from '../../../roadmap/ui/resource-wizard/resource-wizard-handoff.service';
import {
  ApiError,
  ProblemDetails,
  problemSlug,
} from '../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ExternalGroupsService } from '../../../notifications/data-access/services/external-groups.service';
import type { ExternalGroupView } from '../../../notifications/data-access/external-groups.model';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { MembershipRole } from '../../data-access/course-cohort.models';
import { CohortGroupsService } from '../../data-access/cohort-groups.service';
import { CohortGroup } from '../../data-access/cohort-groups.models';
import {
  CohortMembershipResponse,
  CourseCohortDetail,
} from '../../data-access/cohort-detail.models';
import { CourseContent, CourseContentDownload } from '../../data-access/course-content.models';
import { CourseContentService } from '../../data-access/course-content.service';
import { CoursesService } from '../../data-access/courses.service';
import { SectionRestrictionConfiguration } from '../../data-access/course-section.models';
import {
  CourseCohortProfessorPageResponse,
  InviteProfessorRequest,
} from '../../data-access/professor-assignment.models';
import {
  CreateSectionRequest,
  DEFAULT_SECTION_SETTINGS_RESPONSE,
  SectionPageResponse,
  SectionResponse,
} from '../../data-access/section.models';
import { SectionsService } from '../../data-access/sections.service';
import { SectionRestrictionsService } from '../../data-access/section-restrictions.service';
import type { CourseRoadmap } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.models';
import { CourseRoadmapsService } from '../../../roadmap/data-access/course-roadmaps/course-roadmaps.service';
import { InMemoryRoadmapAdapter } from '../../../roadmap/data-access/roadmap/in-memory-roadmap.adapter';
import { RoadmapDataPort } from '../../../roadmap/data-access/roadmap/roadmap-data.port';
import {
  isEditableActivity,
  type Roadmap,
  type Section as RoadmapSection,
} from '../../../roadmap/data-access/roadmap/roadmap.models';
import type { RecoveryJob } from '../../../roadmap/data-access/recovery/recovery.models';
import { RecoveryService } from '../../../roadmap/data-access/recovery/recovery.service';
import { RecoveryStore } from '../../../roadmap/data-access/recovery/recovery.store';
import { RoadmapStore } from '../../../roadmap/data-access/roadmap/roadmap.store';
import { COURSE_SEED_ID } from '../../../roadmap/data-access/mocks/seed';
import { provideRoadmapEditorTesting } from '../../../roadmap/embeds/roadmap-editor.testing';
import { CourseImportApi } from '../../data-access/course-import/course-import.api';
import type { CourseImportResponse } from '../../data-access/course-import/course-import.api.models';
import { COURSE_JSON_IMPORT_ENABLED } from '../../data-access/course-import/course-import.flag';
import { CourseImportOrchestrator } from '../../data-access/course-import/course-import.orchestrator';
import { CohortGeneralPageComponent } from './cohort-general-page.component';
import { SectionLoadTracker } from './section-load-tracker';
import { GeneralSectionCardComponent } from './general-section-card.component';

/** Every capability granted: the embedded roadmap editor reads the gates of the session. */
const permissionsStub = { can: (): boolean => true };

class CoursesServiceStub {
  readonly rosterValue = signal<CourseCohortProfessorPageResponse | undefined>(undefined);
  readonly rosterLoading = signal(false);
  readonly rosterError = signal<unknown>(undefined);
  rosterIdSignal: () => string | undefined = () => undefined;

  rosterResource: HttpResourceRef<CourseCohortProfessorPageResponse | undefined> = {
    value: this.rosterValue,
    hasValue: () => this.rosterValue() !== undefined,
    isLoading: this.rosterLoading,
    error: this.rosterError,
    reload: vi.fn<() => void>(),
  } as unknown as HttpResourceRef<CourseCohortProfessorPageResponse | undefined>;

  listCourseCohortProfessors = vi.fn<
    (
      courseCohortIdSignal: () => string | undefined,
    ) => HttpResourceRef<CourseCohortProfessorPageResponse | undefined>
  >(idSignal => {
    this.rosterIdSignal = idSignal;
    return this.rosterResource;
  });

  inviteProfessor = vi.fn<
    (courseCohortId: string, payload: InviteProfessorRequest) => Observable<unknown>
  >(() => of({}));

  getProfessors = vi.fn<
    () => Observable<{ id: string; name: string; email?: string; role?: string }[]>
  >(() => of([{ id: 'prof-001', name: 'María González', role: 'teacher' }]));
}

class SectionsServiceStub {
  readonly section: SectionResponse = {
    id: '11111111-1111-4111-8111-111111111111',
    courseCohortId: 'cohort-200',
    title: 'Unidad 1',
    description: 'Fundamentos',
    orderIndex: 0,
    isVisible: true,
    isActive: true,
    activeActivityCount: 2,
    settings: DEFAULT_SECTION_SETTINGS_RESPONSE,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  };
  readonly sectionItems = signal<SectionResponse[]>([this.section]);
  readonly sectionsResource = {
    value: () =>
      ({
        content: this.sectionItems(),
        page: 0,
        size: 50,
        totalElements: this.sectionItems().length,
        totalPages: 1,
      }) satisfies SectionPageResponse,
    hasValue: () => true,
    isLoading: () => false,
    error: () => undefined,
    reload: vi.fn<() => void>(),
  } as unknown as HttpResourceRef<SectionPageResponse | undefined>;

  listCohortSections = vi.fn(() => this.sectionsResource);
  /** The repository panel of a section reads the section it was opened for. */
  getSectionById = vi.fn(() => ({
    hasValue: (): boolean => true,
    value: (): SectionResponse => this.section,
    isLoading: (): boolean => false,
    error: (): undefined => undefined,
    reload: vi.fn<() => void>(),
  }));
  createSection = vi.fn((_cohortId: string, payload: CreateSectionRequest) =>
    of({
      ...this.section,
      id: 'subsection-created',
      title: payload.title,
      description: payload.description ?? '',
      isVisible: payload.isVisible ?? false,
      parentSectionId: payload.parentSectionId ?? null,
    }),
  );
  updateSection = vi.fn((_id: string, _payload: unknown) => of(this.section));
  deleteSection = vi.fn((_id: string) => of(undefined));
  completeSection = vi.fn((_id: string) => of(this.section));
  uncompleteSection = vi.fn((_id: string) => of(undefined));
  invalidateListingCache = vi.fn<() => void>();
  reorderSections = vi.fn((_cohortId: string, _orderedIds: string[]) => of(undefined));
  getAllActiveSections = vi.fn((_cohortId: string) => of([this.section]));
  replaceSectionSettings = vi.fn((_id: string, _revision: number, _payload: unknown) =>
    of(DEFAULT_SECTION_SETTINGS_RESPONSE),
  );
}

class CourseContentServiceStub {
  readonly content: CourseContent = {
    id: 'pdf-1',
    courseCohortId: 'cohort-200',
    courseSectionId: '11111111-1111-4111-8111-111111111111',
    type: 'FILE',
    title: 'Apunte de Unidad 1.pdf',
    externalUrl: null,
    fileName: 'apunte-unidad-1.pdf',
    contentType: 'application/pdf',
    size: 4096,
    status: 'READY',
    createdDatetime: '2026-10-10T12:00:00Z',
  };
  readonly contentsValue = signal<CourseContent[] | undefined>([this.content]);
  readonly contentsResource = {
    value: this.contentsValue,
    hasValue: () => this.contentsValue() !== undefined,
    isLoading: () => false,
    error: () => undefined,
    reload: vi.fn<() => void>(),
  } as unknown as HttpResourceRef<CourseContent[] | undefined>;

  /** The repository panel reads the materials of its section to find the one it edits. */
  listSectionContents = vi.fn(() => ({
    hasValue: (): boolean => true,
    value: (): CourseContent[] => [],
    isLoading: (): boolean => false,
  }));
  listContents = vi.fn(
    (
      _courseCohortId: () => string | undefined,
      _courseSectionId: () => string | undefined,
      _includeSections?: () => boolean,
    ) => this.contentsResource,
  );
  readonly contentsBySection = signal<Record<string, CourseContent[]> | undefined>({
    [this.content.courseSectionId ?? '']: [this.content],
  });
  listContentsBySection = vi.fn(
    (
      _courseCohortId: () => string | undefined,
      _courseSectionIds: () => readonly string[],
      _options?: { allSections?: () => boolean | undefined },
    ) =>
      ({
        value: this.contentsBySection,
        hasValue: () => this.contentsBySection() !== undefined,
        isLoading: () => false,
        error: () => undefined,
        reload: vi.fn<() => void>(),
      }) as unknown as ResourceRef<Record<string, CourseContent[]> | undefined>,
  );
  getDownloadUrl = vi.fn<
    (_contentId: string, _inline: boolean) => Observable<CourseContentDownload>
  >(() =>
    of({
      url: 'https://storage.test/signed-pdf',
      expiresAt: '2026-10-10T12:30:00Z',
    }),
  );
}

class CohortGroupsServiceStub {
  cohortIdSignal: () => string | undefined = () => undefined;
  readonly groupsValue = signal<CohortGroup[] | undefined>([
    { id: 'group-1', courseCohortId: 'cohort-200', name: 'Comisión 2W2' },
  ]);
  readonly groupsResource = {
    value: () => (this.cohortIdSignal() ? this.groupsValue() : undefined),
    hasValue: () => !!this.cohortIdSignal() && this.groupsValue() !== undefined,
    isLoading: () => false,
    error: () => undefined,
  } as unknown as HttpResourceRef<CohortGroup[] | undefined>;

  listGroups = vi.fn((cohortIdSignal: () => string | undefined) => {
    this.cohortIdSignal = cohortIdSignal;
    return this.groupsResource;
  });
}

class ExternalGroupsServiceStub {
  watch = vi.fn<() => HttpResourceRef<ExternalGroupView | undefined>>(
    () =>
      ({
        isLoading: signal(false),
        error: signal<unknown>(null),
        value: signal(undefined),
        hasValue: () => false,
        status: signal('resolved'),
        reload: vi.fn(),
      }) as unknown as HttpResourceRef<ExternalGroupView | undefined>,
  );

  save = vi.fn(() => of(undefined));
  createBindCode = vi.fn(() => of({ deepLink: '', expiresAt: '' }));
}

class SectionRestrictionsServiceStub {
  readonly configuration: SectionRestrictionConfiguration = {
    operator: 'ALL',
    onUnmet: 'LOCKED',
    conditions: [],
  };

  getRestrictions = vi.fn((_sectionId: string) => of(this.configuration));
}

const PRIMARY_ROADMAP: CourseRoadmap = {
  roadmapId: 'r-1',
  courseId: 'cohort-200',
  name: 'Roadmap principal',
  isPrimary: true,
  progressScope: 'COURSE',
  archived: false,
  createdAt: '2026-10-01T00:00:00Z',
};

const PRACTICE_ROADMAP: CourseRoadmap = {
  roadmapId: 'r-2',
  courseId: 'cohort-200',
  name: 'Práctico',
  isPrimary: false,
  progressScope: 'ROADMAP',
  archived: false,
  createdAt: '2026-10-02T00:00:00Z',
};

const roadmapsList = signal<CourseRoadmap[] | undefined>([PRIMARY_ROADMAP]);
const roadmapsError = signal<unknown>(undefined);
const mockCourseRoadmaps = {
  listResource: vi.fn(() => ({
    value: roadmapsList.asReadonly(),
    hasValue: (): boolean => roadmapsList() !== undefined,
    error: roadmapsError.asReadonly(),
    isLoading: signal(false).asReadonly(),
    status: (): string => (roadmapsError() ? 'error' : roadmapsList() ? 'resolved' : 'idle'),
    reload: vi.fn(() => true),
  })),
};

const queryParamsSubject = new BehaviorSubject(convertToParamMap({}));
const mockActivatedRoute = {
  snapshot: {
    queryParamMap: convertToParamMap({}),
    paramMap: convertToParamMap({}),
  },
  queryParamMap: queryParamsSubject.asObservable(),
  paramMap: of(convertToParamMap({})),
};

/** Texts of the toasts on screen. */
function toastMessages(): string[] {
  return TestBed.inject(ToastService)
    .toasts()
    .map(toast => toast.message);
}

describe('CohortGeneralPageComponent', () => {
  let fixture: ComponentFixture<CohortGeneralPageComponent>;
  let facade: CohortContextFacade;
  let service: CoursesServiceStub;
  let sectionsService: SectionsServiceStub;
  let contentService: CourseContentServiceStub;
  let groupsService: CohortGroupsServiceStub;
  let restrictionsService: SectionRestrictionsServiceStub;

  const mockCohort: CourseCohortDetail = {
    id: 'cohort-200',
    courseBaseId: 'base-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-07-15',
    invitationCode: 'PROG4-2026',
    professorRole: 'PROFESSOR',
  };

  beforeEach(async () => {
    roadmapsList.set([PRIMARY_ROADMAP]);
    roadmapsError.set(undefined);
    queryParamsSubject.next(convertToParamMap({}));
    mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({});

    service = new CoursesServiceStub();
    sectionsService = new SectionsServiceStub();
    contentService = new CourseContentServiceStub();
    groupsService = new CohortGroupsServiceStub();
    restrictionsService = new SectionRestrictionsServiceStub();
    await TestBed.configureTestingModule({
      imports: [CohortGeneralPageComponent],
      providers: [
        { provide: PermissionsService, useValue: permissionsStub },
        provideSpanishI18n(),
        provideRoadmapEditorTesting(),
        provideRouter([]),
        CohortContextFacade,
        { provide: CoursesService, useValue: service },
        { provide: SectionsService, useValue: sectionsService },
        { provide: CourseContentService, useValue: contentService },
        { provide: CohortGroupsService, useValue: groupsService },
        { provide: SectionRestrictionsService, useValue: restrictionsService },
        { provide: ExternalGroupsService, useClass: ExternalGroupsServiceStub },
        { provide: CourseRoadmapsService, useValue: mockCourseRoadmaps },
        { provide: ActivatedRoute, useValue: mockActivatedRoute },
        {
          provide: CourseImportApi,
          useValue: { findOpenByCohort: vi.fn(() => of([])), get: vi.fn() },
        },
      ],
    }).compileComponents();

    facade = TestBed.inject(CohortContextFacade);
    facade.setCohort(mockCohort);

    fixture = TestBed.createComponent(CohortGeneralPageComponent);
    fixture.detectChanges();
  }, 60000);

  describe('expand and collapse all sections', () => {
    it('toggles expandAll signal and flips button label', () => {
      const component = fixture.componentInstance;
      expect(component.bulkExpanded()).toBeNull();

      component.setAllSectionsExpanded(true);
      expect(component.bulkExpanded()).toBe(true);

      component.setAllSectionsExpanded(false);
      expect(component.bulkExpanded()).toBe(false);
    });
  });

  describe('subsection page of a section', () => {
    it('opens the subsection page under the section and comes back here', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      fixture.componentInstance.handleSectionAction(sectionsService.section, {
        id: 'add-subsection',
        label: 'Subsección',
      });

      const [commands, extras] = navigate.mock.calls[0] ?? [];
      expect((commands as string[]).slice(-3)).toEqual([
        sectionsService.section.id,
        'subsection',
        'new',
      ]);
      expect(extras?.queryParams).toHaveProperty('returnUrl');
    });
  });

  describe('repository page of a section', () => {
    it('opens the repository page of the section and comes back here', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      fixture.componentInstance.openRepositoryBoard(sectionsService.section);

      const [commands, extras] = navigate.mock.calls[0] ?? [];
      expect((commands as string[]).slice(-2)).toEqual([
        sectionsService.section.linkedCourseSectionId ?? sectionsService.section.id,
        'repository',
      ]);
      expect(extras?.queryParams).toHaveProperty('returnUrl');
    });
  });

  describe('published resources of the sections', () => {
    const sectionId = '11111111-1111-4111-8111-111111111111';

    it('reads the contents of every section once', () => {
      expect(contentService.listContentsBySection).toHaveBeenCalledTimes(1);
      const [cohortId, sectionIds] = contentService.listContentsBySection.mock.calls[0];
      expect(cohortId()).toBe('cohort-200');
      expect(sectionIds()).toContain(sectionId);
    });

    it('asks for every section in a single request as teaching staff', () => {
      const [, , options] = contentService.listContentsBySection.mock.calls[0];
      expect(options?.allSections?.()).toBe(true);
    });

    it('asks section by section as a student, who cannot read the whole cohort at once', () => {
      const [, , options] = contentService.listContentsBySection.mock.calls[0];
      facade.membership.set({
        role: MembershipRole.Student,
      } as CohortMembershipResponse);
      expect(options?.allSections?.()).toBe(false);
    });

    it('hands the published resources of each section to its card', () => {
      const card = fixture.debugElement.query(By.directive(GeneralSectionCardComponent));
      const counts = (card.componentInstance as GeneralSectionCardComponent).resourceCounts();

      expect(counts?.get(sectionId)).toBe(1);
    });

    it('adds the published resources to the activities of the summary', () => {
      const ready = (id: string): CourseContent => ({ ...contentService.content, id });
      contentService.contentsBySection.set({
        [sectionId]: [ready('a'), ready('b'), ready('c'), { ...ready('d'), status: 'PENDING' }],
      });
      fixture.detectChanges();

      const nodes = TestBed.inject(RoadmapStore)
        .sections()
        .flatMap(section => section.activities)
        .filter(isEditableActivity);
      const otherNodes = nodes.filter(node => node.type !== 'theory').length;
      const component = fixture.componentInstance;
      expect(component.contentSummary()).toBe(
        `${component.sections().length} secciones · ${3 + otherNodes} actividades`,
      );
    });

    it('counts the reading nodes instead while the resources load', () => {
      contentService.contentsBySection.set(undefined);
      fixture.detectChanges();

      const nodes = TestBed.inject(RoadmapStore)
        .sections()
        .flatMap(section => section.activities)
        .filter(isEditableActivity);
      const component = fixture.componentInstance;
      expect(component.resourceCounts()).toBeNull();
      const activities = nodes.length;
      expect(component.contentSummary()).toBe(
        activities === 0 && component.sections().length === 0
          ? ''
          : `${component.sections().length} secciones · ${activities} actividades`,
      );
    });

    it('leaves the start and end boundaries of each section out of the activities', () => {
      contentService.contentsBySection.set(undefined);
      const roadmapStore = TestBed.inject(RoadmapStore);
      vi.spyOn(roadmapStore, 'sections').mockReturnValue([
        {
          ...roadmapStore.sections()[0],
          activities: [
            { id: 'welcome', boundary: 'start' },
            { id: 'quiz', type: 'theoretical-challenge' },
            { id: 'congrats', boundary: 'end' },
          ],
        } as RoadmapSection,
      ]);

      // Read straight from the summary: rendering would hand this partial section to the cards.
      const component = fixture.componentInstance;
      expect(component.contentSummary()).toBe(
        `${component.sections().length} secciones · 1 actividades`,
      );
    });
  });

  it('renders the content header with the primary create action', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.textContent).toContain('Contenido del curso');
    expect(compiled.textContent).toContain('Nueva sección');
    expect(compiled.querySelector('app-course-tab-header')).toBeTruthy();
    expect(compiled.querySelector('.content-toolbar-actions generic-button')).toBeTruthy();
  });

  it('consumes the assistant intent of the address so it does not reopen on the next visit', () => {
    mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({
      action: 'add-challenge',
      sectionId: 'section-1',
    });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    const intent = TestBed.createComponent(CohortGeneralPageComponent);
    intent.detectChanges();

    expect(intent.componentInstance.assistantOpen()).toBe(true);
    expect(intent.componentInstance.bulkExpanded()).toBe(true);
    expect(navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({
        queryParams: { action: null, sectionId: null, recoveryReview: null },
        queryParamsHandling: 'merge',
        replaceUrl: true,
      }),
    );
  });

  it('reviews the pending recoveries when it comes from an import report, and consumes the intent', () => {
    mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ recoveryReview: '1' });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const job = {
      id: 'job-1',
      sectionId: 'section-1',
      status: 'READY_FOR_REVIEW',
      modality: 'THEORETICAL',
    };
    vi.spyOn(TestBed.inject(RecoveryService), 'listJobs').mockReturnValue(of([job as RecoveryJob]));
    TestBed.inject(RecoveryStore).jobs.set([job as RecoveryJob]);

    TestBed.inject(RecoveryStore).jobsSettled.set(true);

    const fromImport = TestBed.createComponent(CohortGeneralPageComponent);
    fromImport.detectChanges();

    expect(navigate).toHaveBeenCalledWith(
      [],
      expect.objectContaining({
        queryParams: { action: null, sectionId: null, recoveryReview: null },
        replaceUrl: true,
      }),
    );
    expect(navigate).toHaveBeenCalledWith(
      ['/courses', mockCohort.id, 'general', 'challenge', 'new'],
      expect.objectContaining({
        queryParams: expect.objectContaining({ recoveryJobId: 'job-1' }) as unknown,
      }),
    );
  });

  it('waits for the first read of the jobs before reviewing, so the import intent is not lost', () => {
    mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ recoveryReview: '1' });
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const store = TestBed.inject(RecoveryStore);
    store.jobsSettled.set(false);
    store.jobs.set([]);

    const early = TestBed.createComponent(CohortGeneralPageComponent);
    early.detectChanges();
    expect(navigate).not.toHaveBeenCalledWith(
      ['/courses', mockCohort.id, 'general', 'challenge', 'new'],
      expect.anything(),
    );

    // The read lands: the review still opens.
    const job = {
      id: 'job-1',
      sectionId: 'section-1',
      status: 'READY_FOR_REVIEW',
      modality: 'THEORETICAL',
    };
    store.jobs.set([job as RecoveryJob]);
    store.jobsSettled.set(true);
    early.detectChanges();
    expect(navigate).toHaveBeenCalledWith(
      ['/courses', mockCohort.id, 'general', 'challenge', 'new'],
      expect.objectContaining({
        queryParams: expect.objectContaining({ recoveryJobId: 'job-1' }) as unknown,
      }),
    );
  });

  it('does not open the recovery review without the import intent', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const job = {
      id: 'job-1',
      sectionId: 'section-1',
      status: 'READY_FOR_REVIEW',
      modality: 'THEORETICAL',
    };
    TestBed.inject(RecoveryStore).jobs.set([job as RecoveryJob]);

    TestBed.inject(RecoveryStore).jobsSettled.set(true);

    const plain = TestBed.createComponent(CohortGeneralPageComponent);
    plain.detectChanges();

    expect(navigate).not.toHaveBeenCalledWith(
      ['/courses', mockCohort.id, 'general', 'challenge', 'new'],
      expect.anything(),
    );
  });

  it('keeps the assistant closed when the address carries no intent', () => {
    expect(fixture.componentInstance.assistantOpen()).toBe(false);
  });

  const readOnlyViewers: readonly {
    viewer: string;
    professorRole: CourseCohortDetail['professorRole'];
    status: CourseCohortDetail['status'];
  }[] = [
    { viewer: 'a gestor of an archived cohort', professorRole: 'GESTOR', status: 'ARCHIVED' },
    { viewer: 'a read-only professor', professorRole: 'PROFESSOR_READ_ONLY', status: 'ACTIVE' },
  ];
  for (const { viewer, professorRole, status } of readOnlyViewers) {
    it(`opens the roadmap for ${viewer}, so the first loader ends`, () => {
      fixture.destroy();
      // Another cohort: the one of beforeEach already left the shared store open.
      facade.setCohort({ ...mockCohort, id: 'cohort-read-only', professorRole, status });
      const open = vi.spyOn(TestBed.inject(RoadmapStore), 'open');
      fixture = TestBed.createComponent(CohortGeneralPageComponent);
      fixture.detectChanges();

      expect(fixture.componentInstance.canWrite()).toBe(false);
      expect(open).toHaveBeenCalledWith('cohort-read-only');
    });
  }

  for (const { viewer, professorRole, status } of readOnlyViewers) {
    it('shows course sections for ' + viewer + ' with one automatically selected group', () => {
      facade.setCohort({ ...mockCohort, professorRole, status });
      roadmapsList.set(undefined);
      fixture.detectChanges();
      const component = fixture.componentInstance;

      expect(component.canWrite()).toBe(false);
      expect(component.isStudent()).toBe(false);
      expect(component.selectedGroupId()).toBe('group-1');
      expect(component.roadmaps()).toEqual([]);
      expect(component.hasNoVisibleRoadmaps()).toBe(false);
      expect(component.sections().map(section => section.id)).toContain(sectionsService.section.id);
    });

    it('does not infer a missing roadmap for ' + viewer + ' with a group query parameter', () => {
      facade.setCohort({ ...mockCohort, professorRole, status });
      groupsService.groupsValue.update(groups => [
        ...(groups ?? []),
        { id: 'group-2', courseCohortId: mockCohort.id, name: 'Other group' },
      ]);
      queryParamsSubject.next(convertToParamMap({ group: 'group-2' }));
      roadmapsList.set([]);
      fixture.detectChanges();
      const component = fixture.componentInstance;

      expect(component.selectedGroupId()).toBe('group-2');
      expect(component.hasNoVisibleRoadmaps()).toBe(false);
      expect(component.contentError()).toBe(false);
    });
  }

  describe('archived cohort write guards (US-06, CA6)', () => {
    beforeEach(() => {
      facade.setCohort({ ...mockCohort, professorRole: 'GESTOR', status: 'ARCHIVED' });
      fixture.detectChanges();
    });

    it('hides the professor assignment action even for a gestor', () => {
      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
        'Asignar profesores',
      );
    });

    it('ignores the section creation and editing handlers', () => {
      const component = fixture.componentInstance;
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      component.openCreateSection();
      component.openSectionSettings(sectionsService.section);

      expect(navigate).not.toHaveBeenCalled();
    });

    it('ignores the visibility toggle', () => {
      fixture.componentInstance.toggleSectionVisibility(sectionsService.section);

      expect(sectionsService.updateSection).not.toHaveBeenCalled();
    });

    it('ignores the section deletion handlers', () => {
      const component = fixture.componentInstance;

      component.requestSectionDelete(sectionsService.section);
      component.deleteSectionTarget.set(sectionsService.section);
      component.confirmSectionDelete();

      expect(sectionsService.deleteSection).not.toHaveBeenCalled();
    });

    it('ignores the drag and drop reorder handlers', () => {
      const component = fixture.componentInstance;

      component.onSectionDrop({
        previousIndex: 0,
        currentIndex: 1,
      } as unknown as Parameters<typeof component.onSectionDrop>[0]);

      expect(sectionsService.reorderSections).not.toHaveBeenCalled();
    });
  });

  it('renders the integrated section list with backend section data', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const hostEl = compiled.querySelector('.section-list');
    expect(hostEl).toBeTruthy();
    expect(compiled.querySelector('.section-card')).toBeTruthy();
    expect(compiled.textContent).toContain('Unidad 1');
  });

  it('keeps the cards of an editor behind one loader until their files arrive (no layout shift)', () => {
    fixture.destroy();
    fixture = TestBed.createComponent(CohortGeneralPageComponent);
    const loads = fixture.debugElement.injector.get(SectionLoadTracker);
    const card = {};
    loads.set(card, true);
    fixture.detectChanges();
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

    expect(fixture.componentInstance.firstLoadWaiting()).toBe(true);
    expect(root().querySelector('.loading-state generic-spinner')).toBeTruthy();
    expect(root().querySelector('.section-list.waiting')).toBeTruthy();

    loads.set(card, false);
    fixture.detectChanges();

    expect(fixture.componentInstance.firstLoadWaiting()).toBe(false);
    expect(root().querySelector('.loading-state')).toBeNull();
    expect(root().querySelector('.section-list.waiting')).toBeNull();
  });

  it('expands and collapses every root section from the course overview controls', () => {
    const component = fixture.componentInstance;
    const compiled = fixture.nativeElement as HTMLElement;

    expect(compiled.textContent).toContain('Expandir todo');
    component.setAllSectionsExpanded(true);
    fixture.detectChanges();
    expect(compiled.textContent).toContain('Contraer todo');
    expect(
      (
        fixture.debugElement.query(By.directive(GeneralSectionCardComponent))
          .componentInstance as GeneralSectionCardComponent
      ).sectionExpanded(),
    ).toBe(true);

    component.setAllSectionsExpanded(false);
    fixture.detectChanges();
    expect(compiled.textContent).toContain('Expandir todo');
    expect(
      (
        fixture.debugElement.query(By.directive(GeneralSectionCardComponent))
          .componentInstance as GeneralSectionCardComponent
      ).sectionExpanded(),
    ).toBe(false);
  });

  it('explains the section visibility to the teaching staff next to the content heading', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const labels = [...compiled.querySelectorAll('.tab-header-title-row app-help-hint button')].map(
      button => button.getAttribute('aria-label'),
    );

    expect(labels).toEqual(['Ayuda: Visibilidad de las secciones']);
    expect(compiled.querySelector('h2 app-help-hint')).toBeNull();
  });

  it('gives a student the content toolbar instead of the teaching header', () => {
    facade.setCohort({ ...mockCohort, professorRole: undefined });
    facade.setMembership({
      courseCohortId: mockCohort.id,
      role: 'STUDENT',
      canRead: true,
      canWrite: false,
    });
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const toolbar = host.querySelector('.student-content-toolbar');
    expect(toolbar).toBeTruthy();
    expect(toolbar?.textContent).toContain('Expandir todo');
    expect(host.querySelector('app-course-tab-header')).toBeNull();
    expect(host.querySelector('.student-content-toolbar app-help-hint')).toBeNull();
  });

  it('tells a student what a locked section is waiting for, in its row', () => {
    facade.setCohort({ ...mockCohort, professorRole: undefined });
    facade.setMembership({
      courseCohortId: mockCohort.id,
      role: 'STUDENT',
      canRead: true,
      canWrite: false,
    });
    sectionsService.sectionItems.set([{ ...sectionsService.section, accessState: 'LOCKED' }]);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('app-general-section-card generic-status-label')).not.toBeNull();
  });

  it('shows the section visibility badge to the teaching staff', () => {
    const compiled = fixture.nativeElement as HTMLElement;

    expect(
      compiled.querySelector(
        'app-general-section-card generic-disclosure generic-badge[disclosurebadges]',
      )?.textContent,
    ).toContain('Visible');
  });

  it('the professor reaches the badges from «Más acciones», not from the student link', () => {
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).not.toContain('Mis insignias');
  });

  it('hides the section visibility badge from students', () => {
    facade.setCohort({ ...mockCohort, professorRole: undefined });
    facade.setMembership({
      courseCohortId: mockCohort.id,
      role: 'STUDENT',
      canRead: true,
      canWrite: false,
    });
    fixture.detectChanges();
    const compiled = fixture.nativeElement as HTMLElement;

    expect(compiled.textContent).toContain('Unidad 1');
    expect(
      compiled.querySelector(
        'app-general-section-card generic-disclosure generic-badge[disclosurebadges]',
      ),
    ).toBeNull();
  });

  it('persists a student completion and reloads the complete sections tree', () => {
    facade.setMembership({
      courseCohortId: mockCohort.id,
      role: 'STUDENT',
      canRead: true,
      canWrite: false,
    });
    fixture.detectChanges();

    fixture.componentInstance.toggleSectionCompletion({
      ...sectionsService.section,
      accessState: 'AVAILABLE',
      isCompletionPrerequisite: true,
      isCompleted: false,
    });

    expect(sectionsService.completeSection).toHaveBeenCalledWith(sectionsService.section.id);
    expect(sectionsService.invalidateListingCache).toHaveBeenCalled();
    expect(sectionsService.sectionsResource.reload).toHaveBeenCalled();
  });

  describe('when a student completion fails', () => {
    const notFound: ProblemDetails = {
      type: 'https://tpi.utn.frc/errors/resource-not-found',
      title: 'Not Found',
      status: 404,
      detail: 'Course section 1111 not found',
      instance: '/course/course-sections/1111/completion',
      requestId: 'req-1',
      code: 'NOT_FOUND',
    };

    function failCompletion(error: unknown): HTMLElement {
      facade.setMembership({
        courseCohortId: mockCohort.id,
        role: 'STUDENT',
        canRead: true,
        canWrite: false,
      });
      sectionsService.completeSection.mockReturnValueOnce(throwError(() => error));
      fixture.componentInstance.toggleSectionCompletion({
        ...sectionsService.section,
        accessState: 'AVAILABLE',
        isCompletionPrerequisite: true,
        isCompleted: false,
      });
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    it('leaves the reason to the global toast and keeps the list when nothing changed', () => {
      const compiled = failCompletion(new HttpErrorResponse({ status: 0 }));

      expect(compiled.querySelector('generic-callout[tone="danger"]')).toBeNull();
      expect(toastMessages()).toEqual([]);
      expect(sectionsService.sectionsResource.reload).not.toHaveBeenCalled();
    });

    it('reloads the sections when the section no longer exists', () => {
      failCompletion(new ApiError(notFound, problemSlug(notFound)));

      expect(toastMessages()).toEqual([]);
      expect(sectionsService.invalidateListingCache).toHaveBeenCalled();
      expect(sectionsService.sectionsResource.reload).toHaveBeenCalled();
    });

    it('shows nothing when the session expired, since the login redirect handles it', () => {
      const compiled = failCompletion(new HttpErrorResponse({ status: 401 }));

      expect(compiled.querySelector('generic-callout[tone="danger"]')).toBeNull();
      expect(toastMessages()).toEqual([]);
    });

    it('handles a 404 HttpErrorResponse and refreshes sections', () => {
      failCompletion(new HttpErrorResponse({ status: 404, error: notFound }));

      expect(sectionsService.invalidateListingCache).toHaveBeenCalled();
      expect(sectionsService.sectionsResource.reload).toHaveBeenCalled();
    });
  });

  describe('reloadContent retry behavior', () => {
    it('reloads sectionsResource when a student retries loading', () => {
      const component = fixture.componentInstance;
      facade.setMembership({
        courseCohortId: mockCohort.id,
        role: 'STUDENT',
        canRead: true,
        canWrite: false,
      });
      (sectionsService.sectionsResource.reload as ReturnType<typeof vi.fn>).mockClear();

      component.reloadContent();

      expect(sectionsService.sectionsResource.reload).toHaveBeenCalled();
    });

    it('reloads roadmapsResource as well if it errored for a student', () => {
      const component = fixture.componentInstance;
      facade.setMembership({
        courseCohortId: mockCohort.id,
        role: 'STUDENT',
        canRead: true,
        canWrite: false,
      });
      (sectionsService.sectionsResource.reload as ReturnType<typeof vi.fn>).mockClear();
      (component.roadmapsResource.reload as ReturnType<typeof vi.fn>) = vi.fn();
      // The fake resource reads this signal: writing it invalidates the computeds that watch it.
      roadmapsError.set(new Error('roadmaps down'));

      component.reloadContent();

      expect(sectionsService.sectionsResource.reload).toHaveBeenCalled();
      expect(component.roadmapsResource.reload).toHaveBeenCalled();
    });

    it('reads a missing roadmap list as "no roadmap", not as a failure (error sheet, course404)', () => {
      const component = fixture.componentInstance;
      facade.setMembership({
        courseCohortId: mockCohort.id,
        role: 'STUDENT',
        canRead: true,
        canWrite: false,
      });
      roadmapsError.set(new HttpErrorResponse({ status: 404 }));
      fixture.detectChanges();

      expect(component.contentError()).toBe(false);
      expect(component.hasNoVisibleRoadmaps()).toBe(true);
    });

    it('reads the interceptor 404 (ApiError) as "no roadmap" too', () => {
      const component = fixture.componentInstance;
      facade.setMembership({
        courseCohortId: mockCohort.id,
        role: 'STUDENT',
        canRead: true,
        canWrite: false,
      });
      // The interceptor delivers an ApiError, not the raw HttpErrorResponse.
      const problem: ProblemDetails = {
        type: 'https://tpi.utn.frc/errors/resource-not-found',
        title: 'Not Found',
        status: 404,
        detail: 'Course roadmap not found',
        instance: '/roadmap/courses/c/roadmaps',
        requestId: 'req-1',
      };
      roadmapsError.set(new ApiError(problem, problemSlug(problem)));
      fixture.detectChanges();

      expect(component.contentError()).toBe(false);
      expect(component.hasNoVisibleRoadmaps()).toBe(true);
    });

    it('keeps any other roadmap list failure an error for a student', () => {
      const component = fixture.componentInstance;
      facade.setMembership({
        courseCohortId: mockCohort.id,
        role: 'STUDENT',
        canRead: true,
        canWrite: false,
      });
      roadmapsError.set(new HttpErrorResponse({ status: 500 }));
      fixture.detectChanges();

      expect(component.contentError()).toBe(true);
      expect(component.hasNoVisibleRoadmaps()).toBe(false);
    });

    it('reloads sectionsResource when teaching staff retries without roadmap error or non-primary roadmap', () => {
      const component = fixture.componentInstance;
      facade.setMembership({
        courseCohortId: mockCohort.id,
        role: 'PROFESSOR',
        canRead: true,
        canWrite: true,
      });
      (sectionsService.sectionsResource.reload as ReturnType<typeof vi.fn>).mockClear();

      component.reloadContent();

      expect(sectionsService.sectionsResource.reload).toHaveBeenCalled();
    });
  });

  it('does not persist completion for a locked section', () => {
    facade.setMembership({
      courseCohortId: mockCohort.id,
      role: 'STUDENT',
      canRead: true,
      canWrite: false,
    });

    fixture.componentInstance.toggleSectionCompletion({
      ...sectionsService.section,
      accessState: 'LOCKED',
    });

    expect(sectionsService.completeSection).not.toHaveBeenCalled();
    expect(sectionsService.uncompleteSection).not.toHaveBeenCalled();
  });

  it('shows the PDFs assigned to a section and opens them in the viewer page', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    (
      fixture.debugElement.query(By.directive(GeneralSectionCardComponent))
        .componentInstance as GeneralSectionCardComponent
    ).setSectionExpanded(true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Apunte de Unidad 1.pdf');
    // The card lists what the page read for every section: its own read stays idle.
    const [cohortIdSignal] = contentService.listContents.mock.calls[0];
    expect(cohortIdSignal()).toBeUndefined();
    const [cohortId, sectionIds] = contentService.listContentsBySection.mock.calls[0];
    expect(cohortId()).toBe('cohort-200');
    expect(sectionIds()).toContain(sectionsService.section.id);

    // Whoever edits the course sees the PDF as a reading node, opened from its title.
    host
      .querySelector<HTMLButtonElement>('app-roadmap-section-nodes button.node-title-link')
      ?.click();

    const [commands, extras] = navigate.mock.calls[0];
    expect(commands).toEqual(['/courses', 'cohort-200', 'files', 'pdf-1']);
    expect(extras?.queryParams?.['sectionId']).toBe('11111111-1111-4111-8111-111111111111');
  });

  it('shows readable access restrictions to professors without entering settings', () => {
    restrictionsService.getRestrictions.mockReturnValueOnce(
      of({
        operator: 'ALL',
        onUnmet: 'LOCKED',
        conditions: [
          { type: 'GROUP', cohortGroupId: 'group-1' },
          { type: 'DATE', from: '2026-10-10', until: '2026-10-20' },
          { type: 'SECTION_COMPLETED', requiredSectionId: sectionsService.section.id },
        ],
      } satisfies SectionRestrictionConfiguration),
    );

    fixture.destroy();
    fixture = TestBed.createComponent(CohortGeneralPageComponent);
    fixture.detectChanges();
    (
      fixture.debugElement.query(By.directive(GeneralSectionCardComponent))
        .componentInstance as GeneralSectionCardComponent
    ).setSectionExpanded(true);
    fixture.detectChanges();

    const restrictionText =
      (fixture.nativeElement as HTMLElement).querySelector('.section-restrictions')?.textContent ??
      '';
    expect(restrictionText).toContain('Restricciones de acceso');
    expect(restrictionText).toContain('Comisión 2W2');
    expect(restrictionText).toContain('10/10/2026');
    expect(restrictionText).toContain('20/10/2026');
    expect(restrictionText).toContain('Unidad 1');
  });

  it('loads and renders restrictions configured on subsections', () => {
    const subsection: SectionResponse = {
      ...sectionsService.section,
      id: 'subsection-1',
      title: 'Material teórico',
      parentSectionId: sectionsService.section.id,
      orderIndex: 1,
    };
    sectionsService.sectionItems.set([sectionsService.section, subsection]);
    restrictionsService.getRestrictions.mockImplementation(sectionId => {
      const configuration: SectionRestrictionConfiguration =
        sectionId === subsection.id
          ? {
              operator: 'ALL',
              onUnmet: 'LOCKED',
              conditions: [{ type: 'DATE', from: '2026-10-10', until: '2026-10-20' }],
            }
          : { operator: 'ALL', onUnmet: 'LOCKED', conditions: [] };
      return of(configuration);
    });

    fixture.destroy();
    fixture = TestBed.createComponent(CohortGeneralPageComponent);
    fixture.detectChanges();

    const disclosure = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      'app-general-section-card generic-disclosure',
    );
    if (disclosure) {
      (
        fixture.debugElement.query(By.directive(GeneralSectionCardComponent))
          .componentInstance as GeneralSectionCardComponent
      ).setSectionExpanded(true);
      fixture.detectChanges();
    }

    expect(restrictionsService.getRestrictions).toHaveBeenCalledWith(subsection.id);
    const subsectionCard = (fixture.nativeElement as HTMLElement).querySelector('.subsection-card');
    expect(subsectionCard?.querySelector('.section-restrictions')?.textContent).toContain(
      '10/10/2026',
    );
  });

  it('shows the section description only once the unit is open', () => {
    sectionsService.sectionItems.set([
      {
        ...sectionsService.section,
        settings: {
          ...sectionsService.section.settings,
          presentation: {
            ...sectionsService.section.settings.presentation,
            collapsedByDefault: true,
          },
        },
      },
    ]);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    const disclosure = compiled.querySelector<HTMLElement>(
      'app-general-section-card generic-disclosure',
    );
    const card = fixture.debugElement.query(By.directive(GeneralSectionCardComponent))
      .componentInstance as GeneralSectionCardComponent;

    expect(disclosure).toBeTruthy();
    expect(card.sectionExpanded()).toBe(false);
    expect(disclosure?.textContent).toContain('Unidad 1');
    expect(disclosure?.textContent).not.toContain('Fundamentos');

    card.sectionExpanded.set(true);
    fixture.detectChanges();
    expect(disclosure?.textContent).toContain('Fundamentos');
  });

  it('renders rich section descriptions without exposing HTML tags', () => {
    sectionsService.sectionItems.set([
      { ...sectionsService.section, description: '<p>Descripción enriquecida</p>' },
    ]);
    fixture.detectChanges();
    // The description opens the unit body, so the unit has to be open.
    (
      fixture.debugElement.query(By.directive(GeneralSectionCardComponent))
        .componentInstance as GeneralSectionCardComponent
    ).sectionExpanded.set(true);
    fixture.detectChanges();

    const description = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      '.section-description',
    );
    expect(description?.innerHTML).toContain('<p>Descripción enriquecida</p>');
    expect(description?.textContent).toBe('Descripción enriquecida');
  });

  it('shows section actions in a three-dot menu without expanding its details', async () => {
    sectionsService.sectionItems.set([
      {
        ...sectionsService.section,
        settings: {
          ...sectionsService.section.settings,
          presentation: {
            ...sectionsService.section.settings.presentation,
            collapsedByDefault: true,
          },
        },
      },
    ]);
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    const card = compiled.querySelector('.section-card');
    const disclosure = card?.querySelector<HTMLElement>('generic-disclosure');
    const menuSlot = card?.querySelector('.section-header-actions generic-dropdown');
    const menuTrigger = menuSlot?.querySelector<HTMLButtonElement>('button[aria-haspopup="menu"]');

    expect(
      (
        fixture.debugElement.query(By.directive(GeneralSectionCardComponent))
          .componentInstance as GeneralSectionCardComponent
      ).sectionExpanded(),
    ).toBe(false);
    expect(menuSlot).toBeTruthy();
    expect(disclosure?.contains(menuSlot ?? null)).toBe(true);
    expect(menuTrigger?.querySelector('generic-icon')).toBeTruthy();
    const triggerIcon = fixture.debugElement
      .query(By.css('.section-header-actions generic-dropdown'))
      ?.query(By.directive(GenericIcon))?.componentInstance as GenericIcon | undefined;
    expect(triggerIcon?.name()).toBe('more-vertical');

    menuTrigger?.click();
    await fixture.whenStable();
    fixture.detectChanges();

    const menu = TestBed.inject(OverlayContainer).getContainerElement();
    const menuItems = menu.querySelectorAll('[role="menuitem"]');
    expect(
      (
        fixture.debugElement.query(By.directive(GeneralSectionCardComponent))
          .componentInstance as GeneralSectionCardComponent
      ).sectionExpanded(),
    ).toBe(false);
    expect(menuItems.length).toBe(4);
    expect(menu.textContent).not.toContain('Reglas de la unidad');
    expect(menu.textContent).toContain('Ver');
    expect(menu.textContent).not.toContain('Subir recursos');
    expect(menu.textContent).not.toContain('Añadir subsección');
    expect(menu.textContent).toContain('Ocultar');
    expect(menu.textContent).toContain('Dar de baja');
  });

  it('opens the section editor page instead of a drawer', () => {
    const router = TestBed.inject(Router);
    const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const component = fixture.componentInstance;
    const section = component.sections()[0];

    component.openSectionSettings(section);

    const [commands, extras] = navigateSpy.mock.calls[0] ?? [];
    expect((commands as string[]).slice(-3)).toEqual(['sections', section.id, 'edit']);
    expect(extras?.queryParams).toHaveProperty('returnUrl');
  });

  it('opens the section creation page and comes back here', () => {
    const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    fixture.componentInstance.openCreateSection();

    const [commands, extras] = navigateSpy.mock.calls[0] ?? [];
    expect((commands as string[]).slice(-2)).toEqual(['section', 'new']);
    expect(extras?.queryParams).toHaveProperty('returnUrl');
  });

  it('groups a subsection under its parent and never offers a third nesting level', () => {
    const subsection: SectionResponse = {
      ...sectionsService.section,
      id: 'subsection-1',
      parentSectionId: sectionsService.section.id,
      title: 'Material teórico',
      orderIndex: 0,
    };
    sectionsService.sectionItems.set([subsection, sectionsService.section]);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const disclosure = host.querySelector<HTMLElement>(
      'app-general-section-card generic-disclosure',
    );
    if (disclosure) {
      (
        fixture.debugElement.query(By.directive(GeneralSectionCardComponent))
          .componentInstance as GeneralSectionCardComponent
      ).setSectionExpanded(true);
      fixture.detectChanges();
    }
    expect(fixture.componentInstance.sections()).toEqual([sectionsService.section]);
    expect(fixture.componentInstance.subsectionsFor(sectionsService.section.id)).toEqual([
      subsection,
    ]);
    expect(host.querySelector('.subsection-card')?.textContent).toContain('Material teórico');
  });

  it('navigates to the read-only section view', () => {
    const router = TestBed.inject(Router);
    const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    fixture.componentInstance.openSectionView(sectionsService.section);

    expect(navigateSpy).toHaveBeenCalledWith([
      '/courses',
      'cohort-200',
      'sections',
      sectionsService.section.id,
    ]);
  });

  it('opens the subsection page up to depth 5 and stops at depth 5', () => {
    const component = fixture.componentInstance;
    const root = sectionsService.section;
    const sub1: SectionResponse = { ...root, id: 'sub-1', parentSectionId: root.id };
    const sub2: SectionResponse = { ...root, id: 'sub-2', parentSectionId: 'sub-1' };
    const sub3: SectionResponse = { ...root, id: 'sub-3', parentSectionId: 'sub-2' };
    const sub4: SectionResponse = { ...root, id: 'sub-4', parentSectionId: 'sub-3' };

    sectionsService.sectionItems.set([root, sub1, sub2, sub3, sub4]);
    fixture.detectChanges();

    expect(component.getSectionDepth(root)).toBe(1);
    expect(component.getSectionDepth(sub1)).toBe(2);
    expect(component.getSectionDepth(sub3)).toBe(4);
    expect(component.getSectionDepth(sub4)).toBe(5);

    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    component.openSubsectionPage(sub3);
    expect(navigate).toHaveBeenCalledTimes(1);
    component.openSubsectionPage(sub4);
    expect(navigate).toHaveBeenCalledTimes(1);
  });

  it('opens the page that publishes a material in the subsection, coming back here', () => {
    const router = TestBed.inject(Router);
    const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const subsection: SectionResponse = {
      ...sectionsService.section,
      id: 'subsection-1',
      parentSectionId: sectionsService.section.id,
    };

    fixture.componentInstance.openSectionResources(subsection);

    expect(navigateSpy).toHaveBeenCalledWith(
      ['/courses', 'cohort-200', 'general', 'resources', 'new'],
      { queryParams: { sectionId: 'subsection-1', returnUrl: router.url } },
    );
  });

  it('reorders sections via drag and drop', () => {
    const section2: SectionResponse = {
      ...sectionsService.section,
      id: 'section-2',
      title: 'Unidad 2',
      orderIndex: 1,
    };
    sectionsService.sectionItems.set([sectionsService.section, section2]);
    fixture.detectChanges();

    const component = fixture.componentInstance;
    component.onSectionDrop({
      previousIndex: 0,
      currentIndex: 1,
    } as unknown as Parameters<typeof component.onSectionDrop>[0]);

    expect(sectionsService.reorderSections).toHaveBeenCalledWith('cohort-200', [
      'section-2',
      sectionsService.section.id,
    ]);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const renderedTitles = Array.from(
      host.querySelectorAll('app-general-section-card generic-disclosure .title-text'),
      (title: Element) => title.textContent?.trim(),
    );
    expect(renderedTitles).toEqual(['Unidad 2', 'Unidad 1']);
  });

  it('sends every section ID when reordering roots with nested and orphaned subsections', () => {
    const root = sectionsService.section;
    const root2 = { ...root, id: 'root-2', orderIndex: 2 };
    const child = { ...root, id: 'child', parentSectionId: root.id };
    const nested = { ...root, id: 'nested', parentSectionId: child.id };
    const orphan = { ...root, id: 'orphan', parentSectionId: 'missing-parent' };
    sectionsService.sectionItems.set([root, nested, root2, orphan, child]);
    fixture.detectChanges();

    const component = fixture.componentInstance;
    component.onSectionDrop({ previousIndex: 0, currentIndex: 1 } as unknown as Parameters<
      typeof component.onSectionDrop
    >[0]);

    expect(sectionsService.reorderSections).toHaveBeenCalledWith('cohort-200', [
      root2.id,
      root.id,
      child.id,
      nested.id,
      orphan.id,
    ]);
  });

  it('moves sections with five consecutive Alt shortcuts while saving and keeps their focus', async () => {
    const roots = Array.from({ length: 5 }, (_, index) => ({
      ...sectionsService.section,
      id: `section-${index}`,
      title: `Unidad ${index}`,
      orderIndex: index,
    }));
    sectionsService.sectionItems.set(roots);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const summary = host.querySelector<HTMLElement>(
      'app-general-section-card generic-disclosure button',
    )!;
    const expected = roots.map(section => section.id);
    const movedId = expected[0];
    const responses = [new Subject<undefined>(), new Subject<undefined>()];
    let requestIndex = 0;
    sectionsService.reorderSections.mockImplementation(() => responses[requestIndex++]);
    const expectOrder = (): void => {
      expect(
        Array.from(host.querySelectorAll<HTMLElement>('.section-item')).map(
          item => item.dataset['sectionId'],
        ),
      ).toEqual(expected);
      expect(document.activeElement).toBe(summary);
    };

    summary.focus();
    for (const direction of ['down', 'down', 'down', 'down', 'up']) {
      const from = expected.indexOf(movedId);
      const to = from + (direction === 'up' ? -1 : 1);
      expected.splice(from, 1);
      expected.splice(to, 0, movedId);
      const event = new KeyboardEvent('keydown', {
        key: direction === 'up' ? 'ArrowUp' : 'ArrowDown',
        altKey: true,
        bubbles: true,
        cancelable: true,
      });
      summary.dispatchEvent(event);
      expect(event.defaultPrevented).toBe(true);
      fixture.detectChanges();
      await fixture.whenStable();
      expectOrder();
      expect(requestIndex).toBe(1);
    }

    responses[0].next(undefined);
    responses[0].complete();
    expect(requestIndex).toBe(2);
    expect(sectionsService.reorderSections.mock.calls.at(-1)).toEqual(['cohort-200', expected]);
    responses[1].next(undefined);
    responses[1].complete();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.componentInstance.isReordering()).toBe(false);
    expectOrder();
  });

  it('releases the saved section order after refresh and honors insertions and external moves', () => {
    const root = sectionsService.section;
    const root2 = { ...root, id: 'root-2', orderIndex: 1 };
    sectionsService.sectionItems.set([root, root2]);
    fixture.detectChanges();
    const component = fixture.componentInstance;
    component.onSectionDrop({ previousIndex: 0, currentIndex: 1 } as unknown as Parameters<
      typeof component.onSectionDrop
    >[0]);
    fixture.detectChanges();
    expect(component.sections().map(section => section.id)).toEqual([root2.id, root.id]);

    // The response to the post-save refresh confirms the persisted order.
    sectionsService.sectionItems.set([
      { ...root2, orderIndex: 0 },
      { ...root, orderIndex: 2 },
    ]);
    fixture.detectChanges();
    const inserted = { ...root, id: 'new-section', orderIndex: 1 };
    sectionsService.sectionItems.update(sections => [...sections, inserted]);
    fixture.detectChanges();
    expect(component.sections().map(section => section.id)).toEqual([
      root2.id,
      inserted.id,
      root.id,
    ]);

    sectionsService.sectionItems.update(sections =>
      sections.map(section => ({
        ...section,
        orderIndex: section.id === root.id ? -1 : section.orderIndex,
      })),
    );
    fixture.detectChanges();
    expect(component.sections()[0].id).toBe(root.id);
  });

  it('does not move a section for shortcuts on controls inside its card', () => {
    const control = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      '.section-item button',
    )!;
    control.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'ArrowDown', altKey: true, bubbles: true }),
    );
    expect(sectionsService.reorderSections).not.toHaveBeenCalled();
  });

  it('keeps the visible drag affordance while the summary owns pointer reordering', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('.section-item[cdkDragHandle]')).toBeNull();
    expect(compiled.querySelector('.section-item .drag-handle')).toBeTruthy();
  });

  describe('roadmap synchronization on section mutations', () => {
    it('syncs sections quietly with roadmapStore after toggling section visibility', () => {
      const roadmapStore = TestBed.inject(RoadmapStore);
      const syncSpy = vi.spyOn(roadmapStore, 'syncSections');
      const component = fixture.componentInstance;

      component.toggleSectionVisibility(sectionsService.section);

      expect(sectionsService.updateSection).toHaveBeenCalled();
      expect(syncSpy).toHaveBeenCalledWith({ quiet: true });
    });

    it('syncs sections quietly with roadmapStore after deleting a section', () => {
      const roadmapStore = TestBed.inject(RoadmapStore);
      const syncSpy = vi.spyOn(roadmapStore, 'syncSections');
      const component = fixture.componentInstance;

      component.requestSectionDelete(sectionsService.section);
      component.confirmSectionDelete();

      expect(sectionsService.deleteSection).toHaveBeenCalled();
      expect(syncSpy).toHaveBeenCalledWith({ quiet: true });
    });

    it('syncs sections quietly with roadmapStore after reordering sections', () => {
      const roadmapStore = TestBed.inject(RoadmapStore);
      const syncSpy = vi.spyOn(roadmapStore, 'syncSections');
      const component = fixture.componentInstance;
      const section2: SectionResponse = {
        ...sectionsService.section,
        id: 'section-2',
        title: 'Unidad 2',
        orderIndex: 1,
      };
      sectionsService.sectionItems.set([sectionsService.section, section2]);
      fixture.detectChanges();

      component.onSectionDrop({
        previousIndex: 0,
        currentIndex: 1,
      } as unknown as Parameters<typeof component.onSectionDrop>[0]);

      expect(sectionsService.reorderSections).toHaveBeenCalled();
      expect(syncSpy).toHaveBeenCalledWith({ quiet: true });
    });
  });

  it('offers the roadmap editor from the content header for writers', () => {
    const compiled = fixture.nativeElement as HTMLElement;
    const roadmapButton = Array.from(
      compiled.querySelectorAll<HTMLElement>('.content-toolbar-actions generic-button'),
    ).find(button => button.textContent?.includes('Roadmap'));
    expect(roadmapButton).toBeTruthy();
    expect(compiled.querySelector('.assistant-fab')).toBeNull();
  });

  it('does not display professor assignment actions on the general page', () => {
    facade.setCohort({ ...mockCohort, professorRole: 'GESTOR' });
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.textContent).not.toContain('Asignar profesores');
    expect(compiled.querySelector('app-professor-assignment-modal')).toBeNull();
  });

  describe('roadmap selector for students', () => {
    function openAsStudent(roadmapId?: string): HTMLElement {
      facade.setCohort({ ...mockCohort, professorRole: undefined });
      facade.setMembership({
        courseCohortId: mockCohort.id,
        role: 'STUDENT',
        canRead: true,
        canWrite: false,
      });
      if (roadmapId) {
        queryParamsSubject.next(convertToParamMap({ roadmap: roadmapId }));
        mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ roadmap: roadmapId });
      }
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    it('offers every roadmap the student can see while the primary one is open', () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      const root = openAsStudent();

      const select = root.querySelector('.student-content-toolbar .roadmap-select');
      expect(select?.textContent).toContain('Roadmap principal');
      expect(select?.textContent).toContain('Práctico');
      expect(root.querySelector('.content-toolbar-filters .roadmap-select')).toBeNull();
      expect(root.querySelector('.commission-select')).toBeNull();
    });

    it('keeps the selector on a non-primary roadmap that has no units yet', () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      const root = openAsStudent('r-2');

      expect(fixture.componentInstance.cardSections()).toEqual([]);
      expect(root.querySelector('.student-content-toolbar')).toBeTruthy();
      expect(root.querySelector<HTMLSelectElement>('.roadmap-select select')?.value).toBe('r-2');
    });

    it('lets the student go back to the primary roadmap from an empty one', () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      const root = openAsStudent('r-2');
      const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      const select = root.querySelector<HTMLSelectElement>('.roadmap-select select');
      if (!select) throw new Error('The roadmap selector is not rendered');
      select.value = 'r-1';
      select.dispatchEvent(new Event('change'));

      expect(navigateSpy).toHaveBeenCalledWith([], {
        relativeTo: TestBed.inject(ActivatedRoute),
        queryParams: { roadmap: null },
        queryParamsHandling: 'merge',
      });
    });

    it('keeps the selector when the primary roadmap has no sections for the student', () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      sectionsService.sectionItems.set([]);
      const root = openAsStudent();

      expect(root.querySelector('.student-content-toolbar .roadmap-select')).toBeTruthy();
    });

    it('shows no selector when the student can see a single roadmap', () => {
      roadmapsList.set([PRIMARY_ROADMAP]);
      const root = openAsStudent();

      expect(root.querySelector('.student-content-toolbar')).toBeTruthy();
      expect(root.querySelector('.roadmap-select')).toBeNull();
    });

    it('leaves out the whole header when a single roadmap has nothing to list', () => {
      roadmapsList.set([PRIMARY_ROADMAP]);
      sectionsService.sectionItems.set([]);
      const root = openAsStudent();

      expect(root.querySelector('app-course-tab-header')).toBeNull();
      expect(root.querySelector('.student-content-toolbar')).toBeNull();
    });
  });

  describe('roadmap selector and switching for teachers (T-62.5)', () => {
    it('does not show the roadmap selector when the course has only 1 roadmap', () => {
      roadmapsList.set([PRIMARY_ROADMAP]);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      expect(compiled.querySelector('.roadmap-select')).toBeNull();
    });

    it('shows the roadmap selector in the header when there are 2 roadmaps', () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const header = compiled.querySelector('.tab-header-title-row');
      expect(header).toBeTruthy();
      const select = header?.querySelector('.roadmap-select');
      expect(select).toBeTruthy();
      expect(select?.textContent).toContain('Roadmap principal (principal)');
      expect(select?.textContent).toContain('Práctico');
      expect(compiled.querySelector('.content-toolbar-filters .roadmap-select')).toBeNull();
    });

    it('moves the roadmap selector to the content toolbar for a student', () => {
      facade.setCohort({ ...mockCohort, professorRole: undefined });
      facade.setMembership({
        courseCohortId: mockCohort.id,
        role: 'STUDENT',
        canRead: true,
        canWrite: false,
      });
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      const select = compiled.querySelector('.student-content-toolbar .roadmap-select');
      expect(select).toBeTruthy();
      expect(select?.textContent).toContain('Práctico');
      expect(compiled.querySelector('.content-toolbar-filters')).toBeNull();
    });

    it('navigates with ?roadmap=<rid> when choosing a non-primary roadmap', () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      fixture.detectChanges();

      const router = TestBed.inject(Router);
      const route = TestBed.inject(ActivatedRoute);
      const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      const component = fixture.componentInstance;
      component.onRoadmapChange('r-2');

      expect(navigateSpy).toHaveBeenCalledWith([], {
        relativeTo: route,
        queryParams: { roadmap: 'r-2' },
        queryParamsHandling: 'merge',
      });
    });

    it('removes ?roadmap from query params when choosing the primary roadmap', () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      fixture.detectChanges();

      const router = TestBed.inject(Router);
      const route = TestBed.inject(ActivatedRoute);
      const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

      const component = fixture.componentInstance;
      component.onRoadmapChange('r-1');

      expect(navigateSpy).toHaveBeenCalledWith([], {
        relativeTo: route,
        queryParams: { roadmap: null },
        queryParamsHandling: 'merge',
      });
    });

    it('renders the store units using app-general-section-card in section-list when a non-primary roadmap is selected', async () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      queryParamsSubject.next(convertToParamMap({ roadmap: 'r-2' }));
      mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ roadmap: 'r-2' });

      const store = TestBed.inject(RoadmapStore);
      store.open('cohort-200', 'r-2');
      store.addSection({ name: 'Unidad Práctica 1', xpThreshold: 0 });

      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      const compiled = fixture.nativeElement as HTMLElement;
      expect(compiled.querySelector('.section-list')).toBeTruthy();
      const cards = compiled.querySelectorAll('app-general-section-card');
      expect(cards.length).toBe(1);
      expect(cards[0].querySelector('.title-text')?.textContent).toContain('Unidad Práctica 1');
      expect(compiled.querySelector('.roadmap-units-list')).toBeNull();
      expect(compiled.querySelector('.roadmap-unit-card')).toBeNull();
    });

    it('calls roadmapStore.removeSection and delays success until onOk in non-primary mode', async () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      queryParamsSubject.next(convertToParamMap({ roadmap: 'r-2' }));
      mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ roadmap: 'r-2' });

      const store = TestBed.inject(RoadmapStore);
      store.open('cohort-200', 'r-2');
      store.addSection({ name: 'Unidad Para Borrar', xpThreshold: 0 });

      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      const unit = store.sections().find(s => s.name === 'Unidad Para Borrar');
      expect(unit).toBeTruthy();

      let capturedOnOk: (() => void) | undefined;
      const removeSpy = vi.spyOn(store, 'removeSection').mockImplementation((_id, onOk) => {
        capturedOnOk = onOk;
      });

      const component = fixture.componentInstance;
      const targetSection = component.cardSections().find(s => s.id === unit?.id);
      expect(targetSection).toBeTruthy();

      component.requestSectionDelete(targetSection!);
      expect(component.deleteSectionTarget()).toBe(targetSection);

      component.confirmSectionDelete();
      expect(removeSpy).toHaveBeenCalledWith(unit!.id, expect.any(Function), expect.any(Function));
      expect(sectionsService.deleteSection).not.toHaveBeenCalled();

      // Before onOk runs the modal stays busy
      expect(component.isDeletingSection()).toBe(true);
      expect(component.deleteSectionTarget()).toBe(targetSection);

      // Once onOk runs the modal closes; the store toasts the success, the page announces it
      capturedOnOk?.();
      expect(component.isDeletingSection()).toBe(false);
      expect(component.deleteSectionTarget()).toBeNull();
      expect(component.sectionStatus()).toContain('Unidad Para Borrar');
    });

    it('reorders sections via roadmapStore.reorderSections in non-primary roadmap mode', async () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      queryParamsSubject.next(convertToParamMap({ roadmap: 'r-2' }));
      mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ roadmap: 'r-2' });

      const store = TestBed.inject(RoadmapStore);
      store.open('cohort-200', 'r-2');
      store.addSection({ name: 'Unidad A', xpThreshold: 0 });
      store.addSection({ name: 'Unidad B', xpThreshold: 0 });

      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      const component = fixture.componentInstance;
      expect(component.isNonPrimaryRoadmap()).toBe(true);

      const initialIds = component.cardSections().map(s => s.id);
      expect(initialIds.length).toBeGreaterThanOrEqual(2);
      const reorderSpy = vi.spyOn(store, 'reorderSections');

      component.onSectionDrop({
        previousIndex: 0,
        currentIndex: 1,
        item: {} as never,
        container: {} as never,
        previousContainer: {} as never,
        isPointerOverContainer: true,
        distance: { x: 0, y: 10 },
        dropPoint: { x: 0, y: 10 },
        event: {} as never,
      });

      const expectedOrderedIds = [...initialIds];
      const [moved] = expectedOrderedIds.splice(0, 1);
      expectedOrderedIds.splice(1, 0, moved);

      expect(sectionsService.reorderSections).not.toHaveBeenCalled();
      expect(reorderSpy).toHaveBeenCalledWith(
        expectedOrderedIds,
        expect.any(Function),
        expect.any(Function),
      );
    });

    it('toggles OWN unit visibility through the roadmap API, not Courses', () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      queryParamsSubject.next(convertToParamMap({ roadmap: 'r-2' }));
      mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ roadmap: 'r-2' });
      const store = TestBed.inject(RoadmapStore);
      store.open('cohort-200', 'r-2');
      const updateVisibility = vi.spyOn(store, 'updateSectionVisibility');
      fixture.detectChanges();

      fixture.componentInstance.toggleSectionVisibility(sectionsService.section);

      expect(updateVisibility).toHaveBeenCalledWith(
        sectionsService.section.id,
        false,
        expect.any(Function),
        expect.any(Function),
      );
      expect(sectionsService.updateSection).not.toHaveBeenCalled();
    });

    it('explains that Courses controls visibility when the roadmap API rejects a mirrored unit', () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      queryParamsSubject.next(convertToParamMap({ roadmap: 'r-2' }));
      mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ roadmap: 'r-2' });
      const store = TestBed.inject(RoadmapStore);
      store.open('cohort-200', 'r-2');
      vi.spyOn(store, 'updateSectionVisibility').mockImplementation(
        (_sectionId, _isVisible, _onOk, onError) =>
          onError?.({ code: 'section.visibility-from-courses' }),
      );
      fixture.detectChanges();

      fixture.componentInstance.toggleSectionVisibility(sectionsService.section);

      expect(toastMessages().join(' ')).toContain('Cambiá su visibilidad desde Cursos');
    });

    it('renders Visible and Oculta badges for non-primary roadmap units based on visible property (D-3)', async () => {
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      queryParamsSubject.next(convertToParamMap({ roadmap: 'r-2' }));
      mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ roadmap: 'r-2' });

      const store = TestBed.inject(RoadmapStore);
      store.open('cohort-200', 'r-2');
      store.addSection({ name: 'Unidad Visible', xpThreshold: 0 });
      store.addSection({ name: 'Unidad Oculta', xpThreshold: 0 });

      try {
        const raw = localStorage.getItem('roadmap-mock-v3:cohort-200');
        if (raw) {
          const rm = JSON.parse(raw) as Roadmap;
          const hid = rm.sections.find(s => s.name === 'Unidad Oculta');
          if (hid) hid.visible = false;
          localStorage.setItem('roadmap-mock-v3:cohort-200', JSON.stringify(rm));
        }
      } catch {
        /* ignore */
      }
      const port = TestBed.inject(RoadmapDataPort) as InMemoryRoadmapAdapter;
      const memRm = (port as unknown as { roadmaps: Map<string, Roadmap> }).roadmaps?.get(
        'cohort-200',
      );
      const hidMem = memRm?.sections.find(s => s.name === 'Unidad Oculta');
      if (hidMem) hidMem.visible = false;

      store.reload();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      const component = fixture.componentInstance;
      const sections = component.cardSections();
      const visibleSection = sections.find(s => s.title === 'Unidad Visible');
      const hiddenSection = sections.find(s => s.title === 'Unidad Oculta');

      expect(visibleSection?.isVisible).toBe(true);
      expect(hiddenSection?.isVisible).toBe(false);

      const cards = (fixture.nativeElement as HTMLElement).querySelectorAll(
        'app-general-section-card',
      );
      expect(cards.length).toBeGreaterThanOrEqual(2);
      const badges = Array.from(cards).map(card =>
        card
          .querySelector('generic-disclosure generic-badge[disclosurebadges]')
          ?.textContent?.trim(),
      );
      expect(badges).toContain('Visible');
      expect(badges).toContain('Oculta');
    });

    it('openSectionInRoadmap carries ?roadmap=<rid> in non-primary mode and omits it in primary mode (D-2)', () => {
      const router = TestBed.inject(Router);
      const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
      const component = fixture.componentInstance;

      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      queryParamsSubject.next(convertToParamMap({ roadmap: 'r-2' }));
      mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ roadmap: 'r-2' });
      fixture.detectChanges();

      const targetSection: SectionResponse = {
        id: 'sec-1',
        courseCohortId: 'cohort-200',
        title: 'Sección 1',
        description: '',
        orderIndex: 0,
        isVisible: true,
        isActive: true,
        activeActivityCount: 0,
        settings: {} as never,
        createdAt: '',
        updatedAt: '',
      };

      component.openSectionInRoadmap(targetSection);
      expect(navigateSpy).toHaveBeenCalledWith(['/roadmap/play', 'cohort-200', 'sec-1'], {
        queryParams: { group: 'group-1', roadmap: 'r-2' },
      });

      queryParamsSubject.next(convertToParamMap({}));
      mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({});
      fixture.detectChanges();

      component.openSectionInRoadmap(targetSection);
      expect(navigateSpy).toHaveBeenCalledWith(['/roadmap/play', 'cohort-200', 'sec-1'], {
        queryParams: { group: 'group-1' },
      });
    });

    describe('onAssistantChosen (N-14)', () => {
      it('routes all five kinds for a Courses-backed unit and an OWN unit on the primary roadmap', () => {
        const router = TestBed.inject(Router);
        const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
        const store = TestBed.inject(RoadmapStore);
        const handoffService = TestBed.inject(ResourceWizardHandoffService);
        const component = fixture.componentInstance;
        vi.spyOn(store, 'sectionById').mockImplementation(id => {
          if (id === 'unit-courses') {
            return {
              id: 'unit-courses',
              name: 'Unidad Courses',
              courseSectionId: 'sec-courses',
              xpThreshold: 0,
              order: 1,
              activities: [
                {
                  id: 'act-1',
                  name: 'Apunte 1',
                  type: 'theory',
                  isMandatory: true,
                  positionX: 0,
                  positionY: 0,
                },
              ],
            };
          }
          if (id === 'unit-own') {
            return {
              id: 'unit-own',
              name: 'Unidad OWN',
              xpThreshold: 0,
              order: 2,
              activities: [
                {
                  id: 'act-own',
                  name: 'Lectura OWN',
                  type: 'theory',
                  isMandatory: true,
                  positionX: 0,
                  positionY: 0,
                },
              ],
            };
          }
          return undefined;
        });

        component.onAssistantChosen({ kind: 'section', sectionId: '' });
        const [sectionCommands, sectionExtras] = navigateSpy.mock.calls.at(-1) ?? [];
        expect(sectionCommands).toEqual(['/courses', 'cohort-200', 'general', 'section', 'new']);
        expect(sectionExtras?.queryParams?.['returnUrl']).toBe(router.url);

        // Resource: Courses-backed vs OWN -> shared resource-wizard page with handoff (N-19)
        component.onAssistantChosen({ kind: 'resource', sectionId: 'unit-courses' });
        const coursesHandoff = handoffService.take();
        expect(coursesHandoff?.edit).toBeNull();
        expect(coursesHandoff?.unitRows.map(row => row.id)).toEqual(['act-1']);
        expect(navigateSpy).toHaveBeenLastCalledWith(
          ['/courses', 'cohort-200', 'general', 'sections', 'sec-courses', 'resource-wizard'],
          {
            queryParams: {
              nodeUnitId: 'unit-courses',
              roadmapId: store.roadmapId(),
              group: store.selectedGroupId(),
              returnUrl: withFragment(router.url, 'section-sec-courses'),
            },
            state: coursesHandoff,
          },
        );

        component.onAssistantChosen({ kind: 'resource', sectionId: 'unit-own' });
        const ownHandoff = handoffService.take();
        expect(ownHandoff?.edit).toBeNull();
        expect(ownHandoff?.unitRows.map(row => row.id)).toEqual(['act-own']);
        expect(navigateSpy).toHaveBeenLastCalledWith(
          ['/courses', 'cohort-200', 'general', 'resource-wizard'],
          {
            queryParams: {
              nodeUnitId: 'unit-own',
              roadmapId: store.roadmapId(),
              group: store.selectedGroupId(),
              returnUrl: withFragment(router.url, 'section-unit-own'),
            },
            state: ownHandoff,
          },
        );

        // Repository: Courses-backed vs OWN (even on primary roadmap)
        component.onAssistantChosen({ kind: 'repository', sectionId: 'unit-courses' });
        expect(navigateSpy).toHaveBeenLastCalledWith(
          ['/courses', 'cohort-200', 'general', 'sections', 'sec-courses', 'repository'],
          { queryParams: { returnUrl: router.url } },
        );

        component.onAssistantChosen({ kind: 'repository', sectionId: 'unit-own' });
        expect(navigateSpy).toHaveBeenLastCalledWith(
          ['/courses', 'cohort-200', 'general', 'repository'],
          {
            queryParams: {
              returnUrl: router.url,
              roadmapId: store.roadmapId(),
              nodeUnitId: 'unit-own',
            },
          },
        );

        // Challenge: Courses-backed vs OWN
        component.onAssistantChosen({ kind: 'challenge', sectionId: 'unit-courses' });
        expect(navigateSpy).toHaveBeenLastCalledWith(
          ['/courses', 'cohort-200', 'general', 'sections', 'sec-courses', 'challenge', 'new'],
          {
            queryParams: {
              nodeUnitId: 'unit-courses',
              roadmapId: store.roadmapId(),
              group: store.selectedGroupId(),
              returnUrl: router.url,
            },
          },
        );

        component.onAssistantChosen({ kind: 'challenge', sectionId: 'unit-own' });
        expect(navigateSpy).toHaveBeenLastCalledWith(
          ['/courses', 'cohort-200', 'general', 'challenge', 'new'],
          {
            queryParams: {
              nodeUnitId: 'unit-own',
              roadmapId: store.roadmapId(),
              group: store.selectedGroupId(),
              returnUrl: router.url,
            },
          },
        );

        // Subsection: Courses-backed vs OWN
        component.onAssistantChosen({ kind: 'subsection', sectionId: 'unit-courses' });
        expect(navigateSpy).toHaveBeenLastCalledWith(
          ['/courses', 'cohort-200', 'general', 'sections', 'sec-courses', 'subsection', 'new'],
          {
            queryParams: {
              nodeUnitId: 'unit-courses',
              roadmapId: store.roadmapId(),
              group: store.selectedGroupId(),
              returnUrl: router.url,
            },
          },
        );

        component.onAssistantChosen({ kind: 'subsection', sectionId: 'unit-own' });
        expect(navigateSpy).toHaveBeenLastCalledWith(
          ['/courses', 'cohort-200', 'general', 'subsection', 'new'],
          {
            queryParams: {
              nodeUnitId: 'unit-own',
              roadmapId: store.roadmapId(),
              group: store.selectedGroupId(),
              returnUrl: router.url,
            },
          },
        );
      });

      it('adds roadmapId and nodeUnitId when opening repository for a Courses-backed unit in a non-primary roadmap', () => {
        roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
        queryParamsSubject.next(convertToParamMap({ roadmap: 'r-2' }));
        mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ roadmap: 'r-2' });
        const store = TestBed.inject(RoadmapStore);
        store.open('cohort-200', 'r-2');
        fixture.detectChanges();

        const router = TestBed.inject(Router);
        const navigateSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
        vi.spyOn(store, 'sectionById').mockReturnValue({
          id: 'unit-mirrored',
          name: 'Unidad espejo',
          courseSectionId: 'sec-courses',
          xpThreshold: 0,
          order: 1,
          activities: [],
        });

        fixture.componentInstance.onAssistantChosen({
          kind: 'repository',
          sectionId: 'unit-mirrored',
        });

        expect(navigateSpy).toHaveBeenCalledWith(
          ['/courses', 'cohort-200', 'general', 'sections', 'sec-courses', 'repository'],
          {
            queryParams: {
              returnUrl: router.url,
              roadmapId: 'r-2',
              nodeUnitId: 'unit-mirrored',
            },
          },
        );
      });
    });
  });

  describe('commission-filtered roadmaps (F7)', () => {
    it('has no "all groups" choice with a single group: it hides the selector and applies that group', () => {
      roadmapsList.set([
        PRIMARY_ROADMAP,
        { ...PRACTICE_ROADMAP, visibleToAll: false, groupIds: ['group-2'] },
      ]);
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).querySelector('.commission-select')).toBeNull();
      expect(fixture.componentInstance.selectedGroupId()).toBe('group-1');
      expect(fixture.componentInstance.visibleRoadmaps().map(roadmap => roadmap.roadmapId)).toEqual(
        ['r-1'],
      );
    });

    it('keeps the commission selector available when only a non-primary roadmap is visible', () => {
      groupsService.groupsValue.set([
        { id: 'group-1', courseCohortId: 'cohort-200', name: 'Comisión 2W1' },
        { id: 'group-2', courseCohortId: 'cohort-200', name: 'Comisión 2W2' },
      ]);
      roadmapsList.set([
        { ...PRIMARY_ROADMAP, visibleToAll: false, groupIds: ['group-2'] },
        { ...PRACTICE_ROADMAP, visibleToAll: false, groupIds: ['group-1'] },
      ]);
      queryParamsSubject.next(convertToParamMap({ group: 'group-1' }));
      mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ group: 'group-1' });
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;
      const commissionSelect = root.querySelector<HTMLSelectElement>('.commission-select select');

      expect(fixture.componentInstance.visibleRoadmaps().map(roadmap => roadmap.roadmapId)).toEqual(
        ['r-2'],
      );
      expect(fixture.componentInstance.canViewRestrictions()).toBe(false);
      expect(groupsService.cohortIdSignal()).toBe('cohort-200');
      expect(commissionSelect).toBeTruthy();
      expect(commissionSelect?.value).toBe('group-1');
      expect(commissionSelect?.textContent).toContain('Comisión 2W1');
      expect(commissionSelect?.textContent).toContain('Comisión 2W2');
    });

    it('keeps every roadmap in the default all-commissions view', () => {
      groupsService.groupsValue.set([
        { id: 'group-1', courseCohortId: 'cohort-200', name: 'Comisión 2W1' },
        { id: 'group-2', courseCohortId: 'cohort-200', name: 'Comisión 2W2' },
      ]);
      roadmapsList.set([PRIMARY_ROADMAP, PRACTICE_ROADMAP]);
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('.roadmap-select')?.textContent).toContain('Práctico');
      const groupSelect = root.querySelector('.commission-select');
      expect(groupSelect).toBeTruthy();
      expect(groupSelect?.getAttribute('label')).toBeNull();
      expect(groupSelect?.querySelector('select')?.getAttribute('aria-label')).toBe('Grupo');
    });

    it('filters to roadmaps visible to the selected commission', () => {
      groupsService.groupsValue.set([
        { id: 'group-1', courseCohortId: 'cohort-200', name: 'Comisión 2W1' },
        { id: 'group-2', courseCohortId: 'cohort-200', name: 'Comisión 2W2' },
      ]);
      roadmapsList.set([
        PRIMARY_ROADMAP,
        { ...PRACTICE_ROADMAP, visibleToAll: false, groupIds: ['group-2'] },
      ]);
      queryParamsSubject.next(convertToParamMap({ group: 'group-1' }));
      mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ group: 'group-1' });
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('.roadmap-select')).toBeNull();
      expect(root.querySelector<HTMLSelectElement>('.commission-select select')?.value).toBe(
        'group-1',
      );
    });

    it('changes to a visible roadmap when the current one is hidden for the selected commission', () => {
      roadmapsList.set([
        PRIMARY_ROADMAP,
        { ...PRACTICE_ROADMAP, visibleToAll: false, groupIds: ['group-2'] },
      ]);
      queryParamsSubject.next(convertToParamMap({ roadmap: 'r-2' }));
      mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ roadmap: 'r-2' });
      fixture.detectChanges();
      const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      fixture.componentInstance.onGroupChange('group-1');

      expect(navigateSpy).toHaveBeenCalledWith(
        [],
        expect.objectContaining({
          queryParams: { group: 'group-1', roadmap: null },
        }),
      );
    });

    it('shows a warning instead of the roadmap list when a commission has no visible roadmaps', () => {
      roadmapsList.set([
        { ...PRIMARY_ROADMAP, visibleToAll: false, groupIds: [] },
        { ...PRACTICE_ROADMAP, visibleToAll: false, groupIds: ['group-2'] },
      ]);
      queryParamsSubject.next(convertToParamMap({ group: 'group-1' }));
      mockActivatedRoute.snapshot.queryParamMap = convertToParamMap({ group: 'group-1' });
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('generic-empty-state')).toBeTruthy();
      expect(root.querySelector('.section-list')).toBeNull();
    });

    it('tells a student with no visible roadmap only after the list loads', () => {
      facade.setMembership({
        courseCohortId: mockCohort.id,
        role: 'STUDENT',
        canRead: true,
        canWrite: false,
      });
      roadmapsList.set([]);
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('generic-empty-state')).toBeTruthy();
      expect(root.querySelector('generic-callout[tone="danger"]')).toBeNull();
    });

    it('shows a failed roadmap list as an error with a retry, not as an empty state', () => {
      facade.setMembership({
        courseCohortId: mockCohort.id,
        role: 'STUDENT',
        canRead: true,
        canWrite: false,
      });
      roadmapsList.set(undefined);
      roadmapsError.set(new Error('403'));
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      const component = fixture.componentInstance;

      expect(component.hasNoVisibleRoadmaps()).toBe(false);
      expect(root.querySelector('generic-empty-state')).toBeNull();
      expect(root.querySelector('generic-callout[tone="danger"]')).toBeTruthy();

      root.querySelector<HTMLElement>('generic-callout[tone="danger"] generic-button')?.click();
      expect(component.roadmapsResource.reload).toHaveBeenCalled();
    });

    it('does not show a commission selector when the course has no commissions', () => {
      groupsService.groupsValue.set([]);
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('.commission-select')).toBeNull();
    });
  });

  describe('recovery nodes of the sections list', () => {
    it('does not show a global recovery warning: the pending row lives in the section', () => {
      const store = TestBed.inject(RoadmapStore);
      store.open(COURSE_SEED_ID);
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('.recovery-hint')).toBeNull();
      expect(root.querySelector('generic-callout[data-recovery]')).toBeNull();
    });

    it('opens the first pending recovery once a resumed import finishes', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const pending = (id: string, sectionId: string): RecoveryJob =>
        ({ id, sectionId, status: 'READY_FOR_REVIEW', modality: 'THEORETICAL' }) as RecoveryJob;
      const jobs = [pending('job-1', 'section-1'), pending('job-2', 'section-2')];
      vi.spyOn(TestBed.inject(RecoveryService), 'listJobs').mockReturnValue(of(jobs));
      // Without a cohort open the store does not read; the jobs it already holds are the ones left.
      TestBed.inject(RecoveryStore).jobs.set(jobs);

      TestBed.inject(RecoveryStore).jobsSettled.set(true);

      fixture.componentInstance.onResumedImportFinished();
      fixture.detectChanges();

      expect(navigate).toHaveBeenCalledWith(
        ['/courses', mockCohort.id, 'general', 'challenge', 'new'],
        expect.objectContaining({
          queryParams: expect.objectContaining({
            nodeUnitId: 'section-1',
            recoveryJobId: 'job-1',
            recoveryQueue: 'job-2:section-2:THEORETICAL',
          }) as unknown,
        }),
      );
    });
  });
});

describe('CohortGeneralPageComponent empty sections', () => {
  it('renders the institutional empty state with a create action for writers', async () => {
    const emptyPage: SectionPageResponse = {
      content: [],
      page: 0,
      size: 50,
      totalElements: 0,
      totalPages: 0,
    };
    const emptyResource = {
      value: () => emptyPage,
      hasValue: () => true,
      isLoading: () => false,
      error: () => undefined,
      reload: vi.fn<() => void>(),
    } as unknown as HttpResourceRef<SectionPageResponse | undefined>;
    const sectionsStub = {
      listCohortSections: vi.fn(() => emptyResource),
      updateSection: vi.fn(() => of(new SectionsServiceStub().section)),
      replaceSectionSettings: vi.fn(() => of(DEFAULT_SECTION_SETTINGS_RESPONSE)),
    };

    await TestBed.configureTestingModule({
      imports: [CohortGeneralPageComponent],
      providers: [
        { provide: PermissionsService, useValue: permissionsStub },
        provideSpanishI18n(),
        provideRoadmapEditorTesting(),
        provideRouter([]),
        CohortContextFacade,
        { provide: CoursesService, useValue: new CoursesServiceStub() },
        { provide: SectionsService, useValue: sectionsStub },
        { provide: ExternalGroupsService, useClass: ExternalGroupsServiceStub },
        {
          provide: CourseImportApi,
          useValue: { findOpenByCohort: vi.fn(() => of([])), get: vi.fn() },
        },
      ],
    }).compileComponents();

    const cohort: CourseCohortDetail = {
      id: 'cohort-200',
      courseBaseId: 'base-1',
      courseBaseName: 'Programación IV',
      status: 'ACTIVE',
      startDate: '2026-03-01',
      endDate: '2026-07-15',
      invitationCode: 'PROG4-2026',
      professorRole: 'PROFESSOR',
    };
    const context = TestBed.inject(CohortContextFacade);
    context.setCohort(cohort);
    context.setMembership({
      courseCohortId: cohort.id,
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });

    const emptyFixture = TestBed.createComponent(CohortGeneralPageComponent);
    emptyFixture.detectChanges();

    const compiled = emptyFixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('generic-empty-state')).toBeTruthy();
    expect(compiled.textContent).toContain('Todavía no hay secciones');

    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const createButton = Array.from(
      compiled.querySelectorAll<HTMLElement>('generic-empty-state generic-button'),
    ).find(button => button.textContent?.includes('Nueva sección'))!;
    createButton.click();
    emptyFixture.detectChanges();

    expect(navigate.mock.calls[0]?.[0]).toEqual(expect.arrayContaining(['section', 'new']));

    // The roadmap of the cohort is edited from here: one yellow button leads to the editor.
    expect(compiled.textContent).toContain('Roadmap');
    expect(compiled.textContent).not.toContain('Más acciones');
    expect(compiled.querySelector('app-roadmap-course-status')).toBeTruthy();
  });
});

describe('CohortGeneralPageComponent course import banner', () => {
  const cohort: CourseCohortDetail = {
    id: 'cohort-300',
    courseBaseId: 'base-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-03-01',
    endDate: '2026-07-15',
    invitationCode: 'PROG4-2026',
    professorRole: 'PROFESSOR',
  };
  const openImport = {
    importId: 'imp-open-1',
    cohortId: 'cohort-300',
    status: 'INCOMPLETE',
    sectionIds: {},
    materialIds: {},
    steps: [{ stepKey: 'challenge:d1', status: 'DONE' }],
  } as unknown as CourseImportResponse;
  const emptyPage: SectionPageResponse = {
    content: [],
    page: 0,
    size: 50,
    totalElements: 0,
    totalPages: 0,
  };
  const emptyResource = {
    value: () => emptyPage,
    hasValue: () => true,
    isLoading: () => false,
    error: () => undefined,
    reload: vi.fn<() => void>(),
  } as unknown as HttpResourceRef<SectionPageResponse | undefined>;

  type Stub = ReturnType<typeof vi.fn>;
  interface RenderedBanner {
    readonly fixture: ComponentFixture<CohortGeneralPageComponent>;
    readonly importApi: { readonly findOpenByCohort: Stub; readonly get: Stub };
    readonly orchestrator: { readonly start: Stub; readonly resume: Stub };
  }

  async function render(options: {
    flag: boolean;
    open: readonly CourseImportResponse[];
  }): Promise<RenderedBanner> {
    const importApi = {
      findOpenByCohort: vi.fn(() => of(options.open)),
      get: vi.fn(() => of(openImport)),
    };
    const orchestrator = { start: vi.fn(), resume: vi.fn(() => new Subject()) };
    const sectionsStub = {
      listCohortSections: vi.fn(() => emptyResource),
      updateSection: vi.fn(() => of({})),
      replaceSectionSettings: vi.fn(() => of(DEFAULT_SECTION_SETTINGS_RESPONSE)),
    };

    await TestBed.configureTestingModule({
      imports: [CohortGeneralPageComponent],
      providers: [
        { provide: PermissionsService, useValue: permissionsStub },
        provideSpanishI18n(),
        provideRoadmapEditorTesting(),
        provideRouter([]),
        CohortContextFacade,
        { provide: CoursesService, useValue: new CoursesServiceStub() },
        { provide: SectionsService, useValue: sectionsStub },
        { provide: ExternalGroupsService, useClass: ExternalGroupsServiceStub },
        { provide: CourseImportApi, useValue: importApi },
        { provide: CourseImportOrchestrator, useValue: orchestrator },
        { provide: COURSE_JSON_IMPORT_ENABLED, useValue: options.flag },
      ],
    }).compileComponents();

    const context = TestBed.inject(CohortContextFacade);
    context.setCohort(cohort);
    context.setMembership({
      courseCohortId: cohort.id,
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });

    const fixture = TestBed.createComponent(CohortGeneralPageComponent);
    fixture.detectChanges();
    return { fixture, importApi, orchestrator };
  }

  it('offers to resume an open import to a teacher who can edit the course', async () => {
    const { fixture, importApi } = await render({ flag: true, open: [openImport] });

    expect(importApi.findOpenByCohort).toHaveBeenCalledWith('cohort-300');
    const banner = fixture.debugElement.query(By.css('.course-import-banner'));
    expect(banner).not.toBeNull();
    expect((banner.nativeElement as HTMLElement).textContent).toContain('Importación incompleta');
  });

  it('resumes the same import when Reintentar is pressed', async () => {
    const { fixture, orchestrator } = await render({ flag: true, open: [openImport] });

    const retry = fixture.debugElement.query(By.css('.course-import-banner generic-button'));
    (retry.nativeElement as HTMLElement).click();
    fixture.detectChanges();

    expect(orchestrator.resume).toHaveBeenCalledWith('imp-open-1');
    expect(fixture.debugElement.query(By.css('app-course-import-run'))).not.toBeNull();
  });

  it('lets the page be left right away when no import runs', async () => {
    const { fixture } = await render({ flag: true, open: [openImport] });

    expect(fixture.componentInstance.canLeave()).toBe(true);
    expect(fixture.componentInstance.leaveImportConfirmOpen()).toBe(false);
  });

  it('asks before leaving while a resumed import runs, and follows the answer', async () => {
    const { fixture } = await render({ flag: true, open: [openImport] });
    const page = fixture.componentInstance;
    page.resumeImport('imp-open-1');
    fixture.detectChanges();

    const cancelled = page.canLeave();
    expect(cancelled).toBeInstanceOf(Promise);
    expect(page.leaveImportConfirmOpen()).toBe(true);
    page.cancelLeaveImport();
    await expect(cancelled).resolves.toBe(false);

    const confirmed = page.canLeave();
    page.confirmLeaveImport();
    await expect(confirmed).resolves.toBe(true);
  });

  it('shows no banner when the cohort has no open import', async () => {
    const { fixture } = await render({ flag: true, open: [] });

    expect(fixture.debugElement.query(By.css('.course-import-banner'))).toBeNull();
  });

  describe('an import an agent prepared', () => {
    const agentImport = {
      ...openImport,
      importId: 'imp-agent',
      createdByAgent: true,
      payload: {
        format: 'tpi.course-create/v1',
        subject: { id: 'base-1' },
        cohort: { displayName: 'Cohorte 2026' },
        units: [],
      },
    } as unknown as CourseImportResponse;

    it('shows the assistant banner with its summary and switch, not the generic retry', async () => {
      const { fixture } = await render({ flag: true, open: [agentImport] });

      const banner = fixture.debugElement.query(By.css('.course-import-agent'));
      expect(banner).not.toBeNull();
      const text = (banner.nativeElement as HTMLElement).textContent ?? '';
      expect(text).toContain('El asistente preparó este curso');
      expect(text).toContain(
        'Unidades: 0 · Secciones: 0 · Desafíos teóricos: 0 · Desafíos prácticos: 0.',
      );
      expect(
        fixture.debugElement.query(By.css('.course-import-agent generic-switch')),
      ).not.toBeNull();
    });

    it('does not start the run when the page loads', async () => {
      const { fixture, orchestrator } = await render({ flag: true, open: [agentImport] });

      expect(orchestrator.resume).not.toHaveBeenCalled();
      expect(fixture.debugElement.query(By.css('app-course-import-run'))).toBeNull();
    });

    it('starts with the publication off and a button that does not promise to publish', async () => {
      const { fixture } = await render({ flag: true, open: [agentImport] });

      expect(fixture.componentInstance.agentPublish()).toBe(false);
      const button = fixture.debugElement.query(By.css('.course-import-agent generic-button'));
      expect((button.nativeElement as HTMLElement).textContent).not.toContain('publicar');

      fixture.componentInstance.agentPublish.set(true);
      fixture.detectChanges();
      expect((button.nativeElement as HTMLElement).textContent).toContain('publicar');
    });

    it('starts the run from its complete button, with the publication switch of the banner', async () => {
      const { fixture, orchestrator } = await render({ flag: true, open: [agentImport] });
      fixture.componentInstance.agentPublish.set(true);
      fixture.detectChanges();

      const button = fixture.debugElement.query(By.css('.course-import-agent generic-button'));
      (button.nativeElement as HTMLElement).click();
      fixture.detectChanges();

      expect(orchestrator.resume).toHaveBeenCalledWith('imp-agent', { publish: true });
      expect(fixture.debugElement.query(By.css('app-course-import-run'))).not.toBeNull();
    });
  });

  it('does not look for imports when the JSON import is off', async () => {
    const { fixture, importApi } = await render({ flag: false, open: [openImport] });

    expect(importApi.findOpenByCohort).not.toHaveBeenCalled();
    expect(fixture.debugElement.query(By.css('.course-import-banner'))).toBeNull();
  });
});
