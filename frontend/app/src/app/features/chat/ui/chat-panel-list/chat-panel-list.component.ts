import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
} from '@angular/core';

import {
  GenericAvatar,
  GenericBadge,
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { CountBubbleDirective } from '../../../../shared/ui/count-bubble/count-bubble.directive';
import { ChatPanelTab, PanelPersonRow } from '../../data-access/chat-panel.models';
import { ChatPeopleNamesService } from '../../data-access/chat-people-names.service';
import { isPlaceholderPersonName } from '../../data-access/person-name';
import { chatRoleLabelKey } from '../../data-access/course-people.logic';
import { PanelRow } from '../../data-access/chat-panel.logic';
import { statusFor } from '../../data-access/presence.logic';
import type { PresenceStatus } from '../../data-access/presence.models';
import { PresenceDotComponent } from '../presence-dot/presence-dot.component';
import { ResolvedPersonNameComponent } from '../resolved-person-name/resolved-person-name.component';

const TAB_GROUP: ChatPanelTab = 'group';

/**
 * Body of the floating chat panel in list view: the "contactos activos" heading and the rows of
 * the active tab, plus the loading, error and empty states. Each row carries the course it belongs
 * to as a chip, since the panel lists every course at once. It owns no domain logic; the container
 * picks the tab, feeds the rows and reacts to the selection.
 */
@Component({
  selector: 'app-chat-panel-list',
  standalone: true,
  imports: [
    GenericAvatar,
    GenericBadge,
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericSkeleton,
    CountBubbleDirective,
    PresenceDotComponent,
    ResolvedPersonNameComponent,
    TPipe,
  ],
  templateUrl: './chat-panel-list.component.html',
  styleUrl: './chat-panel-list.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatPanelListComponent {
  readonly tab = input.required<ChatPanelTab>();
  readonly individualRows = input.required<readonly PanelRow[]>();
  readonly groupRows = input.required<readonly PanelRow[]>();
  readonly status = input.required<'loading' | 'ready' | 'error'>();
  /** Some courses could not be read: the rows below may lack their people or their room. */
  readonly partial = input(false);
  /**
   * People the actor may write to. When set, the individual tab lists them
   * instead of only the rooms that already exist.
   */
  readonly directory = input<readonly PanelPersonRow[] | null>(null);
  /**
   * Presence of the people listed, keyed by user id (HU3/18 T07). A person who
   * is not in the map is unknown, not offline, and gets no indicator.
   */
  readonly presence = input<ReadonlyMap<string, PresenceStatus>>(new Map());

  /** Placeholder rows shown while the list loads. */
  protected readonly skeletonRows: readonly number[] = [0, 1, 2];

  readonly rowSelect = output<PanelRow>();
  readonly personSelect = output<PanelPersonRow>();
  readonly retry = output<void>();

  private readonly i18n = inject(I18nPort);
  private readonly peopleNames = inject(ChatPeopleNamesService);

  private readonly groupRoomLabel = this.i18n.translate('chat.panel.groupRoom');
  private readonly unknownPersonLabel = this.i18n.translate('chat.panel.unknownPerson');
  private readonly emptyIndividualTitle = this.i18n.translate('chat.panel.empty.individual.title');
  private readonly emptyIndividualDescription = this.i18n.translate(
    'chat.panel.empty.individual.description',
  );
  private readonly emptyGroupTitle = this.i18n.translate('chat.panel.empty.group.title');
  private readonly emptyGroupDescription = this.i18n.translate(
    'chat.panel.empty.group.description',
  );

  /** Rows of the active tab. */
  readonly rows = computed(() =>
    this.tab() === TAB_GROUP ? this.groupRows() : this.individualRows(),
  );

  readonly showsDirectory = computed(() => this.tab() !== TAB_GROUP && this.directory() !== null);

  /**
   * People listed who are online now; each person counts once, whatever their courses or rooms.
   * With a directory those are its people; without one (the panel passes `null`) they are the
   * counterparts of the direct conversations, which are the people the container polls presence
   * for. Group rows have no counterpart and never count.
   */
  readonly onlineCount = computed(() => {
    const presence = this.presence();
    const directory = this.directory();
    const listed =
      directory === null
        ? this.individualRows().flatMap(row => (!row.isGroup && row.peerId ? [row.peerId] : []))
        : directory.map(person => person.userId);
    return new Set(listed.filter(userId => statusFor(presence, userId) === 'ONLINE')).size;
  });

  readonly emptyTitle = computed(() =>
    this.tab() === TAB_GROUP ? this.emptyGroupTitle() : this.emptyIndividualTitle(),
  );

  readonly emptyDescription = computed(() =>
    this.tab() === TAB_GROUP ? this.emptyGroupDescription() : this.emptyIndividualDescription(),
  );

  /**
   * Presence of a row's counterpart. A group row has no counterpart, so it is
   * always `UNKNOWN` and the dot renders nothing for it.
   */
  presenceOf(row: PanelRow): PresenceStatus {
    return statusFor(this.presence(), row.peerId);
  }

  presenceOfPerson(userId: string): PresenceStatus {
    return statusFor(this.presence(), userId);
  }

  constructor() {
    // Rows whose counterpart the course roster does not name ask the chat directory instead.
    effect(() => {
      const ids = this.individualRows().flatMap(row =>
        !row.isGroup && row.peerId && isPlaceholderPersonName(row.title ?? '') ? [row.peerId] : [],
      );
      this.peopleNames.request(ids);
    });
  }

  /** Label of a role, shown under the person's name. */
  protected readonly roleLabelKey = chatRoleLabelKey;

  protected showsResolvedName(name: string): boolean {
    return isPlaceholderPersonName(name);
  }

  /**
   * Row label: a group's own name (its course, or the name a friend group was given), the course
   * group room label, the counterpart name, or the unknown-person fallback.
   */
  displayName(row: PanelRow): string {
    if (row.isGroup) {
      return row.title ?? this.groupRoomLabel();
    }
    if (row.title && !isPlaceholderPersonName(row.title)) return row.title;
    const known = row.peerId ? this.peopleNames.nameOf(row.peerId) : null;
    return known ?? row.title ?? this.unknownPersonLabel();
  }
}
