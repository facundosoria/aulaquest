import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton, GenericSelect, type GenericSelectOption } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Both ends of the relation being created, in the order the saved relation view uses: a
 * requirement reads «dependent ↓ Requiere prerequisite», an informational relation «source ↓ type
 * target», with ↕ when it has no direction.
 */
export interface PendingRelationEnds {
  /** Name shown first: the dependent of a requirement, the source otherwise. */
  readonly top: string;
  /** Name shown last: the prerequisite of a requirement, the target otherwise. */
  readonly bottom: string;
  /** `↓`, or `↕` for a relation without direction. */
  readonly arrow: string;
}

/** The chosen type as the view needs it: its name, and why it is refused when it is. */
export interface PendingRelationChoice {
  /** Translated type name, shown between both ends. */
  readonly label: string;
  /** Whether it can be created now: enables «Crear». */
  readonly allowed: boolean;
  /** Why it is refused, shown under the select; empty when allowed. */
  readonly reason: string;
}

/**
 * «Nueva relación» in the inspector, after «Más opciones…» in the quick picker on the map: both
 * ends of the connection that was drawn, every createable type (the refused ones disabled), the
 * reason the chosen type is refused, the last failure, «Cancelar» and «Crear».
 *
 * Purely presentational: the page validates every type with the prerequisite policy and the
 * relation validator, drafts a requirement or saves an informational relation on «Crear», and
 * drops the whole intent on «Cancelar». The host has no box of its own, so the view is a direct
 * child of the inspector column.
 *
 * Accessibility: the heading is `#graph-panel-title`, the inspector's accessible name and the
 * focus target of «Más opciones…»; a failure is announced through `role="alert"`.
 */
@Component({
  selector: 'app-pending-relation-inspector',
  standalone: true,
  imports: [GenericButton, GenericSelect, TPipe],
  templateUrl: './pending-relation-inspector.component.html',
  styleUrl: './pending-relation-inspector.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PendingRelationInspectorComponent {
  /** Both ends of the relation and its arrow. */
  readonly ends = input.required<PendingRelationEnds>();
  /** Every createable type; the refused ones are disabled. */
  readonly typeOptions = input<GenericSelectOption[]>([]);
  /** Value of the type select. */
  readonly type = input('');
  /** The option of the chosen type; `null` disables «Crear». */
  readonly choice = input<PendingRelationChoice | null>(null);
  /** Why the last attempt to create it was refused or failed; empty when none. */
  readonly error = input('');
  /** An informational relation being saved: disables «Crear». */
  readonly busy = input(false);

  /** A type picked in the select. */
  readonly typeChange = output<string>();
  /** «Cancelar»: nothing is created. */
  readonly dismiss = output<void>();
  /** «Crear», with the chosen type. */
  readonly create = output<void>();
}
