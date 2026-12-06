import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { Router } from '@angular/router';

import { GenericButton, GenericText, GenericTitle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { DesktopSetupPanelComponent } from '../../ui/desktop-setup-panel/desktop-setup-panel.component';

/**
 * "Preparar mi equipo": the student downloads at home, with a good connection, what the practical
 * challenges need, so the university network is not in the way later. The work happens in the
 * desktop app (it shows the real size before starting); this page only explains it and gives the
 * one-line command that opens the app without a pairing code (the panel). The page cannot know whether the
 * student finished, because the backend keeps no such signal: both buttons just go on.
 */
@Component({
  selector: 'app-desktop-setup-page',
  imports: [DesktopSetupPanelComponent, GenericButton, GenericText, GenericTitle, TPipe],
  template: `
    <section class="page" data-testid="desktop-setup">
      <header class="head">
        <generic-title [level]="1">{{ 'desktopSetup.title' | t }}</generic-title>
        <generic-text>{{ 'desktopSetup.lead' | t }}</generic-text>
      </header>

      <app-desktop-setup-panel />

      <footer class="actions">
        <generic-button
          variant="secondary"
          size="md"
          (click)="goOn()"
          data-testid="desktop-setup-skip"
        >
          {{ 'desktopSetup.actions.skip' | t }}
        </generic-button>
        <generic-button
          variant="primary"
          size="md"
          (click)="goOn()"
          data-testid="desktop-setup-done"
        >
          {{ 'desktopSetup.actions.done' | t }}
        </generic-button>
      </footer>
    </section>
  `,
  styles: `
    .page {
      display: grid;
      gap: var(--page-gap);
      /* The page uses the whole width of the screen: the two cards of the first row share it. */
    }

    .head {
      display: grid;
      gap: var(--space-2);
    }

    .actions {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-3);
      justify-content: flex-end;
    }

    /* On a phone the floating help button sits over the last button, so leave it room. */
    @media (max-width: 40rem) {
      .actions {
        padding-inline-end: 4.5rem;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopSetupPageComponent {
  private readonly router = inject(Router);

  /** The course the student was in (`?courseId=`): the way on leads back there, not to the home. */
  readonly courseId = input<string>();
  private readonly backTo = computed(() => {
    const id = this.courseId();
    return id ? `/courses/${encodeURIComponent(id)}/general` : '/dashboard';
  });

  /** Both "Omitir" and "Ya terminé" continue: nothing records whether the setup was done. */
  protected goOn(): void {
    void this.router.navigateByUrl(this.backTo());
  }
}
