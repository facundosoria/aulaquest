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
  GenericImportButton,
  GenericInput,
  GenericModal,
  GenericTabItem,
  GenericTabs,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  NotebookOwnCounts,
  NotebookUploadProblem,
  checkNotebookFile,
  isNotebookUrl,
  notebookAccept,
  notebookSourceCounters,
} from '../../../data-access/notebook-upload';
import { NotebookLabel, NotebookLimits } from '../../../data-access/notebook.models';
import { NotebookAddFailure } from '../notebook.state';

/** What the student chose to add, with the optional name and labels. */
export interface NotebookNewSource {
  readonly name: string;
  readonly labelIds: readonly string[];
}

/** A file to add as an own source. */
export interface NotebookNewFile extends NotebookNewSource {
  readonly file: File;
}

/** A web page or a YouTube video to add as an own source. */
export interface NotebookNewLink extends NotebookNewSource {
  readonly url: string;
}

const MB = 1024 * 1024;

/**
 * "Sumar fuente": a file or a link, with an optional name and labels. It checks size and type
 * before anything is sent; the page sends it and tells here if the backend refused.
 */
@Component({
  selector: 'app-notebook-add-source-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericImportButton,
    GenericInput,
    GenericModal,
    GenericTabs,
    TPipe,
  ],
  templateUrl: './notebook-add-source-modal.component.html',
  styleUrl: './notebook-add-source-modal.component.css',
})
export class NotebookAddSourceModalComponent {
  private readonly i18n = inject(I18nPort);

  readonly open = model(false);
  readonly limits = input.required<NotebookLimits>();
  /** How many own sources of each kind the student keeps: the counters come out of it. */
  readonly counts = input.required<NotebookOwnCounts>();
  readonly labels = input<readonly NotebookLabel[]>([]);
  readonly busy = input(false);
  /** Why the backend refused the last try; cleared by the page when the modal opens again. */
  readonly failure = input<NotebookAddFailure | null>(null);
  /** Biggest file the backend said it takes on a 413, in MB; the course limit otherwise. */
  readonly failureMb = input<number | null>(null);

  readonly addFile = output<NotebookNewFile>();
  readonly addLink = output<NotebookNewLink>();

  /** The `accept` of the picker, from the types the backend takes. */
  protected get accept(): string {
    return notebookAccept(this.limits().acceptedTypes);
  }
  protected readonly tab = signal<'file' | 'link'>('file');
  protected readonly file = signal<File | null>(null);
  protected readonly url = signal('');
  protected readonly name = signal('');
  protected readonly chosenLabels = signal<ReadonlySet<string>>(new Set());
  protected readonly touched = signal(false);

  protected readonly tabs = computed<GenericTabItem[]>(() => [
    { id: 'file', label: this.i18n.t('courses.notebook.add.tabFile'), icon: 'upload' },
    { id: 'link', label: this.i18n.t('courses.notebook.add.tabLink'), icon: 'link' },
  ]);

  protected readonly maxMb = computed(() => Math.round(this.limits().maxFileBytes / MB));

  protected readonly fileProblem = computed<NotebookUploadProblem | null>(() => {
    const file = this.file();
    return file
      ? checkNotebookFile(file, this.limits(), this.counts().total, this.counts().files)
      : null;
  });

  private readonly room = computed(() => notebookSourceCounters(this.limits(), this.counts()));

  /** No more files fit: the picker is off, links can still be added if they fit. */
  protected readonly filesFull = computed(() => !this.room().canAddFile);
  /** No more links or notes fit: only files can still be added if they fit. */
  protected readonly linksFull = computed(() => !this.room().canAddLinkOrNote);
  /** Max of each kind, for the messages that name it. */
  protected readonly maxFiles = computed(() => this.room().files?.max ?? 0);
  protected readonly maxLinks = computed(() => this.room().linksAndNotes?.max ?? 0);
  /** The MB a 413 names: what the backend said, or the course limit. */
  protected readonly failureMbShown = computed(() => this.failureMb() ?? this.maxMb());

  protected readonly linkInvalid = computed(
    () => this.touched() && this.url().trim() !== '' && !isNotebookUrl(this.url()),
  );

  /** Nothing fits at all and the course limits only the total (before 4.107.0). */
  protected readonly limitReached = computed(() => {
    const total = this.room().total;
    return total !== null && total.used >= total.max;
  });

  protected readonly canSubmit = computed(() => {
    if (this.busy()) return false;
    return this.tab() === 'file'
      ? !this.filesFull() && this.file() !== null && this.fileProblem() === null
      : !this.linksFull() && isNotebookUrl(this.url());
  });

  constructor() {
    // Each opening starts clean: a previous file, address or failure never carries over.
    effect(() => {
      if (!this.open()) return;
      untracked(() => {
        this.tab.set('file');
        this.file.set(null);
        this.url.set('');
        this.name.set('');
        this.chosenLabels.set(new Set());
        this.touched.set(false);
      });
    });
  }

  protected pickFile(files: readonly File[]): void {
    this.file.set(files[0] ?? null);
  }

  protected setLabel(id: string, selected: boolean): void {
    const next = new Set(this.chosenLabels());
    if (selected) next.add(id);
    else next.delete(id);
    this.chosenLabels.set(next);
  }

  protected submit(): void {
    this.touched.set(true);
    if (!this.canSubmit()) return;
    const extras: NotebookNewSource = {
      name: this.name().trim(),
      labelIds: [...this.chosenLabels()],
    };
    const file = this.file();
    if (this.tab() === 'file' && file) this.addFile.emit({ ...extras, file });
    else this.addLink.emit({ ...extras, url: this.url().trim() });
  }
}
