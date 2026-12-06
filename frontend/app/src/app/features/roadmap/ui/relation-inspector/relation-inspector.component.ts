import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton, GenericCheckbox, GenericIconButton, GenericInput } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { EditorRelationKind } from '../../domain/graph-editor-projection';

/**
 * The selected relation as two ends and a verb. A requirement reads «dependent ↓ Requiere
 * prerequisite»: ORIGEN (`top`) is the node that owns the rule, the opposite of the map's arrow.
 */
export interface RelationFlowView {
  /** ORIGEN: the dependent of a requirement, the source of an informational relation. */
  readonly top: string;
  /** DESTINO: the prerequisite of a requirement, the target of an informational relation. */
  readonly bottom: string;
  /** Own label of the relation, or the translated name of its type: the badge on the line. */
  readonly verb: string;
  /** `↓`, or `↕` for a relation without direction. */
  readonly arrow: string;
  /** Whether the student does not see it. */
  readonly hidden: boolean;
}

/**
 * The relation view of the inspector, opened by an arrow on the map or a row of «Conexiones»:
 * ORIGEN, the type on a short line with an arrow, and DESTINO, then what can be done with it.
 *
 * - A requirement belongs to its dependent's rule; «Editar regla» opens its owner editor.
 * - An informational relation is saved at once: its own label, «Visible para el alumno»,
 *   «Guardar», and «Eliminar relación», which the page confirms first.
 *
 * Purely presentational: the page owns the selected relation, the typed label and visibility, the
 * and every command. The back arrow and Escape emit `back` (Escape is ignored while the
 * removal confirmation is open). The host has no box of its own, so the view is a direct child of
 * the inspector column.
 *
 * Accessibility: the heading is `#graph-panel-title` with the whole relation as its accessible
 * name, the flow is hidden from screen readers (the heading already says it), and a failure is
 * announced through `role="alert"`.
 */
@Component({
  selector: 'app-relation-inspector',
  standalone: true,
  imports: [GenericButton, GenericCheckbox, GenericIconButton, GenericInput, TPipe],
  templateUrl: './relation-inspector.component.html',
  styleUrl: './relation-inspector.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RelationInspectorComponent {
  /** A requirement (part of a rule) or an informational relation: decides the actions. */
  readonly kind = input.required<EditorRelationKind>();
  /** The whole relation as a sentence: the heading's accessible name. */
  readonly text = input('');
  /** Both ends and the verb; `null` hides the flow. */
  readonly view = input<RelationFlowView | null>(null);
  /** Informational only: own label as typed. */
  readonly label = input('');
  /** Informational only: «Visible para el alumno» as ticked. */
  readonly visible = input(true);
  /** `maxlength` of the label. */
  readonly labelMax = input.required<number>();
  /** Informational only: a save or removal in flight, which disables the fields and buttons. */
  readonly saving = input(false);
  /** Informational only: failure of the last save or removal; empty when none. */
  readonly error = input('');
  /** Informational only: whether the label or the visibility differ from what is saved. */
  readonly dirty = input(false);
  /** Whether the removal confirmation is open: Escape then belongs to it. */
  readonly confirmingRemoval = input(false);

  /** The back arrow, or Escape inside the view: back to the node's tabs, focus on its row. */
  readonly back = output<void>();
  /** Every change of the own label. */
  readonly labelChange = output<string>();
  /** «Visible para el alumno» ticked or unticked. */
  readonly visibleChange = output<boolean>();
  /** «Guardar» of an informational relation. */
  readonly save = output<void>();
  /** «Eliminar relación» of an informational relation, which the page confirms first. */
  readonly remove = output<void>();
  /** «Editar regla»: opens the dependent's rule editor. */
  readonly editRule = output<void>();

  /** Escape inside the view goes back, unless the removal confirmation is open. */
  protected onKeydown(event: KeyboardEvent): void {
    if (event.key !== 'Escape' || this.confirmingRemoval()) return;
    event.preventDefault();
    event.stopPropagation();
    this.back.emit();
  }
}
