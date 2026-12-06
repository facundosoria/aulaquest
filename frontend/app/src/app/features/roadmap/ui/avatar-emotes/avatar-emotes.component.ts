import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  ElementRef,
  inject,
  InjectionToken,
  input,
  output,
  signal,
} from '@angular/core';
import type { AnimationClip } from 'three';

import { GenericIconButton } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { loadAvatarDance } from '../../../harbor/data-access/avatar-dance-loader';
import {
  AVATAR_DANCES,
  isAvatarDanceId,
  type AvatarDanceId,
} from '../../../harbor/data-access/avatar-dances';

export type AvatarEmoteLoader = (id: AvatarDanceId) => Promise<AnimationClip>;

/** Lets tests swap the baked-clip loader. */
export const AVATAR_EMOTE_LOADER = new InjectionToken<AvatarEmoteLoader>('AVATAR_EMOTE_LOADER', {
  factory: (): AvatarEmoteLoader => loadAvatarDance,
});

export interface ScreenPoint {
  x: number;
  y: number;
}

/** Eight slices fit comfortably around the wheel; the rest of the catalog takes more pages. */
const SLICES_PER_PAGE = 8;
const HOLD_KEY = 'b';
/** A turn of the mouse wheel moves one page; a gesture fires many events. */
const SPIN_GAP_MS = 140;
/** Less than this between press and release is a click on the button, not a drag. */
const DRAG_THRESHOLD_PX = 8;

/** A right or middle mouse button; touch and pen have no such thing. */
function isSecondaryButton(event: PointerEvent): boolean {
  return event.pointerType === 'mouse' && event.button !== 0;
}
const BLOCKING_TARGETS =
  'input, textarea, select, [contenteditable]:not([contenteditable="false"])';
const OVERLAYS = '[role="dialog"], [aria-modal="true"]';

/** A small picture for each emote of the catalog; the name is always written beside it. */
const EMOTE_ICONS: Record<AvatarDanceId, string> = {
  'belgrano-pirata': '🏴‍☠️',
  'six-seven': '🤷',
  samba: '💃',
  thriller: '🧟',
  breakdance: '🤸',
  'thriller-3': '🧟‍♂️',
  'thriller-4': '👻',
  salsa: '🌶️',
  swing: '🎷',
  headspin: '🌀',
  'breakdance-ending': '🎬',
  'chapa-giratoria': '🥋',
  taunt: '😜',
  'pain-gesture': '😖',
  guitar: '🎸',
  strut: '😎',
  fishing: '🎣',
  shooting: '🎯',
  'goalkeeper-kick': '🧤',
  'soccer-header': '⚽',
  'hit-backwards': '💥',
  'flip-kick': '🦵',
};

/**
 * The emote wheel of the student's character inside the roadmap, in the style of a battle-royale
 * emote wheel: hold `B` and a wheel opens above the character's head; the direction of the mouse
 * from its centre picks a slice and releasing `B` on a slice plays that emote. Releasing at the
 * centre or pressing Escape cancels. The "Dances" button does the same by holding the pointer down
 * and dragging. A plain click or the keyboard opens a wheel that stays: a click on a slice plays
 * it, or arrows or the number keys pick and Enter plays. `Q`/`E` or the mouse wheel turn the pages.
 *
 * While it is open the island gets no keys and the character stands still (`holding`).
 */
@Component({
  selector: 'app-avatar-emotes',
  imports: [GenericIconButton, TPipe],
  templateUrl: './avatar-emotes.component.html',
  styleUrl: './avatar-emotes.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AvatarEmotesComponent {
  private readonly i18n = inject(I18nPort);
  private readonly loadClip = inject(AVATAR_EMOTE_LOADER);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** The island is busy with something else (shop, reading, a talk): the wheel keeps out. */
  readonly suspended = input(false);
  /** Where the top of the character is on the stage, read every frame while the wheel is open. */
  readonly anchor = input<() => ScreenPoint | null>(() => null);
  /** The wheel is open: the world must hold the character still. */
  readonly holding = output<boolean>();
  /** A loaded emote, ready to play. The world answers whether it could (false while walking). */
  readonly emote = output<AnimationClip>();

  protected readonly open = signal(false);
  protected readonly page = signal(0);
  protected readonly selected = signal<number | null>(null);
  protected readonly point = signal<ScreenPoint | null>(null);
  protected readonly failed = signal(false);
  protected readonly pages = Math.ceil(AVATAR_DANCES.length / SLICES_PER_PAGE);

  /** The wheel stays open until a pick or Escape (a click or the keyboard) instead of a release. */
  protected readonly sticky = signal(false);
  /** Opened by pressing the button: its release is the pointer's. */
  private pointerHold = false;
  /** Where the button was pressed, until the pointer really drags away from it. */
  private pressPoint: ScreenPoint | null = null;
  private request = 0;
  private lastSpin = 0;
  private frame = 0;

  protected readonly slots = computed(() => {
    this.i18n.lang();
    const start = this.page() * SLICES_PER_PAGE;
    const dances = AVATAR_DANCES.slice(start, start + SLICES_PER_PAGE);
    return dances.map((dance, index) => ({
      id: dance.id,
      icon: EMOTE_ICONS[dance.id],
      label: this.i18n.t(dance.nameKey),
      angle: (360 / dances.length) * index,
      selected: this.selected() === index,
    }));
  });

  protected readonly current = computed(() => {
    const index = this.selected();
    return index === null ? null : (this.slots()[index] ?? null);
  });

  constructor() {
    // Captured on the window: while the wheel is open nobody else on the island gets the keys,
    // the mouse wheel or the pointer.
    const keydown = (event: KeyboardEvent): void => this.onKeyDown(event);
    const keyup = (event: KeyboardEvent): void => this.onKeyUp(event);
    const move = (event: PointerEvent): void => this.onPointerMove(event);
    const press = (event: PointerEvent): void => this.onPointerDown(event);
    const up = (event: PointerEvent): void => this.onPointerUp(event);
    const wheel = (event: WheelEvent): void => this.onWheel(event);
    const blur = (): void => this.onBlur();
    window.addEventListener('keydown', keydown, true);
    window.addEventListener('keyup', keyup, true);
    window.addEventListener('pointerdown', press, true);
    window.addEventListener('pointermove', move, true);
    window.addEventListener('pointerup', up, true);
    window.addEventListener('pointercancel', blur, true);
    window.addEventListener('wheel', wheel, { capture: true, passive: false });
    window.addEventListener('blur', blur);
    inject(DestroyRef).onDestroy(() => {
      window.removeEventListener('keydown', keydown, true);
      window.removeEventListener('keyup', keyup, true);
      window.removeEventListener('pointerdown', press, true);
      window.removeEventListener('pointermove', move, true);
      window.removeEventListener('pointerup', up, true);
      window.removeEventListener('pointercancel', blur, true);
      window.removeEventListener('wheel', wheel, true);
      window.removeEventListener('blur', blur);
      this.stopFollowing();
    });
  }

  protected pressToggle(event: PointerEvent): void {
    if (this.open() || isSecondaryButton(event)) return;
    this.show(false);
    if (!this.open()) return;
    this.pointerHold = true;
    this.pressPoint = { x: event.clientX, y: event.clientY };
  }

  /** A click with no pointer (Enter or Space on the button) opens the wheel that stays. */
  protected clickToggle(event: MouseEvent): void {
    if (event.detail !== 0) return;
    if (this.open()) this.cancel();
    else this.show(true);
  }

  private show(sticky: boolean): void {
    if (this.open() || this.suspended() || document.querySelector(OVERLAYS)) return;
    this.sticky.set(sticky);
    this.failed.set(false);
    this.selected.set(null);
    this.open.set(true);
    this.holding.emit(true);
    this.follow();
  }

  private cancel(): void {
    this.hide();
  }

  /** Plays what is under the pointer, if anything, and closes the wheel. */
  private release(): void {
    const picked = this.current();
    this.hide();
    if (picked) void this.play(picked.id);
  }

  private hide(): void {
    if (!this.open()) return;
    this.open.set(false);
    this.sticky.set(false);
    this.pointerHold = false;
    this.pressPoint = null;
    this.selected.set(null);
    this.stopFollowing();
    this.holding.emit(false);
  }

  private async play(id: string): Promise<void> {
    if (!isAvatarDanceId(id)) return;
    const request = ++this.request;
    try {
      const clip = await this.loadClip(id);
      if (request === this.request) this.emote.emit(clip);
    } catch {
      if (request === this.request) this.failed.set(true);
    }
  }

  /** Warms the clip of the slice under the pointer so releasing plays it at once. */
  private select(index: number | null): void {
    if (index === this.selected()) return;
    this.selected.set(index);
    const id = this.slots()[index ?? -1]?.id;
    if (id) void this.loadClip(id).catch(() => undefined);
  }

  private turn(direction: -1 | 1): void {
    this.page.update(page => (page + direction + this.pages) % this.pages);
    this.selected.set(null);
  }

  private follow(): void {
    const tick = (): void => {
      this.point.set(this.anchor()() ?? this.centre());
      this.frame = requestAnimationFrame(tick);
    };
    this.point.set(this.anchor()() ?? this.centre());
    this.frame = requestAnimationFrame(tick);
  }

  private stopFollowing(): void {
    cancelAnimationFrame(this.frame);
  }

  private centre(): ScreenPoint {
    const box = this.host.nativeElement.getBoundingClientRect();
    return { x: box.width / 2, y: box.height / 2 };
  }

  private onKeyDown(event: KeyboardEvent): void {
    if (event.ctrlKey || event.metaKey || event.altKey) return;
    if (event.target instanceof Element && event.target.closest(BLOCKING_TARGETS)) return;
    if (!this.open()) {
      if (event.key.toLowerCase() === HOLD_KEY && !event.repeat && !event.shiftKey) {
        if (this.suspended() || document.querySelector(OVERLAYS)) return;
        event.preventDefault();
        this.show(false);
      }
      return;
    }
    // From here the wheel has every key.
    event.stopPropagation();
    if (this.suspended() || document.querySelector(OVERLAYS)) {
      this.cancel();
      return;
    }
    const key = event.key.toLowerCase();
    const digit = /^(?:Digit|Numpad)([1-8])$/.exec(event.code);
    if (event.key === 'Escape') {
      event.preventDefault();
      this.cancel();
    } else if (this.sticky() && (event.key === 'Enter' || (key === HOLD_KEY && !event.repeat))) {
      event.preventDefault();
      this.release();
    } else if (digit) {
      event.preventDefault();
      if (Number(digit[1]) <= this.slots().length) this.select(Number(digit[1]) - 1);
    } else if (event.key === 'ArrowRight' || event.key === 'ArrowLeft') {
      event.preventDefault();
      const count = this.slots().length;
      const step = event.key === 'ArrowRight' ? 1 : -1;
      const from = this.selected();
      this.select(from === null ? (step > 0 ? 0 : count - 1) : (from + step + count) % count);
    } else if (key === 'q' || event.key === 'PageUp') {
      event.preventDefault();
      this.turn(-1);
    } else if (key === 'e' || event.key === 'PageDown') {
      event.preventDefault();
      this.turn(1);
    }
  }

  private onKeyUp(event: KeyboardEvent): void {
    if (!this.open()) return;
    event.stopPropagation();
    if (event.key.toLowerCase() === HOLD_KEY && !this.sticky() && !this.pointerHold) this.release();
  }

  /** While the wheel stays open, a press belongs to it and never reaches the island. */
  private onPointerDown(event: PointerEvent): void {
    if (!this.open() || !this.sticky()) return;
    if (this.blockedByOverlay()) {
      // The island got busy or a dialog opened: this press is theirs.
      this.cancel();
      return;
    }
    event.preventDefault();
    event.stopPropagation();
  }

  private blockedByOverlay(): boolean {
    return this.suspended() || document.querySelector(OVERLAYS) !== null;
  }

  private isInsideWheel(event: PointerEvent): boolean {
    const wheel = this.host.nativeElement.querySelector<HTMLElement>('.wheel');
    if (!wheel) return false;
    const box = wheel.getBoundingClientRect();
    const radius = box.width / 2;
    return (
      Math.hypot(event.clientX - (box.left + radius), event.clientY - (box.top + radius)) <= radius
    );
  }

  private onPointerMove(event: PointerEvent): void {
    if (!this.open()) return;
    if (this.pressPoint) {
      // A hand never clicks perfectly still: only a real drag picks from the wheel.
      const moved = Math.hypot(
        event.clientX - this.pressPoint.x,
        event.clientY - this.pressPoint.y,
      );
      if (moved < DRAG_THRESHOLD_PX) return;
      this.pressPoint = null;
    }
    const hub = this.host.nativeElement.querySelector<HTMLElement>('.wheel-hub');
    const count = this.slots().length;
    if (!hub || !count) return;
    const box = hub.getBoundingClientRect();
    const dx = event.clientX - (box.left + box.width / 2);
    const dy = event.clientY - (box.top + box.height / 2);
    // The small disc in the middle is "none".
    if (Math.hypot(dx, dy) <= box.width / 2) {
      this.select(null);
      return;
    }
    // Clockwise from the top, with the first slice centred on it.
    const slice = 360 / count;
    const degrees = (((Math.atan2(dx, -dy) * 180) / Math.PI + slice / 2) % 360) + 360;
    this.select(Math.floor((degrees % 360) / slice));
  }

  private onPointerUp(event: PointerEvent): void {
    if (!this.open()) return;
    if (this.pointerHold) {
      if (this.pressPoint) {
        // A plain click on the button: the wheel stays so the dance can be picked with the mouse.
        this.pressPoint = null;
        this.pointerHold = false;
        this.sticky.set(true);
      } else {
        this.release();
      }
      return;
    }
    if (!this.sticky()) return;
    if (this.blockedByOverlay()) {
      this.cancel();
      return;
    }
    event.preventDefault();
    event.stopPropagation();
    // Only a primary click inside the wheel picks; anything else just closes it.
    if (isSecondaryButton(event) || !this.isInsideWheel(event)) {
      this.cancel();
      return;
    }
    // Read again here: a touch has no pointer moving before it lifts.
    this.onPointerMove(event);
    this.release();
  }

  private onBlur(): void {
    if (this.open() && !this.sticky()) this.cancel();
  }

  private onWheel(event: WheelEvent): void {
    if (!this.open()) return;
    event.preventDefault();
    event.stopPropagation();
    if (!event.deltaY || event.timeStamp - this.lastSpin < SPIN_GAP_MS) return;
    this.lastSpin = event.timeStamp;
    this.turn(event.deltaY > 0 ? 1 : -1);
  }
}
