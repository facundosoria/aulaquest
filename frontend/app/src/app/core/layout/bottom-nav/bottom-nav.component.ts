import {
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import { TPipe } from '../../i18n';
import { scopeOrganizationPath } from '../../organization/organization-route.util';
import { injectCurrentUrl, isNavItemActive, NavItem } from '../navigation/navigation';

/** At 320px each tab gets about 64px: past five tabs every label is cut. "More" counts as one. */
const MAX_TABS = 5;

/**
 * Bottom tab bar that replaces the rail on small screens (≤ 820px). The secondary items of the
 * role sit behind a "more" button, so every section stays reachable without the sidebar; so do
 * the primary items past the fifth tab, which would not fit. The "more" panel closes with Escape
 * (focus back on its button) and with a click outside it.
 */
@Component({
  selector: 'app-bottom-nav',
  standalone: true,
  imports: [RouterLink, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(document:keydown.escape)': 'closeMore(true)',
    '(document:click)': 'onDocumentClick($event)',
  },
  template: `
    <nav class="bottom-nav" [attr.aria-label]="'navbar.mainNav' | t">
      @for (item of tabs(); track item.path) {
        <a
          class="item"
          [routerLink]="scopePath(item.path)"
          [attr.aria-current]="isActive(item) ? 'page' : null"
        >
          <svg class="tpi-icon" aria-hidden="true" focusable="false">
            <use [attr.href]="'#nav-' + item.icon" />
          </svg>
          <span>{{ item.labelKey | t }}</span>
        </a>
      }
      @if (more().length) {
        <button
          #moreButton
          type="button"
          class="item"
          [class.current]="moreHasCurrent()"
          aria-controls="bottom-nav-more"
          [attr.aria-expanded]="moreOpen()"
          (click)="moreOpen.set(!moreOpen())"
        >
          <svg class="tpi-icon" aria-hidden="true" focusable="false">
            <use href="#nav-more" />
          </svg>
          <span>{{ 'navbar.more' | t }}</span>
        </button>
      }
    </nav>
    @if (moreOpen()) {
      <nav id="bottom-nav-more" class="more-panel" [attr.aria-label]="'navbar.secondaryNav' | t">
        @for (item of more(); track item.path) {
          <a
            class="more-link"
            [routerLink]="scopePath(item.path)"
            [attr.aria-current]="isActive(item) ? 'page' : null"
            (click)="moreOpen.set(false)"
          >
            <svg class="tpi-icon" aria-hidden="true" focusable="false">
              <use [attr.href]="'#nav-' + item.icon" />
            </svg>
            <span>{{ item.labelKey | t }}</span>
          </a>
        }
      </nav>
    }
  `,
  styles: `
    :host {
      display: none;
    }

    @media (width <= 820px) {
      :host {
        display: block;
      }
    }

    .bottom-nav {
      position: fixed;
      right: 0;
      bottom: 0;
      left: 0;
      z-index: 35;
      display: flex;
      align-items: stretch;
      justify-content: space-around;
      height: var(--shell-bottom-nav-height);
      padding-bottom: env(safe-area-inset-bottom, 0);
      background: var(--bg-surface);
      border-top: var(--border-width) solid var(--border-subtle);
      box-shadow: 0 -4px 18px rgb(0 0 0 / 20%);
    }

    .item {
      display: flex;
      flex: 1;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      gap: 3px;
      min-width: 0;
      color: var(--text-muted);
      font-size: var(--fs-micro);
      font-weight: 600;
      text-decoration: none;
    }

    .item span {
      max-width: 100%;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    /* OpenDyslexic runs wider: at 320px "Economía" overflowed its 64px slot. --fs-micro is the
       smallest size token, so the glyphs shrink through font-size-adjust instead (styles.css reads
       this variable) and the letter spacing the font relies on stays untouched. */
    :host-context([data-dyslexia='on']) .item span {
      --font-dyslexic-adjust: 0.44;
    }

    .item:hover,
    .item[aria-current='page'],
    .item.current {
      color: var(--accent-primary);
    }

    .item .tpi-icon {
      width: 20px;
      height: 20px;
    }

    .item {
      border: 0;
      background: none;
      font-family: inherit;
      cursor: pointer;
    }

    .more-panel {
      position: fixed;
      right: 8px;
      bottom: calc(60px + env(safe-area-inset-bottom, 0) + 8px);
      left: 8px;
      z-index: 36;
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 4px;
      padding: 8px;
      background: var(--bg-surface);
      border: var(--border-width) solid var(--border-subtle);
      border-radius: var(--radius-card);
      box-shadow: 0 -4px 18px rgb(0 0 0 / 30%);
    }

    .more-link {
      display: flex;
      align-items: center;
      gap: 10px;
      min-height: 44px;
      padding: 8px 12px;
      border-radius: var(--radius-control);
      color: var(--text-primary);
      font-weight: 600;
      text-decoration: none;
    }

    .more-link:hover,
    .more-link[aria-current='page'] {
      background: var(--tpi-surface-alt);
      color: var(--accent-primary);
    }

    .more-link .tpi-icon {
      width: 20px;
      height: 20px;
      flex: none;
    }
  `,
})
export class BottomNavComponent {
  readonly items = input.required<readonly NavItem[]>();
  readonly secondary = input<readonly NavItem[]>([]);
  readonly routePrefix = input('');
  /** The primary items that fit in the bar, next to the "more" tab when it is needed. */
  protected readonly tabs = computed(() => {
    const items = this.items();
    const needsMore = items.length > MAX_TABS || this.secondary().length > 0;
    return needsMore ? items.slice(0, MAX_TABS - 1) : items;
  });
  /** What "more" holds: the primary items that did not fit, then the secondary ones. */
  protected readonly more = computed(() => [
    ...this.items().slice(this.tabs().length),
    ...this.secondary(),
  ]);
  /** The current page is behind "more": its tab shows it, as the other tabs show theirs. */
  protected readonly moreHasCurrent = computed(() => this.more().some(item => this.isActive(item)));
  protected readonly moreOpen = signal(false);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly moreButton = viewChild<ElementRef<HTMLButtonElement>>('moreButton');

  private readonly url = injectCurrentUrl();

  protected isActive(item: NavItem): boolean {
    return isNavItemActive(item, this.url());
  }

  protected scopePath(path: string): string {
    return scopeOrganizationPath(this.routePrefix(), path);
  }

  /** Closes the "more" panel; with `restoreFocus`, focus goes back to the button that opened it. */
  closeMore(restoreFocus = false): void {
    if (!this.moreOpen()) return;
    this.moreOpen.set(false);
    if (restoreFocus) this.moreButton()?.nativeElement.focus();
  }

  onDocumentClick(event: Event): void {
    if (!this.host.nativeElement.contains(event.target as Node)) this.closeMore();
  }
}
