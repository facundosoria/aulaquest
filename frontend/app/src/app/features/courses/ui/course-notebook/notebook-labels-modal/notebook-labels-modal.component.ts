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
  GenericConfirmModal,
  GenericEmptyState,
  GenericInput,
  GenericModal,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../../core/i18n';
import { NotebookLabel, NotebookSource } from '../../../data-access/notebook.models';

/** Longest label name the backend takes. */
export const NOTEBOOK_LABEL_NAME_MAX = 60;

/** Why a label name cannot be saved, before anything is sent. */
export type NotebookLabelNameProblem = 'empty' | 'tooLong' | 'duplicate';

/**
 * Checks a label name: not empty, not too long and not the name of another label (case and
 * spaces aside), as the backend would answer with the existing label instead of a new one.
 * @param name the name typed
 * @param labels the labels the student already has
 * @param exceptId the label being renamed, which may keep its own name
 * @returns the problem, or null
 */
export function labelNameProblem(
  name: string,
  labels: readonly NotebookLabel[],
  exceptId: string | null = null,
): NotebookLabelNameProblem | null {
  const clean = name.trim();
  if (!clean) return 'empty';
  if (clean.length > NOTEBOOK_LABEL_NAME_MAX) return 'tooLong';
  const taken = labels.some(label => label.id !== exceptId && sameName(label.name, clean));
  return taken ? 'duplicate' : null;
}

/** Two label names are the same one, case and spaces aside, as the backend compares them. */
function sameName(a: string, b: string): boolean {
  return a.trim().toLowerCase() === b.trim().toLowerCase();
}

/** A rename the student confirmed. */
export interface NotebookLabelRename {
  readonly id: string;
  readonly name: string;
}

/**
 * "Etiquetas": the student's labels, to create, rename and delete them. Presentational: the page
 * calls the backend and reads the labels again; a deleted label leaves its sources without it.
 */
@Component({
  selector: 'app-notebook-labels-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericInput,
    GenericModal,
    // Applied by its selector to the <generic-modal> below (focus trap and return), not by an
    // attribute; check:overlay-focus asks for it in every component with a modal or a drawer.
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './notebook-labels-modal.component.html',
  styleUrl: './notebook-labels-modal.component.css',
})
export class NotebookLabelsModalComponent {
  readonly open = model(false);
  readonly labels = input<readonly NotebookLabel[]>([]);
  /** Own sources, to say how many use each label. */
  readonly sources = input<readonly NotebookSource[]>([]);
  readonly busy = input(false);
  /** The last change failed on the backend; the page clears it on the next one. */
  readonly failed = input(false);

  readonly created = output<string>();
  readonly renamed = output<NotebookLabelRename>();
  readonly removed = output<NotebookLabel>();

  protected readonly maxLength = NOTEBOOK_LABEL_NAME_MAX;
  protected readonly newName = signal('');
  /** The label being renamed, and the name typed for it. */
  protected readonly editingId = signal<string | null>(null);
  protected readonly editName = signal('');
  /** The label waiting for the student to confirm its deletion. */
  protected readonly confirming = signal<NotebookLabel | null>(null);
  /**
   * What was sent and not yet seen in the labels: the typed text stays until the backend takes it,
   * so a failure (network, 409) does not make the student type it again.
   */
  private readonly sentNew = signal<string | null>(null);
  private readonly sentRename = signal<NotebookLabelRename | null>(null);

  protected readonly newProblem = computed(() =>
    this.newName().trim() === '' ? null : labelNameProblem(this.newName(), this.labels()),
  );
  protected readonly editProblem = computed(() =>
    labelNameProblem(this.editName(), this.labels(), this.editingId()),
  );

  /** How many own sources carry each label, by name (sources keep label names). */
  protected readonly usage = computed(() => {
    const counts = new Map<string, number>();
    for (const source of this.sources()) {
      for (const name of source.labels) counts.set(name, (counts.get(name) ?? 0) + 1);
    }
    return counts;
  });

  constructor() {
    // Each opening starts clean: nothing half typed or half confirmed carries over.
    effect(() => {
      if (!this.open()) return;
      untracked(() => {
        this.newName.set('');
        this.editingId.set(null);
        this.confirming.set(null);
        this.sentNew.set(null);
        this.sentRename.set(null);
      });
    });
    // The labels read again after a change: what they now have was saved, so its text can go.
    effect(() => {
      const labels = this.labels();
      untracked(() => {
        const created = this.sentNew();
        if (created !== null && labels.some(label => sameName(label.name, created))) {
          this.sentNew.set(null);
          if (sameName(this.newName(), created)) this.newName.set('');
        }
        const rename = this.sentRename();
        if (
          rename &&
          labels.some(label => label.id === rename.id && sameName(label.name, rename.name))
        ) {
          this.sentRename.set(null);
          if (this.editingId() === rename.id) this.editingId.set(null);
        }
      });
    });
  }

  protected create(): void {
    if (this.busy() || labelNameProblem(this.newName(), this.labels())) return;
    const name = this.newName().trim();
    this.sentNew.set(name);
    this.created.emit(name);
  }

  protected startRename(label: NotebookLabel): void {
    this.confirming.set(null);
    this.editingId.set(label.id);
    this.editName.set(label.name);
  }

  protected saveRename(): void {
    const id = this.editingId();
    if (!id || this.busy() || this.editProblem()) return;
    const label = this.labels().find(item => item.id === id);
    const name = this.editName().trim();
    if (!label || label.name === name) {
      this.editingId.set(null);
      return;
    }
    this.sentRename.set({ id, name });
    this.renamed.emit({ id, name });
  }

  protected askRemove(label: NotebookLabel): void {
    this.editingId.set(null);
    this.confirming.set(label);
  }

  protected confirmRemove(): void {
    const label = this.confirming();
    if (!label || this.busy()) return;
    this.confirming.set(null);
    this.removed.emit(label);
  }
}
