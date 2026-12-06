import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericBadge } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import type { MissingRule } from '../../data-access/roadmap/roadmap.models';
import {
  missesElements,
  missingToRule,
  ruleSegments,
  totalMissingXp,
  type ExplainedGroup,
} from '../../domain/missing-rule';
import { formatRule } from '../../domain/rule-tree';

/**
 * What the student lacks to unlock a node (HU-59 CA4, T-59.3): the node's rule in words with what is
 * already done marked, then what is left and the XP missing. Done nodes are a filled neutral badge
 * that says «done»; pending ones (and the XP missing) get a dotted frame with a hidden «pending»
 * text, so nothing depends on color. A node the student cannot see by name reads as a neutral «another node», never its id.
 */
@Component({
  selector: 'app-missing-rule',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge, TPipe],
  styleUrl: './missing-rule.component.css',
  template: `
    <span class="rule-line">
      {{ 'missingRule.requires' | t }}
      @for (piece of segments(); track $index) {
        @switch (piece.kind) {
          @case ('text') {
            <span>{{ piece.text }}</span>
          }
          @case ('done') {
            <generic-badge tone="neutral" size="sm">
              {{ 'missingRule.groupDone' | t }}
            </generic-badge>
          }
          @case ('element') {
            @if (piece.met === true) {
              <generic-badge tone="neutral" size="sm">
                {{ piece.name }}
                {{ ' · ' + ('missingRule.done' | t) }}
              </generic-badge>
            } @else if (piece.met === false) {
              <span class="rule-pending">
                {{ piece.name }}
                <span class="visually-hidden">{{ ' (' + ('missingRule.pending' | t) + ')' }}</span>
              </span>
            } @else {
              <span>{{ piece.name }}</span>
            }
          }
        }
      }
    </span>
    @if (stillMissing(); as left) {
      <span>{{ 'missingRule.missing' | t: { rule: left } }}</span>
    }
    @if (missingXp() > 0) {
      <span>
        <span class="rule-pending">{{ 'missingRule.missingXp' | t: { xp: missingXp() } }}</span>
      </span>
    }
  `,
})
export class MissingRuleComponent {
  private readonly i18n = inject(I18nPort);

  /** The node's rule marked with what the student did, from `explainRule`. */
  readonly explained = input.required<ExplainedGroup>();
  /** What the backend says is left of that rule. */
  readonly missing = input.required<MissingRule>();
  /** Visible prerequisite node/section names by id; unresolved entries use neutral text. */
  readonly names = input.required<ReadonlyMap<string, string>>();

  private readonly words = computed(() => {
    this.i18n.lang();
    return { AND: this.i18n.t('rulesWizard.group.and'), OR: this.i18n.t('rulesWizard.group.or') };
  });

  private nameOf(elementId: string): string {
    return this.names().get(elementId) ?? this.i18n.t('missingRule.anotherNode');
  }

  protected readonly segments = computed(() => {
    this.i18n.lang();
    return ruleSegments(
      this.explained(),
      id => this.nameOf(id),
      this.words(),
      minXp => this.i18n.t('rulesWizard.group.atLeastXp', { xp: minXp }),
    );
  });

  /** The missing nodes written as a rule (`B o C`); empty when only XP is left. */
  protected readonly stillMissing = computed(() => {
    const missing = this.missing();
    if (!missesElements(missing)) return '';
    return formatRule(missingToRule(missing), id => this.nameOf(id), this.words());
  });

  protected readonly missingXp = computed(() => totalMissingXp(this.missing()));
}
