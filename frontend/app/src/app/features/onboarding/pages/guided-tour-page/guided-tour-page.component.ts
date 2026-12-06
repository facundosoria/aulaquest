import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { Router } from '@angular/router';
import { GenericButton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/**
 * Guided tour wrapper page for new users.
 */
@Component({
  selector: 'app-guided-tour-page',
  standalone: true,
  imports: [GenericButton, TPipe],
  template: `
    <div class="tour-container">
      <h2>{{ 'onboarding.tour.title' | t }}</h2>
      <p>{{ 'onboarding.tour.lead' | t }}</p>

      <div class="tour-card">
        <h3>{{ 'onboarding.tour.homeTitle' | t }}</h3>
        <p>{{ 'onboarding.tour.homeBody' | t }}</p>
      </div>

      <div class="actions">
        <generic-button variant="primary" size="md" (click)="finishTour()">
          {{ 'onboarding.tour.finish' | t }}
        </generic-button>
      </div>
    </div>
  `,
  styles: [
    `
      .tour-container {
        max-width: 600px;
        margin: 3rem auto;
        padding: 2rem;
        text-align: center;
        color: var(--tpi-text, inherit);
      }
      h2 {
        color: var(--tpi-text, inherit);
      }
      p {
        color: var(--tpi-text-secondary, #666);
      }
      .tour-card {
        background: var(--tpi-surface, #fff);
        color: var(--tpi-text, #16130f);
        border: 1px solid var(--tpi-border, #ddd);
        padding: 2rem;
        border-radius: 8px;
        margin: 2rem 0;
        box-shadow: 0 2px 4px rgba(0, 0, 0, 0.15);
      }
      .tour-card h3 {
        color: var(--tpi-text, inherit);
        margin-bottom: 0.5rem;
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GuidedTourPageComponent {
  private readonly router = inject(Router);

  finishTour(): void {
    void this.router.navigate(['/profile']);
  }
}
