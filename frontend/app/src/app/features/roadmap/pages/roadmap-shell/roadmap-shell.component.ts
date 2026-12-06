import { ChangeDetectionStrategy, Component, ViewEncapsulation, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { DesktopViewportService } from '../../../../core/services/desktop-viewport.service';
import { DesktopGateComponent } from '../../../../core/ui/desktop-gate/desktop-gate.component';
import { RoadmapThemeComponent } from '../../ui/roadmap-theme/roadmap-theme.component';

/**
 * Layout of the roadmap feature: outlet + desktop-only gate (RF-NFR-05). The gate only covers the
 * page, so a teacher who narrows the window keeps unsaved drafts; the 3D views unmount themselves.
 */
@Component({
  selector: 'app-roadmap-shell',
  imports: [DesktopGateComponent, RouterOutlet, RoadmapThemeComponent],
  templateUrl: './roadmap-shell.component.html',
  styleUrl: './roadmap-shell.component.css',
  encapsulation: ViewEncapsulation.None,
  host: { class: 'rm-scope' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RoadmapShellComponent {
  protected readonly isDesktop = inject(DesktopViewportService).isDesktop;
}
