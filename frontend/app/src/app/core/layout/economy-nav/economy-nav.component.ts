import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { TPipe } from '../../i18n';

/** Section of the Economía hub. */
export type EconomySection = 'wallet' | 'inventory';

/**
 * Path of an Economía view. Without a `base` it is the global hub (`/accounting/*`); with one, the
 * hub embedded in a course (`<base>`, `<base>/equipment`, `<base>/movements`).
 */
export function economyPath(base: string | null, view: EconomySection | 'movements'): string {
  if (!base) return view === 'wallet' ? '/accounting' : `/accounting/${view}`;
  if (view === 'wallet') return base;
  return `${base}/${view === 'inventory' ? 'equipment' : 'movements'}`;
}

/**
 * Tab nav shared by the Economía screens (wallet, inventory), so both sections look and behave
 * the same wherever the student lands. With a `course`, the links carry it, so switching section
 * keeps the course the student was looking at.
 */
@Component({
  selector: 'app-economy-nav',
  imports: [RouterLink, TPipe],
  template: `
    <nav class="tpi-tabs" [attr.aria-label]="'accounting.nav.label' | t">
      <a
        class="tpi-tab"
        [routerLink]="walletPath()"
        [queryParams]="params()"
        [attr.aria-current]="current() === 'wallet' ? 'page' : null"
      >
        {{ 'accounting.nav.wallet' | t }}
      </a>
      <a
        class="tpi-tab"
        [routerLink]="inventoryPath()"
        [queryParams]="params()"
        [attr.aria-current]="current() === 'inventory' ? 'page' : null"
      >
        {{ 'accounting.nav.inventory' | t }}
      </a>
    </nav>
  `,
  styles: `
    :host {
      display: block;
    }

    .tpi-tabs {
      justify-content: center;
      margin-bottom: 0;
    }

    /* The kit styles the selected tab through aria-selected; a link marks the current page instead. */
    .tpi-tab[aria-current='page'] {
      color: var(--accent-primary);
      font-weight: 700;
      border-color: var(--accent-primary-fill);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EconomyNavComponent {
  readonly current = input.required<EconomySection>();
  /** Course id to keep when moving between wallet and inventory. */
  readonly course = input<string | null>(null);
  /** Root of the hub when it is embedded in a course; the course is then in the path. */
  readonly base = input<string | null>(null);
  /**
   * Internal path of the challenge the student left to equip items, already checked by the page:
   * the tabs carry it, so a detour through the wallet does not lose "Volver al desafío".
   */
  readonly returnTo = input<string | null>(null);

  protected readonly walletPath = computed(() => economyPath(this.base(), 'wallet'));
  protected readonly inventoryPath = computed(() => economyPath(this.base(), 'inventory'));

  protected readonly params = computed(() => {
    const course = this.course();
    const returnTo = this.returnTo();
    const params = {
      ...(course && !this.base() ? { course } : {}),
      ...(returnTo ? { returnTo } : {}),
    };
    return Object.keys(params).length > 0 ? params : null;
  });
}
