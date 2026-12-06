import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  linkedSignal,
  signal,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import {
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericSectionCard,
  GenericSkeleton,
  GenericSwitch,
} from '@2026-p4-fe/ui';

import { AppDateTimePipe } from '../../../../../../core/format/regional-format.pipes';
import { userErrorMessage } from '../../../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { httpStatusOf } from '../../../../../../core/models/problem-details.model';
import {
  pdfServerErrors,
  pdfTechnicalMax,
  pdfValuesOf,
  samePdfValues,
  validateNotebookPdf,
  withServiceFields,
  type NotebookPdfErrors,
  type NotebookPdfField,
  type NotebookPdfSettings,
  type NotebookPdfSettingsValues,
} from '../../data-access/notebook-pdf-settings.models';
import { NotebookSettingsService } from '../../data-access/notebook-settings.service';

const PREFIX = 'admin.llm.notebookSettings.pdf';

/** What the side summary of the notebook tab shows of the PDF summaries. */
export interface NotebookPdfPreview {
  readonly enabled: boolean;
  /** `null` while the field is empty or not a number: the summary says it is missing. */
  readonly maxPages: number | null;
}

/**
 * "Resúmenes en PDF" of the notebook tab (SDD 22, D14): whether the students of the organization
 * may turn a summary into a PDF and how many pages it may have. It is its own resource with its
 * own save, apart from the rest of the notebook, the same as the teacher's section.
 */
@Component({
  selector: 'app-notebook-pdf-settings-section',
  imports: [
    AppDateTimePipe,
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericSectionCard,
    GenericSkeleton,
    GenericSwitch,
    TPipe,
  ],
  templateUrl: './notebook-pdf-settings-section.component.html',
  styleUrl: './notebook-pdf-settings-section.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotebookPdfSettingsSectionComponent {
  private readonly service = inject(NotebookSettingsService);
  private readonly i18n = inject(I18nPort);

  protected readonly remote = rxResource({ stream: () => this.service.pdfSettings() });
  protected readonly baseline = computed<NotebookPdfSettings | null>(() =>
    this.remote.hasValue() ? this.remote.value() : null,
  );
  /** What the ADMIN is editing; it starts over every time the stored values change. */
  protected readonly draft = linkedSignal<NotebookPdfSettingsValues | null>(() => {
    const stored = this.baseline();
    return stored ? pdfValuesOf(stored) : null;
  });
  protected readonly technicalMax = computed(() => pdfTechnicalMax(this.baseline()));
  /** Only a service that says it is off: an older backend leaves the field out. */
  protected readonly serviceOff = computed(() => this.baseline()?.serviceEnabled === false);

  protected readonly saving = signal(false);
  protected readonly saveError = signal('');
  protected readonly saved = signal(false);
  /** What the backend rejected on the last save; editing the field clears it. */
  private readonly serverErrors = signal<NotebookPdfErrors>({});

  protected readonly errors = computed<NotebookPdfErrors>(() => {
    const draft = this.draft();
    if (!draft) return {};
    return { ...validateNotebookPdf(draft, this.technicalMax()), ...this.serverErrors() };
  });
  protected readonly invalid = computed(() => Object.keys(this.errors()).length > 0);

  /** Unsaved edits: the notebook panel adds them to its own, so the page asks before leaving. */
  readonly dirty = computed(() => {
    const draft = this.draft();
    const stored = this.baseline();
    return !!draft && !!stored && !samePdfValues(draft, stored);
  });

  /** What the side summary shows, following the edits; `null` until the values load. */
  readonly preview = computed<NotebookPdfPreview | null>(() => {
    const draft = this.draft();
    if (!draft) return null;
    const pages = draft.pdfMaxPages;
    return { enabled: draft.pdfEnabled, maxPages: Number.isFinite(pages) ? pages : null };
  });

  /** The translated message of a field, or '' when it is valid. */
  protected errorOf(field: NotebookPdfField): string {
    const error = this.errors()[field];
    if (!error) return '';
    return error.key === 'max'
      ? this.i18n.t(`${PREFIX}.errors.max`, { max: error.max ?? this.technicalMax() })
      : this.i18n.t(`${PREFIX}.errors.${error.key}`);
  }

  /** A number as the input shows it: empty while it is not a number. */
  protected text(value: number): string {
    return Number.isFinite(value) ? String(value) : '';
  }

  protected setEnabled(checked: boolean): void {
    this.update(draft => ({ ...draft, pdfEnabled: checked }));
  }

  protected setMaxPages(value: string): void {
    this.serverErrors.set({});
    this.update(draft => ({
      ...draft,
      pdfMaxPages: value.trim() === '' ? Number.NaN : Number(value),
    }));
  }

  protected discard(): void {
    const stored = this.baseline();
    if (stored) this.draft.set(pdfValuesOf(stored));
    this.serverErrors.set({});
    this.saveError.set('');
    this.saved.set(false);
  }

  protected save(): void {
    const draft = this.draft();
    if (!draft || !this.dirty() || this.invalid() || this.saving()) return;
    this.saving.set(true);
    this.saveError.set('');
    this.saved.set(false);
    this.service.savePdf(draft).subscribe({
      next: stored => {
        this.saving.set(false);
        this.remote.set(withServiceFields(stored, this.baseline()));
        this.saved.set(true);
      },
      error: (error: unknown) => {
        this.saving.set(false);
        // A 400/422 that names the pages goes to the field; anything else, above the buttons.
        const status = httpStatusOf(error);
        const rejected = status === 400 || status === 422;
        const fields = rejected ? pdfServerErrors(error) : {};
        if (Object.keys(fields).length > 0) {
          this.serverErrors.set(fields);
          return;
        }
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

  private update(change: (draft: NotebookPdfSettingsValues) => NotebookPdfSettingsValues): void {
    const draft = this.draft();
    if (!draft) return;
    this.draft.set(change(draft));
    this.saved.set(false);
  }
}
