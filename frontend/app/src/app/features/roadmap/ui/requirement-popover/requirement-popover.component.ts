import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericPopover,
  GenericSearchField,
  GenericSelect,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/** One candidate of the search: a node that could become a requirement of the open node. */
export interface RequirementCandidateRow {
  /** Node id, emitted by `add`. */
  readonly id: string;
  /** Node name, the first line of the row. */
  readonly name: string;
  /** «Tipo · Unidad», the second line while the node is addable. */
  readonly meta: string;
  /** Already in the rule: the row is pressed and reads «Ya está en la regla». */
  readonly added: boolean;
  /** Whether a click adds it; refused and already added rows are disabled. */
  readonly allowed: boolean;
  /** Why the policy refuses it, shown in place of `meta`; empty when it is not refused. */
  readonly reason: string;
}

/**
 * «+ Agregar» of the «Desbloqueo» tab: a `GenericPopover` that searches first and filters by unit,
 * so the inspector never grows with every unit open. Head, search and filter stay; only the
 * results scroll; the footer offers «+ Crear grupo» and «Listo». One click on a row adds that node
 * to the active group and the popover stays open to add more.
 *
 * Purely presentational: the page owns the open state, the search text and the unit filter (all
 * reset with the selected node), and computes the rows with the prerequisite policy, addable
 * first, then already added, then refused with their reason, capped before «refiná la búsqueda».
 * The host has no box of its own, so the trigger stays a direct item of the requirements head.
 *
 * Accessibility: the kit's popover is a named dialog with its own focus handling; each row is a
 * real button, disabled when it cannot be added, and an added row is pressed and says so in words.
 */
@Component({
  selector: 'app-requirement-popover',
  standalone: true,
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericPopover,
    GenericSearchField,
    GenericSelect,
    TPipe,
  ],
  templateUrl: './requirement-popover.component.html',
  styleUrl: './requirement-popover.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RequirementPopoverComponent {
  /** Whether the popover is open. */
  readonly open = input(false);
  /** Search text typed so far. */
  readonly query = input('');
  /** «Unidad» options: every unit first, then each unit with at least one candidate. */
  readonly unitOptions = input<GenericSelectOption[]>([]);
  /** Value of the «Unidad» filter. */
  readonly unitFilter = input('');
  /** Rows shown, already capped. */
  readonly results = input<readonly RequirementCandidateRow[]>([]);
  /** Every match before the cap: the results count and «refiná la búsqueda». */
  readonly total = input(0);

  /** The popover's own open and close: its trigger, a click outside, Escape. */
  readonly openChange = output<boolean>();
  /** Every change of the search text. */
  readonly queryChange = output<string>();
  /** A unit picked in «Unidad». */
  readonly unitFilterChange = output<string>();
  /** A row pressed: the id of the node to add to the active group. */
  readonly add = output<string>();
  /** «+ Crear grupo»: an empty subgroup that becomes the active group. */
  readonly createGroup = output<void>();
  /** «Listo»: the teacher is done adding. */
  readonly done = output<void>();
}
