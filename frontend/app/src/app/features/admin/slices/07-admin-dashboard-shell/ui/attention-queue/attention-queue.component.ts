import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericBadge, GenericButtonStyle, GenericIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../../core/i18n';

import { ALERTS_TAB_QUERY, AttentionItem } from '../../data-access/attention';

/**
 * List of the things that need the admin's attention, most urgent first. Each row says how serious it is
 * with an icon and a word as well as a color, and links to the screen that solves it.
 */
@Component({
  selector: 'app-attention-queue',
  standalone: true,
  imports: [GenericBadge, GenericButtonStyle, GenericIcon, RouterLink, TPipe],
  template: `
    @if (items().length === 0) {
      <p class="all-clear">{{ 'admin.backoffice.home.attention.allClear' | t }}</p>
    } @else {
      <ul class="queue">
        @for (item of items(); track item.id) {
          <li class="row">
            <generic-icon [name]="item.severity === 'danger' ? 'alert' : 'clock'" [size]="18" />
            <div class="text">
              <p class="title">{{ item.title }}</p>
              <p class="detail">{{ item.detail }}</p>
            </div>
            <div class="side">
              <generic-badge [tone]="item.severity === 'danger' ? 'danger' : 'gold'" size="sm">
                {{ 'admin.backoffice.home.attention.severity.' + item.severity | t }}
              </generic-badge>
              <a
                genericButton
                variant="secondary"
                size="sm"
                class="action"
                [routerLink]="item.route"
                [queryParams]="item.queryParams ?? null"
                [attr.aria-label]="item.action + ': ' + item.title"
              >
                {{ item.action }}
              </a>
            </div>
          </li>
        }
      </ul>
      @if (hidden() > 0) {
        <a
          genericButton
          variant="link"
          size="sm"
          class="more"
          [routerLink]="moreRoute()"
          [queryParams]="alertsTab"
        >
          {{ 'admin.backoffice.home.attention.more' | t: { count: hidden() } }}
        </a>
      }
    }
  `,
  styleUrl: './attention-queue.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttentionQueueComponent {
  /** What to list, already ordered. */
  readonly items = input.required<readonly AttentionItem[]>();
  /** How many more things there are than the ones listed. */
  readonly hidden = input(0);
  /** Where "see N more" leads: the alerts screen, inside the organization of the overview. */
  readonly moreRoute = input('/admin/alerts');

  /** "See N more" opens the list of alerts, not the thresholds the alerts screen opens on. */
  protected readonly alertsTab = ALERTS_TAB_QUERY;
}
