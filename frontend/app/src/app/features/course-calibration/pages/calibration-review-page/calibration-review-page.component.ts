import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationExtras, Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericCheckbox,
  GenericConfirmModal,
  GenericEmptyState,
  GenericImportButton,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { LeaveConfirmable } from '../../../../core/guards/unsaved-changes.guard';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { CohortContextFacade } from '../../../courses/data-access/cohort-context.facade';
import { CALIBRATION_SCOPE } from '../../data-access/authoring-scope';
import { coverageLines } from '../../data-access/bundle-errors';
import { criteriaFromRubric, CriterionDraft } from '../../data-access/review-edit';
import { I18nText } from '../../data-access/bundle-draft';
import { isDoubtful, ReviewCase } from '../../data-access/bundle-review';
import {
  CalibrationModelsService,
  isDefaultMissing,
  isModelChosen,
  isPlatformModel,
  modelOptionLabel,
  modelOptionsOf,
} from '../../data-access/calibration-models';
import { failureAnswer, LEVELS, RubricAnchor } from '../../data-access/calibration.models';
import { SkillSelectionItem } from '../../data-access/calibration-bundle.models';
import { CourseCalibrationBundleService } from '../../data-access/calibration-bundle-api';
import { CourseEvaluatorSkillsService } from '../../data-access/evaluator-skills-api';
import {
  CourseGoldenSetsService,
  CourseRubricsService,
  IdempotencyKeys,
  QUIET_WIRE,
} from '../../data-access/course-calibration-api';
import {
  ReviewCaseCardComponent,
  ReviewDimension,
} from '../../ui/review-case-card/review-case-card.component';
import { ReviewCaseEditorComponent } from '../../ui/review-edit/case-editor.component';
import { ReviewCriteriaEditorComponent } from '../../ui/review-edit/criteria-editor.component';
import { CalibrationModelSelectComponent } from '../../ui/calibration-model-select/calibration-model-select.component';
import { GlossaryHintComponent } from '../../ui/glossary-hint/glossary-hint.component';

/** A dimension of the draft's rubric with its weight and its three levels. */
interface DimensionView extends ReviewDimension {
  weight: number | null;
  levels: { level: string; behavior: string; score: number | null }[];
}

/** What went wrong when calibrating, to say it in words by the button. */
type RunProblem = 'forbidden' | 'providerLimits' | 'noEvaluator' | 'aiDisabled' | 'failed' | null;

/** What went wrong choosing the skills of the draft, to say it in words by the picker. */
export type SkillProblem = 'limit' | 'stale' | 'forbidden' | 'failed' | null;

/** One criterion whose levels lack cases, with the lines that say what is missing. */
export interface CoverageRow {
  criterion: string;
  lines: I18nText[];
}

/** The levels of the test cases, when they are not complete (`COMPLETE` and `UNKNOWN` show nothing). */
export interface CoverageView {
  status: 'INCOMPLETE' | 'MISSING';
  rows: CoverageRow[];
}

/** The case with its number in the draft (its position there, whatever the order shown). */
export interface NumberedCase {
  item: ReviewCase;
  number: number;
}

/**
 * Review of what the teacher loaded, before calibrating: the dimensions with their weights and
 * levels, the skills of the draft and one card per test case. "Calibrar" starts the run from the
 * draft and follows it. Before calibrating, the teacher can correct the criteria (name, description,
 * weight, levels) and each case (conversation, scores, justification) here: each save makes a new
 * revision of the draft, and "Calibrar" waits while something is not saved.
 *
 * `scope="platform"` serves the admin with the same cards: what is reviewed is the institutional
 * template and golden set that the bundle created as drafts (`rubricId` and `goldenSet`, there is
 * no draft of calibration and no skills). There "Calibrar" publishes them and opens the launch.
 */
@Component({
  selector: 'app-calibration-review-page',
  imports: [
    GlossaryHintComponent,
    CalibrationModelSelectComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericCheckbox,
    GenericConfirmModal,
    GenericEmptyState,
    GenericImportButton,
    GenericSkeleton,
    ReviewCaseCardComponent,
    ReviewCaseEditorComponent,
    ReviewCriteriaEditorComponent,
    RouterLink,
    TPipe,
  ],
  templateUrl: './calibration-review-page.component.html',
  styleUrl: './calibration-review-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  // A reload or a closed tab with unsaved edits asks first, like leaving the page does.
  host: { '(window:beforeunload)': 'warnBeforeUnload($event)' },
})
export class CalibrationReviewPageComponent implements LeaveConfirmable {
  private readonly facade = inject(CohortContextFacade);
  private readonly i18n = inject(I18nPort);
  private readonly modelsApi = inject(CalibrationModelsService);
  private readonly bundleApi = inject(CourseCalibrationBundleService);
  private readonly rubricsApi = inject(CourseRubricsService);
  private readonly goldenSetsApi = inject(CourseGoldenSetsService);
  private readonly skillsApi = inject(CourseEvaluatorSkillsService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly calibration = inject(CALIBRATION_SCOPE, { optional: true });
  private readonly flow = this.calibration?.flow ?? null;
  /** One key per press of "Calibrar": a retry after a lost answer replays the same run. */
  private readonly runKeys = new IdempotencyKeys();
  private readonly skillKeys = new IdempotencyKeys();

  /** Whose review it is; the admin's routes say `platform`. */
  readonly scope = input<'course' | 'platform'>('course');
  /** Route param of the course: the draft of calibration. */
  readonly draftId = input<string>('');
  /** Route param of the platform: the institutional template. */
  readonly rubricId = input<string>('');
  /** Query param of the platform: the institutional golden set. */
  readonly goldenSet = input<string>('');

  readonly platform = computed(() => this.scope() === 'platform' && this.flow !== null);
  readonly courseId = computed(() => (this.platform() ? undefined : this.facade.cohort()?.id));
  readonly models = this.modelsApi.modelsResource(() => this.courseId());
  readonly modelOptions = computed(() => {
    this.i18n.lang();
    const labels = {
      COURSE_ASSIGNED: this.i18n.t('calibrationFlow.model.source.courseAssigned'),
      PLATFORM_ACTIVE: this.i18n.t('calibrationFlow.model.source.platformActive'),
      CANDIDATE: this.i18n.t('calibrationFlow.model.source.candidate'),
    };
    return modelOptionsOf(
      (this.models.value()?.items ?? []).filter(isPlatformModel).map(item => ({
        id: item.id,
        label: modelOptionLabel(item, labels),
        credential: item.credential_name,
      })),
    );
  });
  readonly modelDefaultId = computed(() => this.models.value()?.default_deployment_id ?? '');
  readonly modelDefaultMissing = computed(() =>
    isDefaultMissing(this.modelDefaultId(), this.modelOptions()),
  );
  readonly modelId = linkedSignal(() => (this.modelDefaultMissing() ? '' : this.modelDefaultId()));

  readonly aiEnabled = computed(() => this.facade.cohort()?.aiEnabled);
  /** The AI was asked for: it turns itself on when the calibration is approved. */
  readonly aiRequested = computed(() => !!this.facade.cohort()?.aiRequestedAt);
  /** Calibrating is allowed with the AI on or asked for; only a known "off" without request blocks. */
  readonly aiUsable = computed(() => this.aiEnabled() === true || this.aiRequested());
  readonly aiStatusKey = computed(() => {
    if (this.aiEnabled() === true) return 'calibrationFlow.review.aiReady';
    if (this.aiRequested()) return 'calibrationFlow.review.aiRequested';
    if (this.aiEnabled() === false) {
      return this.canWrite()
        ? 'calibrationFlow.review.aiOffEditable'
        : 'calibrationFlow.review.aiOff';
    }
    return 'calibrationFlow.review.aiUnknown';
  });
  readonly aiSettingsLink = computed(() => {
    const id = this.facade.cohort()?.id;
    return id ? ['/courses', id, 'ai-consumption', 'providers'] : null;
  });
  readonly canWrite = computed(() =>
    this.platform() ? (this.calibration?.canWriteCases() ?? false) : this.facade.canWrite(),
  );

  readonly resources = this.bundleApi.resourcesResource(() => {
    const courseId = this.courseId();
    return courseId ? { courseId, draftId: this.draftId() } : undefined;
  });
  private readonly courseRubric = this.rubricsApi.rubricResource(() => {
    const courseId = this.courseId();
    const versionId = this.resources.value()?.rubric_version_id;
    return courseId && versionId ? { courseId, versionId } : undefined;
  }, QUIET_WIRE);
  private readonly courseGoldenSet = this.goldenSetsApi.detailResource(() => {
    const courseId = this.courseId();
    const versionId = this.resources.value()?.golden_set_version_id;
    return courseId && versionId ? { courseId, versionId } : undefined;
  }, QUIET_WIRE);
  private readonly platformRubric = this.flow?.rubric(() =>
    this.platform() ? this.rubricId() || undefined : undefined,
  );
  private readonly platformGoldenSet = this.flow?.goldenSet(() =>
    this.platform() ? this.goldenSet() || undefined : undefined,
  );

  /** The template or rubric under review, of the scope. */
  readonly rubric = {
    value: computed(() =>
      this.platform() ? this.platformRubric?.value() : this.courseRubric.value(),
    ),
    error: computed(() =>
      this.platform() ? this.platformRubric?.error() : this.courseRubric.error(),
    ),
    isLoading: computed(() =>
      this.platform() ? !!this.platformRubric?.isLoading?.() : this.courseRubric.isLoading(),
    ),
    reload: (): void =>
      void (this.platform() ? this.platformRubric?.reload() : this.courseRubric.reload()),
  };
  /** The test cases under review, of the scope. */
  readonly goldenSetDetail = {
    value: computed(() =>
      this.platform() ? this.platformGoldenSet?.value() : this.courseGoldenSet.value(),
    ),
    error: computed(() =>
      this.platform() ? this.platformGoldenSet?.error() : this.courseGoldenSet.error(),
    ),
    isLoading: computed(() =>
      this.platform() ? !!this.platformGoldenSet?.isLoading?.() : this.courseGoldenSet.isLoading(),
    ),
    reload: (): void =>
      void (this.platform() ? this.platformGoldenSet?.reload() : this.courseGoldenSet.reload()),
  };

  readonly dimensions = computed<DimensionView[]>(() =>
    (this.rubric.value()?.dimensions ?? []).map(dimension => ({
      key: dimension.key,
      name: dimension.label ?? dimension.criterion ?? dimension.key,
      weight: dimension.weight,
      levels: LEVELS.map(level => {
        const anchor: RubricAnchor | null | undefined = dimension.anchors?.[level];
        return {
          level,
          behavior: anchor?.behavior ?? '',
          score: anchor?.reference_score ?? null,
        };
      }).filter(item => item.behavior !== '' || item.score !== null),
    })),
  );
  readonly cases = computed<ReviewCase[]>(() =>
    [...(this.goldenSetDetail.value()?.cases ?? [])].sort((a, b) => a.order - b.order),
  );
  /** The doubtful cases first (they are where a wrong reference score hurts), then by order. */
  readonly numberedCases = computed<NumberedCase[]>(() => {
    const keys = this.dimensions().map(dimension => dimension.key);
    return this.cases()
      .map((item, index) => ({ item, number: index + 1, doubtful: isDoubtful(item, keys) }))
      .sort((a, b) => Number(b.doubtful) - Number(a.doubtful) || a.number - b.number)
      .map(({ item, number }) => ({ item, number }));
  });
  readonly doubtfulCount = computed(() => {
    const keys = this.dimensions().map(dimension => dimension.key);
    return this.cases().filter(item => isDoubtful(item, keys)).length;
  });
  readonly skillCount = computed(() => this.resources.value()?.skill_version_ids?.length ?? 0);
  /**
   * The levels the cases lack, per criterion, in the names the teacher knows. A set without a
   * rubric yet (`UNKNOWN`) and a complete one show nothing.
   */
  readonly coverage = computed<CoverageView | null>(() => {
    const levels = this.goldenSetDetail.value()?.level_coverage;
    if (levels?.status !== 'INCOMPLETE' && levels?.status !== 'MISSING') return null;
    const names = new Map(this.dimensions().map(dimension => [dimension.key, dimension.name]));
    const rows = levels.criteria
      .map(gap => {
        const criterion = names.get(gap.criterion) ?? gap.criterion;
        return { criterion, lines: coverageLines(criterion, gap.missing) };
      })
      .filter(row => row.lines.length > 0);
    return { status: levels.status, rows };
  });
  /** The backend rejects the calibration while a criterion lacks cases on some level. */
  readonly coverageBlocks = computed(
    () => this.goldenSetDetail.value()?.level_coverage?.status === 'MISSING',
  );

  /** The draft (its selection) could not be read, or has nothing to calibrate yet. */
  readonly loading = computed(
    () =>
      (!this.platform() && this.resources.isLoading() && !this.resources.value()) ||
      (this.rubric.isLoading() && !this.rubric.value()) ||
      (this.goldenSetDetail.isLoading() && !this.goldenSetDetail.value()),
  );
  readonly failed = computed(() =>
    [
      this.platform() ? undefined : this.resources.error(),
      this.rubric.error(),
      this.goldenSetDetail.error(),
    ].some(error => error !== undefined && error !== null),
  );

  /** The revision of the draft every save of the review sends; null until it is read. */
  readonly revision = signal<number | null>(null);
  /** The sections with changes that are not saved, by id (`criteria`, `case-<id>`). */
  private readonly pendingSections = signal<ReadonlySet<string>>(new Set());
  /** The sections that are saving right now, by id. */
  private readonly savingSections = signal<ReadonlySet<string>>(new Set());
  /** The draft was changed from another tab, or it was calibrated meanwhile. */
  readonly editConflict = signal<'stale' | 'calibrated' | null>(null);
  /** Whether the review can be edited: a course draft, with permission, not calibrated yet. */
  readonly editable = computed(
    () => !this.platform() && this.canWrite() && this.editConflict() !== 'calibrated',
  );
  /** The criteria can be edited while the rubric is still a draft (not one inherited, published). */
  readonly criteriaEditable = computed(
    () => this.editable() && this.rubric.value()?.state === 'DRAFT',
  );
  /** The cases can be edited while the set of cases is still a draft. */
  readonly casesEditable = computed(
    () => this.editable() && this.goldenSetDetail.value()?.state === 'DRAFT',
  );
  /** The criteria as drafts to edit. */
  readonly criteriaDrafts = computed<CriterionDraft[]>(() =>
    criteriaFromRubric(this.rubric.value()?.dimensions ?? []),
  );
  readonly hasUnsavedChanges = computed(() => this.pendingSections().size > 0);
  /** Asks to confirm leaving with unsaved changes. */
  readonly confirmLeave = signal(false);
  private leaveDecision: Promise<boolean> | undefined;
  private leaveResolver: ((leave: boolean) => void) | undefined;
  private leaveApproved = false;
  readonly calibrating = signal(false);
  readonly runProblem = signal<RunProblem>(null);
  /** The current revision of the draft could not be read: editing would risk a conflict. */
  readonly revisionReadFailed = signal(false);
  readonly uploading = signal(false);
  readonly skillProblem = signal<SkillProblem>(null);
  readonly savingSkills = signal(false);
  /** The catalog the teacher picks from (only a course draft has skills). */
  readonly catalog = this.skillsApi.catalogResource(() => !this.platform());
  readonly catalogSkills = computed(() =>
    [...(this.catalog.value() ?? [])].sort((a, b) => a.name.localeCompare(b.name)),
  );
  private readonly picked = signal<ReadonlySet<string>>(new Set());
  /** Whether the skills already on the draft (a file, an earlier pick) stay with the new ones. */
  readonly keepCurrent = signal(true);
  readonly pickedCount = computed(() => this.picked().size);
  readonly canApplySkills = computed(
    () => this.canWrite() && !this.savingSkills() && !this.uploading() && this.pickedChanged(),
  );
  readonly skillsPending = computed(
    () => this.pickedChanged() || this.savingSkills() || this.uploading(),
  );
  readonly canCalibrate = computed(
    () =>
      this.canWrite() &&
      this.cases().length > 0 &&
      !this.calibrating() &&
      !this.loading() &&
      !this.coverageBlocks() &&
      !this.hasUnsavedChanges() &&
      (this.platform() ||
        (!this.skillsPending() &&
          (this.aiUsable() || this.aiEnabled() !== false) &&
          !this.models.isLoading() &&
          isModelChosen(this.modelOptions(), this.modelId(), !!this.models.error()))),
  );

  constructor() {
    effect(() => {
      const courseId = this.courseId();
      if (!this.platform() && courseId && this.draftId()) this.refreshRevision(courseId);
    });
  }

  /** Reads the revision of the draft again, after a conflict or when the page opens. */
  refreshRevision(courseId = this.courseId()): void {
    if (!courseId) return;
    this.bundleApi
      .readDraft(courseId, this.draftId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: draft => {
          this.revisionReadFailed.set(false);
          this.revision.set(draft.revision);
        },
        error: () => this.revisionReadFailed.set(true),
      });
  }

  /** @param id the section @param pending whether it has changes not saved */
  setPending(id: string, pending: boolean): void {
    this.pendingSections.update(current => toggled(current, id, pending));
  }

  /** @param id the section @param saving whether it is saving right now */
  setSaving(id: string, saving: boolean): void {
    this.savingSections.update(current => toggled(current, id, saving));
  }

  /** @returns whether a section other than the given one is saving (the revision is about to change) */
  otherSaving(id: string): boolean {
    return [...this.savingSections()].some(other => other !== id);
  }

  /** A section saved: the draft has a new revision and the rubric and the cases are read again. */
  onSaved(revision: number): void {
    this.revision.set(revision);
    this.editConflict.set(null);
    this.rubric.reload();
    this.goldenSetDetail.reload();
  }

  /** A save found the draft changed elsewhere, or already calibrated. */
  onConflict(kind: 'stale' | 'calibrated'): void {
    this.editConflict.set(kind);
  }

  /** Takes what the server has now; edits in progress stay in their section. */
  reloadAfterConflict(): void {
    this.editConflict.set(null);
    this.refreshRevision();
    this.reload();
  }

  /** Router guard: leaving with unsaved changes asks first. */
  canLeave(
    _targetUrl?: string,
    _byHistory?: boolean,
    _extras?: NavigationExtras,
  ): boolean | Promise<boolean> {
    if (!this.hasUnsavedChanges() || this.leaveApproved) return true;
    this.confirmLeave.set(true);
    this.leaveDecision ??= new Promise<boolean>(resolve => {
      this.leaveResolver = resolve;
    });
    return this.leaveDecision;
  }

  resolveLeave(leave: boolean): void {
    this.confirmLeave.set(false);
    this.leaveApproved = leave;
    this.leaveResolver?.(leave);
    this.leaveResolver = undefined;
    this.leaveDecision = undefined;
  }

  /** Closing or reloading the tab with unsaved changes shows the browser's own warning. */
  warnBeforeUnload(event: BeforeUnloadEvent): void {
    if (!this.hasUnsavedChanges()) return;
    event.preventDefault();
    event.returnValue = '';
  }

  reload(): void {
    if (!this.platform()) this.resources.reload();
    this.rubric.reload();
    this.goldenSetDetail.reload();
  }

  /** @returns whether a catalog skill is ticked */
  isPicked(skillKey: string): boolean {
    return this.picked().has(skillKey);
  }

  toggleSkill(skillKey: string, checked: boolean): void {
    const next = new Set(this.picked());
    if (checked) next.add(skillKey);
    else next.delete(skillKey);
    this.picked.set(next);
    this.skillProblem.set(null);
  }

  /** Something to send: ticked skills, or keeping none of the current ones. */
  private pickedChanged(): boolean {
    return this.picked().size > 0 || !this.keepCurrent();
  }

  /**
   * Replaces the skills of the draft with the ticked ones (plus the current ones when they are
   * kept). The key belongs to the exact selection, so a retry after a lost answer replays it.
   */
  applySkills(): void {
    const courseId = this.courseId();
    if (!courseId || !this.canApplySkills()) return;
    const current = this.keepCurrent() ? (this.resources.value()?.skill_version_ids ?? []) : [];
    const skills: SkillSelectionItem[] = [
      ...current.map(id => ({ skill_version_id: id })),
      ...[...this.picked()].sort().map(key => ({ skill_key: key })),
    ];
    this.savingSkills.set(true);
    this.skillProblem.set(null);
    this.skillKeys
      .send(`${this.draftId()}|select|${JSON.stringify(skills)}`, key =>
        this.bundleApi.replaceSkills(courseId, this.draftId(), skills, key),
      )
      .pipe(
        finalize(() => this.savingSkills.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          this.picked.set(new Set());
          this.keepCurrent.set(true);
          this.resources.reload();
        },
        error: (failure: unknown) => this.skillProblem.set(this.skillProblemOf(failure)),
      });
  }

  private skillProblemOf(failure: unknown): SkillProblem {
    const answer = failureAnswer(failure);
    if (answer?.status === 403) return 'forbidden';
    if (answer?.status === 409) return 'stale';
    if (answer?.status === 422 || answer?.status === 413) return 'limit';
    return 'failed';
  }

  /**
   * Attaches a Markdown skill file to the draft, next to the ones chosen from the catalog.
   *
   * @param files the file the picker gave; the first one is attached to the draft
   */
  attachSkill(files: File[]): void {
    const file = files[0];
    const courseId = this.courseId();
    if (!file || !courseId || this.uploading()) return;
    this.uploading.set(true);
    this.skillProblem.set(null);
    this.skillKeys
      .send(`${this.draftId()}|${file.name}|${file.size}|${file.lastModified}`, key =>
        this.bundleApi.attachSkill(courseId, this.draftId(), file, key),
      )
      .pipe(
        finalize(() => this.uploading.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => this.resources.reload(),
        error: (failure: unknown) => this.skillProblem.set(this.skillProblemOf(failure)),
      });
  }

  /** Starts the calibration from the draft and goes to follow it. */
  calibrate(): void {
    if (this.platform()) {
      this.calibratePlatform();
      return;
    }
    const courseId = this.courseId();
    if (!courseId || !this.canCalibrate()) return;
    this.calibrating.set(true);
    this.runProblem.set(null);
    // The key belongs to the draft and the model: a retry after a lost answer replays the same
    // run, while choosing another model is a new start (the server refuses a key reused with
    // another model).
    const modelId = this.modelId();
    this.runKeys
      .send(`${this.draftId()}|${modelId}`, key =>
        this.bundleApi.startRun(courseId, this.draftId(), key, modelId),
      )
      .pipe(
        finalize(() => this.calibrating.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: run => {
          void this.router.navigate(
            ['/courses', courseId, 'ai-consumption', 'calibration', 'runs', run.id],
            { queryParams: { draft: this.draftId() } },
          );
        },
        error: (failure: unknown) => this.runProblem.set(this.problemOf(failure)),
      });
  }

  /**
   * The platform has no draft of calibration: the template and the golden set that the bundle
   * created are published (only published versions are calibrated) and the launch opens on them,
   * where the model is chosen and the run starts.
   */
  private calibratePlatform(): void {
    const flow = this.flow;
    const rubric = this.rubric.value();
    const goldenSet = this.goldenSetDetail.value();
    if (!flow || !rubric || !goldenSet || !this.canCalibrate()) return;
    this.calibrating.set(true);
    this.runProblem.set(null);
    flow
      .publishDrafts(rubric, goldenSet)
      .pipe(
        finalize(() => this.calibrating.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: () => {
          const link = flow.calibrateLink(rubric.id, goldenSet.id);
          void this.router.navigate(link.commands, { queryParams: link.queryParams });
        },
        error: (failure: unknown) =>
          this.runProblem.set(failureAnswer(failure)?.status === 403 ? 'forbidden' : 'failed'),
      });
  }

  private problemOf(failure: unknown): RunProblem {
    const answer = failureAnswer(failure);
    const code = answer?.body?.['code'];
    if (answer?.status === 403) return 'forbidden';
    if (
      answer?.status === 409 &&
      (code === 'AI_DISABLED' || answer.body?.['error'] === 'ai_disabled')
    )
      return 'aiDisabled';
    if (answer?.status === 409 && code === 'PROVIDER_LIMITS_UNAVAILABLE') return 'providerLimits';
    if (answer?.status === 409 && code === 'CALIBRATED_PROVIDER_UNAVAILABLE') return 'noEvaluator';
    return 'failed';
  }
}

function toggled(current: ReadonlySet<string>, id: string, on: boolean): ReadonlySet<string> {
  if (current.has(id) === on) return current;
  const next = new Set(current);
  if (on) next.add(id);
  else next.delete(id);
  return next;
}
