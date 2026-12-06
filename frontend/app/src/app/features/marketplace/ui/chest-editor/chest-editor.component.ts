import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDisclosure,
  GenericStepper,
  GenericStep,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ApiFieldErrors, mapOffer } from '../../data-access/catalog-manage.service';
import {
  CHEST_EDITOR_STEPS,
  ChestEditorFormValue,
  ChestPrizeValues,
  addChestEditorCoinsPrize,
  addChestEditorPrize,
  addChestEditorXpPrize,
  chestEditorActions,
  chestEditorChangedFields,
  chestEditorFieldStep,
  chestEditorFormFromResponse,
  chestEditorFormToRequest,
  chestPrizeValues,
  emptyChestEditorForm,
  isChestDataStepValid,
  isChestEditorDirty,
  isChestEditorItemPrize,
  removeChestEditorOffer,
  removeChestEditorPrize,
  resuggestChestRarities,
  validateChestPrizesStep,
  validateChestRaritiesStep,
} from '../../data-access/chest-editor-form';
import {
  ChestCatalogOffer,
  ChestEditorOfferInfo,
  ChestEditorPrizeItem,
  chestEditorPrizeItems,
} from '../../data-access/chest-editor-prizes';
import { ChestRaritiesView, chestRaritiesView } from '../../data-access/chest-editor-rarities';
import {
  ChestEditorBusy,
  ChestEditorSaveError,
  ChestEditorSubmit,
} from '../../data-access/chest-editor-session';
import { chestEditorWarnings } from '../../data-access/chest-editor-warnings';
import { ChestEditorAction } from '../../data-access/chest-manage-display';
import { chestWarningTexts } from '../../data-access/chest-warning.text';
import { toChestOfferOption } from '../../data-access/chest-prize-offers';
import { ChestResponse } from '../../data-access/chest.models';
import { ItemIcon } from '../../data-access/item-icon';
import { OfferPicker } from '../../data-access/offer-picker';
import { publicationState } from '../../data-access/offer-publication';
import { toCatalogOfferView } from '../catalog-offer/catalog-offer-view';
import { chestPrizeCountText } from '../../data-access/chest-count.text';
import { ChestPreviewComponent } from './chest-preview/chest-preview.component';
import { ChestStepDataComponent } from './steps/chest-step-data/chest-step-data.component';
import {
  ChestPickerOffer,
  ChestStepPrizesComponent,
} from './steps/chest-step-prizes/chest-step-prizes.component';
import { ChestStepRaritiesComponent } from './steps/chest-step-rarities/chest-step-rarities.component';
import { ChestStepReviewComponent } from './steps/chest-step-review/chest-step-review.component';

/** Index of the "prizes" step. */
const PRIZES_STEP = CHEST_EDITOR_STEPS.indexOf('prizes');
/** Index of the "rarities" step. */
const RARITIES_STEP = CHEST_EDITOR_STEPS.indexOf('rarities');
/** Index of the "review" step, the last one. */
const REVIEW_STEP = CHEST_EDITOR_STEPS.indexOf('review');

const ACTIONS = 'marketplace.chests.editor.review.actions';

/** Key of the label of each action button, and of the label it shows while it runs. */
const ACTION_KEYS: Readonly<Record<ChestEditorAction, { idle: string; busy: string }>> = {
  saveDraft: { idle: `${ACTIONS}.saveDraft`, busy: `${ACTIONS}.saving` },
  saveChanges: { idle: `${ACTIONS}.saveChanges`, busy: `${ACTIONS}.saving` },
  publish: { idle: `${ACTIONS}.publish`, busy: `${ACTIONS}.publishing` },
  deactivate: { idle: `${ACTIONS}.deactivate`, busy: `${ACTIONS}.deactivating` },
  reactivate: { idle: `${ACTIONS}.reactivate`, busy: `${ACTIONS}.reactivating` },
};

/**
 * 4-step wizard editor for creating and editing course chests (US-14145, Task #14153).
 * Follows the offer-form and auction-form patterns:
 * - GenericStepper on top
 * - Current step form in a GenericCard
 * - Live preview on the right (21.25rem)
 * - Navigation actions at bottom: Cancelar / Volver a... and Siguiente: ...; on the review step,
 *   the actions of the chest status (Taiga #14156), which the page runs through `submitted`
 * - A failed action shows its callout above the step, with "Reintentar" or "Recargar cofre"
 */
@Component({
  selector: 'app-chest-editor',
  standalone: true,
  imports: [
    GenericButton,
    GenericCard,
    GenericDisclosure,
    GenericStepper,
    NgTemplateOutlet,
    ChestPreviewComponent,
    ChestStepDataComponent,
    ChestStepPrizesComponent,
    ChestStepRaritiesComponent,
    ChestStepReviewComponent,
    GenericCallout,
    TPipe,
  ],
  templateUrl: './chest-editor.component.html',
  styleUrl: './chest-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestEditorComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly courseId = input.required<string>();
  readonly initialChest = input<ChestResponse | null>(null);
  /**
   * The icon each offer of the course shows today in the shop, by offer id: a saved prize is drawn
   * with it instead of the icon the chest kept, so a recoloured offer reads as it is now.
   */
  readonly offerIcons = input<ReadonlyMap<number, ItemIcon>>(new Map());
  readonly serverErrors = input<ApiFieldErrors>({});
  readonly isFrozen = input(false);
  /**
   * The offers that can be a prize, one server page at a time (`purpose=CHEST_PRIZE`,
   * tpi-market#353). The page owns the request; the prizes step binds its search, type and page.
   */
  readonly prizePicker = input<OfferPicker | null>(null);
  /** Where the professor creates an offer when the course has none to give as a prize. */
  readonly createOfferLink = input<readonly (string | number)[] | null>(null);

  /** What the page is running for the editor; every button waits while it is set. */
  readonly busy = input<ChestEditorBusy | null>(null);
  /** Why the last action failed, shown above the step. */
  readonly saveError = input<ChestEditorSaveError | null>(null);
  /** The chest was read again after a conflict, so the changes of the professor are gone. */
  readonly reloaded = input(false);

  /**
   * `steps` is the four-step wizard; `single` puts the sections on one screen, for the side panel:
   * the data, then the prizes and the rarities folded under their own summary, the warnings and
   * the preview, with the actions of the status always in view.
   */
  readonly layout = input<'steps' | 'single'>('steps');
  readonly single = computed(() => this.layout() === 'single');

  /** The folded sections of the single layout; a section with something to fix opens. */
  readonly prizesOpen = signal(false);
  readonly raritiesOpen = signal(false);
  readonly previewOpen = signal(false);

  readonly prizesSummary = computed(() => {
    this.i18n.lang();
    const count = this.value().prizes.length;
    return count === 0
      ? this.i18n.t('marketplace.chests.editor.noPrizesYet')
      : chestPrizeCountText(count, this.i18n);
  });

  readonly raritiesSummary = computed(() => {
    this.i18n.lang();
    const groups = this.raritiesView().summary?.groups.length ?? 0;
    if (groups === 0) return '';
    return groups === 1
      ? this.i18n.t('marketplace.chests.manage.detail.groups.raritiesOne')
      : this.i18n.t('marketplace.chests.manage.detail.groups.raritiesMany', { count: groups });
  });

  readonly cancelled = output<void>();

  /** The fields tpi-market refused, until the professor changes each one. */
  readonly fieldErrors = linkedSignal<ApiFieldErrors>(() => this.serverErrors());
  /** Save, publish or change the status of the chest; the page runs it. */
  readonly submitted = output<ChestEditorSubmit>();
  /** "Recargar cofre" after a conflict. */
  readonly reloadRequested = output<void>();

  /** Pristine state to compute dirtyness. */
  private readonly pristine = computed<ChestEditorFormValue>(() => {
    const chest = this.initialChest();
    return chest ? chestEditorFormFromResponse(chest) : emptyChestEditorForm();
  });

  /** Current state of the entire wizard form. */
  readonly value = linkedSignal<ChestEditorFormValue>(() => this.pristine());

  /** Whether any field has been modified compared to initial state. */
  readonly isDirty = computed<boolean>(() => isChestEditorDirty(this.value(), this.pristine()));

  /** Whether prizes and weights are frozen by status. */
  readonly frozen = computed<boolean>(() => {
    const status = this.initialChest()?.status;
    return this.isFrozen() || status === 'PUBLISHED' || status === 'DEACTIVATED';
  });

  readonly step = signal<number>(0);
  readonly dataStepTouched = signal<boolean>(false);
  readonly prizesStepTouched = signal<boolean>(false);
  readonly raritiesStepTouched = signal<boolean>(false);

  /** The visible page of the prize grid, as the server sent it. */
  private readonly pageOffers = computed<readonly ChestCatalogOffer[]>(
    () => this.prizePicker()?.offers() ?? [],
  );

  /**
   * The offers picked in this editor, as they were when picked: the grid shows one page at a
   * time, so a picked offer may not be on it anymore. Starts over in another course.
   */
  private readonly pickedOffers = linkedSignal<string, ReadonlyMap<number, ChestCatalogOffer>>({
    source: () => this.courseId(),
    computation: () => new Map(),
  });

  /** The course offers of the prize grid, with their catalog card. */
  readonly pickerOffers = computed<readonly ChestPickerOffer[]>(() => {
    const now = new Date();
    return this.pageOffers().map(raw => this.pickerOfferOf(raw, now));
  });

  /** Every offer the editor can name a prize by: the picked ones, as the visible page shows them. */
  private readonly knownOffers = computed<readonly ChestPickerOffer[]>(() => {
    const byId = new Map(this.pickedOffers());
    for (const raw of this.pageOffers()) byId.set(raw.id, raw);
    const now = new Date();
    return [...byId.values()].map(raw => this.pickerOfferOf(raw, now));
  });

  private readonly offerInfos = computed<readonly ChestEditorOfferInfo[]>(() =>
    this.knownOffers().map(({ option, view }) => ({
      id: option.id,
      name: option.name,
      itemType: option.itemType,
      icon: { shape: view.tier, variant: view.variant },
    })),
  );

  /** What each prize offer is worth, to suggest its rarity: the saved copy first (DEC-032). */
  readonly prizeValues = computed<ChestPrizeValues>(() =>
    chestPrizeValues(
      this.initialChest()?.prizes ?? [],
      this.knownOffers().map(({ option }) => option),
    ),
  );

  /** The prizes with the name and icon the lists show. */
  readonly prizeItems = computed<readonly ChestEditorPrizeItem[]>(() =>
    chestEditorPrizeItems(
      this.value().prizes,
      this.initialChest()?.prizes ?? [],
      this.offerInfos(),
      this.i18n,
      this.offerIcons(),
    ),
  );

  /** The rarity columns with the probability of each prize and the average value of a draw. */
  readonly raritiesView = computed<ChestRaritiesView>(() =>
    chestRaritiesView(this.value(), this.prizeItems(), this.prizeValues()),
  );

  /** Offers that are sold out today, which tpi-market warns about when it copies them. */
  private readonly soldOutOfferIds = computed<ReadonlySet<number>>(
    () =>
      new Set(
        this.knownOffers()
          .filter(({ option }) => option.soldOut)
          .map(({ option }) => option.id),
      ),
  );

  /** Offers whose saved prize keeps its copy, sold out or not (`ChestPrizeMerger`, DEC-032). */
  private readonly savedOfferIds = computed<ReadonlySet<number>>(
    () => new Set((this.initialChest()?.prizes ?? []).map(prize => prize.sourceOfferId)),
  );

  /** The warnings tpi-market will answer, in the professor's words and naming their prize (CA5). */
  readonly warningTexts = computed<readonly string[]>(() => {
    const items = this.prizeItems();
    const warnings = chestEditorWarnings(this.value(), {
      items,
      summary: this.raritiesView().summary,
      soldOutOfferIds: this.soldOutOfferIds(),
      keptOfferIds: this.savedOfferIds(),
    });
    const prizes = items.map((item, position) => ({
      position,
      name: item.name,
      rarity: item.rarity,
    }));
    return chestWarningTexts(warnings, prizes, this.i18n);
  });

  /** Status of the saved chest; `null` while it is new. */
  readonly status = computed(() => this.initialChest()?.status ?? null);

  /** The two buttons of the review step for the status of the chest. */
  readonly actions = computed(() => chestEditorActions(this.status()));

  /** Whether the page is running an action: every button and step waits. */
  readonly isBusy = computed<boolean>(() => this.busy() !== null);

  /** What a screen reader hears while an action runs ("Publicando..."). */
  readonly busyText = computed<string>(() => {
    const busy = this.busy();
    if (busy === null) return '';
    return this.i18n.t(busy === 'reload' ? `${ACTIONS}.reloading` : ACTION_KEYS[busy].busy);
  });

  /** The last action sent, which "Reintentar" sends again. */
  private readonly lastAction = signal<ChestEditorAction | null>(null);

  readonly steps = computed<GenericStep[]>(() =>
    CHEST_EDITOR_STEPS.map(id => ({
      id,
      label: this.i18n.t(`marketplace.chests.editor.steps.${id}`),
      // The steps wait too while an action runs.
      locked: this.isBusy(),
    })),
  );

  readonly nextStepLabel = computed<string>(() => {
    const nextIdx = this.step() + 1;
    if (nextIdx < CHEST_EDITOR_STEPS.length) {
      const nextId = CHEST_EDITOR_STEPS[nextIdx];
      const stepName = this.i18n.t(`marketplace.chests.editor.steps.${nextId}`);
      return this.i18n.t('marketplace.chests.editor.next', { step: stepName });
    }
    return '';
  });

  readonly prevStepLabel = computed<string>(() => {
    const prevIdx = this.step() - 1;
    if (prevIdx >= 0) {
      const prevId = CHEST_EDITOR_STEPS[prevIdx];
      const stepName = this.i18n.t(`marketplace.chests.editor.steps.${prevId}`);
      return this.i18n.t('marketplace.chests.editor.back', { step: stepName });
    }
    return this.i18n.t('marketplace.chests.editor.cancel');
  });

  readonly isLastStep = computed<boolean>(() => this.step() === CHEST_EDITOR_STEPS.length - 1);

  constructor() {
    // A field tpi-market refused opens its step, the first one when several are refused.
    effect(() => {
      const fields = Object.keys(this.serverErrors());
      if (fields.length === 0) return;
      const target = Math.min(...fields.map(chestEditorFieldStep));
      untracked(() => {
        this.step.set(target);
        this.revealSingle(target);
        this.focusStep();
      });
    });
    // A failure or a reload moves the focus to what it says: the pressed button is disabled or
    // gone by then, and the focus would fall to the page. A refused field takes it instead.
    effect(() => {
      const shown = this.saveError() !== null || this.reloaded();
      if (!shown || untracked(() => Object.keys(this.serverErrors()).length > 0)) return;
      afterNextRender(
        () => this.host.nativeElement.querySelector<HTMLElement>('[data-save-feedback]')?.focus(),
        { injector: this.injector },
      );
    });
  }

  /** Text of an action button: what it does, or what it is doing while it runs. */
  actionLabel(action: ChestEditorAction): string {
    const keys = ACTION_KEYS[action];
    return this.i18n.t(this.busy() === action ? keys.busy : keys.idle);
  }

  /**
   * Runs an action of the review step. Every step is checked first, and the first invalid one
   * opens. Publishing does not ask again here: the stepped editor already had a review step, the
   * single layout (the side panel) publishes with one click from its footer, and only the card
   * and the row of the chest list confirm it (CA2, US-14145 #14228).
   */
  act(action: ChestEditorAction): void {
    if (this.isBusy()) return;
    for (let index = 0; index < REVIEW_STEP; index++) {
      if (!this.canLeave(index)) {
        this.step.set(index);
        this.revealSingle(index);
        this.focusStep();
        return;
      }
    }
    this.send(action);
  }

  /** The way out of the failed action: send it again, or read the chest again. */
  recover(): void {
    const error = this.saveError();
    const action = this.lastAction();
    if (!error || this.isBusy()) return;
    if (error.recovery === 'reload') {
      this.reloadRequested.emit();
    } else if (error.recovery === 'retry' && action !== null) {
      // The professor already confirmed the publication.
      this.send(action);
    }
  }

  private send(action: ChestEditorAction): void {
    if (this.isBusy()) return;
    this.lastAction.set(action);
    const form = this.value();
    // `chestEditorFormToRequest` leaves out an item prize without an offer: the names follow it.
    const prizeNames = this.prizeItems()
      .filter((_, index) => {
        const prize = form.prizes[index];
        return !isChestEditorItemPrize(prize) || prize.sourceOfferId != null;
      })
      .map(item => item.name);
    this.submitted.emit({
      action,
      request: chestEditorFormToRequest(form),
      dirty: this.isDirty(),
      prizeNames,
    });
  }

  patch(changes: Partial<ChestEditorFormValue>): void {
    // The prizes and the weights of a published or deactivated chest are fixed.
    if (this.frozen() && (changes.prizes !== undefined || changes.rarityWeights !== undefined)) {
      const { prizes: _prizes, rarityWeights: _weights, ...rest } = changes;
      changes = rest;
    }
    this.change(current => {
      const next = { ...current, ...changes };
      // A new price suggests the rarities again, except in a chest whose prizes are fixed.
      return changes.coinPrice !== undefined && !this.frozen()
        ? resuggestChestRarities(next, this.prizeValues())
        : next;
    });
  }

  /** Adds the offer as a prize, or takes it out when it already is one. */
  toggleOffer(offerId: number): void {
    if (this.frozen()) return;
    const alreadyInChest = this.value().prizes.some(prize => prize.sourceOfferId === offerId);
    const pickerEntry = this.pickerOffers().find(entry => entry.option.id === offerId);
    if (!alreadyInChest && pickerEntry?.option.state === 'INACTIVE') return;
    // Kept so the prize keeps its name, icon, value and stock once the grid shows another page.
    const picked = this.pageOffers().find(offer => offer.id === offerId);
    if (picked) this.pickedOffers.update(offers => new Map(offers).set(offerId, picked));
    this.change(current =>
      current.prizes.some(prize => prize.sourceOfferId === offerId)
        ? removeChestEditorOffer(current, offerId)
        : addChestEditorPrize(current, offerId, this.prizeValues()),
    );
  }

  /** Adds a coins prize of the typed amount (DEC-035 H6). */
  addCoinsPrize(amount: number): void {
    if (this.frozen()) return;
    this.change(current => addChestEditorCoinsPrize(current, amount));
  }

  /** Adds an XP prize of the typed amount (DEC-033). */
  addXpPrize(amount: number): void {
    if (this.frozen()) return;
    this.change(current => addChestEditorXpPrize(current, amount));
  }

  removePrize(prizeId: number): void {
    if (this.frozen()) return;
    this.change(current => removeChestEditorPrize(current, prizeId));
  }

  /** The option and the catalog card of one offer the server listed for the grid. */
  private pickerOfferOf(raw: ChestCatalogOffer, now: Date): ChestPickerOffer {
    // An offer without configuration still gets its card instead of breaking the whole grid.
    const offer = mapOffer({ ...raw, configuration: raw.configuration ?? {} });
    return {
      option: toChestOfferOption(raw, now),
      view: toCatalogOfferView(this.i18n, offer, publicationState(offer, now)),
    };
  }

  /** Changes the form and drops the refusal of every field that changed. */
  private change(update: (current: ChestEditorFormValue) => ChestEditorFormValue): void {
    const before = this.value();
    this.value.update(update);
    const changed = chestEditorChangedFields(before, this.value());
    if (changed.some(field => field in this.fieldErrors())) {
      this.fieldErrors.update(errors =>
        Object.fromEntries(Object.entries(errors).filter(([field]) => !changed.includes(field))),
      );
    }
  }

  next(): void {
    if (this.isBusy()) return;
    if (!this.canLeave(this.step())) {
      this.focusStep();
      return;
    }
    if (this.step() < CHEST_EDITOR_STEPS.length - 1) {
      this.step.update(s => s + 1);
      this.focusStep();
    }
  }

  back(): void {
    if (this.isBusy()) return;
    if (this.step() === 0) {
      this.cancelled.emit();
    } else {
      this.step.update(s => s - 1);
      this.focusStep();
    }
  }

  goTo(targetIndex: number): void {
    if (this.isBusy() || targetIndex === this.step()) return;

    // Moving forward requires every step before the target to be valid: it stops at the first
    // one that is not.
    for (let index = 0; index < targetIndex; index++) {
      if (!this.canLeave(index)) {
        this.step.set(index);
        this.focusStep();
        return;
      }
    }

    this.step.set(targetIndex);
    this.focusStep();
  }

  /** Whether the step is valid to move past it; marks it touched so it shows its errors. */
  private canLeave(index: number): boolean {
    if (index === 0) {
      this.dataStepTouched.set(true);
      return isChestDataStepValid(this.value());
    }
    if (index === PRIZES_STEP && !this.frozen()) {
      this.prizesStepTouched.set(true);
      return !validateChestPrizesStep(this.value()).prizes;
    }
    if (index === RARITIES_STEP && !this.frozen()) {
      this.raritiesStepTouched.set(true);
      const errors = validateChestRaritiesStep(this.value());
      return !errors.weights && !errors.draw;
    }
    return true;
  }

  /** In the single layout the section that holds the problem opens. */
  private revealSingle(index: number): void {
    if (!this.single()) return;
    if (index === PRIZES_STEP) this.prizesOpen.set(true);
    if (index === RARITIES_STEP) this.raritiesOpen.set(true);
  }

  private focusStep(): void {
    afterNextRender(
      () => {
        if (this.single()) {
          this.host.nativeElement
            .querySelector<HTMLElement>('[aria-invalid="true"], [data-step-error]')
            ?.focus();
          return;
        }
        const pane = this.host.nativeElement.querySelector<HTMLElement>('.pane');
        const target =
          pane?.querySelector<HTMLElement>('[aria-invalid="true"], [data-step-error]') ?? pane;
        target?.focus();
      },
      { injector: this.injector },
    );
  }
}
