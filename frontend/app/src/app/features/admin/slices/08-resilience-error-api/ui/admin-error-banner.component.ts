import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton, GenericCallout, type GenericCalloutTone } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { AdminNotification } from '../data-access/error-api.model';

const TONE_BY_TYPE: Readonly<Record<AdminNotification['type'], GenericCalloutTone>> = {
  error: 'danger',
  warning: 'warning',
  success: 'success',
  info: 'info',
};

/**
 * Presentational banner rendering administrative notifications with institutional styling.
 * Receives notifications via input and emits the dismissed notification id; it holds no state.
 */
@Component({
  selector: 'app-admin-error-banner',
  standalone: true,
  imports: [GenericCallout, GenericButton, TPipe],
  template: `
    <div
      class="admin-error-banner"
      aria-live="polite"
      role="region"
      [attr.aria-label]="'admin.backoffice.notifications.region' | t"
    >
      @for (item of notifications(); track item.id) {
        <generic-callout [tone]="toneByType[item.type]" [title]="item.title">
          <div class="banner-body">
            <p class="banner-message">{{ item.message }}</p>
            <generic-button
              variant="ghost"
              size="sm"
              type="button"
              class="banner-dismiss"
              (click)="dismissed.emit(item.id)"
              [ariaLabel]="'admin.backoffice.notifications.dismissNamed' | t: { title: item.title }"
            >
              {{ 'admin.backoffice.notifications.dismiss' | t }}
            </generic-button>
          </div>
        </generic-callout>
      }
    </div>
  `,
  styleUrl: './admin-error-banner.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminErrorBannerComponent {
  readonly notifications = input.required<readonly AdminNotification[]>();
  readonly dismissed = output<string>();

  readonly toneByType = TONE_BY_TYPE;
}
