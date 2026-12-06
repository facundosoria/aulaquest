import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericReorderItem, GenericReorderList, GenericReorderListLabels } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { Forum } from '../../data-access/community.models';

/**
 * Presentational list to reorder the forums of a cohort, archived ones included: the kit's
 * `generic-reorder-list` as it is (drag and drop, keyboard or button moves, live announcements),
 * with the app's texts. It is meant for a drawer, where the kit item has the room it needs.
 *
 * It never keeps an order of its own: each move emits the full ordered id list through
 * `orderChanged`, and the parent answers by giving a new `forums` list (the optimistic order, the
 * server's, or the previous one when saving fails). The kit copies its `items` whenever that input
 * changes, so every new `forums` list is a new `items` array and the list always follows it.
 */
@Component({
  selector: 'app-community-forum-reorder',
  standalone: true,
  imports: [GenericReorderList],
  templateUrl: './community-forum-reorder.component.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityForumReorderComponent {
  private readonly i18n = inject(I18nPort);

  /** Every forum of the cohort, in the order they are shown now. */
  readonly forums = input.required<Forum[]>();

  /** True while the new order is being saved: the list cannot be moved. */
  readonly busy = input(false);

  /** The full list of forum ids, archived ones included, in the order the person asked for. */
  readonly orderChanged = output<string[]>();

  /** One item per forum; an archived forum says so in the description, never by color alone. */
  protected readonly items = computed<GenericReorderItem[]>(() => {
    this.i18n.lang();
    const archived = this.i18n.t('community.forums.archivedBadge');
    return this.forums().map(forum => ({
      id: forum.id,
      label: forum.title,
      description: forum.isArchived ? archived : undefined,
    }));
  });

  protected readonly ariaLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t('community.forums.reorder.listAria');
  });

  protected readonly labels = computed<Partial<GenericReorderListLabels>>(() => {
    this.i18n.lang();
    const t = (key: string, title: string, position = 0, total = 0): string =>
      this.i18n.t(`community.forums.reorder.${key}`, { title, position, total });
    return {
      grabbed: (title, position, total): string => t('grabbed', title, position, total),
      dropped: (title, position, total): string => t('dropped', title, position, total),
      cancelled: (title): string => t('cancelled', title),
      moved: (title, position, total): string => t('moved', title, position, total),
      reorder: (title, position, total): string => t('handleAria', title, position, total),
      moveUp: (title): string => t('upAria', title),
      moveDown: (title): string => t('downAria', title),
    };
  });

  protected onReordered(items: GenericReorderItem[]): void {
    this.orderChanged.emit(items.map(item => item.id));
  }
}
