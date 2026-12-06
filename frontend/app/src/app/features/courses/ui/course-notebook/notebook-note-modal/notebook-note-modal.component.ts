import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericInput,
  GenericMarkdownEditor,
  GenericMarkdownPreview,
  GenericMarkupView,
  GenericModal,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../../core/i18n';
import {
  NOTEBOOK_MAX_NOTE_CHARS,
  NOTEBOOK_MIN_NOTE_CHARS,
  NotebookNote,
  NotebookNoteFormat,
  NotebookNoteRequest,
} from '../../../data-access/notebook.models';
import { NotebookAddFailure } from '../notebook.state';

/** Longest title of a note, in characters. */
export const NOTEBOOK_NOTE_TITLE_MAX = 255;

/** The format of every note written in the notebook: a Markdown (.md) text. */
export const NOTEBOOK_NEW_NOTE_FORMAT: NotebookNoteFormat = 'md';

/** Whether a note can be saved: a title, and a text between the shortest and longest allowed. */
export function noteProblem(
  request: NotebookNoteRequest,
  maxChars: number,
): 'noTitle' | 'tooShort' | 'tooLong' | null {
  if (request.title.trim() === '') return 'noTitle';
  const length = request.content.trim().length;
  if (length < NOTEBOOK_MIN_NOTE_CHARS) return 'tooShort';
  return length > maxChars ? 'tooLong' : null;
}

/**
 * How the preview shows a note: Markdown formatted, anything else as plain text. A note written
 * as HTML is never rendered as HTML, as the contract asks.
 */
export function notePreviewFormat(format: NotebookNoteFormat): 'markdown' | 'text' {
  return format === 'md' ? 'markdown' : 'text';
}

/**
 * "Escribir nota": the Markdown editor of an own note, to write a new one or to open and change
 * one already there, with a preview. A new note is always a .md text; an edited one keeps the
 * format it was written in.
 */
@Component({
  selector: 'app-notebook-note-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericInput,
    GenericMarkdownEditor,
    GenericMarkdownPreview,
    GenericMarkupView,
    GenericModal,
    GenericSpinner,
    TPipe,
  ],
  templateUrl: './notebook-note-modal.component.html',
  styleUrl: './notebook-note-modal.component.css',
})
export class NotebookNoteModalComponent {
  readonly open = model(false);
  /** The note being edited; `null` writes a new one. */
  readonly note = input<NotebookNote | null>(null);
  /** The note is being read to be edited: the editor waits for it. */
  readonly loading = input(false);
  readonly maxChars = input(NOTEBOOK_MAX_NOTE_CHARS);
  readonly busy = input(false);
  readonly failure = input<NotebookAddFailure | null>(null);

  readonly saved = output<NotebookNoteRequest>();

  protected readonly titleMax = NOTEBOOK_NOTE_TITLE_MAX;
  protected readonly minChars = NOTEBOOK_MIN_NOTE_CHARS;
  protected readonly title = signal('');
  protected readonly content = signal('');
  protected readonly touched = signal(false);

  protected readonly editing = computed(() => this.note() !== null);
  protected readonly format = computed(() => this.note()?.format ?? NOTEBOOK_NEW_NOTE_FORMAT);
  protected readonly previewFormat = computed(() => notePreviewFormat(this.format()));
  protected readonly request = computed<NotebookNoteRequest>(() => ({
    title: this.title().trim(),
    content: this.content(),
    format: this.format(),
  }));
  protected readonly problem = computed(() => noteProblem(this.request(), this.maxChars()));
  protected readonly missing = computed(() =>
    Math.max(0, NOTEBOOK_MIN_NOTE_CHARS - this.content().trim().length),
  );
  protected readonly canSave = computed(
    () => !this.busy() && !this.loading() && this.problem() === null,
  );

  constructor() {
    // Opening it starts from the note being edited, or empty for a new one.
    effect(() => {
      const open = this.open();
      const note = this.note();
      if (!open) return;
      untracked(() => {
        this.title.set(note?.title ?? '');
        this.content.set(note?.content ?? '');
        this.touched.set(false);
      });
    });
  }

  protected save(): void {
    this.touched.set(true);
    if (this.canSave()) this.saved.emit(this.request());
  }
}
