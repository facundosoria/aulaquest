import { ChangeDetectionStrategy, Component } from '@angular/core';

import { GenericCallout } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

/**
 * Blocking notice shown when a practical attempt is opened from a mobile
 * device. The resolution space is desktop-only, so no partial workspace is
 * presented.
 */
@Component({
  selector: 'app-desktop-only-notice',
  imports: [GenericCallout, TPipe],
  template: `
    <generic-callout tone="danger" [title]="'desktopOnly.title' | t">
      <p>{{ 'desktopOnly.line1' | t }}</p>
      <p>{{ 'desktopOnly.line2' | t }}</p>
    </generic-callout>
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopOnlyNoticeComponent {}
