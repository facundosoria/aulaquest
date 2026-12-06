import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericDataItem,
  GenericDataList,
  GenericInput,
  GenericModal,
  GenericSegmented,
  GenericSegmentedOption,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  NotebookLabel,
  NotebookPdfInfo,
  NotebookPdfRequest,
  SummaryPlan,
} from '../../../data-access/notebook.models';

/** Name of the PDF, as the backend takes it (SDD 22, §5.3). */
export const PDF_NAME_MIN = 3;
export const PDF_NAME_MAX = 120;

/** Pages proposed when the modal opens, or the most allowed if fewer. */
const DEFAULT_PAGES = 3;

/** The index only makes sense from this many pages. */
export const PDF_TOC_MIN_PAGES = 3;

/** Guard of any PDF when `GET /` does not say it. */
const FALLBACK_TECHNICAL_MAX = 100;

/** Why "Crear PDF" of the modal cannot be confirmed; `null` when it can. */
export type PdfModalBlocker =
  'name' | 'pages' | 'overTeacherMax' | 'overTechnicalMax' | 'noFileRoom' | 'noInteractions';

/** Interactions a PDF of these pages costs with the course key: one every N pages, at least 1. */
export function pdfCost(pages: number, pagesPerInteraction: number): number {
  return Math.max(1, Math.ceil(Math.max(1, pages) / Math.max(1, pagesPerInteraction)));
}

/**
 * The modal of "Crear PDF" (SDD 22, §5.3, D4): only the options of the document — the content was
 * agreed in the chat and in the plan. Shows live what it costs and the room it takes, and says why
 * it cannot be confirmed. The page sends the request and tells its failure here.
 */
@Component({
  selector: 'app-notebook-pdf-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericDataList,
    GenericInput,
    GenericModal,
    GenericSegmented,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './notebook-pdf-modal.component.html',
  styleUrl: './notebook-pdf-modal.component.css',
})
export class NotebookPdfModalComponent {
  private readonly i18n = inject(I18nPort);

  readonly open = model<boolean>(false);
  readonly plan = input<SummaryPlan | null>(null);
  readonly version = input<number>(1);
  readonly selectedSourcesCount = input<number>(0);
  /** What `GET /` said about PDFs: the teacher's pages, the guard and the cost per page. */
  readonly pdf = input<NotebookPdfInfo | null>(null);
  /** The student's own key answers: no page limit of the course, the use is theirs. */
  readonly studentKey = input<boolean>(false);
  /** Interactions left and per period; `null` when not counted. */
  readonly remainingInteractions = input<number | null>(null);
  readonly totalInteractions = input<number | null>(null);
  /** Own files and PDFs the student has, and the most the course allows (`maxFiles`). */
  readonly ownFilesUsed = input<number>(0);
  readonly maxFiles = input<number | null>(null);
  /** The student's labels, to put on the PDF. */
  readonly labels = input<readonly NotebookLabel[]>([]);
  readonly busy = input<boolean>(false);
  /** Translation key of why the last try failed; `null` when none did. */
  readonly failure = input<string | null>(null);
  /** The most pages the backend said it takes, on a 422 of `pages`. */
  readonly failureMax = input<number | null>(null);

  readonly submitPdf = output<NotebookPdfRequest>();

  protected readonly nameMax = PDF_NAME_MAX;
  protected readonly tocMinPages = PDF_TOC_MIN_PAGES;

  protected readonly name = signal('');
  protected readonly pagesText = signal(String(DEFAULT_PAGES));
  protected readonly pageSize = signal<'a4' | 'letter'>('a4');
  protected readonly fontSize = signal<'normal' | 'large'>('normal');
  protected readonly cover = signal(true);
  protected readonly toc = signal(true);
  protected readonly sourcesList = signal(true);
  protected readonly labelIds = signal<ReadonlySet<string>>(new Set());

  protected readonly pageSizeOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'a4', label: this.i18n.t('courses.notebook.pdfModal.sizes.a4') },
    { value: 'letter', label: this.i18n.t('courses.notebook.pdfModal.sizes.letter') },
  ]);

  protected readonly fontSizeOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'normal', label: this.i18n.t('courses.notebook.pdfModal.fonts.normal') },
    { value: 'large', label: this.i18n.t('courses.notebook.pdfModal.fonts.large') },
  ]);

  /** The pages typed, or `NaN` when they are not a whole number. */
  protected readonly pages = computed(() => {
    const text = this.pagesText().trim();
    return /^\d+$/.test(text) ? Number(text) : Number.NaN;
  });

  private readonly technicalMax = computed(
    () => this.pdf()?.technicalMaxPages ?? FALLBACK_TECHNICAL_MAX,
  );

  /** The teacher's pages when the course pays; with the own key only the technical guard. */
  protected readonly teacherMax = computed(() =>
    this.studentKey() ? null : (this.pdf()?.maxPages ?? null),
  );

  protected readonly cost = computed(() =>
    pdfCost(this.pages() || 1, this.pdf()?.pagesPerInteraction ?? 2),
  );

  protected readonly tocAllowed = computed(() => this.pages() >= PDF_TOC_MIN_PAGES);

  protected readonly blocker = computed<PdfModalBlocker | null>(() => {
    const name = this.name().trim();
    if (name.length < PDF_NAME_MIN) return 'name';
    const pages = this.pages();
    if (!Number.isInteger(pages) || pages < 1) return 'pages';
    const teacherMax = this.teacherMax();
    if (teacherMax !== null && pages > teacherMax) return 'overTeacherMax';
    if (pages > this.technicalMax()) return 'overTechnicalMax';
    const maxFiles = this.maxFiles();
    if (maxFiles !== null && this.ownFilesUsed() >= maxFiles) return 'noFileRoom';
    const remaining = this.remainingInteractions();
    if (!this.studentKey() && remaining !== null && remaining < this.cost()) {
      return 'noInteractions';
    }
    return null;
  });

  protected readonly blockerParams = computed(() => ({
    min: PDF_NAME_MIN,
    max: this.teacherMax() ?? this.technicalMax(),
    technical: this.technicalMax(),
    files: this.maxFiles() ?? 0,
    cost: this.cost(),
    remaining: this.remainingInteractions() ?? 0,
  }));

  protected readonly pagesHint = computed(() => {
    const max = this.teacherMax();
    return max !== null
      ? this.i18n.t('courses.notebook.pdfModal.pagesHint', { max })
      : this.i18n.t('courses.notebook.pdfModal.pagesHintOwnKey');
  });

  protected readonly summaryItems = computed<GenericDataItem[]>(() => {
    const remaining = this.remainingInteractions();
    const total = this.totalInteractions();
    const cost = this.cost();
    const costText = this.studentKey()
      ? this.i18n.t('courses.notebook.pdfModal.summary.studentKeyCost')
      : remaining !== null && total !== null
        ? this.i18n.t('courses.notebook.pdfModal.summary.interactionsWithTotal', {
            cost,
            remaining,
            total,
          })
        : this.i18n.t('courses.notebook.pdfModal.summary.interactionsSimple', { cost });

    const maxFiles = this.maxFiles();
    const storageText =
      maxFiles === null
        ? this.i18n.t('courses.notebook.pdfModal.summary.filesUnknown')
        : this.i18n.t('courses.notebook.pdfModal.summary.filesUsed', {
            max: maxFiles,
            left: Math.max(0, maxFiles - this.ownFilesUsed() - 1),
          });

    const sections = this.plan()?.sections ?? [];
    const uncovered = sections.filter(section => section.uncovered).length;
    const sectionsText =
      uncovered > 0
        ? this.i18n.t('courses.notebook.pdfModal.summary.sectionsWithUncovered', {
            count: sections.length,
            uncovered,
          })
        : this.i18n.t('courses.notebook.pdfModal.summary.sectionsSimple', {
            count: sections.length,
          });

    return [
      {
        key: 'cost',
        label: this.i18n.t('courses.notebook.pdfModal.summary.costLabel'),
        value: costText,
      },
      {
        key: 'storage',
        label: this.i18n.t('courses.notebook.pdfModal.summary.storageLabel'),
        value: storageText,
      },
      {
        key: 'sources',
        label: this.i18n.t('courses.notebook.pdfModal.summary.sourcesLabel'),
        value: this.i18n.t('courses.notebook.pdfModal.summary.sourcesCount', {
          count: this.selectedSourcesCount(),
        }),
      },
      {
        key: 'sections',
        label: this.i18n.t('courses.notebook.pdfModal.summary.sectionsLabel'),
        value: sectionsText,
      },
    ];
  });

  constructor() {
    // Every opening starts from the plan on screen: its title and the pages that fit. A new plan
    // value while it is open does not wipe what the student already chose.
    let wasOpen = false;
    effect(() => {
      const isOpen = this.open();
      if (isOpen && !wasOpen) untracked(() => this.resetForm(this.plan()));
      wasOpen = isOpen;
    });
  }

  private resetForm(plan: SummaryPlan | null): void {
    this.name.set((plan?.title ?? '').slice(0, PDF_NAME_MAX));
    const max = this.teacherMax() ?? this.technicalMax();
    this.pagesText.set(String(Math.max(1, Math.min(DEFAULT_PAGES, max))));
    this.pageSize.set('a4');
    this.fontSize.set('normal');
    this.cover.set(true);
    this.toc.set(true);
    this.sourcesList.set(true);
    this.labelIds.set(new Set());
  }

  protected isLabelChosen(id: string): boolean {
    return this.labelIds().has(id);
  }

  protected setLabel(id: string, chosen: boolean): void {
    this.labelIds.update(ids => {
      const next = new Set(ids);
      if (chosen) next.add(id);
      else next.delete(id);
      return next;
    });
  }

  protected submit(): void {
    if (this.blocker() !== null || this.busy()) return;
    const labelIds = [...this.labelIds()];
    this.submitPdf.emit({
      name: this.name().trim(),
      pages: this.pages(),
      pageSize: this.pageSize(),
      fontSize: this.fontSize(),
      cover: this.cover(),
      toc: this.tocAllowed() && this.toc(),
      sourcesList: this.sourcesList(),
      ...(labelIds.length > 0 ? { labelIds } : {}),
    });
  }
}
