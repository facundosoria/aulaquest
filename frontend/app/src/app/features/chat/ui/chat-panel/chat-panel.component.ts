import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericIcon, GenericIconButton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { ChatPanelView } from '../../data-access/chat-panel.models';

/**
 * Presentational shell of the floating chat panel: a header, an optional tools area and footer
 * (only in list view) and a body that receives the content. In conversation view the header can
 * host projected actions and a presence/subtitle line. It holds no state and does no HTTP.
 */
@Component({
  selector: 'app-chat-panel',
  standalone: true,
  imports: [GenericIcon, GenericIconButton, TPipe],
  templateUrl: './chat-panel.component.html',
  styleUrl: './chat-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatPanelComponent {
  readonly view = input.required<ChatPanelView>();
  /** Name of the open room. The list keeps the panel title. */
  readonly heading = input<string | null>(null);
  /** Secondary line under the name (online count or presence text). */
  readonly subheading = input<string | null>(null);
  /** When true, show a presence dot in the subheading (green if online, red if offline). */
  readonly presenceDot = input<boolean | null>(null);
  /** Hide the expand action (e.g. when already expanded). */
  readonly showExpand = input(true);
  readonly back = output<void>();
  /** The person asked to expand the panel to a full-screen overlay. */
  readonly expand = output<void>();
  /** The person asked to close the panel. */
  readonly closed = output<void>();
}
