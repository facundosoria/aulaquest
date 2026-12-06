import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { EditorRelation } from '../../domain/graph-editor-projection';

/** One row of «Conexiones»: the node at the other end and the type, in one compact line. */
export interface NodeConnectionRow {
  /** The relation the row opens in the relation view, emitted as it is by `openRelation`. */
  readonly relation: EditorRelation;
  /** Name of the node at the other end of the arrow. */
  readonly name: string;
  /** The relation's own label, or the translated name of its type. */
  readonly type: string;
  /** The whole relation as a sentence: the row's accessible name. */
  readonly text: string;
}

/** One of the two lists, «Entrantes» (`in`) and «Salientes» (`out`), with its heading key. */
interface ConnectionGroup {
  /** `in` or `out`: the ids of the heading and the direction arrow of each row. */
  readonly key: 'in' | 'out';
  /** Dictionary key of the group's heading. */
  readonly title: string;
  /** Rows of the group; an empty group is not rendered. */
  readonly rows: readonly NodeConnectionRow[];
}

/**
 * «Conexiones» in the head of the node inspector: a toggle with the number of arrows that touch
 * the node and, once unfolded, «Entrantes» (what it needs, what points to it) and «Salientes»
 * (what it unlocks or points to) as one-line rows. It is the keyboard way to every arrow of the
 * node: a row opens that relation in the relation view, and pressing the selected row again
 * closes it, as its pressed state says.
 *
 * Purely presentational: the page computes the rows, owns the folded state (so it survives the
 * relation view) and the selected relation, and listens to `openChange` and `openRelation`. The
 * host has no box of its own, so the toggle and the list stay two rows of the inspector head.
 *
 * Accessibility: the toggle says whether the list is expanded, each row is a real button whose
 * accessible name is the full sentence, with `aria-pressed` for the open relation, and a hidden
 * relation is told by its sentence, not only by the italic style.
 */
@Component({
  selector: 'app-node-connections',
  standalone: true,
  imports: [GenericButtonStyle, TPipe],
  templateUrl: './node-connections.component.html',
  styleUrl: './node-connections.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NodeConnectionsComponent {
  /** Arrows that end on the node; a relation from the node to itself is listed only here. */
  readonly incoming = input<readonly NodeConnectionRow[]>([]);
  /** Arrows that leave the node towards another one. */
  readonly outgoing = input<readonly NodeConnectionRow[]>([]);
  /** Whether the lists are unfolded; folded by default. */
  readonly open = input(false);
  readonly minimumXp = input<number | undefined>();
  /** Key of the relation open in the relation view, if any: that row is pressed. */
  readonly selectedKey = input<string | null>(null);

  /** The toggle, with the state it asks for: the opposite of `open`. */
  readonly openChange = output<boolean>();
  /** A row pressed: the relation to open, or to close when it is the selected one. */
  readonly openRelation = output<EditorRelation>();

  /** Number shown in the toggle: every arrow of the node, each counted once. */
  protected readonly count = computed(() => this.incoming().length + this.outgoing().length);

  /** «Entrantes» then «Salientes», each with its rows. */
  protected readonly groups = computed<readonly ConnectionGroup[]>(() => [
    { key: 'in', title: 'graphEditor.connections.needs', rows: this.incoming() },
    { key: 'out', title: 'graphEditor.connections.unlocks', rows: this.outgoing() },
  ]);

  /** Whether the row's relation is the one in the relation view: its pressed state. */
  protected isSelected(row: NodeConnectionRow): boolean {
    return this.selectedKey() === row.relation.key;
  }
}
