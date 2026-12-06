import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericButtonStyle,
  GenericConfirmModal,
  GenericInput,
  GenericSegmented,
  GenericSectionCard,
  GenericSegmentedOption,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericSwitch,
} from '@2026-p4-fe/ui';

import { userErrorMessage } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { CyclicNumberDirective } from '../../../../shared/ui/cyclic-number/cyclic-number.directive';
import { FunctionModelsService } from '../../../admin/slices/10-llm-models/data-access/function-models.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseAiUnsavedChangesRegistry } from '../../data-access/course-ai-unsaved-changes.guard';
import {
  NotebookAnswerKey,
  NotebookCoursePdfSettings,
  NotebookCourseSettings,
  NotebookResetPeriod,
} from '../../data-access/notebook-course-settings.models';
import { NotebookCourseSettingsService } from '../../data-access/notebook-course-settings.service';
import { CourseAiHeaderComponent } from '../../ui/course-ai-header/course-ai-header.component';
import {
  CourseAiSection,
  CourseAiSectionNavComponent,
} from '../../ui/course-ai-section-nav/course-ai-section-nav.component';
import {
  NotebookCourseDraft,
  NotebookDraftField,
  ceilingOf,
  changeOf,
  draftOf,
  firstDayOf,
  hasOwnCap,
  invalidFields,
} from './notebook-course-draft';
import {
  NotebookPdfDraft,
  NotebookPdfDraftField,
  pdfCeilingOf,
  pdfChangeOf,
  pdfDraftOf,
  pdfInvalidFields,
  pdfSwitchLocked,
} from './notebook-pdf-draft';

type Status = 'loading' | 'ready' | 'error';
const PERIODS: readonly NotebookResetPeriod[] = ['DAILY', 'WEEKLY', 'MONTHLY'];
/** Highest day of the month; a shorter month resets on its last day. */
const MAX_MONTH_DAY = 31;
const WEEK_DAYS = 7;

/**
 * Course AI → Cuaderno: the student notebook of the course. With the institution key everything the
 * ADMIN sets rules and the teacher only sees it; with the teacher's own key the teacher changes what
 * they want, starting from the ADMIN values, with the upload limit as the only cap.
 */
@Component({
  selector: 'app-cohort-ai-notebook-page',
  imports: [
    CyclicNumberDirective,
    CourseAiHeaderComponent,
    CourseAiSectionNavComponent,
    ErrorStateComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericButtonStyle,
    GenericConfirmModal,
    GenericInput,
    GenericSectionCard,
    GenericSegmented,
    GenericSelect,
    GenericSkeleton,
    GenericSwitch,
    RouterLink,
    TPipe,
  ],
  templateUrl: './cohort-ai-notebook-page.component.html',
  styleUrl: './cohort-ai-notebook-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'data-fit-viewport': '' },
})
export class CohortAiNotebookPageComponent {
  private readonly cohort = inject(CohortContextFacade);
  private readonly route = inject(ActivatedRoute);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly api = inject(NotebookCourseSettingsService);
  private readonly models = inject(FunctionModelsService);
  private readonly leaveRegistry = inject(CourseAiUnsavedChangesRegistry);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly section = this.route.snapshot.data['section'] as CourseAiSection;
  protected readonly cohortId = computed(() => this.cohort.cohort()?.id);

  protected readonly status = signal<Status>('loading');
  protected readonly settings = signal<NotebookCourseSettings | null>(null);
  protected readonly draft = signal<NotebookCourseDraft | null>(null);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  /** The teacher picked "Mi key" while the course answers with the institution key. */
  protected readonly wantsOwnKey = signal(false);
  protected readonly confirmInstitutionKey = signal(false);
  protected readonly confirmReset = signal(false);
  protected readonly confirmLeave = signal(false);
  private leaveDecision: ((allow: boolean) => void) | null = null;

  // "Resúmenes en PDF" (SDD 22, D14): editable with any key of the course, saved on its own.
  protected readonly pdfSettings = signal<NotebookCoursePdfSettings | null>(null);
  protected readonly pdfDraft = signal<NotebookPdfDraft | null>(null);
  protected readonly pdfStatus = signal<Status>('loading');
  protected readonly pdfSaving = signal(false);
  protected readonly pdfError = signal<string | null>(null);
  protected readonly pdfInvalid = computed<readonly NotebookPdfDraftField[]>(() => {
    const settings = this.pdfSettings();
    const draft = this.pdfDraft();
    return settings && draft ? pdfInvalidFields(settings, draft) : [];
  });
  protected readonly pdfDirty = computed(() => {
    const settings = this.pdfSettings();
    const draft = this.pdfDraft();
    return !!settings && !!draft && JSON.stringify(pdfDraftOf(settings)) !== JSON.stringify(draft);
  });
  protected readonly pdfLocked = computed(() => {
    const settings = this.pdfSettings();
    return settings ? pdfSwitchLocked(settings) : true;
  });

  protected readonly keyOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'INSTITUTION', label: this.i18n.t('courseNotebookSettings.key.institution') },
    { value: 'TEACHER', label: this.i18n.t('courseNotebookSettings.key.own') },
  ]);
  protected readonly periodOptions = computed<GenericSegmentedOption[]>(() =>
    PERIODS.map(value => ({
      value,
      label: this.i18n.t('courseNotebookSettings.period.' + value),
    })),
  );
  protected readonly dayOptions = computed<GenericSelectOption[]>(() => {
    const period = this.draft()?.period;
    if (period === 'WEEKLY') {
      return Array.from({ length: WEEK_DAYS }, (_, i) => ({
        value: String(i + 1),
        label: this.i18n.t('courseNotebookSettings.weekDay.' + (i + 1)),
      }));
    }
    const days = Array.from({ length: MAX_MONTH_DAY }, (_, i) => ({
      value: String(i + 1),
      label: this.i18n.t('courseNotebookSettings.monthDay', { day: i + 1 }),
    }));
    return [...days, { value: '0', label: this.i18n.t('courseNotebookSettings.lastDay') }];
  });

  /** What the key segmented shows: the real key, or "Mi key" while the teacher is choosing it. */
  protected readonly shownKey = computed<NotebookAnswerKey>(() =>
    this.wantsOwnKey() ? 'TEACHER' : (this.settings()?.answersWith ?? 'INSTITUTION'),
  );
  /** Only with the teacher's own key the teacher can change the notebook of the course. */
  protected readonly ownKey = computed(() => this.settings()?.editable === true);
  protected readonly invalid = computed<readonly NotebookDraftField[]>(() => {
    const settings = this.settings();
    const draft = this.draft();
    return settings && draft ? invalidFields(settings, draft) : [];
  });
  protected readonly dirty = computed(() => {
    const settings = this.settings();
    const draft = this.draft();
    return !!settings && !!draft && JSON.stringify(draftOf(settings)) !== JSON.stringify(draft);
  });
  /** True when the course already set something of its own. */
  protected readonly hasOwnValues = computed(() => !!this.settings()?.updatedAt);

  constructor() {
    effect(() => {
      const id = this.cohortId();
      if (id)
        untracked(() => {
          this.load(id);
          this.loadPdf(id);
        });
    });
    this.leaveRegistry.register(this);
    this.destroyRef.onDestroy(() => {
      this.leaveRegistry.unregister(this);
      this.leaveDecision?.(false);
    });
  }

  protected load(id: string): void {
    this.status.set('loading');
    this.api
      .get(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: settings => this.show(settings),
        error: (err: unknown) => {
          this.error.set(userErrorMessage(err, this.i18n));
          this.status.set('error');
        },
      });
  }

  protected loadPdf(id: string): void {
    this.pdfStatus.set('loading');
    this.api
      .getPdf(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: settings => this.showPdf(settings),
        error: (err: unknown) => {
          this.pdfError.set(userErrorMessage(err, this.i18n));
          this.pdfStatus.set('error');
        },
      });
  }

  private showPdf(settings: NotebookCoursePdfSettings): void {
    this.pdfSettings.set(settings);
    this.pdfDraft.set(pdfDraftOf(settings));
    this.pdfError.set(null);
    this.pdfStatus.set('ready');
  }

  protected updatePdf<K extends keyof NotebookPdfDraft>(key: K, value: NotebookPdfDraft[K]): void {
    this.pdfDraft.update(draft => (draft ? { ...draft, [key]: value } : draft));
  }

  protected savePdf(): void {
    const id = this.cohortId();
    const settings = this.pdfSettings();
    const draft = this.pdfDraft();
    if (!id || !settings || !draft || this.pdfInvalid().length > 0) return;
    this.pdfSaving.set(true);
    this.pdfError.set(null);
    this.api
      .savePdf(id, pdfChangeOf(settings, draft))
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: saved => {
          this.pdfSaving.set(false);
          this.showPdf(saved);
          // The files limit is shared with "Archivos": read it again so both show the same.
          this.refreshSharedFiles(id);
          this.toast.success(this.i18n.t('courseNotebookSettings.pdf.saved'));
        },
        error: (err: unknown) => {
          this.pdfSaving.set(false);
          this.pdfError.set(userErrorMessage(err, this.i18n));
        },
      });
  }

  /**
   * Reads the settings again after saving the PDF limits without losing unsaved edits of the main
   * form: only its files limit follows the saved value, unless the teacher was editing it too.
   */
  private refreshSharedFiles(id: string): void {
    if (!this.dirty()) {
      this.load(id);
      return;
    }
    const before = this.settings();
    this.api
      .get(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: settings => {
          const kept = this.draft();
          const filesEdited = !!before && !!kept && kept.files !== draftOf(before).files;
          this.settings.set(settings);
          if (kept && !filesEdited) this.draft.set({ ...kept, files: draftOf(settings).files });
        },
        // The unsaved edits stay: the failure shows above the form, not as the error state.
        error: (err: unknown) => this.error.set(userErrorMessage(err, this.i18n)),
      });
  }

  protected discardPdf(): void {
    const settings = this.pdfSettings();
    if (settings) this.pdfDraft.set(pdfDraftOf(settings));
  }

  /** "Máximo de la institución: 10" with the institution key; the free choice otherwise. */
  protected pdfHint(field: NotebookPdfDraftField): string {
    const settings = this.pdfSettings();
    if (!settings) return '';
    const max = pdfCeilingOf(settings, field);
    return max === null
      ? this.i18n.t('courseNotebookSettings.pdf.hintOwnKey')
      : this.i18n.t('courseNotebookSettings.pdf.hintCeiling', { max });
  }

  protected pdfFieldError(field: NotebookPdfDraftField): string {
    if (!this.pdfInvalid().includes(field)) return '';
    const settings = this.pdfSettings();
    const max = settings ? pdfCeilingOf(settings, field) : null;
    return max === null
      ? this.i18n.t('courseNotebookSettings.pdf.errors.min')
      : this.i18n.t('courseNotebookSettings.errors.range', { max });
  }

  private show(settings: NotebookCourseSettings): void {
    this.settings.set(settings);
    this.draft.set(draftOf(settings));
    this.wantsOwnKey.set(false);
    this.error.set(null);
    this.status.set('ready');
  }

  protected update<K extends keyof NotebookCourseDraft>(
    key: K,
    value: NotebookCourseDraft[K],
  ): void {
    this.draft.update(draft => (draft ? { ...draft, [key]: value } : draft));
  }

  protected pickPeriod(value: string): void {
    const period = value as NotebookResetPeriod;
    const settings = this.settings();
    this.draft.update(draft => {
      if (!draft || !settings || draft.period === period) return draft;
      // A limit thought for another period does not carry over: it takes this period's default.
      const limit = settings.defaults.interactionLimits[period];
      return { ...draft, period, day: firstDayOf(period), limit: String(limit) };
    });
  }

  protected pickKey(value: string): void {
    const settings = this.settings();
    if (!settings) return;
    if (value === 'INSTITUTION' && settings.answersWith === 'TEACHER') {
      this.confirmInstitutionKey.set(true);
      return;
    }
    this.wantsOwnKey.set(value === 'TEACHER' && settings.answersWith === 'INSTITUTION');
  }

  /** Stops answering with the teacher key: the personal key of use agent is turned off. */
  protected useInstitutionKey(): void {
    const id = this.cohortId();
    if (!id) return;
    this.saving.set(true);
    this.models
      .deactivatePersonalKey(id, 'agent')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.load(id);
        },
        error: (err: unknown) => {
          this.saving.set(false);
          this.error.set(userErrorMessage(err, this.i18n));
        },
      });
  }

  protected save(): void {
    const id = this.cohortId();
    const settings = this.settings();
    const draft = this.draft();
    if (!id || !settings || !draft || this.invalid().length > 0) return;
    this.saving.set(true);
    this.error.set(null);
    this.api
      .save(id, changeOf(settings, draft))
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: saved => {
          this.saving.set(false);
          this.show(saved);
          this.toast.success(this.i18n.t('courseNotebookSettings.saved'));
        },
        error: (err: unknown) => {
          this.saving.set(false);
          this.error.set(userErrorMessage(err, this.i18n));
        },
      });
  }

  protected discard(): void {
    const settings = this.settings();
    if (settings) this.draft.set(draftOf(settings));
  }

  protected resetToInstitution(): void {
    const id = this.cohortId();
    if (!id) return;
    this.saving.set(true);
    this.api
      .reset(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.saving.set(false);
          this.load(id);
        },
        error: (err: unknown) => {
          this.saving.set(false);
          this.error.set(userErrorMessage(err, this.i18n));
        },
      });
  }

  /** Ceiling shown next to a field, or null without one. */
  /** The backend has the daily cap of the own key: its row shows. */
  protected readonly showsOwnCap = computed(() => {
    const settings = this.settings();
    return !!settings && hasOwnCap(settings);
  });

  /** "Propio del curso" on the daily cap of the own key, when the course set its own. */
  protected readonly ownCapIsOwn = computed(() => {
    const value = this.settings()?.studentKeyDailyLimit;
    return value !== null && value !== undefined;
  });

  /** "Referencia de la institución: 300 · máximo 300": the institution's cap is also the top. */
  protected readonly ownCapHint = computed(() => {
    const settings = this.settings();
    const base = this.i18n.t('courseNotebookSettings.questions.ownKeyCapHint');
    const value = settings?.defaults.studentKeyDailyLimit;
    if (!settings?.editable || typeof value !== 'number') return base;
    const reference = this.i18n.t('courseNotebookSettings.hintReference', { value, max: value });
    return `${base} ${reference}`;
  });

  protected ceiling(field: 'limit' | 'files' | 'mb' | 'ownCap'): number | null {
    const settings = this.settings();
    return settings ? ceilingOf(settings, field) : null;
  }

  /** Error text of a field, or '' when it is valid. */
  /** One message for the hour and the minutes, below the row: inside the short fields it breaks it. */
  protected timeError(): string {
    const wrong = this.invalid();
    return wrong.includes('hour') || wrong.includes('minute')
      ? this.i18n.t('courseNotebookSettings.errors.time')
      : '';
  }

  protected fieldError(field: NotebookDraftField): string {
    if (!this.invalid().includes(field)) return '';
    const top =
      field === 'limit' || field === 'files' || field === 'mb' || field === 'ownCap'
        ? this.ceiling(field)
        : null;
    return top === null
      ? this.i18n.t('courseNotebookSettings.errors.' + field)
      : this.i18n.t('courseNotebookSettings.errors.range', { max: top });
  }

  /** "Propio del curso" when the course set a limit different from the institution's. */
  protected ownLimit(): boolean {
    const settings = this.settings();
    return settings?.interactionLimit !== null && settings?.interactionLimit !== undefined;
  }

  /** "Referencia de la institución: 10 · máximo 50" with the teacher key; nothing otherwise. */
  protected hint(field: 'limit' | 'files' | 'mb' | 'links'): string {
    const settings = this.settings();
    const draft = this.draft();
    if (!settings || !draft || !settings.editable) return '';
    const inst = settings.defaults;
    const ceilings = settings.ceilings;
    const reference: Record<typeof field, readonly [number, number]> = {
      limit: [inst.interactionLimits[draft.period], ceilings.interactionLimits[draft.period]],
      files: [inst.maxFiles ?? 0, ceilings.maxFiles],
      mb: [inst.maxFileMb ?? 0, ceilings.maxFileMb],
      links: [inst.maxLinksAndNotes ?? 0, ceilings.maxLinksAndNotes],
    };
    const [value, max] = reference[field];
    return this.i18n.t('courseNotebookSettings.hintReference', { value, max });
  }

  /**
   * When the questions renew, in one short shape for the three periods: "Todos los días · 00:00
   * hs", "Cada lunes · 00:00 hs", "Cada día 15 · 00:00 hs" or "Cada fin de mes · 00:00 hs".
   */
  protected nextReset(): string {
    const draft = this.draft();
    if (!draft) return '';
    const time = `${draft.hour.padStart(2, '0')}:${draft.minute.padStart(2, '0')}`;
    const every = 'courseNotebookSettings.preview.every';
    let when: string;
    if (draft.period === 'DAILY') when = this.i18n.t(`${every}.daily`);
    else if (draft.period === 'WEEKLY') when = this.i18n.t(`${every}.week.${draft.day}`);
    else if (draft.day === '0') when = this.i18n.t(`${every}.lastDay`);
    else when = this.i18n.t(`${every}.monthDay`, { day: draft.day });
    return this.i18n.t('courseNotebookSettings.preview.renewsAt', { when, time });
  }

  canLeave(): boolean | Promise<boolean> {
    if (!this.dirty() && !this.pdfDirty()) return true;
    this.confirmLeave.set(true);
    return new Promise<boolean>(resolve => (this.leaveDecision = resolve));
  }

  protected decideLeave(allow: boolean): void {
    this.confirmLeave.set(false);
    const resolve = this.leaveDecision;
    this.leaveDecision = null;
    resolve?.(allow);
  }
}
