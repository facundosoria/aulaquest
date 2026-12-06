import { ChangeDetectionStrategy, Component, input, output, viewChild } from '@angular/core';
import { GenericDrawer } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import { RepositorySelectionPageComponent } from './repository-selection-page.component';

/**
 * «Repositorio de GitHub» as a side sheet: every place that attaches a repository opens it here,
 * over the screen the teacher is working on, instead of navigating to the full page.
 *
 * Give `sectionId` to attach it to a Courses section, or only `cohortId` for a unit that exists
 * only in its roadmap (the repository then belongs to the course). The drawer stays open while
 * the panel holds unsaved choices (`confirmClose`): the panel decides, and says `finished` once it
 * published, saved or was discarded.
 */
@Component({
  selector: 'app-repository-selection-drawer',
  imports: [GenericDrawer, OverlayFocusDirective, RepositorySelectionPageComponent, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-drawer
      [open]="true"
      size="lg"
      [title]="'courses.repositorySelection.title' | t"
      [closeLabel]="'common.actions.close' | t"
      [confirmClose]="true"
      (closeRequested)="requestClose()"
    >
      <app-repository-selection-page
        [embedded]="true"
        [sectionId]="sectionId()"
        [cohortId]="cohortId()"
        [nodeUnitId]="nodeUnitId()"
        (finished)="finished.emit()"
      />
    </generic-drawer>
  `,
})
export class RepositorySelectionDrawerComponent {
  /** Courses section the repository is attached to; omitted for a unit of its own roadmap. */
  readonly sectionId = input<string>();
  /** Course of the repository when there is no section. */
  readonly cohortId = input<string>();
  /** Optional roadmap unit id to attach the published repository's reading node to. */
  readonly nodeUnitId = input<string>();
  /** The panel published, saved or was discarded: the host closes the drawer. */
  readonly finished = output<void>();

  private readonly panel = viewChild(RepositorySelectionPageComponent);

  /** X, Escape or backdrop: the panel asks before dropping unsaved choices. */
  requestClose(): void {
    const panel = this.panel();
    if (panel) panel.requestClose();
    else this.finished.emit();
  }
}
