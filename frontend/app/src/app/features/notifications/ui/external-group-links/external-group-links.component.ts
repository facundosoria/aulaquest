import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { TPipe } from '../../../../core/i18n';

/** Student-facing join links. Renders only the networks that have a URL. */
@Component({
  selector: 'app-external-group-links',
  standalone: true,
  imports: [TPipe],
  template: `
    @if (telegramUrl() || discordUrl()) {
      <section class="links" [attr.aria-label]="'notifications.externalGroupLinks.label' | t">
        <h3 class="links__title">{{ 'notifications.externalGroupLinks.title' | t }}</h3>
        <div class="links__actions">
          @if (telegramUrl(); as telegram) {
            <a class="links__join" [href]="telegram" target="_blank" rel="noopener noreferrer">
              {{ 'notifications.externalGroupLinks.telegram' | t }}
            </a>
          }
          @if (discordUrl(); as discord) {
            <a class="links__join" [href]="discord" target="_blank" rel="noopener noreferrer">
              {{ 'notifications.externalGroupLinks.discord' | t }}
            </a>
          }
        </div>
      </section>
    }
  `,
  styles: `
    .links {
      display: grid;
      gap: 0.75rem;
    }

    .links__title {
      margin: 0;
      color: var(--tpi-text, #1a1a2e);
    }

    .links__actions {
      display: flex;
      flex-wrap: wrap;
      gap: 0.75rem;
    }

    .links__join {
      display: inline-flex;
      align-items: center;
      padding: 0.5rem 0.75rem;
      border: 1px solid var(--tpi-border, #e5e7eb);
      border-radius: var(--radius-control, 0.375rem);
      background: var(--tpi-surface, #fff);
      color: var(--tpi-primary, #0c2e32);
      text-decoration: none;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExternalGroupLinksComponent {
  readonly telegramUrl = input<string | null>(null);
  readonly discordUrl = input<string | null>(null);
}
