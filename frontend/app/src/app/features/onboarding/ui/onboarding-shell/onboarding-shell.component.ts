import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { AuthPrefs } from '../../../auth/ui/auth-prefs/auth-prefs';

/**
 * Full-screen frame of the first-login screens: no side menu and no top bar, because nothing in
 * them can be opened until onboarding ends. It keeps the theme, appearance and language switches.
 */
@Component({
  selector: 'app-onboarding-shell',
  imports: [RouterOutlet, AuthPrefs],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-auth-prefs class="prefs" />
    <main id="main" class="content" tabindex="-1">
      <router-outlet />
    </main>
  `,
  styleUrl: './onboarding-shell.component.css',
})
export class OnboardingShellComponent {}
