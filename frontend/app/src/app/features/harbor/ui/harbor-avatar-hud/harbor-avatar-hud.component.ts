import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  model,
  output,
  signal,
} from '@angular/core';

import { GenericButton, GenericTextarea } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import type { AvatarModularConfig } from '../../data-access/avatar-config';
import {
  SELECTABLE_AVATAR_DANCES,
  isSelectableAvatarDanceId,
  type AvatarDanceId,
} from '../../data-access/avatar-dances';
import {
  ARCHETYPE_OPTIONS,
  BACKPACK_COLORS,
  BACK_OPTIONS,
  BEARD_OPTIONS,
  HAIR_COLORS,
  HAIR_OPTIONS,
  HAND_LEFT_OPTIONS,
  HAND_RIGHT_OPTIONS,
  HEAD_ITEM_OPTIONS,
  HEAD_OPTIONS,
  PANTS_OPTIONS,
  PET_OPTIONS,
  SHOES_COLORS,
  SHOES_OPTIONS,
  TORSO_OPTIONS,
  canonicalShoesStyle,
  type AvatarOption,
  type ColorSwatch,
} from '../../data-access/avatar-options';
import type { HudCategory } from '../../data-access/harbor-3d.service';
import { HudCategoryRailComponent } from '../hud-category-rail/hud-category-rail.component';
import { HudOptionCarouselComponent } from '../hud-option-carousel/hud-option-carousel.component';
import { HudTrayHeadComponent } from '../hud-tray-head/hud-tray-head.component';

/** Editor section; admits 3D camera categories plus teacher 'dialogue'. */
type EditorCategory = Exclude<HudCategory, 'general'> | 'dialogue';

interface CategoryDef {
  id: EditorCategory;
  labelKey: string;
  hintKey: string;
}

const CATEGORIES: CategoryDef[] = [
  {
    id: 'head',
    labelKey: 'courses.harbor.hud.category.head',
    hintKey: 'courses.harbor.hud.categoryHint.head',
  },
  {
    id: 'body',
    labelKey: 'courses.harbor.hud.category.body',
    hintKey: 'courses.harbor.hud.categoryHint.body',
  },
  {
    id: 'back',
    labelKey: 'courses.harbor.hud.category.back',
    hintKey: 'courses.harbor.hud.categoryHint.back',
  },
  {
    id: 'hands',
    labelKey: 'courses.harbor.hud.category.hands',
    hintKey: 'courses.harbor.hud.categoryHint.hands',
  },
  {
    id: 'pet',
    labelKey: 'courses.harbor.hud.category.pet',
    hintKey: 'courses.harbor.hud.categoryHint.pet',
  },
  {
    id: 'dances',
    labelKey: 'courses.harbor.dances.title',
    hintKey: 'courses.harbor.dances.equippedHint',
  },
];

interface SubtabDef {
  key: keyof AvatarModularConfig;
  labelKey: string;
}

const HUD_SUBTABS: Record<Exclude<EditorCategory, 'dialogue'>, SubtabDef[]> = {
  dances: [{ key: 'danceId', labelKey: 'courses.harbor.dances.myDances' }],
  head: [
    { key: 'headStyle', labelKey: 'courses.harbor.hud.subtab.headStyle' },
    { key: 'hairStyle', labelKey: 'courses.harbor.hud.subtab.hairStyle' },
    { key: 'beardStyle', labelKey: 'courses.harbor.hud.subtab.beardStyle' },
    { key: 'headItem', labelKey: 'courses.harbor.hud.subtab.headItem' },
  ],
  body: [
    { key: 'characterClass', labelKey: 'courses.harbor.hud.subtab.characterClass' },
    { key: 'topStyle', labelKey: 'courses.harbor.hud.subtab.topStyle' },
    { key: 'pantsStyle', labelKey: 'courses.harbor.hud.subtab.pantsStyle' },
    { key: 'shoesStyle', labelKey: 'courses.harbor.hud.subtab.shoesStyle' },
  ],
  back: [{ key: 'backItem', labelKey: 'courses.harbor.hud.subtab.backItem' }],
  hands: [
    { key: 'rightHandItem', labelKey: 'courses.harbor.hud.subtab.rightHandItem' },
    { key: 'leftHandItem', labelKey: 'courses.harbor.hud.subtab.leftHandItem' },
  ],
  pet: [{ key: 'pet', labelKey: 'courses.harbor.hud.subtab.pet' }],
};

/**
 * Applies an archetype by propagating the class to head, torso, pants, shoes,
 * default hair and beard per class — but keeps accessories, pet, hands and
 * colors (including the face mask).
 */
export function applyArchetype(config: AvatarModularConfig, klass: string): AvatarModularConfig {
  const next: AvatarModularConfig = {
    ...config,
    characterClass: klass,
    headStyle: klass,
    hairStyle: 'default',
    topStyle: klass,
    pantsStyle: klass,
    shoesStyle: klass,
  };
  if (next.beardStyle !== 'mask') {
    next.beardStyle = klass === 'Barbarian' ? 'long' : klass === 'Ranger' ? 'short' : 'none';
  }
  return next;
}

/** Applies a head swap: hair back to default + beard per head. */
export function applyHead(config: AvatarModularConfig, head: string): AvatarModularConfig {
  const next: AvatarModularConfig = { ...config, headStyle: head, hairStyle: 'default' };
  if (head === 'Barbarian') next.beardStyle = 'long';
  else if (head === 'Ranger') next.beardStyle = 'short';
  return next;
}

interface SwatchDef {
  hex: string;
  key: string;
  val: string;
}

interface PaletteDef {
  customColor?: boolean;
  prop: keyof AvatarModularConfig;
  current: string;
  swatches: SwatchDef[];
}

const toSwatches = (colors: ColorSwatch[]): SwatchDef[] =>
  colors.map(color => ({ hex: color.hex, key: color.key, val: color.hex }));

/**
 * Avatar editor HUD over the harbor dock: category rail, subtab chips, color
 * swatches and an option carousel. Presentational: every change is emitted
 * through `configChange`; the page persists it and previews it in 3D.
 */
export const MAX_DIALOGUE_LENGTH = 200;

@Component({
  selector: 'app-harbor-avatar-hud',
  host: { '[class.embedded]': 'embedded()' },
  standalone: true,
  imports: [
    GenericButton,
    GenericTextarea,
    HudCategoryRailComponent,
    HudOptionCarouselComponent,
    HudTrayHeadComponent,
    TPipe,
  ],
  template: `
    @if (!embedded()) {
      <header class="hud-top-bar">
        <div class="hud-title">
          <div class="hud-title-text">
            <span class="hud-title-category">
              {{ 'courses.harbor.hud.title' | t }} · {{ categoryKey(currentCat()) | t }}
            </span>
            <span class="hud-subtitle">{{ 'courses.harbor.hud.liveView' | t }}</span>
          </div>
        </div>
        <!-- Each choice is saved as it is made, so there is nothing to discard: one way out. -->
        <div class="hud-top-actions">
          <generic-button
            class="hud-ready"
            data-world-sound="save"
            variant="gold"
            size="sm"
            [ariaLabel]="'courses.harbor.hud.readyAria' | t"
            [attr.title]="'courses.harbor.hud.readyAria' | t"
            (click)="ready.emit()"
          >
            <span>{{ 'courses.harbor.hud.ready' | t }}</span>
          </generic-button>
        </div>
      </header>
    }

    @if (embedded()) {
      <div class="hud-editor-preview"><ng-content select="[avatarPreview]" /></div>
    }

    <div class="hud-editor-options" [class.embedded]="embedded()">
      <app-hud-category-rail
        [inline]="embedded()"
        [categories]="categories()"
        [current]="currentCat()"
        [ariaLabel]="'courses.harbor.hud.sectionsAria' | t"
        (selected)="selectCategory($event)"
      />
      <section class="hud-tray" [class.is-dialogue]="currentCat() === 'dialogue'">
        @if (currentCat() === 'dialogue') {
          <div class="hud-dialogue-panel">
            <header class="hud-dialogue-header">
              <h3 class="hud-dialogue-title">{{ 'courses.harbor.hud.dialogueTitle' | t }}</h3>
              <p class="hud-dialogue-subtitle">{{ 'courses.harbor.hud.dialogueSubtitle' | t }}</p>
            </header>
            <div class="hud-dialogue-list">
              @for (idx of DIALOGUE_INDICES; track idx) {
                <div class="hud-dialogue-field">
                  <div class="hud-dialogue-field-header">
                    <label [for]="'prof-dialogue-' + idx" class="hud-dialogue-label">
                      {{ dialogueLabelKey(idx) | t }}
                    </label>
                    <span class="hud-dialogue-counter">
                      {{ (dialogues()[idx] ?? '').length }}/{{ MAX_DIALOGUE_LENGTH }}
                    </span>
                  </div>
                  <generic-textarea
                    [id]="'prof-dialogue-' + idx"
                    class="hud-dialogue-input"
                    [rows]="2"
                    [maxLength]="MAX_DIALOGUE_LENGTH"
                    [placeholder]="'courses.harbor.hud.dialoguePlaceholder' | t"
                    [value]="dialogues()[idx] ?? ''"
                    (valueChange)="onDialogueChange(idx, $event)"
                  />
                </div>
              }
            </div>
          </div>
        } @else {
          <app-hud-tray-head
            [compact]="embedded()"
            [subtabs]="currentSubtabs()"
            [current]="currentSubtab()"
            [groupLabel]="categoryKey(currentCat()) | t"
            [palette]="activeColorPalette()"
            (subtabSelected)="selectSubtab($event)"
            (colorPicked)="setColor($event.prop, $event.val)"
          />
          <app-hud-option-carousel
            [compact]="embedded()"
            [options]="currentOptions()"
            [selectedValue]="selectedOption()"
            [announcement]="announcementKey()"
            (optionHovered)="onOptionHovered($event)"
            (optionSelected)="selectOption($event)"
          />
          @if (currentCat() === 'dances') {
            <div class="hud-dance-actions">
              <p role="status">
                {{
                  (danceState() === 'error'
                    ? 'courses.harbor.dances.loadError'
                    : danceReducedMotion()
                      ? 'courses.harbor.dances.reducedMotion'
                      : danceState() === 'loading'
                        ? 'courses.harbor.dances.loading'
                        : 'courses.harbor.dances.equippedHint'
                  ) | t
                }}
              </p>
              <generic-button
                variant="secondary"
                size="sm"
                [disabled]="danceReducedMotion()"
                (click)="
                  danceRequested.emit(
                    danceState() === 'playing' || danceState() === 'loading'
                      ? null
                      : config().danceId
                  )
                "
              >
                {{
                  (danceState() === 'playing' || danceState() === 'loading'
                    ? 'courses.harbor.dances.stop'
                    : 'courses.harbor.dances.preview'
                  ) | t
                }}
              </generic-button>
            </div>
          }
        }
      </section>
    </div>

    @if (embedded()) {
      <div class="hud-editor-actions"><ng-content select="[avatarActions]" /></div>
    }
  `,
  styles: `
    /* The menu reuses every harbor option, but keeps controls in normal document flow. */
    :host(.embedded) {
      position: relative;
      inset: auto;
      z-index: auto;
      display: grid;
      /* The avatar and catalogue stay side by side like a game wardrobe screen. */
      grid-template-columns: minmax(0, 0.85fr) minmax(0, 1.15fr);
      grid-template-rows: auto minmax(0, 1fr) auto;
      gap: var(--space-2);
      pointer-events: auto;
      min-width: 0;
      min-height: 0;
      height: 100%;
    }
    :host(.embedded) .hud-editor-preview {
      grid-area: 2 / 1;
      min-width: 0;
      min-height: 0;
      overflow: hidden;
    }
    .hud-editor-options:not(.embedded) {
      display: contents;
    }
    :host(.embedded) .hud-editor-options {
      display: contents;
    }
    :host(.embedded) app-hud-category-rail {
      grid-area: 1 / 1 / 2 / -1;
    }
    :host(.embedded) .hud-tray {
      grid-area: 2 / 2;
      position: static;
      width: 100%;
      max-width: none;
      height: 100%;
      transform: none;
      padding: var(--space-2);
      box-sizing: border-box;
      min-width: 0;
      min-height: 0;
      gap: var(--space-1);
      border-radius: var(--radius-card);
      background: var(--bg-surface-alt);
      border-color: var(--border-subtle);
      box-shadow: none;
      backdrop-filter: none;
      overflow: hidden;
    }
    :host(.embedded) app-hud-option-carousel {
      flex: 1 1 0;
      min-height: 0;
      overflow: hidden;
    }
    :host(.embedded) .hud-editor-actions {
      grid-area: 3 / 1 / 4 / -1;
      min-width: 0;
    }
    @media (width <= 480px) {
      :host(.embedded) {
        grid-template-columns: minmax(0, 1fr);
        grid-template-rows: auto minmax(9rem, 0.7fr) minmax(12rem, 1.3fr) auto;
      }
      :host(.embedded) .hud-editor-preview {
        grid-area: 2 / 1;
      }
      :host(.embedded) .hud-tray {
        grid-area: 3 / 1;
      }
      :host(.embedded) .hud-editor-actions {
        grid-area: 4 / 1;
      }
    }
    :host {
      /* ui-kit#11 / ui-review: solid dark in-game HUD palette so labels remain legible over day/afternoon sky and sails */
      --hud-glass: #0a0f1d;
      --hud-glass-alt: #0f172a;
      --hud-glass-card: #1e293b;
      --hud-glass-hover: #334155;
      --hud-glass-hover-alt: #475569;
      --hud-chip-bg: #1e293b;
      --hud-border: rgba(255, 255, 255, 0.18);
      --hud-border-subtle: rgba(255, 255, 255, 0.14);
      --hud-border-swatch: rgba(255, 255, 255, 0.35);
      --hud-border-hover: rgba(56, 189, 248, 0.45);
      --hud-accent: #fbbf24;
      --hud-accent-light: #fde68a;
      --hud-accent-glow: rgba(251, 191, 36, 0.35);
      --hud-accent-bg: #3b280c;
      --hud-selected-chip-glow: rgba(251, 191, 36, 0.25);
      --hud-accent-border: rgba(251, 191, 36, 0.4);
      --hud-text-secondary: #e2e8f0;
      --hud-text-muted: #cbd5e1;
      --hud-text-bright: #f8fafc;
      --hud-shadow: 0 8px 24px rgba(0, 0, 0, 0.3);
      --hud-shadow-sm: 0 6px 18px rgba(0, 0, 0, 0.25);
      --hud-shadow-lg: 0 16px 40px rgba(0, 0, 0, 0.45);
      --hud-shadow-swatch: 0 2px 6px rgba(0, 0, 0, 0.3);
      --hud-shadow-card-hover: 0 6px 14px rgba(0, 0, 0, 0.3);
      --hud-active-tab-gradient: linear-gradient(135deg, #1e293b 0%, #0f172a 100%);
      --hud-selected-card-gradient: linear-gradient(180deg, #3b280c 0%, #0f172a 100%);
      --hud-scrollbar-track: rgba(255, 255, 255, 0.04);
      --hud-scrollbar-thumb: rgba(251, 191, 36, 0.3);
      /* Pin kit text and surface tokens to the dark HUD palette so inner buttons and labels keep light ink in light theme too. */
      --bg-surface: var(--hud-glass-alt);
      --bg-surface-alt: var(--hud-glass-card);
      --text-primary: var(--hud-text-bright);
      --text-muted: var(--hud-text-muted);
      --border-control: var(--hud-border-swatch);
      --border-highlight: var(--hud-accent);
      --tpi-text: var(--hud-text-bright);
      --tpi-text-secondary: var(--hud-text-secondary);

      position: absolute;
      inset: 0;
      z-index: 30;
      pointer-events: none;
      font-family: var(--font-body, var(--tpi-font-family));
      color: var(--hud-text-bright);
    }
    .hud-top-bar,
    .hud-tray {
      pointer-events: auto;
    }
    .hud-top-bar {
      position: absolute;
      top: 1rem;
      left: 1.25rem;
      right: 1.25rem;
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 0.75rem;
      z-index: 10;
    }
    .hud-dance-actions {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-3);
    }
    .hud-dance-actions p {
      margin: 0;
      color: var(--tpi-text-secondary);
      font-size: var(--fs-small);
    }
    .hud-title {
      display: inline-flex;
      align-items: center;
      gap: 0.75rem;
      padding: 0.5rem 1rem;
      background: var(--hud-glass-alt);
      border: 1px solid var(--hud-accent-glow);
      border-radius: 14px;
      box-shadow: var(--hud-shadow);
    }
    .hud-title-text {
      display: flex;
      flex-direction: column;
    }
    .hud-title-category {
      font-family: var(--font-arcade, var(--tpi-font-family));
      font-size: var(--fs-small);
      font-weight: 800;
      letter-spacing: 0.08em;
      color: var(--hud-accent-light);
      text-transform: uppercase;
    }
    .hud-subtitle {
      font-size: var(--fs-micro);
      color: var(--hud-text-muted);
    }
    .hud-top-actions {
      display: flex;
      align-items: center;
      gap: 0.65rem;
    }
    /* Keep a solid dark backing behind the Ready button in sober mode, where .tpi-btn-gold is transparent. */
    .hud-ready {
      background: var(--hud-glass-alt);
      border-radius: var(--radius-control);
      box-shadow: var(--hud-shadow-sm);
    }
    .hud-tray {
      position: absolute;
      bottom: 1rem;
      left: 50%;
      transform: translateX(-50%);
      width: calc(100% - 3rem);
      max-width: 840px;
      margin: 0;
      box-sizing: border-box;
      background: var(--hud-glass);
      border: 1px solid var(--hud-border);
      border-radius: 18px;
      padding: 0.75rem 1rem 0.85rem;
      box-shadow: var(--hud-shadow-lg);
      display: flex;
      flex-direction: column;
      gap: 0.65rem;
      z-index: 10;
    }
    @media (max-width: 768px) {
      .hud-tray {
        width: calc(100% - 1rem);
        bottom: 0.5rem;
        padding: 0.5rem;
      }
    }
    .hud-dialogue-panel {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
      height: 100%;
      min-height: 0;
      overflow-y: auto;
      padding-right: 0.25rem;
    }
    .hud-dialogue-header {
      display: flex;
      flex-direction: column;
      gap: 0.25rem;
    }
    .hud-dialogue-title {
      font-size: 0.95rem;
      font-weight: 600;
      color: var(--hud-text-bright);
      margin: 0;
    }
    .hud-dialogue-subtitle {
      font-size: var(--fs-micro);
      color: var(--hud-text-muted);
      margin: 0;
    }
    .hud-dialogue-list {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
    }
    .hud-dialogue-field {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
    }
    .hud-dialogue-field-header {
      display: flex;
      justify-content: space-between;
      align-items: center;
    }
    .hud-dialogue-label {
      font-size: var(--fs-small);
      font-weight: 500;
      color: var(--hud-text-secondary);
    }
    .hud-dialogue-counter {
      font-size: var(--fs-micro);
      color: var(--hud-text-muted);
    }
    .hud-dialogue-input {
      display: block;
      width: 100%;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HarborAvatarHudComponent {
  protected readonly MAX_DIALOGUE_LENGTH = MAX_DIALOGUE_LENGTH;
  protected readonly DIALOGUE_INDICES = [0, 1, 2] as const;

  /** Inline mode shares the complete editor without the harbor's floating header and close action. */
  readonly embedded = input(false);
  readonly config = input.required<AvatarModularConfig>();
  readonly showDialogues = input(false);
  readonly dialogues = model<string[]>([]);
  readonly danceState = input<'idle' | 'loading' | 'playing' | 'error'>('idle');
  readonly danceReducedMotion = input(false);
  /** The Emotes tab, only where the host plays the preview (`danceRequested`, `danceState`). */
  readonly showDances = input(false);

  readonly configChange = output<AvatarModularConfig>();
  readonly ready = output<void>();
  readonly categoryFocus = output<HudCategory>();
  readonly subtabFocus = output<keyof AvatarModularConfig>();
  readonly itemHover = output<{ subtab: keyof AvatarModularConfig; value: string }>();
  readonly danceRequested = output<AvatarDanceId | null>();

  constructor() {
    afterNextRender((): void => {
      const cat = this.currentCat();
      if (cat !== 'dialogue') {
        this.categoryFocus.emit(cat);
      }
      this.subtabFocus.emit(this.currentSubtab());
    });
  }

  protected readonly categories = computed<CategoryDef[]>(() => {
    let list = this.showDances()
      ? [...CATEGORIES]
      : CATEGORIES.filter(category => category.id !== 'dances');
    if (this.showDialogues()) {
      list = [
        ...list,
        {
          id: 'dialogue',
          labelKey: 'courses.harbor.hud.category.dialogue',
          hintKey: 'courses.harbor.hud.categoryHint.dialogue',
        },
      ];
    }
    return list;
  });
  protected readonly currentCat = signal<EditorCategory>('head');
  protected readonly currentSubtab = signal<keyof AvatarModularConfig>('headStyle');
  protected readonly announcementKey = signal<string | null>(null);

  protected readonly currentSubtabs = computed(() =>
    this.currentCat() === 'dialogue'
      ? []
      : (HUD_SUBTABS[this.currentCat() as Exclude<EditorCategory, 'dialogue'>] ?? []),
  );

  protected readonly currentOptions = computed<AvatarOption[]>(() => {
    switch (this.currentSubtab()) {
      case 'danceId':
        return SELECTABLE_AVATAR_DANCES.map(dance => ({ value: dance.id, key: dance.nameKey }));
      case 'headStyle':
        return HEAD_OPTIONS;
      case 'hairStyle':
        return HAIR_OPTIONS;
      case 'beardStyle':
        return BEARD_OPTIONS;
      case 'headItem':
        return HEAD_ITEM_OPTIONS;
      case 'characterClass':
        return ARCHETYPE_OPTIONS;
      case 'topStyle':
        return TORSO_OPTIONS;
      case 'pantsStyle':
        return PANTS_OPTIONS;
      case 'shoesStyle':
        return SHOES_OPTIONS;
      case 'backItem':
        return BACK_OPTIONS;
      case 'rightHandItem':
        return HAND_RIGHT_OPTIONS;
      case 'leftHandItem':
        return HAND_LEFT_OPTIONS;
      case 'pet':
        return PET_OPTIONS;
      default:
        return [];
    }
  });

  /* ui-review: domain 3D avatar customization color swatches (in-game character data, not UI theme tokens) */
  protected readonly activeColorPalette = computed<PaletteDef | null>(() => {
    const sub = this.currentSubtab();
    const cfg = this.config();

    if (sub === 'hairStyle') {
      return {
        prop: 'hairColor',
        current: cfg.hairColor || '#ffffff',
        swatches: toSwatches(HAIR_COLORS),
      };
    }
    if (sub === 'beardStyle') {
      return {
        prop: 'beardColor',
        current: cfg.beardColor || '#ffffff',
        swatches: toSwatches(HAIR_COLORS),
      };
    }
    if (sub === 'shoesStyle') {
      return {
        prop: 'shoesColor',
        current: cfg.shoesColor || '#ffffff',
        swatches: toSwatches(SHOES_COLORS),
      };
    }
    if (sub === 'backItem' && cfg.backItem === 'backpack') {
      return {
        prop: 'backpackColor',
        current: cfg.backpackColor || '#2563eb',
        swatches: toSwatches(BACKPACK_COLORS),
      };
    }
    if (sub === 'backItem' && cfg.backItem === 'guitar') {
      return {
        // Guitar A/B choose baked model textures, not a recolorable material.
        customColor: false,
        prop: 'guitarColor',
        current: cfg.guitarColor || 'A',
        swatches: [
          { hex: '#ec4899', key: 'courses.harbor.hud.guitar.variantA', val: 'A' },
          { hex: '#2563eb', key: 'courses.harbor.hud.guitar.variantB', val: 'B' },
        ],
      };
    }
    return null;
  });

  protected categoryKey(cat: EditorCategory): string {
    return this.categories().find(entry => entry.id === cat)?.labelKey ?? CATEGORIES[0].labelKey;
  }

  protected selectCategory(catId: string): void {
    const cat = this.categories().find(entry => entry.id === catId) ?? this.categories()[0];
    this.currentCat.set(cat.id);
    if (cat.id !== 'dialogue') {
      const firstSub = HUD_SUBTABS[cat.id]?.[0]?.key ?? 'headStyle';
      this.currentSubtab.set(firstSub);
      this.categoryFocus.emit(cat.id);
      this.subtabFocus.emit(firstSub);
    }
  }

  protected dialogueLabelKey(idx: number): string {
    switch (idx) {
      case 0:
        return 'courses.harbor.hud.dialogueLabel1';
      case 1:
        return 'courses.harbor.hud.dialogueLabel2';
      default:
        return 'courses.harbor.hud.dialogueLabel3';
    }
  }

  protected onDialogueChange(idx: number, text: string): void {
    const list = [...this.dialogues()];
    while (list.length <= idx) {
      list.push('');
    }
    list[idx] = text.slice(0, MAX_DIALOGUE_LENGTH);
    this.dialogues.set(list);
  }

  protected selectSubtab(sub: string): void {
    const subKey = sub as keyof AvatarModularConfig;
    this.currentSubtab.set(subKey);
    this.subtabFocus.emit(subKey);
  }

  protected onOptionHovered(val: string): void {
    this.itemHover.emit({ subtab: this.currentSubtab(), value: val });
  }

  /**
   * Resolves the currently active option for the selected subtab.
   * For `shoesStyle`, shared class meshes (`Ranger`, `Rogue`, `Skeleton_Rogue`, `Skeleton_Minion`)
   * and legacy `sneakers` are normalized to their canonical unique 3D model in `SHOES_OPTIONS`.
   */
  protected readonly selectedOption = computed(() => {
    const sub = this.currentSubtab();
    const raw = String(this.config()[sub] ?? '');
    return sub === 'shoesStyle' ? canonicalShoesStyle(raw) : raw;
  });

  protected selectOption(val: string): void {
    const sub = this.currentSubtab();
    if (sub === 'danceId' && !isSelectableAvatarDanceId(val)) return;
    let next: AvatarModularConfig;

    if (sub === 'characterClass') {
      next = applyArchetype(this.config(), val);
    } else if (sub === 'headStyle') {
      next = applyHead(this.config(), val);
    } else {
      next = { ...this.config(), [sub]: val };
    }

    const announced = this.currentOptions().find(opt => opt.value === val)?.key ?? null;
    this.announcementKey.set(announced);
    this.configChange.emit(next);
    if (sub === 'danceId' && isSelectableAvatarDanceId(val) && !this.danceReducedMotion()) {
      this.danceRequested.emit(val);
    }
  }

  protected setColor(prop: string, val: string): void {
    const next: AvatarModularConfig = {
      ...this.config(),
      [prop as keyof AvatarModularConfig]: val,
    };
    const announced =
      this.activeColorPalette()?.swatches.find(swatch => swatch.val === val)?.key ?? null;
    this.announcementKey.set(announced);
    this.configChange.emit(next);
  }
}
