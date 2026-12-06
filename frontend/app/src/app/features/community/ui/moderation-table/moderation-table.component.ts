import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericAvatar,
  GenericBadge,
  GenericCellName,
  GenericDropdown,
  GenericEmptyState,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableRowDetail,
  type GenericMenuItem,
  type GenericTableColumn,
  type GenericTableRow,
  type Tone,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE } from '../../../../core/pagination';
import type { ReportItem, ReportStatus } from '../../data-access/community.models';
import {
  contentAction,
  contentStateKey,
  contentStateStandsOut,
  kindLabelKey,
  reasonLabelKey,
  reasonTone,
  statusLabelKey,
  statusTone,
} from '../../data-access/community.view';

/** Action the tray offers on a report. */
export type ModerationRowAction = 'view' | 'hide' | 'dismiss' | 'restore';

/** Action picked on one row, with the report it belongs to. */
export interface ModerationRowEvent {
  readonly action: ModerationRowAction;
  readonly item: ReportItem;
}

/** Value of one cell of `GenericTable`. */
type RowValue = string | number | boolean | null;

/** Longest excerpt, in characters, the collapsed row shows before it ends in three dots. */
const ROW_EXCERPT_MAX = 80;

/** Three dots that tell the reader the collapsed row shows only the start of the content. */
const ELLIPSIS = '...';

/** Collapses any whitespace and cuts the text to `max` characters, ending in three dots. */
function clip(text: string, max: number): string {
  const characters = Array.from(text.replace(/\s+/g, ' ').trim());
  if (characters.length <= max) return characters.join('');
  return characters.slice(0, max).join('').trimEnd() + ELLIPSIS;
}

/** Every tone of the kit palette, so a badge keeps the tone the view helpers chose. */
const BADGE_TONES: ReadonlySet<string> = new Set<Tone>([
  'primary',
  'secondary',
  'gold',
  'success',
  'danger',
  'neutral',
]);

/**
 * Moderation tray: one row per report, with the excerpt of the reported content, the
 * reason, who filed it and the actions the moderator can run on it. It only renders and
 * reports the pick; the host runs the request.
 */
@Component({
  selector: 'app-community-moderation-table',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericAvatar,
    GenericBadge,
    GenericCellName,
    GenericDropdown,
    GenericEmptyState,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    GenericTableRowDetail,
    TPipe,
  ],
  template: `
    @if (loading() && !rows().length) {
      <!-- A skeleton in the shape of the tray, so the first paint does not jump when
           the rows arrive and the reader sees the shape of what is coming. -->
      <div role="status" [attr.aria-label]="'community.moderation.loading' | t">
        <generic-skeleton [lines]="8" />
      </div>
    } @else if (!rows().length) {
      <generic-empty-state [title]="emptyTitle()" [description]="emptyDescription()" />
    } @else {
      <generic-table
        [columns]="columns()"
        [rows]="rows()"
        rowKey="id"
        [caption]="caption()"
        [searchable]="false"
        [pageSize]="pageSize()"
        [emptyCell]="notAvailable()"
        [expandToggle]="true"
        [singleExpand]="true"
        [(expandedRowKeys)]="expandedKeys"
      >
        <ng-template genericTableCell="content" let-row>
          <generic-cell-name [name]="text(row['excerptShort'])" [sub]="text(row['kindLabel'])" />
        </ng-template>

        <ng-template genericTableCell="reason" let-row>
          <div class="badges">
            <generic-badge [tone]="toneOf(row['reasonTone'])">
              {{ text(row['reasonLabel']) }}
            </generic-badge>
            @if (row['contentStateStandsOut']) {
              <!-- The content no longer matches the tab (e.g. restored after a hide): say so. -->
              <generic-badge [tone]="toneOf(row['contentStateTone'])">
                {{ text(row['contentState']) }}
              </generic-badge>
            }
          </div>
        </ng-template>

        <ng-template genericTableCell="reporter" let-row>
          <div class="person">
            @if (row['hasReporter']) {
              <!-- The name is written next to the avatar, so the picture is decorative. -->
              <generic-avatar
                aria-hidden="true"
                size="sm"
                [name]="text(row['reporter'])"
                [src]="avatar(row['reporterAvatar'])"
              />
            }
            <generic-cell-name [name]="text(row['reporter'])" />
          </div>
        </ng-template>

        <ng-template genericTableCell="date" let-row>{{ text(row['dateLabel']) }}</ng-template>

        <!-- ui-review: per-row menu (pending offers hide/dismiss, resolved offers restore); the kit's [actions] is fixed per table -->
        <ng-template genericTableCell="actions" let-row>
          <generic-dropdown
            align="right"
            [iconOnly]="true"
            [label]="'community.moderation.actions.menu' | t"
            [items]="actionsFor(row)"
            (itemSelect)="selectAction(row, $event)"
          />
        </ng-template>

        <ng-template genericTableRowDetail let-row>
          <div class="detail">
            <p class="detail-quote">{{ text(row['excerpt']) }}</p>
            <dl class="detail-facts">
              <dt>{{ 'community.moderation.detail.reportDescription' | t }}</dt>
              <dd>
                {{
                  row['hasDescription']
                    ? text(row['description'])
                    : ('community.moderation.detail.noDescription' | t)
                }}
              </dd>
              <dt>{{ 'community.moderation.detail.state' | t }}</dt>
              <dd>
                <generic-badge [tone]="toneOf(row['statusTone'])">
                  {{ text(row['statusLabel']) }}
                </generic-badge>
              </dd>
              <dt>{{ 'community.moderation.contentState.label' | t }}</dt>
              <dd class="detail-content-state">{{ text(row['contentState']) }}</dd>
              <dt>{{ 'community.moderation.detail.targetAuthor' | t }}</dt>
              <dd>
                <span class="person">
                  @if (row['hasTargetAuthor']) {
                    <generic-avatar
                      aria-hidden="true"
                      size="sm"
                      [name]="text(row['targetAuthor'])"
                      [src]="avatar(row['targetAuthorAvatar'])"
                    />
                  }
                  <span>{{ text(row['targetAuthor']) }}</span>
                </span>
              </dd>
              @if (row['hasReviewer']) {
                <dt>{{ 'community.moderation.detail.reviewedBy' | t }}</dt>
                <dd>{{ text(row['reviewer']) }}</dd>
              }
              @if (row['hasReviewedAt']) {
                <dt>{{ 'community.moderation.detail.reviewedAt' | t }}</dt>
                <dd>{{ text(row['reviewedAt']) }}</dd>
              }
              @if (row['hasResolutionNotes']) {
                <dt>{{ 'community.moderation.detail.decision' | t }}</dt>
                <dd class="detail-decision">{{ text(row['resolutionNotes']) }}</dd>
              }
              @if (row['hasLastModified']) {
                <dt>{{ 'community.moderation.detail.lastModified' | t }}</dt>
                <dd>{{ text(row['lastModified']) }}</dd>
              }
            </dl>
          </div>
        </ng-template>
      </generic-table>
    }
  `,
  styleUrl: './moderation-table.component.css',
})
export class ModerationTableComponent {
  private readonly i18n = inject(I18nPort);
  // Dates follow the pattern, zone and locale the admin configures (SYS-02..04).
  private readonly format = inject(RegionalFormatService);

  /** Reports of the current page, in the order the backend answered them. */
  readonly items = input.required<readonly ReportItem[]>();

  /** Status the tray is listing, used for the empty message of each tab. */
  readonly status = input.required<ReportStatus>();

  /** Whether the page is still loading and there is nothing to show yet. */
  readonly loading = input(false);

  /**
   * Reports per page of the tray. The pager under the table owns the choice; the table only
   * needs the size so it never splits the page it was given into pages of its own.
   */
  readonly pageSize = input<number>(PAGE_SIZE.dense);

  /** Whether the reader may run decisions; a graded community takes no writes. */
  readonly canDecide = input(true);

  /** Action the moderator picked on a row. */
  readonly actionSelected = output<ModerationRowEvent>();

  protected readonly expandedKeys = signal<string[]>([]);

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    // Same order as the other tabs: date, person, content, reason, actions.
    const header = (key: string): string => this.i18n.t(`community.moderation.column.${key}`);
    return [
      { key: 'date', header: header('date'), sortable: true },
      { key: 'reporter', header: header('reporter'), sortable: true },
      { key: 'content', header: header('content'), sortable: true },
      { key: 'reason', header: header('reason'), sortable: true },
      {
        key: 'actions',
        header: this.i18n.t('community.moderation.column.actions'),
        align: 'right',
      },
    ];
  });

  protected readonly rows = computed<GenericTableRow[]>(() => {
    this.i18n.lang();
    const notAvailable = this.i18n.t('community.moderation.table.notAvailable');
    return this.items().map(item => {
      const reporterName = item.reporterDisplayName?.trim() ?? '';
      const targetAuthorName = item.targetAuthorDisplayName?.trim() ?? '';
      const reviewerName = item.reviewedByDisplayName?.trim() ?? '';
      const excerpt = item.targetExcerpt ?? this.i18n.t('community.moderation.table.noContent');
      return {
        id: item.id,
        excerpt,
        // The collapsed row keeps to one short line; the detail shows the whole excerpt.
        excerptShort: clip(excerpt, ROW_EXCERPT_MAX),
        // Values the sortable columns order by: the table sorts the page it has.
        content: excerpt,
        reason: this.i18n.t(reasonLabelKey(item.reason)),
        kindLabel: this.i18n.t(kindLabelKey(item.targetType)),
        reasonLabel: this.i18n.t(reasonLabelKey(item.reason)),
        reasonTone: reasonTone(item.reason),
        // A raw user id is never shown in its place: without a name the cell is honest.
        reporter: reporterName || notAvailable,
        hasReporter: reporterName.length > 0,
        reporterAvatar: item.reporterAvatarUrl,
        targetAuthor: targetAuthorName || notAvailable,
        hasTargetAuthor: targetAuthorName.length > 0,
        targetAuthorAvatar: item.targetAuthorAvatarUrl,
        reviewer: reviewerName || notAvailable,
        hasReviewer: reviewerName.length > 0 || item.reviewedByUserId !== null,
        // ISO, so the column sorts by time; the cell shows the formatted one.
        date: item.createdAt,
        dateLabel: this.format.dateTime(item.createdAt),
        status: item.status,
        statusLabel: this.i18n.t(statusLabelKey(item.status)),
        statusTone: statusTone(item.status),
        targetHidden: item.targetHidden,
        contentState: this.i18n.t(contentStateKey(item.status, item.targetHidden)),
        contentStateTone: item.targetHidden ? 'neutral' : 'primary',
        contentStateStandsOut: contentStateStandsOut(item.status, item.targetHidden),
        description: item.description ?? '',
        hasDescription: (item.description ?? '').trim().length > 0,
        resolutionNotes: item.resolutionNotes ?? '',
        hasResolutionNotes: (item.resolutionNotes ?? '').trim().length > 0,
        reviewedAt: this.format.dateTime(item.reviewedAt),
        hasReviewedAt: (item.reviewedAt ?? '').length > 0,
        lastModified: this.format.dateTime(item.lastModifiedAt),
        hasLastModified: (item.lastModifiedAt ?? '').length > 0,
      };
    });
  });

  protected readonly notAvailable = computed(() => {
    this.i18n.lang();
    return this.i18n.t('community.moderation.table.notAvailable');
  });

  protected readonly emptyTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`community.moderation.empty.${this.status().toLowerCase()}.title`);
  });

  protected readonly emptyDescription = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`community.moderation.empty.${this.status().toLowerCase()}.description`);
  });

  /** Accessible name of the table, so a screen reader announces which tab it is reading. */
  protected readonly caption = computed(() => {
    this.i18n.lang();
    return this.i18n.t('community.moderation.table.caption', {
      status: this.i18n.t(statusLabelKey(this.status())),
    });
  });

  /** Plain text of a cell value, so the template never has to coerce a union. */
  protected text(value: RowValue): string {
    return value === null ? '' : String(value);
  }

  /** Avatar source of a row, or `undefined` so the component draws the initials. */
  protected avatar(value: RowValue): string | undefined {
    return typeof value === 'string' && value.trim().length > 0 ? value : undefined;
  }

  /** Palette tone of a badge, read back from the row it was written into. */
  protected toneOf(value: RowValue): Tone {
    return typeof value === 'string' && BADGE_TONES.has(value) ? (value as Tone) : 'neutral';
  }

  /**
   * Menu of one row: only the actions the report status, the current state of the content
   * and the reader allow. Hide and restore follow the content, so a restored report offers
   * to hide again instead of a restore the backend would refuse.
   */
  protected actionsFor(row: GenericTableRow): GenericMenuItem[] {
    const status = this.text(row['status']) as ReportStatus | '';
    const hidden = row['targetHidden'];
    const visibility = contentAction(typeof hidden === 'boolean' ? hidden : null);
    const items: GenericMenuItem[] = [
      { id: 'view', label: this.message('community.moderation.actions.viewThread') },
    ];
    if (!this.canDecide()) return items;
    if (visibility === 'hide') {
      items.push({
        id: 'hide',
        label: this.message('community.moderation.actions.hide'),
        danger: true,
      });
    }
    if (status === 'PENDING') {
      items.push({ id: 'dismiss', label: this.message('community.moderation.actions.dismiss') });
    }
    if (visibility === 'restore') {
      items.push({ id: 'restore', label: this.message('community.moderation.actions.restore') });
    }
    return items;
  }

  /** Reports the picked action together with the report it was picked on. */
  protected selectAction(row: GenericTableRow, menuItem: GenericMenuItem): void {
    const item = this.items().find(candidate => candidate.id === this.text(row['id']));
    if (!item) return;
    this.actionSelected.emit({ action: menuItem.id as ModerationRowAction, item });
  }

  /** Translates with the active language as the reactivity anchor of the caller. */
  private message(key: string): string {
    this.i18n.lang();
    return this.i18n.t(key);
  }
}
