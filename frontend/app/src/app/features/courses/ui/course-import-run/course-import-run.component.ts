import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Observable, catchError, concatMap, from, map, of, switchMap, take, toArray } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericDrawer,
  GenericProgress,
  GenericSpinner,
  GenericStatusIcon,
  GenericStatusTone,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { errorStatus } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { CourseContentService } from '../../data-access/course-content.service';
import { CourseImportApi } from '../../data-access/course-import/course-import.api';
import type {
  CourseImportElementKind,
  CourseImportResponse,
} from '../../data-access/course-import/course-import.api.models';
import { SectionsService } from '../../data-access/sections.service';
import {
  ImportFileContent,
  ImportFileMatch,
  ImportFileUploadState,
  ImportFilePlace,
  ImportFilesPlan,
  importFileTitle,
  importPlaceText,
  importPlacesOf,
  normalizeFileName,
  planImportFiles,
  uploadImportFiles,
} from '../../data-access/course-import/course-import.files';
import {
  ResourceNodesResult,
  ResourceSource,
  createResourceNodes,
} from '../../data-access/course-import/course-import.resources';
import { CourseImportStepsClient } from '../../data-access/course-import/course-import.steps.client';
import { CourseImportSubmission } from '../../data-access/course-import/course-import-submission';
import {
  COURSE_IMPORT_GIT_LINK_COURSE,
  COURSE_IMPORT_GIT_LINK_PROFESSOR,
  CourseImportElementState,
  CourseImportElementStatus,
  CourseImportOrchestrator,
  CourseImportRunState,
} from '../../data-access/course-import/course-import.orchestrator';
import {
  buildCourseImportRequest,
  documentOfPayload,
} from '../../data-access/course-import/course-import.mapper';
import type {
  CourseImportDocument,
  ImportPendingFile,
} from '../../data-access/course-import/course-import.schema';

/** Groups the report is split into, in the order they are shown. */
type ElementGroupKey = 'course' | 'github' | 'roadmap' | 'challenges';

const GROUP_ORDER: readonly ElementGroupKey[] = ['course', 'github', 'roadmap', 'challenges'];

const GROUP_OF: Readonly<Record<CourseImportElementKind, ElementGroupKey>> = {
  course: 'course',
  material: 'course',
  quiz: 'course',
  github: 'github',
  'roadmap-sync': 'roadmap',
  'roadmap-node': 'roadmap',
  challenge: 'challenges',
  'theory-item': 'challenges',
  'theory-content': 'challenges',
  practical: 'challenges',
  template: 'challenges',
  publish: 'challenges',
};

/**
 * Kinds the summary counts, one row each: a challenge is one element, however many questions and
 * steps it has. The other steps are listed in the report, not counted.
 */
const SUMMARY_KINDS: readonly CourseImportElementKind[] = [
  'challenge',
  'roadmap-node',
  'github',
  'material',
  'quiz',
];

/** Statuses that are settled: nothing more will happen to the element in this run. */
const SETTLED: ReadonlySet<CourseImportElementStatus> = new Set([
  'done',
  'pending',
  'blocked',
  'failed',
]);

const STATUS_TONE: Readonly<Record<CourseImportElementStatus, GenericStatusTone | 'neutral'>> = {
  waiting: 'neutral',
  running: 'info',
  done: 'success',
  pending: 'warning',
  blocked: 'neutral',
  failed: 'danger',
};

/** Suggested action per kind of element, as keys under `courses.import.run.actions`. */
type ActionKey =
  | 'practical'
  | 'practicalInvalid'
  | 'github'
  | 'githubRateLimited'
  | 'roadmap'
  | 'blocked'
  | 'courseGit'
  | 'professorGit'
  | 'retry';

/** Code of a GitHub material that GitHub kept limiting after the retries: another run may work. */
const GITHUB_RATE_LIMITED_CODE = 'COURSE_IMPORT_GITHUB_RATE_LIMITED';

/** Code of a practical whose course has no GitHub organization linked: the professor links it. */
const COURSE_GIT_MISSING_CODE = 'COURSE_IMPORT_COURSE_GIT_MISSING';

/**
 * Section of the course settings that holds the GitHub link. The settings screen opens it from the
 * fragment of the address.
 */
const COURSE_SETTINGS_INTEGRATIONS_FRAGMENT = 'integrations';

/**
 * Query param the link to the course carries after an import: the course page then reviews the life
 * recovery jobs the roadmap queued for the new course, wherever the import was started.
 */
export const COURSE_IMPORT_RECOVERY_REVIEW_PARAM = 'recoveryReview';

/**
 * Pending codes of a practical the teacher finishes in its editor: complete or save the template,
 * link material, see why the repository failed, or publish it once it is ready.
 */
const PRACTICAL_EDITOR_CODES: ReadonlySet<string> = new Set([
  'COURSE_IMPORT_PUBLISH_TEMPLATE_VERSION_PENDING',
  'COURSE_IMPORT_PUBLISH_CONTENT_INCOMPLETE',
  'COURSE_IMPORT_PUBLISH_MATERIAL_MISSING',
  'COURSE_IMPORT_PUBLISH_REFUSED',
  'COURSE_IMPORT_PRACTICAL_NOT_READY',
  'COURSE_IMPORT_PRACTICAL_BASELINE_NOT_READY',
  'COURSE_IMPORT_PRACTICAL_PROVISIONING_FAILED',
  'COURSE_IMPORT_PRACTICAL_PROVISIONING',
]);

/** Code of a practical whose professor's GitHub account is not linked: the professor links it. */
const PROFESSOR_GIT_MISSING_CODE = 'COURSE_IMPORT_PROFESSOR_GIT_MISSING';

/** Codes of the elements that wait for GitHub to be linked, shown in their own pending group. */
const GIT_MISSING_CODES: ReadonlySet<string> = new Set([
  COURSE_GIT_MISSING_CODE,
  PROFESSOR_GIT_MISSING_CODE,
]);

/** One element of the report, with its texts already resolved. */
interface ElementView {
  readonly stepKey: string;
  readonly kindLabel: string;
  /** The title the document gives the element; empty when it has none. */
  readonly title: string;
  /** The document ref of the element, shown as secondary text. */
  readonly ref: string;
  readonly status: CourseImportElementStatus;
  readonly statusLabel: string;
  readonly tone: GenericStatusTone | 'neutral';
  readonly code: string;
  readonly message: string;
  /** Untranslated backend detail, shown as plain text under the message; empty when none. */
  readonly detail: string;
  readonly action: string;
  /** Link to the screen where the blocker is fixed; absent when the element has none. */
  readonly link?: {
    readonly commands: unknown[];
    readonly queryParams?: Record<string, string>;
    readonly fragment?: string;
    readonly label: string;
  };
}

interface ElementGroupView {
  readonly key: ElementGroupKey;
  readonly label: string;
  readonly items: readonly ElementView[];
  readonly doneCount: number;
}

interface PendingFileView {
  readonly key: string;
  readonly heading: string;
  readonly files: readonly { readonly name: string; readonly description: string }[];
}

/** i18n prefix of every text of the run. */
const RUN_KEYS = 'courses.import.run';

/**
 * Runs the import of a whole course from one document, or resumes an open one, and reports it.
 *
 * It is a drawer that the host mounts when the import starts and removes when it closes. While it
 * runs, the page must stay open: a `beforeunload` guard is registered and closing asks for
 * confirmation, since closing stops the run and the import stays incomplete until it is resumed.
 * The report lists every element with its title from the document, its ref and a suggested action,
 * and the pending work of the document (files, practicals, roadmap placements). The
 * text never says the course is complete while anything is pending.
 */
@Component({
  selector: 'app-course-import-run',
  standalone: true,
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericDrawer,
    GenericProgress,
    GenericSpinner,
    GenericStatusIcon,
    GenericTitle,
    OverlayFocusDirective,
    RouterLink,
    TPipe,
  ],
  templateUrl: './course-import-run.component.html',
  styleUrl: './course-import-run.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseImportRunComponent implements OnInit {
  private readonly orchestrator = inject(CourseImportOrchestrator);
  private readonly api = inject(CourseImportApi);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly router = inject(Router);
  private readonly sections = inject(SectionsService);
  private readonly contents = inject(CourseContentService);
  private readonly steps = inject(CourseImportStepsClient);

  /** The document and the reviewed form to create a new course from. */
  readonly submission = input<CourseImportSubmission | null>(null);
  /** The import to continue, when the run is a resume of an open import. */
  readonly resumeImportId = input<string | null>(null);
  /**
   * The publication switch the teacher chose for the resume (the banner of an import an agent
   * prepared asks it next to its button). Null keeps the choice this browser remembers.
   */
  readonly resumePublish = input<boolean | null>(null);

  /** Emits once the run reaches its last state (completed, incomplete or interrupted). */
  readonly finished = output<CourseImportRunState>();
  /** Emits when the drawer is closed by the user. */
  readonly closed = output<void>();

  readonly open = signal(true);
  readonly leaveConfirmOpen = signal(false);
  readonly state = signal<CourseImportRunState>({ importId: '', phase: 'idle', elements: [] });
  /** The document of the import: from the submission, or read back when resuming. */
  private readonly document = signal<CourseImportDocument | null>(null);
  readonly documentError = signal(false);

  private importId = '';
  private runSubscription: { unsubscribe(): void } | null = null;
  /** The delivered files matched to the document, kept until the import stops. */
  private filesPlan: ImportFilesPlan | null = null;
  private uploadSubscription: { unsubscribe(): void } | null = null;

  /** Progress of the upload of the delivered files; null when there is none to upload. */
  readonly fileUpload = signal<ImportFileUploadState | null>(null);
  /** The roadmap nodes of the resources (links, videos and files), once they were placed. */
  readonly resourceNodes = signal<ResourceNodesResult | null>(null);
  readonly resourceNodesRunning = signal(false);
  readonly fileUploadRunning = signal(false);
  /** Pending files uploaded during this run, as {@link fileKeyOf}: they leave the pending list. */
  private readonly uploadedFileKeys = signal<ReadonlySet<string>>(new Set());

  readonly phase = computed(() => this.state().phase);
  readonly running = computed(() => this.phase() === 'running');
  readonly elements = computed(() => this.state().elements);
  readonly total = computed(() => this.elements().length);
  readonly settledCount = computed(
    () => this.elements().filter(element => SETTLED.has(element.status)).length,
  );
  readonly doneCount = computed(
    () => this.elements().filter(element => element.status === 'done').length,
  );
  readonly cohortId = computed(() => this.state().cohortId ?? '');
  /** The course opens its life recovery review: the roadmap may have queued jobs for it. */
  readonly courseLinkParams: Readonly<Record<string, string>> = {
    [COURSE_IMPORT_RECOVERY_REVIEW_PARAM]: '1',
  };

  /** Which GitHub link the run stopped for, when it did: the course's organization or the teacher's account. */
  readonly gitPause = computed<'course' | 'professor' | null>(() => {
    const state = this.state();
    if (state.phase !== 'interrupted') return null;
    if (state.fatalError?.code === COURSE_IMPORT_GIT_LINK_COURSE) return 'course';
    if (state.fatalError?.code === COURSE_IMPORT_GIT_LINK_PROFESSOR) return 'professor';
    return null;
  });
  readonly gitPauseOpen = signal(false);

  /** Where and how to link it, in the words of the confirmation. */
  readonly gitPauseMessage = computed(() => {
    this.i18n.lang();
    const pause = this.gitPause();
    return pause ? this.i18n.t(`${RUN_KEYS}.gitPause.${pause}`) : '';
  });

  private readonly openGitPause = effect(() => {
    if (this.gitPause()) untracked(() => this.gitPauseOpen.set(true));
  });

  /** Progress text, also the polite live announcement while the run goes on. */
  readonly progressText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${RUN_KEYS}.progressText`, {
      settled: this.settledCount(),
      total: this.total(),
    });
  });

  /** The publish steps of the practical challenges: the ones that wait for a repository. */
  private readonly practicalPublishes = computed(() => {
    const practicalRefs = new Set(
      this.elements()
        .filter(element => element.kind === 'practical')
        .map(element => element.ref),
    );
    return this.elements().filter(
      element => element.kind === 'publish' && practicalRefs.has(element.ref),
    );
  });

  /** Practical publications waiting right now for their repository to be ready. */
  readonly waitingPracticals = computed(
    () => this.practicalPublishes().filter(element => element.status === 'running').length,
  );
  readonly practicalsTotal = computed(() => this.practicalPublishes().length);
  /**
   * Practicals counted as ready: their repository is READY, whatever the publication outcome. The
   * outcome of each publication is reported on its element, not in this count.
   */
  readonly practicalsReady = computed(
    () =>
      this.practicalPublishes().filter(
        element => element.provisioned === true || element.status === 'done',
      ).length,
  );

  /** The notice is visible only while at least one practical publication is waiting. */
  readonly showPracticalWait = computed(() => this.running() && this.waitingPracticals() > 0);

  /**
   * Percent of the import's steps already resolved, practical publications included, so it reaches
   * 100 only when the last step is. There is no percent from the backend: it is computed from the
   * steps, and while the run goes on it never rounds up to 100.
   */
  readonly progressPercent = computed(() => {
    const total = this.total();
    if (total === 0) return 0;
    const percent = Math.round((this.settledCount() / total) * 100);
    return this.running() ? Math.min(percent, 99) : percent;
  });

  readonly practicalWaitText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${RUN_KEYS}.practicalWait.count`, {
      ready: this.practicalsReady(),
      total: this.practicalsTotal(),
    });
  });

  /** What leaving asks: the common warning, or the one about practicals still being prepared. */
  readonly leaveMessage = computed(() => {
    this.i18n.lang();
    const waiting = this.waitingPracticals();
    return waiting > 0
      ? this.i18n.t(`${RUN_KEYS}.leavePracticalsMessage`, { count: waiting })
      : this.i18n.t(`${RUN_KEYS}.leaveMessage`);
  });

  /** Only a completed import with nothing pending may say the course is complete. */
  readonly isComplete = computed(
    () =>
      this.phase() === 'completed' &&
      this.elements().every(element => element.status === 'done') &&
      this.pendingFiles().length === 0 &&
      this.practicalElements().length === 0,
  );

  readonly title = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`${RUN_KEYS}.${this.titleKey()}`);
  });

  /** Document title of each ref: the material, quiz, challenge or question the element is about. */
  private readonly titles = computed(() => {
    const titles = new Map<string, string>();
    for (const unit of this.document()?.units ?? []) {
      for (const section of unit.sections) {
        for (const material of section.materials) titles.set(material.ref, material.title);
        for (const quiz of section.quizzes) titles.set(quiz.ref, quiz.title);
      }
      for (const challenge of unit.challenges) {
        titles.set(challenge.ref, challenge.title);
        if (challenge.type === 'THEORETICAL') {
          for (const question of challenge.questions) titles.set(question.ref, question.statement);
        }
      }
    }
    return titles;
  });

  readonly groups = computed<readonly ElementGroupView[]>(() => {
    this.i18n.lang();
    return GROUP_ORDER.map(key => {
      const items = this.elements()
        .filter(element => GROUP_OF[element.kind] === key)
        .map(element => this.viewOf(element));
      return {
        key,
        label: this.i18n.t(`${RUN_KEYS}.groups.${key}`),
        items,
        doneCount: items.filter(item => item.status === 'done').length,
      };
    }).filter(group => group.items.length > 0);
  });

  /** Elements the teacher still has to look at: anything that is not done. */
  readonly pendingElements = computed(() =>
    this.elements().filter(element => element.status !== 'done'),
  );

  readonly githubPending = computed(() =>
    this.pendingElements().filter(element => element.kind === 'github'),
  );

  /** Practicals waiting for GitHub to be linked, by the course or by the professor's account. */
  readonly gitPending = computed(() =>
    this.pendingElements().filter(element => GIT_MISSING_CODES.has(element.errorCode ?? '')),
  );

  /** Refs of the challenges waiting for GitHub: their practical is not a repository failure. */
  readonly gitWaitingRefs = computed(() => new Set(this.gitPending().map(element => element.ref)));

  /**
   * The practical challenges that still need their tests and starter written by hand. One whose
   * document carries its template gets them from the import, so it is not listed.
   */
  readonly practicalElements = computed(() => {
    const withTemplate = new Set(
      (this.document()?.units ?? []).flatMap(unit =>
        unit.challenges
          .filter(challenge => 'template' in challenge && challenge.template)
          .map(challenge => challenge.ref),
      ),
    );
    return this.elements().filter(
      element => element.kind === 'practical' && !withTemplate.has(element.ref),
    );
  });

  readonly unplacedChallenges = computed(() =>
    this.pendingElements().filter(element => element.kind === 'roadmap-node'),
  );

  /** The pending list of each kind, as report rows. */
  readonly githubViews = computed(() => this.githubPending().map(element => this.viewOf(element)));
  readonly gitViews = computed(() => this.gitPending().map(element => this.viewOf(element)));
  readonly practicalViews = computed(() =>
    this.practicalElements().map(element => this.viewOf(element)),
  );
  readonly roadmapViews = computed(() =>
    this.unplacedChallenges().map(element => this.viewOf(element)),
  );

  /** Announced politely: the progress while it runs, the outcome once it stopped. */
  readonly liveText = computed(() => (this.running() ? this.progressText() : this.title()));

  /** Pending files of the document, per unit and section; the uploaded ones are left out. */
  readonly pendingFiles = computed<readonly PendingFileView[]>(() => {
    const doc = this.document();
    if (!doc) return [];
    const uploaded = this.uploadedFileKeys();
    const places = this.places();
    const groupOf = (
      unitRef: string,
      sectionRef: string,
      pendingFiles: readonly ImportPendingFile[],
    ): PendingFileView => ({
      key: `${unitRef}/${sectionRef}`,
      heading: this.placeText(places.get(sectionRef)),
      files: pendingFiles
        .filter(file => !uploaded.has(fileKeyOf(unitRef, sectionRef, file.name)))
        .map(file => ({ name: file.name, description: file.description ?? '' })),
    });
    return doc.units.flatMap(unit =>
      [
        // The unit's own files go to the unit's section; a unit ref is never a subsection ref.
        groupOf(unit.ref, unit.ref, unit.pendingFiles),
        ...unit.sections.map(section => groupOf(unit.ref, section.ref, section.pendingFiles)),
      ].filter(group => group.files.length > 0),
    );
  });

  /** Place of each section ref of the document, for the screens that show where a file goes. */
  readonly places = computed<ReadonlyMap<string, ImportFilePlace>>(() => {
    const doc = this.document();
    return doc ? importPlacesOf(doc) : new Map<string, ImportFilePlace>();
  });

  /** Where a file of the document goes, in words: the unit, and its subsection when it has one. */
  placeText(place: ImportFilePlace | undefined): string {
    this.i18n.lang();
    return importPlaceText(place, (key, params) => this.i18n.t(key, params));
  }

  /** Files of the upload already settled, uploaded or failed. */
  readonly filesProcessed = computed(() => {
    const upload = this.fileUpload();
    return upload ? upload.done + upload.failed.length : 0;
  });
  readonly filesTotal = computed(() => this.fileUpload()?.total ?? 0);

  readonly filesUploadText = computed(() => {
    this.i18n.lang();
    const upload = this.fileUpload();
    if (!upload) return '';
    if (upload.current) {
      return this.i18n.t(`${RUN_KEYS}.files.uploading`, {
        position: this.filesProcessed() + 1,
        total: upload.total,
        name: upload.current,
      });
    }
    return this.i18n.t(`${RUN_KEYS}.files.uploadingCount`, {
      done: this.filesProcessed(),
      total: upload.total,
    });
  });

  readonly filesSummaryText = computed(() => {
    this.i18n.lang();
    const upload = this.fileUpload();
    return this.i18n.t(`${RUN_KEYS}.files.summary`, {
      done: upload?.done ?? 0,
      total: upload?.total ?? 0,
    });
  });

  readonly resourcesSummaryText = computed(() => {
    this.i18n.lang();
    const result = this.resourceNodes();
    return this.i18n.t(`${RUN_KEYS}.resources.summary`, {
      created: result?.created ?? 0,
      total: result?.total ?? 0,
    });
  });

  readonly hasPendingWork = computed(
    () =>
      this.pendingElements().length > 0 ||
      this.pendingFiles().length > 0 ||
      this.practicalElements().length > 0,
  );

  /** Pending work is listed once the run has stopped without an interruption. */
  readonly showPending = computed(
    () => this.phase() === 'completed' || this.phase() === 'incomplete',
  );

  /**
   * Created counts shown once the run stopped: one row per counted kind that the document has. The
   * challenge row counts challenges, not their questions or steps.
   */
  readonly summaryLines = computed(() => {
    this.i18n.lang();
    return SUMMARY_KINDS.flatMap(kind => {
      const items = this.elements().filter(element => element.kind === kind);
      if (items.length === 0) return [];
      const done = items.filter(element => element.status === 'done').length;
      return [
        {
          key: kind,
          text: this.i18n.t(`${RUN_KEYS}.summary.line`, {
            label: this.i18n.t(`${RUN_KEYS}.summary.kinds.${kind}`),
            done,
            total: items.length,
          }),
        },
      ];
    });
  });

  /** Steps Courses recorded as SKIPPED once the run stopped: left out on purpose, not failed. */
  readonly skippedCount = signal(0);
  /** Units and sections whose visibility the document asked for and Courses did not take. */
  readonly visibilityFailures = signal(0);

  readonly skippedText = computed(() => {
    this.i18n.lang();
    const count = this.skippedCount();
    if (count === 0) return '';
    return this.i18n.t(`${RUN_KEYS}.${count === 1 ? 'skippedOne' : 'skipped'}`, { count });
  });

  readonly visibilityText = computed(() => {
    this.i18n.lang();
    const count = this.visibilityFailures();
    if (count === 0) return '';
    return this.i18n.t(`${RUN_KEYS}.${count === 1 ? 'visibilityFailedOne' : 'visibilityFailed'}`, {
      count,
    });
  });

  /**
   * What the recovery reconcile left: the sections that got a recovery node or job, and the ones
   * still without it grouped by the reason, each with what the teacher can do. Null when it did
   * not run; `warning` when it could not be done.
   */
  readonly recoveryReport = computed(() => {
    this.i18n.lang();
    const outcome = this.state().recovery;
    if (!outcome) return null;
    if (!outcome.ok)
      return { warning: this.i18n.t(`${RUN_KEYS}.recovery.failed`), summary: '', missing: [] };
    const reasons = new Map<string, number>();
    for (const item of outcome.skipped) {
      if (item.reason !== 'has-recovery')
        reasons.set(item.reason, (reasons.get(item.reason) ?? 0) + 1);
    }
    const count = outcome.created + outcome.jobs;
    return {
      warning: '',
      summary: this.i18n.t(`${RUN_KEYS}.recovery.summary`, { count }),
      missing: [...reasons].map(([reason, total]) => ({
        reason,
        text: this.i18n.t(`${RUN_KEYS}.recovery.reasons.${reason}`, { count: total }),
      })),
    };
  });

  readonly fatalMessage = computed(() => {
    this.i18n.lang();
    const code = this.state().fatalError?.code ?? '';
    return this.messageOf(code) || this.i18n.t(`${RUN_KEYS}.unknownError`);
  });

  constructor() {
    // Warns before the tab is closed or reloaded while the import or its file upload runs.
    effect(onCleanup => {
      if (!(this.running() || this.fileUploadRunning()) || typeof window === 'undefined') return;
      const handler = (event: BeforeUnloadEvent): void => {
        event.preventDefault();
        event.returnValue = '';
      };
      window.addEventListener('beforeunload', handler);
      onCleanup(() => window.removeEventListener('beforeunload', handler));
    });
  }

  ngOnInit(): void {
    const submission = this.submission();
    const resumeId = this.resumeImportId();
    if (submission) {
      this.start(submission);
    } else if (resumeId) {
      this.resume(resumeId, this.resumePublish());
    }
  }

  /**
   * Runs the import again. A creation refused by Courses left no import behind, so the only safe
   * restart is the one confirmed by a missing import; anything else resumes the same id, where the
   * replay is idempotent and never creates a second course or abandons recorded steps.
   */
  retry(): void {
    if (this.running() || !this.importId) return;
    const submission = this.submission();
    if (!submission) {
      this.run(this.orchestrator.resume(this.importId));
      return;
    }
    const importId = this.importId;
    this.api
      .get(importId)
      .pipe(take(1), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        // error-toast-exempt: resume uses quiet API calls and emits failures as state rendered by run().
        next: () => this.run(this.orchestrator.resume(importId)),
        error: (error: unknown) => {
          if (errorStatus(error) === 404) {
            this.start(submission);
          } else {
            this.run(this.orchestrator.resume(importId));
          }
        },
      });
  }

  /**
   * "Link GitHub": closes the report and goes to the screen where it is linked. The import stays
   * open in Courses, so it is resumed from the course once GitHub is linked.
   */
  linkGit(): void {
    const pause = this.gitPause();
    this.gitPauseOpen.set(false);
    this.close();
    if (pause === 'course') {
      void this.router.navigate(['/courses', this.cohortId(), 'settings'], {
        fragment: COURSE_SETTINGS_INTEGRATIONS_FRAGMENT,
      });
    } else if (pause === 'professor') {
      void this.router.navigate(['/profile'], { queryParams: { tab: 'account' } });
    }
  }

  /** "Continue without the practicals": everything else is created; the practicals stay pending. */
  continueWithoutPracticals(): void {
    this.gitPauseOpen.set(false);
    if (!this.importId) return;
    this.run(this.orchestrator.resume(this.importId, { continueWithoutPracticals: true }));
  }

  /**
   * "Go to the course": the link navigates, but when the run was opened from the course page itself
   * the drawer would stay over it. Once the import stopped it closes; while it runs it stays.
   */
  closeWhenStopped(): void {
    if (!this.running()) this.close();
  }

  /** Closing while the import runs asks first; once it stopped, it closes right away. */
  requestClose(): void {
    if (this.running() || this.fileUploadRunning()) {
      this.leaveConfirmOpen.set(true);
      return;
    }
    this.close();
  }

  /** Confirmed by the user: stops the run, which stays incomplete until it is resumed. */
  confirmClose(): void {
    this.leaveConfirmOpen.set(false);
    this.close();
  }

  private close(): void {
    this.runSubscription?.unsubscribe();
    this.runSubscription = null;
    this.uploadSubscription?.unsubscribe();
    this.uploadSubscription = null;
    this.fileUploadRunning.set(false);
    this.open.set(false);
    this.closed.emit();
  }

  private start(submission: CourseImportSubmission): void {
    const importId = crypto.randomUUID();
    this.importId = importId;
    this.document.set(submission.document);
    this.filesPlan = submission.files?.length
      ? planImportFiles(submission.document, submission.files)
      : null;
    const request = buildCourseImportRequest(submission.document, {
      importId,
      subject: submission.subject,
      cohort: submission.cohort,
    });
    this.run(this.orchestrator.start(request, { publish: submission.publishChallenges ?? true }));
  }

  private resume(importId: string, publish: boolean | null): void {
    this.importId = importId;
    this.loadDocument(importId);
    this.run(
      publish === null
        ? this.orchestrator.resume(importId)
        : this.orchestrator.resume(importId, { publish }),
    );
  }

  /** Reads the stored payload, for the titles and the pending files, when the run does not carry it. */
  private loadDocument(importId: string): void {
    this.documentError.set(false);
    this.api
      .get(importId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response =>
          this.document.set(response.payload ? documentOfPayload(response.payload) : null),
        error: () => this.documentError.set(true),
      });
  }

  private run(changes: Observable<CourseImportRunState>): void {
    this.runSubscription?.unsubscribe();
    this.state.set({ importId: this.importId, phase: 'running', elements: [] });
    this.runSubscription = changes.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: state => this.state.set(state),
      error: () => {
        this.state.update(state => ({
          ...state,
          phase: 'interrupted',
          fatalError: { code: 'COURSE_IMPORT_UNEXPECTED' },
        }));
        this.finished.emit(this.state());
      },
      complete: () => this.onRunStopped(),
    });
  }

  /**
   * Once the import stopped with its course created, the delivered files go to their sections. The
   * run is reported as finished after the upload, so whoever listens reads the course with its files.
   * An interrupted run uploads nothing: the files wait for the run to be resumed.
   */
  private onRunStopped(): void {
    const state = this.state();
    const matched = this.filesPlan?.matched ?? [];
    const stopped = state.phase === 'completed' || state.phase === 'incomplete';
    if (!stopped || !state.cohortId) {
      this.finished.emit(state);
      return;
    }
    this.filesPlan = null;
    // The resources are placed even without files: links and videos already live in their sections.
    if (matched.length === 0) {
      this.createResources(state.cohortId, []);
      return;
    }
    this.uploadFiles(state.cohortId, matched);
  }

  private uploadFiles(cohortId: string, matched: readonly ImportFileMatch[]): void {
    this.fileUploadRunning.set(true);
    this.fileUpload.set({ total: matched.length, done: 0, failed: [], uploaded: [], contents: [] });
    this.uploadSubscription = this.api
      .get(this.importId)
      .pipe(
        take(1),
        // Without the sections every file fails with its reason, and the run still ends.
        catchError(() => of(null)),
        switchMap(response =>
          uploadImportFiles(this.contents, cohortId, response?.sectionIds ?? {}, matched),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: upload => this.fileUpload.set(upload),
        complete: () => {
          this.uploadedFileKeys.update(keys => {
            const next = new Set(keys);
            for (const match of this.fileUpload()?.uploaded ?? []) {
              next.add(fileKeyOf(match.unitRef, match.sectionRef, match.pending.name));
            }
            return next;
          });
          this.fileUploadRunning.set(false);
          this.uploadSubscription = null;
          this.createResources(cohortId, this.fileUpload()?.contents ?? []);
        },
      });
  }

  /**
   * Places the resources as roadmap nodes once the files are uploaded. The run is reported as
   * finished after it, so whoever listens reads the course with its nodes. A failure never blocks the
   * finish: the resources stay in their sections, and the summary lists the ones without a node.
   */
  private createResources(cohortId: string, contents: readonly ImportFileContent[]): void {
    this.resourceNodes.set(null);
    this.resourceNodesRunning.set(true);
    this.api
      .get(this.importId)
      .pipe(
        take(1),
        // Without the sections nothing can be placed; the summary then reports no resource.
        catchError(() => of(null)),
        switchMap(response => {
          const sectionIds = response?.sectionIds ?? {};
          const files: ResourceSource[] = contents.flatMap(item => {
            const courseSectionId = sectionIds[item.match.sectionRef];
            return courseSectionId
              ? [
                  {
                    contentId: item.contentId,
                    title: importFileTitle(item.match.file.name),
                    courseSectionId,
                  },
                ]
              : [];
          });
          return createResourceNodes(this.steps, this.contents, {
            importId: this.importId,
            cohortId,
            doc: this.document(),
            sectionIds,
            materialIds: response?.materialIds ?? {},
            files,
          });
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: result => this.resourceNodes.set(result),
        error: () => this.endResources(),
        complete: () => this.endResources(),
      });
  }

  private endResources(): void {
    this.resourceNodesRunning.set(false);
    this.settleRun();
  }

  /**
   * Reads the import once the run stopped: the SKIPPED steps for the summary, and for an import an
   * agent prepared that completed, the visibility its document asks for. The run is reported finished
   * after that.
   */
  private settleRun(): void {
    const phase = this.state().phase;
    if (!this.importId || (phase !== 'completed' && phase !== 'incomplete')) {
      this.finished.emit(this.state());
      return;
    }
    this.api
      .get(this.importId)
      .pipe(take(1), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: response => this.applyStoppedImport(response),
        error: () => this.finished.emit(this.state()),
      });
  }

  private applyStoppedImport(response: CourseImportResponse): void {
    this.skippedCount.set(response.steps.filter(step => step.status === 'SKIPPED').length);
    // Only a completed run shows what the agent prepared: a run that stopped halfway keeps it hidden.
    if (!response.createdByAgent || !response.payload || this.state().phase !== 'completed') {
      this.finished.emit(this.state());
      return;
    }
    this.applyDocumentVisibility(response, documentOfPayload(response.payload));
  }

  /**
   * Applies the `isVisible` of the document to each unit and section, with the Courses section
   * endpoints. Idempotent: a section already in that state is only read. The import is hidden by the
   * backend until the teacher finishes it, so this is the step that shows what the document asks for.
   */
  private applyDocumentVisibility(response: CourseImportResponse, doc: CourseImportDocument): void {
    // A unit or section that was not created has nothing to show: it is skipped, not a failure.
    const targets = doc.units
      .flatMap(unit => [unit, ...unit.sections])
      .filter(target => !!response.sectionIds[target.ref]);
    from(targets)
      .pipe(
        concatMap(target => {
          const courseSectionId = response.sectionIds[target.ref];
          return this.sections.readSection(courseSectionId).pipe(
            switchMap(section =>
              section.isVisible === target.isVisible
                ? of(true)
                : this.sections
                    .updateSection(courseSectionId, {
                      title: section.title,
                      description: section.description,
                      isVisible: target.isVisible,
                    })
                    .pipe(map(() => true)),
            ),
            catchError(() => of(false)),
          );
        }),
        toArray(),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: results => {
          this.visibilityFailures.set(results.filter(applied => !applied).length);
          this.finished.emit(this.state());
        },
        error: () => this.finished.emit(this.state()),
      });
  }

  private viewOf(element: CourseImportElementState): ElementView {
    this.i18n.lang();
    const link = this.linkOf(element);
    return {
      stepKey: element.stepKey,
      kindLabel: this.i18n.t(`${RUN_KEYS}.kinds.${element.kind}`),
      title: element.ref ? (this.titles().get(element.ref) ?? '') : '',
      ref: element.ref,
      status: element.status,
      statusLabel: this.i18n.t(`${RUN_KEYS}.status.${element.status}`),
      tone: STATUS_TONE[element.status],
      code: element.errorCode ?? '',
      message: this.messageOfElement(element),
      detail: element.status === 'blocked' ? '' : (element.errorDetail ?? ''),
      action: this.actionOf(element),
      ...(link ? { link } : {}),
    };
  }

  /**
   * The screen that fixes a pending element: the GitHub link for a practical waiting for it, or the
   * editor of a practical the teacher has to complete or publish; none for any other element.
   */
  private linkOf(element: CourseImportElementState): ElementView['link'] {
    if (
      (element.status === 'pending' || element.status === 'failed') &&
      PRACTICAL_EDITOR_CODES.has(element.errorCode ?? '')
    ) {
      const challengeId = this.challengeIdOf(element.ref);
      if (challengeId) {
        return {
          commands: ['/challenges', 'practical', 'edit', challengeId],
          label: this.i18n.t(`${RUN_KEYS}.links.practicalEditor`),
        };
      }
    }
    if (element.errorCode === COURSE_GIT_MISSING_CODE) {
      return {
        commands: ['/courses', this.cohortId(), 'settings'],
        fragment: COURSE_SETTINGS_INTEGRATIONS_FRAGMENT,
        label: this.i18n.t(`${RUN_KEYS}.links.courseGit`),
      };
    }
    if (element.errorCode === PROFESSOR_GIT_MISSING_CODE) {
      return {
        commands: ['/profile'],
        queryParams: { tab: 'account' },
        label: this.i18n.t(`${RUN_KEYS}.links.professorGit`),
      };
    }
    return undefined;
  }

  /**
   * The Motor id of a challenge, from its `challenge` element: a pending publication or practical
   * step has no resource of its own yet.
   */
  private challengeIdOf(ref: string): string | undefined {
    return this.state().elements.find(
      element => element.kind === 'challenge' && element.ref === ref,
    )?.resourceId;
  }

  /** The text of a `COURSE_IMPORT_*` code; a code without a text gets the generic one. */
  private messageOf(code: string): string {
    if (!code) return '';
    const key = `errors.byCode.${code}`;
    return this.i18n.has(key) ? this.i18n.t(key) : '';
  }

  private messageOfElement(element: CourseImportElementState): string {
    if (element.status === 'blocked') return this.i18n.t(`${RUN_KEYS}.blockedMessage`);
    if (!element.errorCode) return '';
    // The shared text of the code asks for a number of seconds the element does not carry.
    if (element.errorCode === GITHUB_RATE_LIMITED_CODE) {
      return this.i18n.t(`${RUN_KEYS}.githubRateLimited`);
    }
    return this.messageOf(element.errorCode) || this.i18n.t(`${RUN_KEYS}.unknownError`);
  }

  private actionOf(element: CourseImportElementState): string {
    if (element.status === 'done' || element.status === 'waiting' || element.status === 'running') {
      return '';
    }
    return this.i18n.t(`${RUN_KEYS}.actions.${actionKeyOf(element)}`);
  }

  /** Key of the heading of the run, from the phase and whether the course is complete. */
  private titleKey(): string {
    switch (this.phase()) {
      case 'completed':
        return this.isComplete() ? 'completeTitle' : 'pendingTitle';
      case 'incomplete':
        return 'incompleteTitle';
      case 'interrupted':
        return 'interruptedTitle';
      default:
        return 'runningTitle';
    }
  }
}

/** Identifies a pending file of the document, to tell the uploaded ones apart. */
function fileKeyOf(unitRef: string, sectionRef: string, fileName: string): string {
  return `${unitRef}/${sectionRef}/${normalizeFileName(fileName)}`;
}

/** Suggested action of an element that is not done, by the kind of work it is. */
function actionKeyOf(element: CourseImportElementState): ActionKey {
  if (element.status === 'blocked') return 'blocked';
  if (element.errorCode === COURSE_GIT_MISSING_CODE) return 'courseGit';
  if (element.errorCode === PROFESSOR_GIT_MISSING_CODE) return 'professorGit';
  if (element.errorCode === 'COURSE_IMPORT_PRACTICAL_INVALID') return 'practicalInvalid';
  if (element.kind === 'practical') return 'practical';
  if (element.errorCode === GITHUB_RATE_LIMITED_CODE) return 'githubRateLimited';
  if (element.kind === 'github') return 'github';
  if (element.kind === 'roadmap-node' || element.kind === 'roadmap-sync') return 'roadmap';
  return 'retry';
}
