import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButtonStyle, GenericTitle } from '@2026-p4-fe/ui';

import { TPipe } from '../../i18n';
import { MascotVisibilityService } from '../../mascot/mascot-visibility.service';
import { PlatformMascotComponent } from '../mascot/platform-mascot.component';

/**
 * Fallback screen for any URL that no route matches. It is public: an anonymous visitor sees it
 * too, and the way out (`/dashboard`) sends them to login when they have no session. With a
 * session it opens inside the shell, so the topbar and the sidebar stay.
 */
@Component({
  selector: 'app-not-found-page',
  imports: [GenericButtonStyle, GenericTitle, PlatformMascotComponent, RouterLink, TPipe],
  template: `
    <section class="not-found">
      <div class="not-found-card">
        <!-- Decorative: the title and the description carry the message. -->
        @if (mascotKind() !== 'NONE') {
          <div class="not-found-mascot" aria-hidden="true">
            <app-platform-mascot inline [kind]="mascotKind()" mood="oops" />
          </div>
        }
        <p class="not-found-code" aria-hidden="true">404</p>
        <generic-title [level]="1" class="not-found-title">
          {{ 'errors.notFound.title' | t }}
        </generic-title>
        <p class="not-found-description">{{ 'errors.notFound.description' | t }}</p>
        <a genericButton variant="primary" routerLink="/dashboard">
          {{ 'errors.notFound.action' | t }}
        </a>
      </div>
    </section>
  `,
  styleUrl: './not-found-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotFoundPageComponent {
  protected readonly mascotKind = inject(MascotVisibilityService).currentMascot;
}
