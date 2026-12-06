import { Location } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  booleanAttribute,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { Subscription } from 'rxjs';

import {
  GenericAvatar,
  GenericButton,
  GenericButtonStyle,
  GenericIcon,
  GenericPopover,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../core/i18n';
import { MiniProfile } from '../../../core/models/mini-profile.model';
import { ApiError } from '../../../core/models/problem-details.model';
import { MiniProfileService } from '../../../core/services/mini-profile.service';
import { RegionalFormatService } from '../../../core/format';
import { countryName, localTimeIn } from '../../../core/utils/profile-place.util';
import { SocialLinkView, describeSocialLink } from '../../../core/utils/social-link.util';
import { SocialNetworkIconComponent } from '../social-network-icon/social-network-icon.component';

/** Whether the account answered 404: it does not exist, is deactivated or is not active yet. */
function isNotFound(error: unknown): boolean {
  if (error instanceof ApiError) return error.problem.status === 404;
  return error instanceof HttpErrorResponse && error.status === 404;
}

/** Pause before a hovered name opens its card, so sweeping the pointer across a table opens nothing. */
const HOVER_OPEN_DELAY_MS = 200;
/** Grace period to cross from the name to the card (it sits offset from the name) without it closing. */
const HOVER_CLOSE_DELAY_MS = 300;

/** How often the other person's local time is refreshed while the card is open. */
const CLOCK_INTERVAL_MS = 60_000;

/** Whether the click came from a mouse: keyboard and screen reader clicks have no detail, touch and pen say so. */
function isMouseClick(event: MouseEvent): boolean {
  const pointerType = (event as PointerEvent).pointerType;
  return event.detail > 0 && pointerType !== 'touch' && pointerType !== 'pen';
}

/** Whether the click landed on a native link, which the browser already takes care of. */
function isOnLink(event: MouseEvent): boolean {
  return event.target instanceof Element && event.target.closest('a[href]') !== null;
}

/** What the open card shows. */
type CardState = 'idle' | 'loading' | 'ready' | 'missing' | 'error';

/**
 * Wraps the projected content (a name, an avatar) so that pressing it opens the profile card
 * of that account: banner, avatar, name, GitHub, bio, the details the person filled in
 * (location, local time, workplace, social links) and a link to the full profile.
 *
 * The card is read when it opens, never before. The projected content is the popover
 * trigger, so it must be visual only: no button or link inside it. A real link to the profile goes
 * in the `miniProfileLink` slot, next to the trigger: it keeps its native behavior (keyboard, new
 * tab, announced as a link) and, being inside this element, opens the card on hover like the trigger.
 */
@Component({
  selector: 'app-user-mini-profile',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericAvatar,
    GenericButton,
    GenericButtonStyle,
    GenericIcon,
    GenericPopover,
    GenericSpinner,
    RouterLink,
    SocialNetworkIconComponent,
    TPipe,
  ],
  templateUrl: './user-mini-profile.component.html',
  styleUrl: './user-mini-profile.component.css',
  // On the host so the projected trigger stays a plain slot: the popover's own button is the only
  // focusable element, and these listeners add the pointer behavior without touching its semantics.
  host: {
    '(mouseenter)': 'onTriggerEnter()',
    '(mouseleave)': 'onHoverLeave()',
    '(auxclick)': 'onAuxClick($event)',
  },
})
export class UserMiniProfileComponent {
  private readonly miniProfiles = inject(MiniProfileService);
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly router = inject(Router);
  private readonly location = inject(Location);
  private hoverTimer: ReturnType<typeof setTimeout> | null = null;
  private request: Subscription | null = null;
  /** Whether the open card was opened by the pointer resting on the name, so only then does leaving close it. */
  private openedByHover = false;

  /** Account whose card opens. */
  readonly userId = input.required<string>();
  /** Name the person is known by on this screen; it names the trigger and the card for assistive tech. */
  readonly name = input.required<string>();
  /**
   * Opens the card when the pointer rests on the name and closes it when the pointer leaves, and
   * makes a click on the name go to the full profile (what "Ver perfil" does). Without a pointer
   * that hovers (touch) the name keeps opening the card on press, so the card stays reachable.
   */
  readonly openOnHover = input(false, { transform: booleanAttribute });
  /** Public reference of the account, used to go to its profile before the card has loaded. */
  readonly publicRef = input<string | null>(null);

  /** Whether the popover is open; the clock only runs while it is. */
  protected readonly open = signal(false);
  private readonly clock = signal(Date.now());

  protected readonly state = signal<CardState>('idle');
  protected readonly profile = signal<MiniProfile | null>(null);
  protected readonly bannerFailed = signal(false);

  /** Where the full profile lives; the card link and the click on the name both go here. */
  protected readonly profileCommands = computed(() => [
    '/profile/public',
    this.profile()?.publicRef ?? this.publicRef() ?? this.userId(),
  ]);

  protected readonly fullName = computed(() => {
    const card = this.profile();
    const full = card ? `${card.firstNames} ${card.lastNames}`.trim() : '';
    return full || this.name();
  });

  /** City and country on one line, or `null` when the person set neither. */
  protected readonly place = computed(() => {
    const card = this.profile();
    if (!card) return null;
    const country = card.country ? countryName(card.country, this.i18n.locale()) : null;
    return [card.city?.trim(), country].filter(Boolean).join(', ') || null;
  });

  /** The person's current time; it follows the clock below while the card stays open. */
  protected readonly localTime = computed(() =>
    localTimeIn(this.profile()?.timeZone, this.format, this.clock()),
  );

  protected readonly workplace = computed(() => {
    const text = this.profile()?.workplace?.trim();
    return text === undefined || text === '' ? null : text;
  });

  /**
   * The saved addresses that are real http(s) links, each with its network. The service lets a
   * profile address repeat as the website, so the same address can arrive twice: it is drawn once.
   */
  protected readonly socialLinks = computed(() =>
    (this.profile()?.socialLinks ?? [])
      .map(describeSocialLink)
      .filter((link): link is SocialLinkView => link !== null)
      .filter((link, index, all) => all.findIndex(other => other.href === link.href) === index),
  );

  constructor() {
    // Listens while the click is still going down, so a mouse click that goes to the profile is
    // stopped before it reaches the popover's button and the card never opens for it.
    const host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    const onClick = (event: MouseEvent): void => this.onClick(event);
    host.addEventListener('click', onClick, { capture: true });

    this.destroyRef.onDestroy(() => {
      host.removeEventListener('click', onClick, { capture: true });
      this.request?.unsubscribe();
      this.clearHoverTimer();
    });

    // Ticks only while the card is open and stops when it closes or the component is destroyed.
    effect(onCleanup => {
      if (!this.open()) return;
      this.clock.set(Date.now());
      const timer = setInterval(() => this.clock.set(Date.now()), CLOCK_INTERVAL_MS);
      onCleanup(() => clearInterval(timer));
    });

    // A recycled row can point this component at another person: drop the previous card so it
    // never shows under the new name, and read the new one if the card is already open.
    effect(() => {
      this.userId();
      untracked(() => {
        this.request?.unsubscribe();
        this.profile.set(null);
        this.bannerFailed.set(false);
        this.state.set('idle');
        if (this.open()) this.load();
      });
    });
  }

  /** Reads the card; a card already on screen stays while the cached copy is checked. */
  protected load(): void {
    this.request?.unsubscribe();
    if (this.state() !== 'ready') this.state.set('loading');

    this.request = this.miniProfiles.get(this.userId()).subscribe({
      next: card => {
        this.profile.set(card);
        this.bannerFailed.set(false);
        this.state.set('ready');
      },
      error: (error: unknown) => {
        this.state.set(isNotFound(error) ? 'missing' : 'error');
      },
    });
  }

  /**
   * The popover opened or closed on its own (Escape, a click outside, the trigger). A close drops
   * the hover state right here, not on the next change detection, so a pending open can never bring
   * back a card the person just dismissed and a pointer coming back at once is not cancelled.
   */
  protected onOpenChange(next: boolean): void {
    this.open.set(next);
    if (!next) this.resetHover();
  }

  /** The pointer rests on the name: opens the card after a short pause. */
  protected onTriggerEnter(): void {
    if (!this.hoverEnabled()) return;
    this.scheduleHover(true, HOVER_OPEN_DELAY_MS);
  }

  /**
   * The pointer left the name or the card. It closes a card the pointer opened, unless it comes back
   * right away; a card opened with the keyboard or a click stays until that same way closes it.
   */
  protected onHoverLeave(): void {
    if (!this.hoverEnabled()) return;
    if (this.open() && this.openedByHover) this.scheduleHover(false, HOVER_CLOSE_DELAY_MS);
    else this.clearHoverTimer();
  }

  /** The pointer is on the card: keeps it open. */
  protected onCardEnter(): void {
    if (this.hoverEnabled()) this.clearHoverTimer();
  }

  /**
   * A mouse click on the name goes to the profile (what "Ver perfil" does); with Ctrl, Cmd or Shift
   * it opens the profile in a new tab instead. Keyboard and screen reader activations, and taps,
   * are left to the popover so they open the card, which has the "Ver perfil" link.
   */
  protected onClick(event: MouseEvent): void {
    if (!this.hoverEnabled() || !isMouseClick(event) || isOnLink(event)) return;
    event.stopPropagation();
    this.resetHover();
    this.open.set(false);
    if (event.ctrlKey || event.metaKey || event.shiftKey) this.openProfileInNewTab();
    else void this.router.navigate(this.profileCommands());
  }

  /** Middle click on the name opens the profile in a new tab, like it does on a link. */
  protected onAuxClick(event: MouseEvent): void {
    if (!this.hoverEnabled() || event.button !== 1 || isOnLink(event)) return;
    event.preventDefault();
    this.openProfileInNewTab();
  }

  private hoverEnabled(): boolean {
    return this.openOnHover() && globalThis.matchMedia?.('(hover: hover)').matches !== false;
  }

  private openProfileInNewTab(): void {
    const url = this.router.serializeUrl(this.router.createUrlTree(this.profileCommands()));
    globalThis.open(this.location.prepareExternalUrl(url), '_blank', 'noopener');
  }

  private scheduleHover(open: boolean, delay: number): void {
    this.clearHoverTimer();
    this.hoverTimer = setTimeout(() => {
      this.hoverTimer = null;
      if (open) {
        // Already open (keyboard, click): leave it as it is, the pointer does not own it.
        if (this.open()) return;
        this.openedByHover = true;
      } else {
        this.openedByHover = false;
      }
      this.open.set(open);
    }, delay);
  }

  /** Forgets any pending hover timer and that the pointer opened the card. */
  private resetHover(): void {
    this.clearHoverTimer();
    this.openedByHover = false;
  }

  private clearHoverTimer(): void {
    if (this.hoverTimer !== null) clearTimeout(this.hoverTimer);
    this.hoverTimer = null;
  }
}
