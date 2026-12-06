import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  input,
  model,
  output,
  viewChildren,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { GenericIcon } from '../icon/icon';
import { GenericTabItem } from './tabs.models';

/** Horizontal alignment of the tab row. */
export type GenericTabsAlign = 'start' | 'center';

/**
 * Navigation level of a tab strip: 'primary' is the page navigation (underlined tabs) and
 * 'secondary' the smaller sub-tabs inside a primary tab (filled and outlined when active).
 */
export type GenericTabsLevel = 'primary' | 'secondary';

/**
 * Look of the strip: 'underline' (default) draws underlined tabs; 'buttons' draws equal-width
 * bordered buttons across the row, with the selected one filled with the primary color.
 */
export type GenericTabsVariant = 'underline' | 'buttons';

@Component({
  selector: 'generic-tabs',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon],
  templateUrl: './tabs.html',
  styleUrl: './tabs.css',
})
export class GenericTabs {
  private readonly generatedId = uniqueId('generic-tabs');

  /** Prefix shared by tab and host-rendered panel IDs; generated per instance by default. */
  readonly idPrefix = input<string>(this.generatedId);
  readonly tabs = input<GenericTabItem[]>([]);
  /** Horizontal alignment of the tab row: `start` (default) or `center`. */
  readonly align = input<GenericTabsAlign>('start');
  /** Navigation level: 'primary' (default) or the smaller 'secondary' sub-tabs. */
  readonly level = input<GenericTabsLevel>('primary');
  /** Look of the strip: 'underline' (default) or equal-width bordered 'buttons'. */
  readonly variant = input<GenericTabsVariant>('underline');
  /**
   * Accessible name of the tablist. Give each strip its own name when two levels are on the same
   * page, so a screen reader can tell them apart. Empty (default) leaves the tablist unnamed.
   */
  readonly label = input('');
  readonly activeId = model<string>('');
  readonly tabChange = output<GenericTabItem>();

  /** ID to use on the panel controlled by the given tab. */
  panelId(tabId: string): string {
    return `${this.idPrefix()}-panel-${tabId}`;
  }

  /** ID referenced by the corresponding host-rendered panel's aria-labelledby. */
  tabId(tabId: string): string {
    return `${this.idPrefix()}-tab-${tabId}`;
  }

  private readonly tabButtons = viewChildren<ElementRef<HTMLButtonElement>>('tabButton');

  /** The tab that should carry tabindex="0". Falls back to the first enabled
   * tab when activeId() doesn't match any enabled tab (e.g. default ''), so
   * the tablist is always reachable via Tab per the WAI-ARIA tabs pattern. */
  readonly focusableTabId = computed(() => {
    const items = this.tabs();
    const active = this.activeId();
    if (items.some(tab => tab.id === active && !tab.disabled)) return active;
    return items.find(tab => !tab.disabled)?.id ?? '';
  });

  select(tab: GenericTabItem): void {
    if (tab.disabled) return;
    this.activeId.set(tab.id);
    this.tabChange.emit(tab);
  }

  /** Arrow keys move relative to the focused tab; Home and End jump to the first and last. */
  onKeydown(event: KeyboardEvent): void {
    const { key } = event;
    if (key !== 'ArrowLeft' && key !== 'ArrowRight' && key !== 'Home' && key !== 'End') return;

    const enabled = this.tabs().filter(tab => !tab.disabled);
    if (enabled.length === 0) return;

    let nextIndex: number;
    if (key === 'Home') {
      nextIndex = 0;
    } else if (key === 'End') {
      nextIndex = enabled.length - 1;
    } else {
      // Start from the tab that has focus, which can differ from the selected one.
      const focusedId = (event.target as HTMLElement | null)?.closest<HTMLElement>('[role="tab"]')
        ?.dataset['tabId'];
      const currentIndex = enabled.findIndex(tab => tab.id === (focusedId ?? this.activeId()));
      if (currentIndex === -1) {
        // Nothing matches (default activeId === ''): start from the first enabled tab
        // instead of doing wraparound arithmetic on -1.
        nextIndex = 0;
      } else {
        const delta = key === 'ArrowRight' ? 1 : -1;
        nextIndex = (currentIndex + delta + enabled.length) % enabled.length;
      }
    }
    const next = enabled[nextIndex];

    event.preventDefault();
    this.select(next);

    const button = this.tabButtons().find(ref => ref.nativeElement.dataset['tabId'] === next.id);
    button?.nativeElement.focus();
  }
}
