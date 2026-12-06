import { DOCUMENT } from '@angular/common';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import { A11yModule } from '@angular/cdk/a11y';

import { GenericButton, GenericCard, GenericIcon, GenericIconButton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { AvatarModularConfig } from '../../../harbor/data-access/avatar-config';
import type { NpcCharacter } from '../../domain/npc/npc-dialogue';
import type { Biome } from '../../domain/world-gen/world-types';
import { NpcPortraitComponent } from './npc-portrait.component';

/** One option the student can pick at the end of a frame. */
export interface NpcDialogueOption {
  id: string;
  label: string;
  /** Options the close button already covers (e.g. a generic "Chau"/"Bye") are hidden from the list. */
  hidden?: boolean;
}

/** One frame of the conversation. The options appear once the text has finished typing. */
export interface NpcDialogueFrame {
  text: string;
  code?: string;
  options: NpcDialogueOption[];
}

/** Milliseconds per character while typing the dialogue out. */
const TYPE_MS = 18;

/** Option id emitted when Enter continues the talk. */
const NEXT_OPTION = 'next';

let nextDialogueId = 0;

/**
 * NPC dialogue box in the 3D map.
 *
 * Appears as a modal card at the bottom of the screen, named after the speaker (`aria-labelledby`).
 * The text types out character by character; clicking the card or pressing Enter finishes the
 * line immediately. Once typed, options appear and Tab from the box focuses the first option (T-69.1).
 */
@Component({
  selector: 'app-npc-dialogue',
  imports: [
    A11yModule,
    GenericButton,
    GenericCard,
    GenericIcon,
    GenericIconButton,
    NpcPortraitComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(document:keydown.enter)': 'onEnter($event)', '(keydown.tab)': 'onTab($event)' },
  template: `
    <section
      #box
      class="npc-dialogue"
      role="dialog"
      aria-modal="true"
      tabindex="-1"
      cdkTrapFocus
      [attr.aria-labelledby]="titleId"
    >
      <app-npc-portrait
        class="npc-dialogue-portrait"
        [character]="character()"
        [avatarConfig]="avatarConfig()"
        [biome]="biome()"
        [fallbackEmoji]="avatar()"
      />
      <generic-card padding="md">
        <header class="npc-dialogue-head">
          <h2 class="npc-dialogue-name" [id]="titleId">
            {{ speaker() }}
          </h2>
          <button
            type="button"
            genericIconButton
            size="sm"
            class="npc-dialogue-close"
            [attr.aria-label]="'common.actions.close' | t"
            (click)="choose.emit('bye')"
          >
            <generic-icon name="close" [size]="14" />
          </button>
        </header>
        <div class="npc-dialogue-content">
          <div class="npc-dialogue-main">
            <!-- The text itself is the control that skips the typing, as before. -->
            <button
              type="button"
              class="npc-dialogue-body"
              [attr.aria-label]="frame().text"
              (click)="skipTyping()"
            >
              <p class="npc-dialogue-text" aria-live="polite">{{ shownText() }}</p>
            </button>
            @if (frame().code && typed()) {
              <pre class="npc-dialogue-code"><code>{{ frame().code }}</code></pre>
            }
          </div>
          @if (typed()) {
            <div class="npc-dialogue-options">
              @for (option of visibleOptions(); track option.id) {
                <generic-button variant="secondary" size="sm" (click)="pick(option.id)">
                  {{ option.label }}
                </generic-button>
              }
            </div>
          }
        </div>
      </generic-card>
    </section>
  `,
  styleUrl: './npc-dialogue.component.css',
})
export class NpcDialogueComponent {
  readonly speaker = input.required<string>();
  /** Character object being spoken to, for rendering its portrait. */
  readonly character = input<NpcCharacter | null>(null);
  /** Custom modular avatar configuration (e.g. for course professors). */
  readonly avatarConfig = input<AvatarModularConfig | null>(null);
  /** Biome of the active world (snow, meadow, pirate, etc.) */
  readonly biome = input<Biome | null>(null);
  /** Emoji next to the speaker's name (alien, astronaut, robot...). */
  readonly avatar = input('👽');
  readonly frame = input.required<NpcDialogueFrame>();
  /** Option picked by the student, or 'bye' when they close the box. */
  readonly choose = output<string>();

  protected readonly titleId = `npc-dialogue-title-${nextDialogueId++}`;

  private readonly box = viewChild.required<ElementRef<HTMLElement>>('box');
  private readonly document = inject(DOCUMENT);

  private readonly revealed = signal(0);
  protected readonly typed = computed(() => this.revealed() >= this.frame().text.length);
  protected readonly shownText = computed(() => this.frame().text.slice(0, this.revealed()));

  /** Options the close button already covers (a generic "Chau"/"Bye") are hidden from the list. */
  protected readonly visibleOptions = computed(() =>
    this.frame().options.filter(option => !option.hidden),
  );

  constructor() {
    // Take the focus on open and give it back on close (keyboard and screen reader users).
    const active = this.document.activeElement;
    const returnTo = active instanceof HTMLElement && active !== this.document.body ? active : null;
    afterNextRender(() => this.box().nativeElement.focus());
    inject(DestroyRef).onDestroy(() => {
      if (returnTo?.isConnected) returnTo.focus();
    });

    // Restart the typewriter on every new frame
    effect(onCleanup => {
      const length = this.frame().text.length;
      this.revealed.set(0);
      const timer = setInterval(() => {
        this.revealed.update(n => n + 1);
        if (this.revealed() >= length) clearInterval(timer);
      }, TYPE_MS);
      onCleanup(() => clearInterval(timer));
    });
  }

  protected skipTyping(): void {
    this.revealed.set(this.frame().text.length);
  }

  /**
   * Enter continues the talk: the first press shows the whole line, the next one picks "next",
   * or the only option when there is just one (like "Chau"): there is nothing to decide. With two
   * or more options and no "next" it does nothing, so a stray Enter never picks "go to the quiz".
   * On a link or a button Enter belongs to that control (an option or the close button), except
   * on the text itself, which is a button only to skip the typing. Held keys do not repeat, so
   * one press never skips a line the student has not read.
   */
  protected onEnter(event: Event): void {
    const e = event as KeyboardEvent;
    const target = e.target instanceof HTMLElement ? e.target : null;
    const onText = target?.classList.contains('npc-dialogue-body') ?? false;
    const onControl = target?.tagName === 'A' || target?.tagName === 'BUTTON';
    if (e.repeat || (onControl && !onText)) return;
    if (!this.typed()) {
      e.preventDefault();
      this.skipTyping();
      return;
    }
    // The whole frame, hidden options included: a line whose only choice is a hidden "Chau" still
    // has to close with Enter, and a hidden "Bye" must still count so Enter never picks "go".
    const options = this.frame().options;
    const id = options.some(option => option.id === NEXT_OPTION)
      ? NEXT_OPTION
      : options.length === 1
        ? options[0].id
        : null;
    if (id) {
      e.preventDefault();
      this.pick(id);
    }
  }

  /**
   * With the options on screen, Tab from the box or the text goes straight to the first option
   * instead of the close button; from there Tab, Shift+Tab and Enter work as usual (T-69.1).
   */
  protected onTab(event: Event): void {
    const e = event as KeyboardEvent;
    if (e.shiftKey || !this.typed()) return;
    const box = this.box().nativeElement;
    const from = e.target instanceof HTMLElement ? e.target : null;
    if (from !== box && !from?.classList.contains('npc-dialogue-body')) return;
    const first = box.querySelector<HTMLElement>('.npc-dialogue-options button');
    if (first) {
      e.preventDefault();
      first.focus();
    }
  }

  protected pick(id: string): void {
    this.box().nativeElement.focus();
    this.choose.emit(id);
  }
}
