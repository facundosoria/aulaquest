import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import {
  GenericDisclosure,
  GenericItemIcon,
  GenericOptionCard,
  GenericOptionCards,
  ItemKind,
  Tone,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';

/** One radio card of the type step: a base template, or the type of the offer being edited. */
export interface TemplateCard {
  readonly id: string;
  readonly name: string;
  readonly blurb: string;
  readonly typeLabel: string;
  readonly tone: Tone;
  readonly kind: ItemKind;
  /** Sprite tier of the art: it grows with how strong the template's defaults are. */
  readonly tier: number;
  /** The template cannot be picked, with the reason shown under it. */
  readonly unavailableReason?: string;
}

/** Card colour of each tone, as the kit's option card expects it. */
const TONE_COLOR: Partial<Record<Tone, string>> = {
  primary: 'var(--accent-primary-fill)',
  secondary: 'var(--accent-secondary-fill)',
  gold: 'var(--accent-gold-fill)',
  danger: 'var(--accent-danger-fill)',
};

/**
 * Radio cards to pick what an offer sells (the editor's first step).
 * Presentational: shows the cards with the kit's option cards and emits the
 * picked id. A native radio per card keeps one tab stop and arrow-key
 * navigation; `disabled` locks them all (an offer cannot change its type
 * once published).
 */
@Component({
  selector: 'app-template-picker',
  standalone: true,
  imports: [NgTemplateOutlet, GenericDisclosure, GenericItemIcon, GenericOptionCards, TPipe],
  template: `
    @if (compact() && selectedCard(); as card) {
      <!-- A side panel has no room for a list of types: the chosen one is a row, and the whole list
           opens from it, however many types there are. -->
      <generic-disclosure
        flush
        density="compact"
        [title]="card.name"
        [summary]="card.typeLabel"
        [(open)]="listOpen"
      >
        <generic-item-icon disclosureLead [kind]="card.kind" [tier]="card.tier" [size]="28" />
        @if (!disabled()) {
          <span disclosureActions class="change">{{ 'marketplace.offerForm.changeType' | t }}</span>
        }
        <ng-container [ngTemplateOutlet]="list" />
      </generic-disclosure>
    } @else {
      <ng-container [ngTemplateOutlet]="list" />
    }

    <ng-template #list>
      <generic-option-cards
        name="offer-base-template"
        [label]="'marketplace.misc.templatePicker.aria' | t"
        [density]="compact() ? 'compact' : 'comfortable'"
        [infoLabel]="compact() ? ('marketplace.offerForm.typeInfo' | t) : ''"
        [options]="options()"
        [value]="selectedId() || undefined"
        (valueChange)="pick($event)"
      />
    </ng-template>
  `,
  styles: `
    :host {
      display: block;
    }

    .change {
      color: var(--accent-primary-text, var(--accent-primary));
      font-size: var(--fs-small);
      font-weight: 600;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TemplatePickerComponent {
  readonly cards = input<TemplateCard[]>([]);
  /** Id of the picked card, or an empty string when none is picked yet. */
  readonly selectedId = input('');
  readonly disabled = input(false);
  /** Drops the long blurb of each card: the picker takes the room of a row, for a side panel. */
  readonly compact = input(false);
  readonly templateSelect = output<string>();

  protected readonly options = computed((): GenericOptionCard[] =>
    this.cards().map(card => ({
      value: card.id,
      title: card.name,
      description: card.blurb,
      item: card.kind,
      itemTier: card.tier,
      tag: card.typeLabel,
      tagTone: card.tone,
      color: TONE_COLOR[card.tone] ?? TONE_COLOR.primary,
      disabled: this.disabled() || !!card.unavailableReason,
      disabledReason: card.unavailableReason,
    })),
  );

  /** The card that is chosen now, if any. */
  protected readonly selectedCard = computed(() =>
    this.cards().find(card => card.id === this.selectedId()),
  );

  /** The list of types is open: closed once a type is chosen, open while there is none. */
  protected readonly listOpen = linkedSignal(() => !this.selectedCard());

  protected pick(id: string | undefined): void {
    if (id) {
      this.templateSelect.emit(id);
      this.listOpen.set(false);
    }
  }
}
