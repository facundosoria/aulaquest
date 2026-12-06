import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { I18nPort } from '../../../../core/i18n';
import type { UnitNodeEntry } from '../../data-access/roadmap/unit-content';
import { NODE_BLOCK_REASON_LABEL } from '../labels';
import { MissingRuleComponent } from '../missing-rule/missing-rule.component';
import { lockedRuleOf, lockNotesOf, pendingIdsOf, visibleNodeNamesOf } from './locked-node-notes';

/**
 * Why a node of the 3D world is locked: its prerequisites and the XP it lacks, in the same words as
 * the unit list. It only receives what the rule needs and never writes the node's own title or
 * content (HU-05 CA2).
 */
@Component({
  selector: 'app-locked-node-reason',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [MissingRuleComponent],
  styles: `
    :host {
      display: grid;
      gap: var(--space-1);
    }
    p {
      margin: 0;
    }
  `,
  template: `
    @if (rule(); as locked) {
      <app-missing-rule
        [explained]="locked.explained"
        [missing]="locked.missing"
        [names]="visibleNames()"
      />
    } @else {
      @for (line of lines(); track line) {
        <p>{{ line }}</p>
      }
    }
  `,
})
export class LockedNodeReasonComponent {
  private readonly i18n = inject(I18nPort);

  readonly node = input.required<UnitNodeEntry>();
  /** Every node of the unit, to tell which prerequisites are done and which may be named. */
  readonly nodes = input.required<readonly UnitNodeEntry[]>();
  readonly names = input<ReadonlyMap<string, string>>(new Map());
  readonly fogged = input<{ has(id: string): boolean }>(new Set<string>());
  readonly prerequisiteIds = input<ReadonlyMap<string, readonly string[]>>(new Map());

  protected readonly visibleNames = computed(() =>
    visibleNodeNamesOf(this.nodes(), this.names(), this.fogged()),
  );
  protected readonly rule = computed(() => lockedRuleOf(this.node()));

  protected readonly lines = computed(() => {
    this.i18n.lang();
    const node = this.node();
    const byId = new Map(this.nodes().map(entry => [entry.id, entry]));
    const names = this.visibleNames();
    const pending = pendingIdsOf(node, byId, this.prerequisiteIds());
    const named = pending.flatMap(id => {
      const name = names.get(id);
      return name ? [`«${name}»`] : [];
    });
    const notes = lockNotesOf(this.i18n, node, named, pending.length - named.length);
    if (notes.length > 0) return notes;
    const dated =
      node.blockReason === 'date_restricted' || node.blockReason === 'exam_date_restricted';
    return [
      this.i18n.t(
        dated
          ? 'unitNodeList.availability.dateLocked'
          : NODE_BLOCK_REASON_LABEL[node.blockReason ?? 'unknown'],
      ),
    ];
  });
}
