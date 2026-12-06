import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericSubtitle, GenericTitle } from '@2026-p4-fe/ui';

import { OrganizationBrandAccentDirective } from '../../../../core/organization/organization-brand-accent';
import { AuthPrefs } from '../auth-prefs/auth-prefs';

/** Frame of the pre-login screens outside the login steps: the login's stage and card (440px) without the mascot, with the theme and appearance switches. */
@Component({
  selector: 'app-auth-shell',
  imports: [GenericTitle, GenericSubtitle, AuthPrefs],
  hostDirectives: [OrganizationBrandAccentDirective],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './auth-shell.html',
  styleUrl: './auth-shell.css',
})
export class AuthShell {
  readonly title = input.required<string>();
  readonly subtitle = input<string>();
}
