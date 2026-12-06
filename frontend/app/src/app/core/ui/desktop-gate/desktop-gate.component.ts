import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButtonStyle, GenericTitle } from '@2026-p4-fe/ui';

import { TPipe } from '../../i18n';

/**
 * Full-screen notice for the screens that need a computer. It covers the navbar too, so it carries
 * its own way out: the harbor has no navbar at all.
 */
@Component({
  selector: 'app-desktop-gate',
  imports: [GenericButtonStyle, GenericTitle, RouterLink, TPipe],
  template: `
    <section class="desktop-gate" role="alert">
      <generic-title [level]="1">{{ 'desktopGate.title' | t }}</generic-title>
      <p class="desktop-gate-note">{{ 'desktopGate.note' | t }}</p>
      <a genericButton variant="primary" routerLink="/courses">
        {{ 'desktopGate.action' | t }}
      </a>
    </section>
  `,
  styleUrl: './desktop-gate.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopGateComponent {}
