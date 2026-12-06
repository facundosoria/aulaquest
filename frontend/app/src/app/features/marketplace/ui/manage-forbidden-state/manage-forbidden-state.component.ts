import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';

/**
 * Presentational forbidden state for the per-course manage pages (catalog
 * manage, publish offer, edit offer). Shown in place of the whole page
 * content when the signed-in user lacks `editCourseCatalog`, so a STUDENT
 * never sees the form nor triggers a request to tpi-market.
 */
@Component({
  selector: 'app-manage-forbidden-state',
  standalone: true,
  imports: [RouterLink, GenericButtonStyle, ErrorStateComponent, TPipe],
  template: `
    <section class="manage-forbidden-state">
      <!-- It replaces the market header and its h1, and the error state names no heading. -->
      <h1 class="tpi-sr-only">{{ 'marketplace.errors.forbidden.heading' | t }}</h1>
      <app-error-state
        [title]="'marketplace.errors.forbidden.title' | t"
        [description]="'marketplace.errors.forbidden.description' | t"
      >
        <a stateAction genericButton variant="gold" size="sm" routerLink="/marketplace">
          {{ 'marketplace.errors.forbidden.back' | t }}
        </a>
      </app-error-state>
    </section>
  `,
  styleUrl: './manage-forbidden-state.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ManageForbiddenStateComponent {}
