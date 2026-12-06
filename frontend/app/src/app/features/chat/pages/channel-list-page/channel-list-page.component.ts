import { ChangeDetectionStrategy, Component } from '@angular/core';

import { GenericEmptyState } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/** Lists the rooms `GET /api/notifications/chat/conversations` still shows to the signed-in user. */
@Component({
  selector: 'app-channel-list-page',
  standalone: true,
  imports: [GenericEmptyState, TPipe],
  template: `
    <section class="rooms">
      <generic-empty-state
        [title]="'chat.desk.pickPersonTitle' | t"
        [description]="'chat.desk.pickPersonLead' | t"
      />
    </section>
  `,
  styles: `
    :host {
      display: block;
      padding: 1.5rem;
    }

    .rooms {
      display: grid;
      gap: 1rem;
      max-width: 40rem;
    }

    .rooms__header-main {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
    }

    .rooms__title,
    .rooms__lead {
      margin: 0;
    }

    .rooms__lead {
      color: var(--tpi-text-secondary, #4b5563);
    }

    .rooms__list {
      display: grid;
      gap: 0.75rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .rooms__item {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 0.75rem;
      width: 100%;
      padding: 1rem;
      border: 1px solid var(--tpi-border, #e5e7eb);
      border-radius: var(--radius-control, 0.375rem);
      background: var(--tpi-surface, #fff);
      color: var(--tpi-text, #1a1a2e);
      text-align: left;
      text-decoration: none;
      cursor: pointer;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChannelListPageComponent {}
