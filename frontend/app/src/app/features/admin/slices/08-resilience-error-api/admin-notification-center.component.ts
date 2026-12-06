import { ChangeDetectionStrategy, Component, DestroyRef, inject } from '@angular/core';

import { AdminErrorNotificationService } from './data-access/admin-error-notification.service';
import { AdminErrorBannerComponent } from './ui/admin-error-banner.component';

/**
 * Container that connects `AdminErrorNotificationService` to the presentational banner.
 * Lives at the slice root (not in `pages/`) because it is not routed: the admin layout
 * only needs to place `<app-admin-notification-center />` once.
 */
@Component({
  selector: 'app-admin-notification-center',
  standalone: true,
  imports: [AdminErrorBannerComponent],
  template: `
    <app-admin-error-banner [notifications]="notifications()" (dismissed)="dismiss($event)" />
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminNotificationCenterComponent {
  private readonly notificationService = inject(AdminErrorNotificationService);

  readonly notifications = this.notificationService.notifications.asReadonly();

  constructor() {
    // While it is on screen, a failed Backoffice mutation is told here and not in a global toast.
    inject(DestroyRef).onDestroy(this.notificationService.attachOutlet());
  }

  dismiss(id: string): void {
    this.notificationService.dismiss(id);
  }
}
