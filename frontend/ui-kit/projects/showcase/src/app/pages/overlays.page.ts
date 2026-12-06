import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import {
  GenericAvatar,
  GenericButton,
  GenericConfirmModal,
  GenericCourseModal,
  GenericDrawer,
  GenericFileModal,
  GenericIcon,
  GenericIconButton,
  GenericImportButton,
  GenericInput,
  GenericModal,
  GenericPopover,
  GenericText,
  GenericTextarea,
  GenericTooltip,
} from '@2026-p4-fe/ui/public-api';

/** Showcase page: Superposiciones. */
import { KitUses } from '../kit-uses';

import { EventLine } from '../event-line';

@Component({
  selector: 'tpi-showcase-overlays',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EventLine,
    KitUses,
    GenericAvatar,
    GenericButton,
    GenericConfirmModal,
    GenericCourseModal,
    GenericDrawer,
    GenericFileModal,
    GenericIcon,
    GenericIconButton,
    GenericImportButton,
    GenericInput,
    GenericModal,
    GenericPopover,
    GenericText,
    GenericTextarea,
    GenericTooltip,
  ],
  templateUrl: './overlays.page.html',
})
export class OverlaysPage {
  readonly overlaysEvent = signal('');
  readonly modalOpen = signal(false);
  readonly themedModalOpen = signal(false);

  readonly confirmDeleteOpen = signal(false);

  readonly confirmSaveOpen = signal(false);

  readonly confirmResult = signal('');

  readonly drawerOpen = signal(false);

  readonly styledDrawerOpen = signal(false);

  readonly drawerTitle = signal('');

  readonly drawerBrief = signal('');

  readonly discardOpen = signal(false);

  readonly detailDrawerOpen = signal(false);

  readonly fileModalOpen = signal(false);

  readonly courseModalOpen = signal(false);

  readonly lastFiles = signal('Ningún archivo elegido.');

  /** Closes the drawer right away when pristine, else asks before discarding the draft. */
  requestDrawerClose(): void {
    if (this.drawerTitle().trim() || this.drawerBrief().trim()) {
      this.discardOpen.set(true);
      return;
    }
    this.drawerOpen.set(false);
    this.overlaysEvent.set('Cancelaste el desafío');
  }

  resetDrawer(): void {
    this.drawerTitle.set('');
    this.drawerBrief.set('');
  }

  onFiles(files: File[]): void {
    this.lastFiles.set(
      files.length ? files.map(f => f.name).join(', ') : 'Ningún archivo elegido.',
    );
  }
}
