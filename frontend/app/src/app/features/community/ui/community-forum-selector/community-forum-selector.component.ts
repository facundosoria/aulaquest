import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterRenderEffect,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericDropdown,
  GenericIcon,
  GenericListItem,
  GenericMenuItem,
  GenericTooltip,
} from '@2026-p4-fe/ui';

import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { Forum } from '../../data-access/community.models';
import { ForumActionRequest, forumMenuItems, forumMenuLabel } from './forum-menu';

let nextInstanceId = 0;

/** Forums listed before «Ver todos»; the rest stay one click away. */
const COLLAPSED_FORUM_LIMIT = 8;

/**
 * Presentational «Foros» navigation: one list item per forum of the community, archived ones
 * included and marked with text. Activating one emits its id; the page turns it into `?foro=`.
 * Activating the selected one again emits `''`, back to «All forums».
 * Forum management controls are projected next to the heading with the `actions` attribute.
 *
 * A long list (more than 8 forums) shows its first 8 rows and a «Ver todos (N)» button that expands
 * it in place («Ver menos» collapses it). The selected forum is always listed: when it is beyond the
 * first 8 it is shown right after them, out of server order, while the list is collapsed. The
 * list never changes mode.
 *
 * With `manageable` every row gets its own ⋮ menu (edit, archive or restore, delete) in its trailing
 * slot; picking an entry emits `forumAction` with the forum of that row and never selects it.
 *
 * With `sortable` (and at least two forums) a button next to the projected actions asks to reorder
 * the forums with `reorderRequested`. The list itself is not reordered here: the page opens a
 * drawer with the reorder list (see `CommunityForumReorderComponent`).
 */
@Component({
  selector: 'app-community-forum-selector',
  standalone: true,
  imports: [
    GenericButtonStyle,
    GenericDropdown,
    GenericIcon,
    GenericListItem,
    GenericTooltip,
    TPipe,
    VisionColorPipe,
  ],
  templateUrl: './community-forum-selector.component.html',
  styleUrl: './community-forum-selector.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityForumSelectorComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly i18n = inject(I18nPort);

  protected readonly headingId = `community-forum-nav-${nextInstanceId++}`;
  /** Id of the list, referenced by `aria-controls` of the «Ver todos» button. */
  protected readonly listId = `community-forum-list-${nextInstanceId++}`;

  readonly forums = input.required<Forum[]>();
  readonly selectedForumId = input<string | null>(null);

  /** Color of the cohort for the accent of the rows, or null for the primary token. */
  readonly accent = input<string | null>(null);

  /**
   * Shows the ⋮ menu of each row (edit, archive or restore, delete). The page grants it to staff
   * of a writable community; without it the rows are plain.
   */
  readonly manageable = input(false);

  /** Offers the button that asks to reorder the forums. Off leaves the list as it is. */
  readonly sortable = input(false);

  readonly forumSelected = output<string>();

  /** An entry of a row menu was picked; the forum is the one of that row, selected or not. */
  readonly forumAction = output<ForumActionRequest>();

  /** The person asked to reorder the forums (the page opens the reorder drawer). */
  readonly reorderRequested = output<void>();

  /** Reordering only makes sense with at least two forums. */
  protected readonly canReorder = computed(() => this.sortable() && this.forums().length > 1);

  /** «Ver todos» state of a long list. */
  protected readonly expanded = signal(false);

  /** The button is for a long list. */
  protected readonly showAllToggle = computed(() => this.forums().length > COLLAPSED_FORUM_LIMIT);

  /**
   * Forums rendered as rows: all of them, or the first rows plus the selected forum when it is
   * further down while the list is collapsed.
   */
  protected readonly visibleForums = computed<Forum[]>(() => {
    const all = this.forums();
    if (this.expanded() || all.length <= COLLAPSED_FORUM_LIMIT) return all;
    const head = all.slice(0, COLLAPSED_FORUM_LIMIT);
    const activeId = this.resolvedActiveId();
    const selected = all.slice(COLLAPSED_FORUM_LIMIT).find(forum => forum.id === activeId);
    return selected ? [...head, selected] : head;
  });

  /** Forums the collapsed list leaves out, for the «Ver N foros más» label. */
  protected readonly hiddenCount = computed(
    () => this.forums().length - this.visibleForums().length,
  );

  /** Menu entries and accessible name of each row, by forum id. */
  protected readonly rowMenus = computed(() => {
    this.i18n.lang();
    return new Map(
      this.forums().map(forum => [
        forum.id,
        { label: forumMenuLabel(this.i18n, forum), items: forumMenuItems(this.i18n, forum) },
      ]),
    );
  });

  /**
   * Selected forum id. No selection is the «All forums» view, so no row is current; an id that is
   * no longer listed falls back to the first forum.
   */
  readonly resolvedActiveId = computed<string>(() => {
    const selected = this.selectedForumId();
    const list = this.forums();
    if (!selected) return '';
    if (list.some(f => f.id === selected)) {
      return selected;
    }
    return list[0]?.id ?? '';
  });

  constructor() {
    // TODO(ui-kit#221): replace with the kit's current/active input on GenericListItem. Until then
    // the selected row's own button carries aria-current, mirroring the `is-selected` class. The
    // row button is the direct child button of the row: the ⋮ menu sits deeper. The rows are drawn
    // again when the list changes, so it is read again then.
    afterRenderEffect({
      write: () => {
        this.resolvedActiveId();
        this.visibleForums();
        const rows = this.host.nativeElement.querySelectorAll('generic-list-item');
        rows.forEach(row => {
          const button = row.querySelector(':scope > button');
          if (row.classList.contains('is-selected')) button?.setAttribute('aria-current', 'page');
          else button?.removeAttribute('aria-current');
        });
      },
    });

    // In the expanded list (which scrolls inside the card) the selected forum is brought into view
    // when the selection changes or the list opens. Only the list scrolls, never the page.
    afterRenderEffect({
      write: () => {
        this.resolvedActiveId();
        if (!this.expanded()) return;
        const list = this.host.nativeElement.querySelector<HTMLElement>(
          '.forum-list.is-scrollable',
        );
        const row = list?.querySelector<HTMLElement>('generic-list-item.is-selected');
        if (!list || !row) return;
        const top = row.offsetTop;
        const bottom = top + row.offsetHeight;
        if (top < list.scrollTop) list.scrollTop = top;
        else if (bottom > list.scrollTop + list.clientHeight) {
          list.scrollTop = bottom - list.clientHeight;
        }
      },
    });
  }

  protected toggleExpanded(): void {
    this.expanded.update(value => !value);
  }

  protected onRowMenuSelect(item: GenericMenuItem, forum: Forum): void {
    this.forumAction.emit({ action: item.id as ForumActionRequest['action'], forum });
  }

  protected selectForum(forumId: string): void {
    this.forumSelected.emit(forumId === this.resolvedActiveId() ? '' : forumId);
  }
}
