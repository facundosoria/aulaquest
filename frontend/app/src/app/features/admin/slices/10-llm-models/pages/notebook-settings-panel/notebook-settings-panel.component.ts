import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDisclosure,
  GenericInput,
  GenericSectionCard,
  GenericSegmented,
  GenericSelect,
  GenericSkeleton,
  GenericSwitch,
  type GenericSegmentedOption,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { userErrorMessage } from '../../../../../../core/http/user-error-message';
import { httpStatusOf } from '../../../../../../core/models/problem-details.model';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { CyclicNumberDirective } from '../../../../../../shared/ui/cyclic-number/cyclic-number.directive';
import {
  LAST_MONTH_DAY,
  MAX_MONTH_DAY,
  NOTEBOOK_PERIODS,
  NOTEBOOK_STUDENT_KEY_DAILY_MAX,
  defaultResetDay,
  periodKey,
  sameValues,
  validateNotebookSettings,
  valuesOf,
  type NotebookField,
  type NotebookFiles,
  type NotebookPeriod,
  type NotebookSettings,
  type NotebookSettingsValues,
} from '../../data-access/notebook-settings.models';
import { NotebookSettingsService } from '../../data-access/notebook-settings.service';
import { NotebookPdfSettingsSectionComponent } from '../notebook-pdf-settings-section/notebook-pdf-settings-section.component';

/** A course of the organization, as the page already knows it. */
export interface NotebookCourseLabel {
  readonly id: string;
  readonly label: string;
}

const WEEK_DAYS = 7;
const PREFIX = 'admin.llm.notebookSettings';

/**
 * "Cuaderno" tab of the course agent: what the student notebook allows in every course of the
 * organization and the highest values a teacher may set.
 */
@Component({
  selector: 'app-notebook-settings-panel',
  imports: [
    CyclicNumberDirective,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericDisclosure,
    GenericInput,
    GenericSectionCard,
    GenericSegmented,
    GenericSelect,
    GenericSkeleton,
    GenericSwitch,
    NotebookPdfSettingsSectionComponent,
    TPipe,
  ],
  templateUrl: './notebook-settings-panel.component.html',
  styleUrl: './notebook-settings-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotebookSettingsPanelComponent {
  private readonly service = inject(NotebookSettingsService);
  private readonly i18n = inject(I18nPort);

  /** Courses of the organization, to name the ones with their own values. */
  readonly courses = input<readonly NotebookCourseLabel[]>([]);

  protected readonly remote = rxResource({ stream: () => this.service.settings() });
  protected readonly baseline = computed<NotebookSettings | null>(() =>
    this.remote.hasValue() ? this.remote.value() : null,
  );
  /** What the ADMIN is editing; it starts over every time the stored values change. */
  protected readonly draft = linkedSignal<NotebookSettingsValues | null>(() => {
    const stored = this.baseline();
    return stored ? valuesOf(stored) : null;
  });
  protected readonly saving = signal(false);
  protected readonly saveError = signal('');
  protected readonly saved = signal(false);

  /** "Resúmenes en PDF": its own resource and its own save. */
  private readonly pdfSection = viewChild(NotebookPdfSettingsSectionComponent);
  /** Unsaved edits of the notebook values themselves. */
  protected readonly mainDirty = computed(() => {
    const draft = this.draft();
    const stored = this.baseline();
    return !!draft && !!stored && !sameValues(draft, stored);
  });
  /** Unsaved edits of the notebook or of its PDF summaries: the page asks before leaving. */
  readonly dirty = computed(() => this.mainDirty() || (this.pdfSection()?.dirty() ?? false));
  /** The PDF summaries in the side summary; `null` while they load. */
  protected readonly pdfPreview = computed(() => this.pdfSection()?.preview() ?? null);

  protected readonly errors = computed(() => {
    const draft = this.draft();
    const stored = this.baseline();
    return draft && stored ? validateNotebookSettings(draft, stored.technical) : {};
  });
  protected readonly invalid = computed(() => Object.keys(this.errors()).length > 0);

  protected readonly periodOptions = computed<GenericSegmentedOption[]>(() =>
    NOTEBOOK_PERIODS.map(period => ({
      value: period,
      label: this.i18n.t(`${PREFIX}.period.${periodKey(period)}`),
    })),
  );
  protected readonly dayOptions = computed<GenericSelectOption[]>(() => {
    const period = this.draft()?.questions.period;
    if (period === 'WEEKLY') {
      return Array.from({ length: WEEK_DAYS }, (_, index) => ({
        value: String(index + 1),
        label: this.i18n.t(`${PREFIX}.weekDays.${index + 1}`),
      }));
    }
    const days = Array.from({ length: MAX_MONTH_DAY }, (_, index) => ({
      value: String(index + 1),
      label: this.i18n.t(`${PREFIX}.monthDay`, { day: index + 1 }),
    }));
    return [...days, { value: String(LAST_MONTH_DAY), label: this.i18n.t(`${PREFIX}.lastDay`) }];
  });
  /** Highest daily cap of the own key the backend accepts. */
  protected readonly ownKeyCapMax = computed(
    () => this.baseline()?.technical.maxStudentKeyDailyLimit ?? NOTEBOOK_STUDENT_KEY_DAILY_MAX,
  );

  protected readonly unit = computed(() => {
    const period = this.draft()?.questions.period ?? 'DAILY';
    return this.i18n.t(`${PREFIX}.perPeriod.${periodKey(period)}`);
  });
  protected readonly teacherCeiling = computed(() => {
    const draft = this.draft();
    return draft ? draft.teacherLimits.questions[periodKey(draft.questions.period)] : 0;
  });
  /** When the questions go back to zero, in words: "los lunes a las 08:30". */
  protected readonly resetText = computed(() => {
    const questions = this.draft()?.questions;
    if (!questions) return '';
    const time = `${pad(questions.resetHour)}:${pad(questions.resetMinute)}`;
    if (questions.period === 'DAILY') return this.i18n.t(`${PREFIX}.resetText.daily`, { time });
    if (questions.period === 'WEEKLY') {
      const day = this.i18n.t(`${PREFIX}.weekDays.${questions.resetDay ?? 1}`);
      return this.i18n.t(`${PREFIX}.resetText.weekly`, { day, time });
    }
    return questions.resetDay === LAST_MONTH_DAY
      ? this.i18n.t(`${PREFIX}.resetText.monthlyLast`, { time })
      : this.i18n.t(`${PREFIX}.resetText.monthly`, { day: questions.resetDay ?? 1, time });
  });
  protected readonly customizedNames = computed(() => {
    const ids = this.baseline()?.customizedCourses ?? [];
    const byId = new Map(this.courses().map(course => [course.id, course.label]));
    return ids.map(id => byId.get(id) ?? this.i18n.t(`${PREFIX}.unknownCourse`));
  });
  protected readonly teacherSummary = computed(() => {
    const draft = this.draft();
    if (!draft) return '';
    return this.i18n.t(`${PREFIX}.teacher.summary`, {
      questions: this.teacherCeiling(),
      unit: this.unit(),
      files: draft.teacherLimits.maxFiles,
      mb: draft.teacherLimits.maxFileMb,
      links: draft.teacherLimits.maxLinksAndNotes,
    });
  });

  protected readonly periods = NOTEBOOK_PERIODS;
  protected readonly periodKey = periodKey;

  /** The translated message of a field, or '' when it is valid. */
  protected errorOf(field: NotebookField): string {
    const error = this.errors()[field];
    if (!error) return '';
    return error.key === 'max'
      ? this.i18n.t(`${PREFIX}.errors.max`, { max: error.max ?? 0 })
      : this.i18n.t(`${PREFIX}.errors.min`);
  }

  /** A number as the input shows it: empty while it is not a number. */
  protected text(value: number): string {
    return Number.isFinite(value) ? String(value) : '';
  }

  /** One message for the hour and the minutes, below the row: inside the short fields it breaks it. */
  protected readonly timeError = computed(() =>
    this.errorOf('questions.resetHour') || this.errorOf('questions.resetMinute')
      ? this.i18n.t(`${PREFIX}.questions.timeError`)
      : '',
  );

  /** Minutes with two digits, as a clock shows them: 05. */
  protected minutes(value: number): string {
    return Number.isFinite(value) ? pad(value) : '';
  }

  protected setSwitch(field: 'notebookEnabled' | 'studentKeyEnabled', checked: boolean): void {
    this.update(draft => ({ ...draft, [field]: checked }));
  }

  protected setPeriod(value: string): void {
    const period = value as NotebookPeriod;
    this.update(draft => {
      if (draft.questions.period === period) return draft;
      const limit = Math.min(
        draft.questions.limit,
        draft.teacherLimits.questions[periodKey(period)],
      );
      return {
        ...draft,
        questions: { ...draft.questions, period, limit, resetDay: defaultResetDay(period) },
      };
    });
  }

  protected setDay(value: string): void {
    this.update(draft => ({
      ...draft,
      questions: { ...draft.questions, resetDay: Number(value) },
    }));
  }

  protected setQuestion(
    field: 'limit' | 'resetHour' | 'resetMinute' | 'studentKeyDailyLimit',
    value: string,
  ): void {
    this.update(draft => ({
      ...draft,
      questions: { ...draft.questions, [field]: toNumber(value) },
    }));
  }

  protected setFiles(field: keyof NotebookFiles, value: string): void {
    this.update(draft => ({ ...draft, files: { ...draft.files, [field]: toNumber(value) } }));
  }

  protected setTeacherQuestions(period: NotebookPeriod, value: string): void {
    this.update(draft => ({
      ...draft,
      teacherLimits: {
        ...draft.teacherLimits,
        questions: { ...draft.teacherLimits.questions, [periodKey(period)]: toNumber(value) },
      },
    }));
  }

  protected setTeacherFiles(field: keyof NotebookFiles, value: string): void {
    this.update(draft => ({
      ...draft,
      teacherLimits: { ...draft.teacherLimits, [field]: toNumber(value) },
    }));
  }

  protected discard(): void {
    const stored = this.baseline();
    if (stored) this.draft.set(valuesOf(stored));
    this.saveError.set('');
    this.saved.set(false);
  }

  protected save(): void {
    const draft = this.draft();
    if (!draft || !this.mainDirty() || this.invalid() || this.saving()) return;
    this.saving.set(true);
    this.saveError.set('');
    this.saved.set(false);
    this.service.save(draft).subscribe({
      next: stored => {
        this.saving.set(false);
        this.remote.set(stored);
        this.saved.set(true);
      },
      error: (error: unknown) => {
        this.saving.set(false);
        // A 400/422 names the offending field (e.g. teacher_limits.questions.weekly): show it.
        // Network and 5xx failures keep the generic text.
        const status = httpStatusOf(error);
        const rejected = status === 400 || status === 422;
        this.saveError.set(
          userErrorMessage(
            error,
            this.i18n,
            rejected ? undefined : this.i18n.t(`${PREFIX}.saveError`),
          ),
        );
      },
    });
  }

  private update(change: (draft: NotebookSettingsValues) => NotebookSettingsValues): void {
    const draft = this.draft();
    if (!draft) return;
    this.draft.set(change(draft));
    this.saved.set(false);
  }
}

function pad(value: number): string {
  return Number.isFinite(value) ? String(value).padStart(2, '0') : '--';
}

function toNumber(value: string): number {
  return value.trim() === '' ? Number.NaN : Number(value);
}
