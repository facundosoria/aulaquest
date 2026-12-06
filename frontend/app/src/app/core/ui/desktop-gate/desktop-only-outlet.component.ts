import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { DesktopViewportService } from '../../services/desktop-viewport.service';
import { DesktopGateComponent } from './desktop-gate.component';

/**
 * Parent route of the 3D views. Outside a desktop the child page is not created, so neither its
 * WebGL scene nor its models load; a running page is destroyed when the window gets too small.
 */
@Component({
  selector: 'app-desktop-only-outlet',
  imports: [DesktopGateComponent, RouterOutlet],
  template: `
    @if (isDesktop()) {
      <router-outlet />
    } @else if (!gateInParent()) {
      <app-desktop-gate />
    }
  `,
  // The pages size themselves against the shell: this host must not add a layout box.
  styles: ':host { display: contents; }',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DesktopOnlyOutletComponent {
  protected readonly isDesktop = inject(DesktopViewportService).isDesktop;

  /** Route data: a parent layout already shows the notice, as the roadmap shell does. */
  readonly gateInParent = input(false);
}
