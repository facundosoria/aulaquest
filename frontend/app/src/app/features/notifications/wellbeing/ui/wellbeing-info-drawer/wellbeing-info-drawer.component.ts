import { ChangeDetectionStrategy, Component, model } from '@angular/core';

import { GenericDrawer } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../../core/i18n';

/** Plain-language explanation of how the wellbeing score is calculated. */
@Component({
  selector: 'app-wellbeing-info-drawer',
  standalone: true,
  imports: [GenericDrawer, OverlayFocusDirective, TPipe],
  template: `
    <generic-drawer
      [(open)]="open"
      [title]="'wellbeing.info.title' | t"
      [subtitle]="'wellbeing.info.subtitle' | t"
      [closeLabel]="'wellbeing.info.close' | t"
      side="right"
      size="lg"
    >
      <div class="info">
        <p class="info__lead">{{ 'wellbeing.info.intro' | t }}</p>

        <section class="info__section">
          <h3>{{ 'wellbeing.info.score.title' | t }}</h3>
          <p>{{ 'wellbeing.info.score.body' | t }}</p>
        </section>

        <section class="info__section">
          <h3>{{ 'wellbeing.info.pillars.title' | t }}</h3>
          <p>{{ 'wellbeing.info.pillars.intro' | t }}</p>

          <ul class="pillars">
            <li>
              <h4>{{ 'wellbeing.components.names.avance' | t }}</h4>
              <p>{{ 'wellbeing.info.pillars.avance' | t }}</p>
            </li>
            <li>
              <h4>{{ 'wellbeing.components.names.xp' | t }}</h4>
              <p>{{ 'wellbeing.info.pillars.xp' | t }}</p>
            </li>
            <li>
              <h4>{{ 'wellbeing.components.names.vidasConstancia' | t }}</h4>
              <p>{{ 'wellbeing.info.pillars.vidas' | t }}</p>
            </li>
            <li>
              <h4>{{ 'wellbeing.components.names.ia' | t }}</h4>
              <p>{{ 'wellbeing.info.pillars.ia' | t }}</p>
            </li>
          </ul>

          <p class="info__hint">{{ 'wellbeing.info.pillars.weight' | t }}</p>
        </section>

        <section class="info__section">
          <h3>{{ 'wellbeing.info.combine.title' | t }}</h3>
          <p>{{ 'wellbeing.info.combine.body' | t }}</p>
          <p>{{ 'wellbeing.info.combine.example' | t }}</p>
          <p>{{ 'wellbeing.info.combine.excluded' | t }}</p>
        </section>

        <section class="info__section">
          <h3>{{ 'wellbeing.info.states.title' | t }}</h3>
          <p>{{ 'wellbeing.info.states.body' | t }}</p>
        </section>

        <section class="info__section">
          <h3>{{ 'wellbeing.info.updates.title' | t }}</h3>
          <p>{{ 'wellbeing.info.updates.body' | t }}</p>
        </section>

        <section class="info__section">
          <h3>{{ 'wellbeing.info.improve.title' | t }}</h3>
          <p>{{ 'wellbeing.info.improve.body' | t }}</p>
        </section>

        <p class="info__note">{{ 'wellbeing.info.note' | t }}</p>
      </div>
    </generic-drawer>
  `,
  styles: `
    .info {
      display: flex;
      flex-direction: column;
      gap: 1.5rem;
      padding: 1rem 0;
    }

    .info__lead,
    .info__hint,
    .info__note,
    .info__section p {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
      line-height: 1.6;
    }

    .info__lead {
      color: var(--tpi-text);
      font-size: var(--fs-body);
    }

    .info__section {
      display: grid;
      gap: 0.5rem;
    }

    .info__section h3 {
      margin: 0;
      color: var(--tpi-text);
      font-size: var(--fs-ui);
      font-weight: 700;
    }

    .pillars {
      display: grid;
      gap: 0.8rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .pillars li {
      display: grid;
      gap: 0.2rem;
    }

    .pillars h4 {
      margin: 0;
      color: var(--tpi-text);
      font-size: var(--fs-small);
      font-weight: 700;
    }

    .info__note {
      padding-top: 0.25rem;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WellbeingInfoDrawerComponent {
  readonly open = model(false);
}
