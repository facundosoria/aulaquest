import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';

import {
  GenericCallout,
  GenericDropdown,
  GenericEmptyState,
  GenericInput,
  GenericListItem,
  GenericMenuItem,
} from '@2026-p4-fe/ui';

import { AppDateTimePipe } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { NotebookConversation } from '../../../data-access/notebook.models';
import { NO_CONVERSATION } from '../notebook-chat/notebook-chat.component';

/** When a conversation was last used, as the history groups them. */
export type NotebookHistoryPeriod = 'today' | 'week' | 'older';

/** The conversations of one period, most recent first. */
export interface NotebookHistoryGroup {
  readonly period: NotebookHistoryPeriod;
  readonly items: readonly NotebookConversation[];
}

/** What the student can do with a conversation from its menu. */
export interface NotebookHistoryRequest {
  readonly conversation: NotebookConversation;
  readonly action: 'rename' | 'delete' | 'pin' | 'unpin';
}

const DAY_MS = 24 * 60 * 60 * 1000;
const PERIODS: readonly NotebookHistoryPeriod[] = ['today', 'week', 'older'];
const ACTIONS: readonly NotebookHistoryRequest['action'][] = ['rename', 'delete', 'pin', 'unpin'];

/** Lower case and without accents, so "examen" finds "Exámen". */
function fold(text: string): string {
  return text.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();
}

function matches(item: NotebookConversation, wanted: string): boolean {
  return !wanted || fold(item.title).includes(wanted);
}

function periodOf(updatedAt: string, now: Date): NotebookHistoryPeriod {
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const at = new Date(updatedAt).getTime();
  if (at >= startOfToday) return 'today';
  return at >= startOfToday - 6 * DAY_MS ? 'week' : 'older';
}

/** The pinned conversations whose title has `query`, the last one pinned first. */
export function pinnedConversations(
  conversations: readonly NotebookConversation[],
  query: string,
): NotebookConversation[] {
  const wanted = fold(query.trim());
  return conversations
    .filter(item => !!item.pinnedAt && matches(item, wanted))
    .sort((a, b) => Date.parse(b.pinnedAt ?? '') - Date.parse(a.pinnedAt ?? ''));
}

/**
 * The conversations not pinned whose title has `query`, grouped by when they were last used
 * (today, the last seven days, before), most recent first. Empty groups are left out.
 */
export function groupConversations(
  conversations: readonly NotebookConversation[],
  query: string,
  now: Date,
): NotebookHistoryGroup[] {
  const wanted = fold(query.trim());
  // `filter` already makes a copy, so sorting it leaves the input untouched.
  const sorted = conversations
    .filter(item => !item.pinnedAt && matches(item, wanted))
    .sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt));
  return PERIODS.map(period => ({
    period,
    items: sorted.filter(item => periodOf(item.updatedAt, now) === period),
  })).filter(group => group.items.length > 0);
}

/**
 * The history of the notebook: the pinned conversations first, then the others grouped by when
 * they were last used, with a search by title. Every conversation is the same: any can be
 * pinned, renamed or deleted. Presentational: the page opens it in a drawer and does the work.
 */
@Component({
  selector: 'app-notebook-history',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    AppDateTimePipe,
    GenericCallout,
    GenericDropdown,
    GenericEmptyState,
    GenericInput,
    GenericListItem,
    NgTemplateOutlet,
    TPipe,
  ],
  templateUrl: './notebook-history.component.html',
  styleUrl: './notebook-history.component.css',
})
export class NotebookHistoryComponent {
  private readonly i18n = inject(I18nPort);

  readonly conversations = input<readonly NotebookConversation[]>([]);
  /** Id of the conversation on screen; `''` while none is chosen yet. */
  readonly activeId = input(NO_CONVERSATION);
  readonly disabled = input(false);
  /** The last pin or unpin did not go through. */
  readonly pinFailed = input(false);

  readonly pick = output<string>();
  readonly request = output<NotebookHistoryRequest>();

  protected readonly query = signal('');
  protected readonly pinned = computed(() =>
    pinnedConversations(this.conversations(), this.query()),
  );
  protected readonly groups = computed(() =>
    groupConversations(this.conversations(), this.query(), new Date()),
  );

  private readonly rest = computed<GenericMenuItem[]>(() => [
    { id: 'rename', label: this.i18n.t('courses.notebook.history.rename') },
    { id: 'delete', label: this.i18n.t('courses.notebook.history.delete'), danger: true },
  ]);
  /** Menu of a conversation that is not pinned. */
  protected readonly menu = computed<GenericMenuItem[]>(() => [
    { id: 'pin', label: this.i18n.t('courses.notebook.history.pin') },
    ...this.rest(),
  ]);
  /** Menu of a pinned conversation. */
  protected readonly pinnedMenu = computed<GenericMenuItem[]>(() => [
    { id: 'unpin', label: this.i18n.t('courses.notebook.history.unpin') },
    ...this.rest(),
  ]);

  protected choose(id: string): void {
    if (!this.disabled()) this.pick.emit(id);
  }

  protected onMenu(conversation: NotebookConversation, item: GenericMenuItem): void {
    const action = ACTIONS.find(each => each === item.id) ?? 'rename';
    this.request.emit({ conversation, action });
  }
}
