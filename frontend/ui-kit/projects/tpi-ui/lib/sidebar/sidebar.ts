import { ChangeDetectionStrategy, Component, booleanAttribute, input, output } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { GenericIcon } from '../icon/icon';
import { GenericSidebarItem } from './sidebar.models';

/** Responsive, labelled navigation rail with a bottom-bar presentation on narrow screens. */
@Component({
  selector: 'generic-sidebar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, NgTemplateOutlet],
  templateUrl: './sidebar.html',
  styleUrl: './sidebar.css',
})
export class GenericSidebar {
  /** Primary navigation destinations. */
  readonly items = input<GenericSidebarItem[]>([]);
  /** Destinations separated from the main navigation, such as settings. */
  readonly secondaryItems = input<GenericSidebarItem[]>([]);
  /** ID of the destination representing the current page. */
  readonly activeId = input<string | null>(null);
  /** Accessible name of the navigation landmark. */
  readonly navLabel = input('Navegación principal');
  /** Follow native links unless the consumer handles routing through itemClick. */
  readonly nativeNavigation = input(true, { transform: booleanAttribute });
  /** Emits when a destination is selected; native navigation is configurable. */
  readonly itemClick = output<GenericSidebarItem>();

  /** Announces a selected destination to the consumer. */
  select(item: GenericSidebarItem, event?: MouseEvent): void {
    // Let the browser open Ctrl/Cmd/Shift-clicks in a new tab or window. A middle click never gets
    // here: browsers send it as auxclick, and the template only listens to click.
    if (event && (event.ctrlKey || event.metaKey || event.shiftKey)) return;
    if (!this.nativeNavigation()) event?.preventDefault();
    this.itemClick.emit(item);
  }
}
