import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { GenericToast } from '@2026-p4-fe/ui';

import { TPipe } from './core/i18n';

import { LateAttemptNoticeComponent } from './features/challenges/practical-challenges/pages/late-attempt-notice/late-attempt-notice.component';

/**
 * Root application component.
 */
@Component({
  selector: 'app-root',
  imports: [RouterOutlet, GenericToast, LateAttemptNoticeComponent, TPipe],
  template: `
    <router-outlet />
    <generic-toast
      [regionLabel]="'kit.toast.region' | t"
      [dismissLabel]="'kit.toast.dismiss' | t"
    />
    <app-late-attempt-notice />
  `,
  styles: [
    `
      :host {
        display: block;
        min-height: 100vh;
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AppComponent {}
