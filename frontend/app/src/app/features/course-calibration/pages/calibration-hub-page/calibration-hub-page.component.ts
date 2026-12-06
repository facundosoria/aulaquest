import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericDisclosure,
  GenericIcon,
  GenericIconName,
  GenericListItem,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { TOrPipe, TPipe } from '../../../../core/i18n';
import { OrganizationScopedStorageService } from '../../../../core/organization/organization-scoped-storage.service';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import { CourseAiHeaderComponent } from '../../../courses/ui/course-ai-header/course-ai-header.component';
import { CourseAiSectionNavComponent } from '../../../courses/ui/course-ai-section-nav/course-ai-section-nav.component';
import { TeacherRulesPanelComponent } from '../../ui/teacher-rules-panel/teacher-rules-panel.component';
import { EvaluatorChangeNoticeHostComponent } from '../evaluator-change-notice-host/evaluator-change-notice-host.component';
import { BundleLoaderComponent } from '../../ui/bundle-loader/bundle-loader.component';
import { CourseChallengesSectionComponent } from '../../ui/course-challenges-section/course-challenges-section.component';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { AuthoringMode } from '../../data-access/authoring-flow.store';
import { CALIBRATION_SCOPE } from '../../data-access/authoring-scope';
import { AUTHORING_SERVER_SUPPORT } from '../../data-access/authoring-server-support';
import { clearPendingJob, pendingJobStorage, readPendingJob } from '../../data-access/pending-job';
import { CourseCalibrationRunsService, QUIET_WIRE } from '../../data-access/course-calibration-api';
import { RubricRetirement } from '../../data-access/rubric-retirement';
import { CALIBRATION_HELP } from '../../help-topics';
import {
  AuthoringStartModalComponent,
  ExistingRubricOption,
  StartSource,
} from '../../ui/authoring-start-modal/authoring-start-modal.component';
import { GlossaryHintComponent } from '../../ui/glossary-hint/glossary-hint.component';

/** One of the four ways in, as a card or a row. */
interface HubOption {
  id: 'manual' | AuthoringMode | 'copilot' | 'launch';
  icon: GenericIconName;
  /** Why it cannot be used now, as an i18n key; empty when it can. */
  unavailable: string;
}

/** What the status card says: the calibration in use, and whether the last test went against it. */
export type HubStatus =
  'loading' | 'unknown' | 'active' | 'activeAfterFailed' | 'inactive' | 'inactiveAfterFailed';

/**
 * Calibración, for a course (Curso → IA) and for the platform (Backoffice → IA): the state of the
 * calibration, the four ways to calibrate (by hand, with the platform AI, with another AI, or
 * launching a rubric that is ready) and the published rubrics, which can be retired. The scope
 * (`CALIBRATION_SCOPE`) decides the data and what applies: the course header only for a course.
 */
@Component({
  selector: 'app-calibration-hub-page',
  imports: [
    GlossaryHintComponent,
    AuthoringStartModalComponent,
    BundleLoaderComponent,
    CourseAiSectionNavComponent,
    CourseChallengesSectionComponent,
    EvaluatorChangeNoticeHostComponent,
    CourseAiHeaderComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericDisclosure,
    GenericIcon,
    GenericListItem,
    GenericSkeleton,
    GenericViewToggle,
    HelpHintComponent,
    RouterLink,
    TeacherRulesPanelComponent,
    TOrPipe,
    TPipe,
  ],
  templateUrl: './calibration-hub-page.component.html',
  styleUrl: './calibration-hub-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CalibrationHubPageComponent {
  readonly scope = inject(CALIBRATION_SCOPE);
  /** `?challengeId=` of the route: the challenge the teacher came from, already chosen to load. */
  readonly challengeId = input<string | undefined>(undefined);
  private readonly router = inject(Router);
  private readonly cohortContext = inject(CohortContextFacade);
  /** The course's name, for the package of the agent (empty on the platform). */
  readonly courseName = computed(() =>
    this.scope.platform ? '' : (this.cohortContext.cohort()?.courseBaseName ?? ''),
  );
  private readonly storage = pendingJobStorage(inject(OrganizationScopedStorageService));

  protected readonly help = CALIBRATION_HELP;
  readonly scopeId = this.scope.id;
  readonly state = this.scope.state;
  readonly currentName = this.scope.currentName;
  readonly canAuthor = this.scope.canAuthor;
  readonly readOnly = this.scope.readOnly;
  readonly retirement = new RubricRetirement();
  private readonly runsApi = inject(CourseCalibrationRunsService);
  /** The newest run of the course, to say how the last calibration ended (course only). */
  readonly lastRun = this.runsApi.historyResource(() => {
    const id = this.scope.id();
    return !this.scope.platform && id ? { courseId: id, page: 0, size: 1 } : undefined;
  }, QUIET_WIRE);
  readonly activeCalibration = this.runsApi.activeResource(
    () => (this.scope.platform ? undefined : this.scope.id()),
    QUIET_WIRE,
  );
  readonly activeDimensions = computed(
    () =>
      this.scope.rubrics.value()?.items.find(item => item.id === this.scope.activeRubricId())
        ?.dimensions ?? [],
  );
  readonly latest = computed(() => this.lastRun.value()?.items[0] ?? null);
  /** The newest test did not pass: it never replaces the calibration in use. */
  private readonly lastNotApproved = computed(() => this.latest()?.state === 'FAILED');
  /** What the status card says, from the state of the calibration and the newest test. */
  readonly status = computed<HubStatus>(() => {
    const state = this.state();
    if (state === 'loading' || state === 'unknown') return state;
    const failed = this.lastNotApproved();
    if (state === 'active') return failed ? 'activeAfterFailed' : 'active';
    return failed ? 'inactiveAfterFailed' : 'inactive';
  });
  private readonly viewKey = this.scope.platform
    ? 'tpi.view.adminCalibration.hub'
    : 'tpi.view.courseCalibration.hub';

  /** The published rubrics of the scope, the one in use marked. */
  readonly publishedRubrics = computed<ExistingRubricOption[]>(() => {
    const activeRubric = this.scope.activeRubricId();
    return (this.scope.rubrics.value()?.items ?? [])
      .filter(item => item.state === 'PUBLISHED')
      .map(item => ({
        id: item.id,
        name: item.name,
        version: item.version,
        active: item.id === activeRubric,
      }));
  });

  /**
   * An organization AI request left running in this browser, to resume it. Only the platform keeps
   * that flow: in a course the assistant replaced it, so nothing is offered to resume.
   */
  readonly pending = computed(() => {
    const id = this.scopeId();
    return id && this.scope.platform ? readPendingJob(id, this.storage) : null;
  });

  constructor() {
    // The scope lives on after the screen closes: an approval that happened elsewhere (a run, a
    // review, a correction) would show "inactive" until a reload, so the hub always asks fresh.
    if (this.scope.state() !== 'loading') this.scope.reloadState();
    // A request the old course flow left in this browser can no longer be resumed: forget it.
    effect(() => {
      const id = this.scopeId();
      if (id && !this.scope.platform) clearPendingJob(id, this.storage);
    });
  }

  readonly view = signal<ViewMode>(this.savedView());
  /** Said once above the options, not on each card, when the person cannot author. */
  readonly needsWriteKey = computed(() =>
    this.canAuthor()
      ? ''
      : this.scope.platform
        ? 'admin.institutionalCalibration.needsWrite'
        : 'calibrationFlow.hub.needsWrite',
  );
  readonly options = computed<HubOption[]>(() => {
    const author = this.needsWriteKey();
    return [
      {
        id: 'manual',
        icon: 'edit',
        unavailable: AUTHORING_SERVER_SUPPORT.manual ? author : 'calibrationFlow.common.notYet',
      },
      // The assistant is only for a course: the platform keeps the AI of the organization.
      this.scope.platform
        ? { id: 'ai', icon: 'bot', unavailable: author }
        : { id: 'copilot', icon: 'bot', unavailable: author },
      { id: 'external', icon: 'link', unavailable: author },
      // The launch screen is also the history: it stays open to whoever can only read.
      { id: 'launch', icon: 'play', unavailable: '' },
    ];
  });

  readonly startMode = signal<AuthoringMode>('ai');
  readonly startOpen = signal(false);
  protected readonly nextVersionAvailable = AUTHORING_SERVER_SUPPORT.nextVersion;

  private savedView(): ViewMode {
    return readPersistedViewMode(this.viewKey);
  }

  /** Asks again for the calibration in use, from the status card that could not tell it. */
  retryState(): void {
    this.scope.reloadState();
  }

  setView(mode: ViewMode): void {
    this.view.set(mode);
    persistViewMode(this.viewKey, mode);
  }

  /** @param option the card the person picked */
  choose(option: HubOption): void {
    if (option.unavailable) return;
    if (option.id === 'launch') {
      void this.router.navigate(this.scope.launchLink());
      return;
    }
    if (option.id === 'copilot') {
      void this.router.navigate([...this.scope.hubLink(), 'assistant']);
      return;
    }
    this.startMode.set(option.id);
    this.startOpen.set(true);
  }

  /** The starting point was chosen: the creation flow opens on the criteria. */
  start(choice: { source: StartSource; baseId: string | null }): void {
    void this.router.navigate(this.scope.createLink(), {
      queryParams: { mode: this.startMode(), from: choice.baseId ?? undefined },
    });
  }

  /** @param rubric a published rubric of the list, to retire once confirmed */
  askRetire(rubric: ExistingRubricOption): void {
    this.retirement.ask({ id: rubric.id, label: `${rubric.name} · v${rubric.version}` });
  }
}
