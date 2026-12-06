import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericBadge, GenericSpinner } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import {
  providerStateBadge,
  providerTestBadge,
  ProviderTestState,
} from '../../data-access/llm-provider.models';

/**
 * Status of a provider, shared by the card and the detail drawer: the state llm-service reports
 * and the last connection test. `compact` (the card) leaves out the state of an active provider
 * and shows the test bare; the full version (the drawer) shows both, the test named as such.
 * Only one copy announces changes (`live`), so a test running with the drawer open is read once.
 */
@Component({
  selector: 'app-llm-provider-status',
  imports: [GenericBadge, GenericSpinner, TPipe],
  template: `
    <span class="status" [attr.aria-live]="live() ? 'polite' : null">
      @if (showState()) {
        <generic-badge [tone]="stateBadge().tone">{{ stateBadge().text }}</generic-badge>
      }
      @if (running()) {
        <generic-spinner size="sm" aria-hidden="true" [label]="'admin.llm.common.testing' | t" />
        <span>{{ 'admin.llm.common.testing' | t }}</span>
      } @else if (testBadge(); as badge) {
        <generic-badge [tone]="badge.tone">{{ testText(badge.text) }}</generic-badge>
      }
    </span>
  `,
  styleUrl: './llm-provider-status.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmProviderStatusComponent {
  private readonly i18n = inject(I18nPort);

  /** `state` of the provider, as llm-service reports it. */
  readonly state = input.required<string>();
  readonly test = input<ProviderTestState | null>(null);
  /** One badge instead of the state and the test side by side. */
  readonly compact = input(false);
  /** Whether this copy announces a new test result to screen readers. */
  readonly live = input(true);

  readonly stateBadge = computed(() => providerStateBadge(this.state(), this.i18n));
  readonly testBadge = computed(() => providerTestBadge(this.test(), this.i18n));
  /**
   * The compact version leaves out the state of a healthy provider: "Activo" is what every card
   * says, so only what departs from it (disabled, unknown) is shown, beside the last test if any.
   */
  readonly showState = computed(() => !this.compact() || this.state() !== 'ACTIVE');
  readonly running = computed(() => this.test()?.status === 'running');

  /** @param result text of the test badge, prefixed with "Última prueba" in the full version */
  testText(result: string): string {
    return this.compact() ? result : this.i18n.t('admin.llm.providers.status.lastTest', { result });
  }
}
