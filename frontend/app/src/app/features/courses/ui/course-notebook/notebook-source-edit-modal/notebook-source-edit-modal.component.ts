import {
  ChangeDetectionStrategy,
  Component,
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
  GenericCheckbox,
  GenericInput,
  GenericModal,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../../core/i18n';
import { NotebookLabel, NotebookSource } from '../../../data-access/notebook.models';

/** The new name and labels of an own source. */
export interface NotebookSourceEdit {
  readonly name: string;
  readonly labelIds: readonly string[];
}

/** "Editar fuente": rename an own source, set its labels and create a new label on the way. */
@Component({
  selector: 'app-notebook-source-edit-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericInput,
    GenericModal,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './notebook-source-edit-modal.component.html',
  styleUrl: './notebook-source-edit-modal.component.css',
})
export class NotebookSourceEditModalComponent {
  readonly open = model(false);
  readonly source = input<NotebookSource | null>(null);
  readonly labels = input<readonly NotebookLabel[]>([]);
  readonly busy = input(false);
  readonly failed = input(false);

  readonly saved = output<NotebookSourceEdit>();
  readonly labelCreated = output<string>();

  protected readonly name = signal('');
  protected readonly chosen = signal<ReadonlySet<string>>(new Set());
  protected readonly newLabel = signal('');

  constructor() {
    // Opening it on a source starts from that source: its name and the labels it has.
    effect(() => {
      const source = this.source();
      if (!this.open() || !source) return;
      untracked(() => {
        this.name.set(source.name);
        this.chosen.set(
          new Set(
            this.labels()
              .filter(l => source.labels.includes(l.name))
              .map(l => l.id),
          ),
        );
        this.newLabel.set('');
      });
    });
  }

  protected setLabel(id: string, selected: boolean): void {
    const next = new Set(this.chosen());
    if (selected) next.add(id);
    else next.delete(id);
    this.chosen.set(next);
  }

  protected createLabel(): void {
    const name = this.newLabel().trim();
    if (!name) return;
    this.labelCreated.emit(name);
    this.newLabel.set('');
  }

  protected save(): void {
    this.saved.emit({ name: this.name().trim(), labelIds: [...this.chosen()] });
  }
}
