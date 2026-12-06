import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterRenderEffect,
  computed,
  inject,
  input,
  output,
} from '@angular/core';

import { GenericIcon, GenericIconName, GenericListItem } from '@2026-p4-fe/ui';

import { VisionColorPipe } from '../../../../core/a11y/vision-color.pipe';
import { TPipe } from '../../../../core/i18n';
import { FeedTab } from '../../data-access/feed.models';
import { FEED_VIEWS, FeedView, tabOfView, viewOfTab } from '../../data-access/feed-view';

let nextInstanceId = 0;

/**
 * Presentational «Explorar» navigation: the views of the feed (Todas, Destacadas, Sin respuesta,
 * Resoluciones) with the current one marked. Picking another view emits the tab it opens on; the
 * page writes it to `?tab=`.
 */
@Component({
  selector: 'app-community-views-nav',
  imports: [GenericIcon, GenericListItem, TPipe, VisionColorPipe],
  templateUrl: './community-views-nav.component.html',
  styleUrl: './community-views-nav.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityViewsNavComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly headingId = `community-views-nav-${nextInstanceId++}`;
  protected readonly views = FEED_VIEWS;
  protected readonly icons: Record<FeedView, GenericIconName> = {
    all: 'inbox',
    featured: 'star',
    answered: 'quiz',
    unanswered: 'chat',
    resolutions: 'check',
  };

  /** Color of the cohort for the accent of the rows, or null for the primary token. */
  readonly accent = input<string | null>(null);

  /** The tab of the feed, as the URL has it. */
  readonly tab = input.required<FeedTab>();

  /** The first tab of the view the person picked. */
  readonly tabSelected = output<FeedTab>();

  protected readonly current = computed(() => viewOfTab(this.tab()));

  constructor() {
    // TODO(ui-kit#221): replace with the kit's current/active input on GenericListItem, as the
    // forum list does. Until then the current row's own button carries aria-current.
    afterRenderEffect({
      write: () => {
        this.current();
        this.host.nativeElement.querySelectorAll('generic-list-item').forEach(row => {
          const button = row.querySelector('button');
          if (row.classList.contains('is-selected')) button?.setAttribute('aria-current', 'page');
          else button?.removeAttribute('aria-current');
        });
      },
    });
  }

  /** The current view stays as it is, so «Todas» keeps the sort the person chose. */
  protected select(view: FeedView): void {
    if (view !== this.current()) this.tabSelected.emit(tabOfView(view));
  }
}
