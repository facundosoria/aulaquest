import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
  viewChild,
  WritableSignal,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';

import {
  GenericButton,
  GenericCard,
  GenericCallout,
  GenericCheckbox,
  GenericDisclosure,
  GenericDateField,
  GenericIcon,
  GenericInput,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSelect,
  GenericSelectOption,
  GenericStep,
  GenericStepper,
  GenericSwitch,
  GenericTextarea,
  GenericTimeField,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { CodeFieldDirective } from '../../../../core/ui/code-field/code-field.directive';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import {
  AiCreditsPoolView,
  MAX_AI_CREDITS_PACKAGES,
  aiCreditsBlockOf,
  aiCreditsPackagesOf,
  aiCreditsReserveOf,
} from '../../data-access/ai-credits-reserve';
import {
  AiCreditsPublishSubmit,
  BaseTemplate,
  BoostConfiguration,
  CatalogOfferConfiguration,
  CatalogOfferPublishRequest,
  CatalogOfferUpdateRequest,
  CourseCatalogManageOffer,
  ItemType,
  ShieldConfiguration,
  TemplateParameter,
} from '../../data-access/catalog-manage.models';
import {
  MAX_ICON_SHAPE,
  pickableIconVariants,
  type ItemIconColor,
} from '../../data-access/item-icon';
import {
  DECIMAL_CHAR,
  DIGIT_CHAR,
  isBoostMultiplierWithinCap,
  MARKET_FIELD_LENGTH,
  MAX_BOOST_DURATION_MINUTES,
  MAX_BOOST_MULTIPLIER,
  MAX_ITEM_ATTEMPTS,
  MAX_ITEM_CHARGES,
  MAX_ITEM_LIVES,
  AI_CREDITS_STEP,
  aiCreditsPackageOf,
  MAX_AI_CREDITS_PACKAGE,
} from '../../data-access/market-input-limits';
import { describeItemType } from '../../data-access/offer-effect.text';
import {
  isLegacyOfferPrice,
  isOfferPriceText,
  MAX_OFFER_COIN_PRICE,
} from '../../data-access/offer-price';
import {
  cohortPublicationCutoff,
  publicationExpiryForDisplay,
  remainingPublicationMinutes,
} from '../../data-access/cohort-publication-cutoff';
import { isPublicationExpired, publicationState } from '../../data-access/offer-publication';
import { MARKETPLACE_HELP_TOPICS } from '../../help-topics';
import {
  CatalogOfferView,
  TYPE_KINDS,
  TYPE_TONES,
  toCatalogOfferView,
} from '../catalog-offer/catalog-offer-view';
import { FieldTipComponent } from '../field-tip/field-tip.component';
import { ItemIconPickerComponent } from '../item-icon-picker/item-icon-picker.component';
import { OfferPreviewComponent } from '../offer-preview/offer-preview.component';
import { StrictIntField } from './strict-int-field';
import {
  TemplateCard,
  TemplatePickerComponent,
} from '../template-picker/template-picker.component';

const APPLICABLE_CHALLENGES_VALUES = ['ALL', 'THEORETICAL_ONLY', 'PRACTICAL_ONLY'];
const BOOST_MODE_VALUES = ['TTL', 'PER_EXAM'];
const CONSUMPTION_RULE_VALUES = ['ALWAYS_CONSUME', 'CONSUME_ON_PASS_ONLY'];

/**
 * Renders a value coming from the backend into the string a form field holds.
 * Templates send `null` for every field that does not apply to their item type,
 * so those must land as an empty field and never as the literal "null".
 *
 * @param value raw value from the template default configuration
 * @returns the value as text, or an empty string when it is null or undefined
 */
function toFieldValue(value: string | number | null | undefined): string {
  return value === null || value === undefined ? '' : String(value);
}

/**
 * Shows a decimal field with at least one decimal, so a multiplier reads as a
 * factor: "2" and "2." become "2.0". Values that already have decimals, are
 * empty or are not numbers are returned unchanged.
 *
 * @param value decimal field text
 * @returns the text with at least one decimal
 */
function withOneDecimal(value: string): string {
  const match = /^(\d+)\.?$/.exec(value.trim());
  return match ? `${match[1]}.0` : value;
}

/**
 * The key of a preview line that has a singular and a plural: `<base>One` for exactly one,
 * `<base>Many` otherwise. The field text is compared as a number, and one that is not a number
 * takes the plural.
 *
 * @param base key under `marketplace.offerForm`, without the `One`/`Many` suffix
 * @param count text of the field that holds the count
 * @returns the key to translate
 */
function pluralKey(base: string, count: string): string {
  return `${base}${Number(count) === 1 ? 'One' : 'Many'}`;
}

/**
 * A date as the picker's value: `yyyy-MM-ddTHH:mm` in local time, like `datetime-local`.
 * @param date the instant to write
 * @returns the local date and time down to the minute
 */
function toLocalInput(date: Date): string {
  const two = (n: number): string => String(n).padStart(2, '0');
  const day = `${date.getFullYear()}-${two(date.getMonth() + 1)}-${two(date.getDate())}`;
  return `${day}T${two(date.getHours())}:${two(date.getMinutes())}`;
}

/** Expiry an offer gets when the professor turns its own expiry on. */
const WEEK_MINUTES = 7 * 1440;

/** Mirrors tpi-market: an offer name holds 1 to 50 characters, counted as entered. */
const MAX_NAME_LENGTH = 50;

/** Mirrors tpi-market: a finite stock is a whole number from 1 to 500. */
const MAX_TOTAL_STOCK = 500;
/** Digits the stock field takes: as many as MAX_TOTAL_STOCK has. */
const MAX_STOCK_DIGITS = String(MAX_TOTAL_STOCK).length;
/** The only text a finite stock may hold: plain digits, at most MAX_STOCK_DIGITS of them. */
const STOCK_PATTERN = new RegExp(`^[0-9]{1,${MAX_STOCK_DIGITS}}$`);

type StepId = 'template' | 'general' | 'pricing' | 'mechanics';

const STEP_IDS: readonly StepId[] = ['template', 'general', 'pricing', 'mechanics'];

/** Digits the packages field takes: as many as the most packages a quota may hold. */
const MAX_PACKAGES_DIGITS = String(MAX_AI_CREDITS_PACKAGES).length;

/** Fields of each step, in the order they appear: validation, focus and server errors follow it. */
const STEP_FIELDS: Record<StepId, readonly string[]> = {
  template: ['templateId'],
  general: ['customName', 'customDescription'],
  pricing: ['coinPrice', 'totalStock', 'packages', 'publicationDurationMinutes', 'active'],
  mechanics: [
    'charges',
    'applicableChallenges',
    'usableInExams',
    'multiplier',
    'boostMode',
    'durationMinutes',
    'attempts',
    'consumptionRule',
    'livesGranted',
    'creditsQuantity',
  ],
};

/** The fields the single layout folds into "Más opciones". */
const ADVANCED_FIELDS: readonly string[] = [
  'customDescription',
  'publicationDurationMinutes',
  'active',
];

const FOCUS_INVALID = '.offer-pane [aria-invalid="true"], .offer-pane input[type="radio"]';
/** The single layout has no panes: the invalid field may sit in «Más opciones» too. */
const FOCUS_INVALID_SINGLE = '[aria-invalid="true"]';
const FOCUS_FIRST = '.offer-pane input:not(:disabled), .offer-pane textarea, .offer-pane select';

/** Radio card of a template (or, editing, of the offer's type) as the type step draws it. */
function cardOf(
  i18n: I18nPort,
  id: string,
  name: string,
  description: string | undefined,
  type: ItemType,
  tier: number,
  unavailableReason?: string,
): TemplateCard {
  return {
    id,
    name,
    blurb: description?.trim() ? description : i18n.t(`marketplace.offerForm.blurb.${type}`),
    typeLabel: describeItemType(i18n, type),
    tone: TYPE_TONES[type],
    kind: TYPE_KINDS[type],
    tier,
    unavailableReason,
  };
}

let nextLegendGroup = 0;

/**
 * Four-step wizard (type, information, price and stock, mechanics) with a live
 * student-side card preview, to create and edit course catalog offers.
 * Presentational component: emits typed payloads and holds no HTTP dependencies.
 * In create mode, the professor first picks a base template (US-945); its
 * `templateId`, item type, default price, and default configuration seed the
 * rest of the form. In edit mode the template is immutable: the type step shows
 * it locked, the form opens on the information step and the offer's current
 * values pre-fill every field.
 */
@Component({
  selector: 'app-offer-form',
  standalone: true,
  imports: [
    NgTemplateOutlet,
    HelpHintComponent,
    TPipe,
    CodeFieldDirective,
    GenericRadioGroup,
    GenericInput,
    GenericTextarea,
    GenericSelect,
    GenericSwitch,
    GenericButton,
    GenericCard,
    GenericStepper,
    GenericCallout,
    GenericCheckbox,
    GenericDisclosure,
    GenericDateField,
    GenericTimeField,
    GenericIcon,
    FieldTipComponent,
    ItemIconPickerComponent,
    OfferPreviewComponent,
    TemplatePickerComponent,
  ],
  template: `
    <div class="offer-editor">
      <form
        class="offer-form"
        [class.tpi-card]="!single()"
        [class.tpi-studs]="!single()"
        [class.is-single]="single()"
        novalidate
        (submit)="onNext($event)"
      >
        @if (!single()) {
          <generic-stepper
            [steps]="formSteps()"
            [currentIndex]="activeStepIndex()"
            (stepClick)="onStepClick($event)"
          />
        }

        @for (stepId of shownSteps(); track stepId) {
          @switch (stepId) {
            @case ('template') {
              <fieldset class="offer-pane type-pane" [attr.aria-labelledby]="legendId('1')">
                <legend class="pane-title">
                  <span [id]="legendId('1')">{{ 'marketplace.offerForm.pickTitle' | t }}</span>
                  <app-help-hint [topic]="helpTopics.offerPick" />
                </legend>
                <app-template-picker
                  [compact]="single()"
                  [cards]="cards()"
                  [selectedId]="templateId()"
                  [disabled]="isEdit()"
                  (templateSelect)="onTemplateChange($event)"
                />
              </fieldset>
            }

            @case ('general') {
              <fieldset class="offer-pane has-aside" [attr.aria-labelledby]="legendId('2')">
                <legend class="pane-title">
                  <span [id]="legendId('2')">{{ 'marketplace.offerForm.generalTitle' | t }}</span>
                  <app-help-hint [topic]="helpTopics.offerGeneral" />
                </legend>
                <!-- Always rendered so the notice is announced when it fills in. -->
                <p class="tpi-sr-only sr-only" role="status" aria-live="polite">
                  {{ nameLimitNotice() }}
                </p>
                <div class="tpi-form-grid">
                  <div class="name-field-row tpi-full">
                    <generic-input
                      #nameInput
                      class="name-input"
                      [label]="'marketplace.offerForm.nameLabel' | t"
                      [placeholder]="namePlaceholder()"
                      [required]="true"
                      [maxlength]="maxNameLength"
                      [value]="customName()"
                      (valueChange)="onNameChange($event)"
                      [error]="visibleError('customName', customNameRawError())"
                      [hint]="nameLimitNotice()"
                    />
                    <app-item-icon-picker
                      class="name-icon"
                      [kind]="itemKind()"
                      [maxShape]="maxIconShape()"
                      [variants]="iconVariants()"
                      [allowTint]="true"
                      [shape]="iconShape()"
                      [variant]="iconVariant()"
                      (shapeSelect)="iconShape.set($event)"
                      (variantSelect)="iconVariant.set($event)"
                    />
                  </div>
                  @if (!single()) {
                    <ng-container [ngTemplateOutlet]="descriptionField" />
                  }
                </div>
              </fieldset>
            }

            @case ('pricing') {
              <fieldset class="offer-pane pricing-pane" [attr.aria-labelledby]="legendId('3')">
                <legend class="pane-title">
                  <span [id]="legendId('3')">{{ 'marketplace.offerForm.pricingTitle' | t }}</span>
                  <app-help-hint [topic]="helpTopics.offerPricing" />
                </legend>
                <div class="tpi-form-grid pricing-grid">
                  <div class="price-field">
                    <generic-input
                      #coinPriceInput
                      [label]="'marketplace.offerForm.priceLabel' | t"
                      type="text"
                      inputmode="numeric"
                      [required]="true"
                      [value]="coinPrice()"
                      [placeholder]="pricePlaceholder()"
                      [hint]="coinPriceError() ? '' : ('marketplace.offerForm.priceHelp' | t)"
                      (keydown)="coinPriceField.onKeydown($event)"
                      (paste)="coinPriceField.onPaste($event)"
                      (beforeinput)="coinPriceField.onBeforeInput($event)"
                      (input)="coinPriceField.onInput($event)"
                      [error]="coinPriceError()"
                    />
                    <p class="tpi-sr-only sr-only" role="status" aria-live="polite">
                      {{ coinPriceRejection() }}
                    </p>
                    <p class="note" role="status" aria-live="polite">
                      {{ coinPriceFeedback() }}
                    </p>
                  </div>
                  @if (aiCreditsCreate()) {
                    <!-- No stock of its own: LLM reserves these packages, and Mercado sells them. -->
                    <generic-input
                      #packagesInput
                      [label]="'marketplace.offerForm.packagesLabel' | t"
                      type="text"
                      inputmode="numeric"
                      class="tpi-num"
                      [maxlength]="packagesMaxDigits"
                      [required]="true"
                      [hint]="'marketplace.offerForm.packagesHint' | t: { max: maxPackagesText }"
                      [value]="packages()"
                      (keydown)="packagesField.onKeydown($event)"
                      (paste)="packagesField.onPaste($event)"
                      (beforeinput)="packagesField.onBeforeInput($event)"
                      (input)="packagesField.onInput($event)"
                      [error]="packagesError()"
                    />
                    <p class="tpi-sr-only sr-only" role="status" aria-live="polite">
                      {{ packagesRejection() }}
                    </p>
                  } @else if (!(isEdit() && itemType() === 'AI_CREDITS')) {
                    <generic-input
                      [label]="'marketplace.offerForm.unitsLabel' | t"
                      type="text"
                      inputmode="numeric"
                      [placeholder]="'marketplace.offerForm.noLimit' | t"
                      [hint]="'marketplace.offerForm.optional' | t"
                      [value]="totalStock()"
                      (valueChange)="onStockChange($event)"
                      (keydown)="onStockKeydown($event)"
                      (paste)="onStockPaste($event)"
                      [error]="stockError()"
                    />
                  }
                  @if (!single()) {
                    <ng-container [ngTemplateOutlet]="durationFields" />
                  }
                  @if (!single()) {
                    <ng-container [ngTemplateOutlet]="activeField" />
                  }
                </div>

                @if (aiCreditsCreate()) {
                  <ng-container [ngTemplateOutlet]="aiCreditsReserveNotice" />
                }

                @if (isExpired()) {
                  <generic-callout
                    tone="warning"
                    [title]="'marketplace.offerForm.expiredTitle' | t"
                  >
                    {{ 'marketplace.offerForm.expiredBody' | t: { date: publicationExpiry() } }}
                  </generic-callout>
                } @else if (cohortEndDate() && remainingMinutes() < 1) {
                  <generic-callout
                    tone="danger"
                    [title]="'marketplace.offerForm.duration.unavailableTitle' | t"
                  >
                    {{ 'marketplace.offerForm.duration.unavailable' | t }}
                  </generic-callout>
                } @else if (!cohortEndDate()) {
                  <generic-callout
                    tone="danger"
                    [title]="'marketplace.offerForm.duration.cohortDateMissingTitle' | t"
                  >
                    {{ 'marketplace.offerForm.duration.cohortDateMissing' | t }}
                  </generic-callout>
                } @else if (durationSubmitError() && publicationDurationRawError()) {
                  <generic-callout
                    tone="danger"
                    [title]="'marketplace.offerForm.duration.reviewTitle' | t"
                  >
                    {{ 'marketplace.offerForm.duration.checkFields' | t }}
                  </generic-callout>
                } @else if (durationSubmitError() && !untilCleared()) {
                  <generic-callout
                    tone="danger"
                    [title]="'marketplace.offerForm.duration.reviewTitle' | t"
                  >
                    {{ 'marketplace.offerForm.duration.overCutoff' | t }}
                  </generic-callout>
                } @else if (durationChanged()) {
                  <generic-callout
                    tone="warning"
                    [title]="'marketplace.offerForm.duration.changedTitle' | t"
                  >
                    {{ durationChangeWarning() }}
                  </generic-callout>
                } @else if (pausedBalance(); as balance) {
                  <generic-callout
                    tone="info"
                    [title]="'marketplace.offerForm.duration.pausedTitle' | t"
                  >
                    {{ 'marketplace.offerForm.duration.paused' | t: { balance: balance } }}
                  </generic-callout>
                }
              </fieldset>
            }

            @case ('mechanics') {
              <fieldset class="offer-pane mechanics-pane">
                <legend class="pane-title">{{ mechanicsTitle() }}</legend>
                <p class="pane-sub">{{ 'marketplace.offerForm.mechanicsSub' | t }}</p>

                @if (isEdit()) {
                  <generic-callout tone="info" [title]="'marketplace.offerForm.lockedTitle' | t">
                    {{ 'marketplace.offerForm.lockedBody' | t }}
                  </generic-callout>
                  <dl class="summary">
                    @switch (itemType()) {
                      @case ('SHIELD') {
                        <div>
                          <dt>{{ 'marketplace.offerForm.chargesTerm' | t }}</dt>
                          <dd>{{ charges() }}</dd>
                        </div>
                        <ng-container [ngTemplateOutlet]="challengeScopeSummary" />
                      }
                      @case ('BOOST_XP') {
                        <div>
                          <dt>{{ 'marketplace.offerForm.xpMultiplierTerm' | t }}</dt>
                          <dd>x{{ multiplier() }}</dd>
                        </div>
                        <div>
                          <dt>{{ 'marketplace.offerForm.modeTerm' | t }}</dt>
                          <dd>{{ boostModeDisplay() }}</dd>
                        </div>
                        <ng-container [ngTemplateOutlet]="challengeScopeSummary" />
                      }
                      @case ('BOOST_COINS') {
                        <div>
                          <dt>{{ 'marketplace.offerForm.coinsMultiplierTerm' | t }}</dt>
                          <dd>x{{ multiplier() }}</dd>
                        </div>
                        <div>
                          <dt>{{ 'marketplace.offerForm.modeTerm' | t }}</dt>
                          <dd>{{ boostModeDisplay() }}</dd>
                        </div>
                        <ng-container [ngTemplateOutlet]="challengeScopeSummary" />
                      }
                      @case ('LIFE') {
                        <div>
                          <dt>{{ 'marketplace.offerForm.livesTerm' | t }}</dt>
                          <dd>{{ livesGranted() }}</dd>
                        </div>
                      }
                      @case ('AI_CREDITS') {
                        <div>
                          <dt>{{ 'marketplace.offerForm.aiCreditsTerm' | t }}</dt>
                          <dd>{{ creditsQuantity() }}</dd>
                        </div>
                      }
                    }
                  </dl>
                } @else {
                  <div class="tpi-form-grid">
                    @switch (itemType()) {
                      @case ('SHIELD') {
                        <!-- Every parameter of the mechanics explains itself the same way: its title
                           carries an "i" with the explanation, and only errors go under the box. -->
                        <div class="tip-field">
                          <app-field-tip
                            [label]="'marketplace.offerForm.chargesTerm' | t"
                            [tip]="'marketplace.offerForm.tips.charges' | t"
                            [required]="true"
                          />
                          <generic-input
                            [label]="'marketplace.offerForm.chargesTerm' | t"
                            [labelHidden]="true"
                            type="text"
                            inputmode="numeric"
                            class="tpi-num"
                            [appCodeField]="digitChar"
                            [maxlength]="fieldLength.charges"
                            [required]="true"
                            [value]="charges()"
                            (valueChange)="onIntFieldChange('charges', charges, $event)"
                            [error]="visibleError('charges', chargesRawError())"
                          />
                        </div>
                        <ng-container [ngTemplateOutlet]="challengeScopeFields" />
                      }
                      @case ('LIFE') {
                        <div class="tip-field">
                          <app-field-tip
                            [label]="'marketplace.offerForm.livesTerm' | t"
                            [tip]="'marketplace.offerForm.tips.lives' | t"
                            [required]="true"
                          />
                          <generic-input
                            [label]="'marketplace.offerForm.livesTerm' | t"
                            [labelHidden]="true"
                            type="text"
                            inputmode="numeric"
                            class="tpi-num"
                            [appCodeField]="digitChar"
                            [maxlength]="fieldLength.lives"
                            [required]="true"
                            [value]="livesGranted()"
                            (valueChange)="onIntFieldChange('livesGranted', livesGranted, $event)"
                            [error]="visibleError('livesGranted', livesGrantedRawError())"
                          />
                        </div>
                      }
                      @case ('AI_CREDITS') {
                        <div class="tip-field">
                          <app-field-tip
                            [label]="'marketplace.offerForm.aiCreditsTerm' | t"
                            [tip]="aiCreditsHint()"
                            [required]="true"
                          />
                          <generic-input
                            #creditsQuantityInput
                            [label]="'marketplace.offerForm.aiCreditsTerm' | t"
                            [labelHidden]="true"
                            type="text"
                            inputmode="numeric"
                            class="tpi-num"
                            [maxlength]="fieldLength.aiCredits"
                            [required]="true"
                            [value]="creditsQuantity()"
                            (keydown)="creditsQuantityField.onKeydown($event)"
                            (paste)="creditsQuantityField.onPaste($event)"
                            (beforeinput)="creditsQuantityField.onBeforeInput($event)"
                            (input)="creditsQuantityField.onInput($event)"
                            [error]="creditsQuantityError()"
                          />
                        </div>
                        <p class="tpi-sr-only sr-only" role="status" aria-live="polite">
                          {{ creditsQuantityRejection() }}
                        </p>
                        @if (aiCreditsSimulated()) {
                          <generic-callout
                            tone="info"
                            [title]="'marketplace.offerForm.aiCreditsMockPoolTitle' | t"
                          >
                            {{ 'marketplace.offerForm.aiCreditsMockPool' | t }}
                          </generic-callout>
                        } @else {
                          <generic-callout
                            tone="info"
                            [title]="'marketplace.offerForm.aiCreditsPoolTitle' | t"
                          >
                            {{ aiCreditsPoolText() }}
                          </generic-callout>
                          @if (!single()) {
                            <ng-container [ngTemplateOutlet]="aiCreditsReserveNotice" />
                          }
                        }
                      }
                      @default {
                        <div class="tip-field">
                          <app-field-tip
                            [label]="
                              (itemType() === 'BOOST_XP'
                                ? 'marketplace.offerForm.xpMultiplierTerm'
                                : 'marketplace.offerForm.coinsMultiplierTerm'
                              ) | t
                            "
                            [tip]="
                              itemType() === 'BOOST_XP'
                                ? ('marketplace.offerForm.tips.multiplier' | t)
                                : ('marketplace.offerForm.tips.coinsMultiplier' | t)
                            "
                            [required]="true"
                          />
                          <generic-input
                            [label]="
                              (itemType() === 'BOOST_XP'
                                ? 'marketplace.offerForm.xpMultiplierTerm'
                                : 'marketplace.offerForm.coinsMultiplierTerm'
                              ) | t
                            "
                            [labelHidden]="true"
                            type="text"
                            inputmode="decimal"
                            class="tpi-num"
                            [appCodeField]="decimalChar"
                            [maxlength]="fieldLength.multiplier"
                            [required]="true"
                            [value]="multiplier()"
                            (valueChange)="onDecimalFieldChange('multiplier', multiplier, $event)"
                            (focusout)="onDecimalFieldBlur(multiplier)"
                            [error]="visibleError('multiplier', multiplierRawError())"
                          />
                        </div>
                        <div class="tip-field">
                          <app-field-tip
                            [label]="'marketplace.offerForm.boostModeLabel' | t"
                            [tip]="'marketplace.offerForm.tips.boostMode' | t"
                            [required]="true"
                          />
                          <generic-select
                            [label]="'marketplace.offerForm.boostModeLabel' | t"
                            [labelHidden]="true"
                            [placeholder]="'marketplace.offerForm.boostModePlaceholder' | t"
                            [required]="true"
                            [options]="boostModeOptions()"
                            [value]="boostMode()"
                            (valueChange)="onBoostModeChange($event)"
                            [error]="visibleError('boostMode', boostModeRawError())"
                          />
                        </div>
                        @if (boostMode() === 'TTL') {
                          <div class="tip-field">
                            <app-field-tip
                              [label]="'marketplace.offerForm.durationLabel' | t"
                              [tip]="'marketplace.offerForm.tips.duration' | t"
                              [required]="true"
                            />
                            <generic-input
                              [label]="'marketplace.offerForm.durationLabel' | t"
                              [labelHidden]="true"
                              type="text"
                              inputmode="numeric"
                              class="tpi-num"
                              [appCodeField]="digitChar"
                              [maxlength]="fieldLength.boostDuration"
                              [required]="true"
                              [value]="durationMinutes()"
                              (valueChange)="
                                onIntFieldChange('durationMinutes', durationMinutes, $event)
                              "
                              [error]="visibleError('durationMinutes', durationMinutesRawError())"
                            />
                          </div>
                        }
                        @if (boostMode() === 'PER_EXAM') {
                          <div class="tip-field">
                            <app-field-tip
                              [label]="'marketplace.offerForm.attemptsLabel' | t"
                              [tip]="'marketplace.offerForm.tips.attempts' | t"
                              [required]="true"
                            />
                            <generic-input
                              [label]="'marketplace.offerForm.attemptsLabel' | t"
                              [labelHidden]="true"
                              type="text"
                              inputmode="numeric"
                              class="tpi-num"
                              [appCodeField]="digitChar"
                              [maxlength]="fieldLength.attempts"
                              [required]="true"
                              [value]="attempts()"
                              (valueChange)="onIntFieldChange('attempts', attempts, $event)"
                              [error]="visibleError('attempts', attemptsRawError())"
                            />
                          </div>
                          <div class="tip-field">
                            <app-field-tip
                              [label]="'marketplace.offerForm.ruleLabel' | t"
                              [tip]="'marketplace.offerForm.tips.rule' | t"
                              [required]="true"
                            />
                            <generic-select
                              [label]="'marketplace.offerForm.ruleLabel' | t"
                              [labelHidden]="true"
                              [placeholder]="'marketplace.offerForm.rulePlaceholder' | t"
                              [required]="true"
                              [options]="consumptionRuleOptions()"
                              [value]="consumptionRule()"
                              (valueChange)="
                                onFieldChange('consumptionRule', consumptionRule, $event)
                              "
                              [error]="visibleError('consumptionRule', consumptionRuleRawError())"
                            />
                          </div>
                        }
                        <ng-container [ngTemplateOutlet]="challengeScopeFields" />
                      }
                    }
                  </div>
                }
              </fieldset>
            }
          }
        }

        @if (single() && typeChosen()) {
          <div class="single-extras">
            <generic-disclosure
              flush
              density="compact"
              [title]="'marketplace.offerForm.advanced.title' | t"
              [summary]="'marketplace.offerForm.advanced.optional' | t"
              [(open)]="advancedOpen"
            >
              <div class="tpi-form-grid advanced-grid">
                <ng-container [ngTemplateOutlet]="descriptionField" />
                <ng-container [ngTemplateOutlet]="durationFields" />
                <ng-container [ngTemplateOutlet]="activeField" />
              </div>
            </generic-disclosure>
            <generic-disclosure
              flush
              density="compact"
              [title]="'marketplace.offerForm.advanced.previewTitle' | t"
              [summary]="previewSummary()"
              [(open)]="previewOpen"
            >
              <ng-container [ngTemplateOutlet]="previewCard" />
            </generic-disclosure>
          </div>
        }

        <div class="offer-actions">
          <generic-button type="button" variant="ghost" [disabled]="saving()" (click)="onBack()">
            <!-- ui-kit#103: no arrow-left icon -->
            <svg class="icon" viewBox="0 0 24 24" aria-hidden="true">
              <path d="m12 19-7-7 7-7" />
              <path d="M19 12H5" />
            </svg>
            {{ backLabel() }}
          </generic-button>
          @if (footerError(); as message) {
            <span class="footer-err" role="alert">{{ message }}</span>
          }
          <generic-button
            class="next"
            type="submit"
            variant="primary"
            [disabled]="saving() || publishBlocked()"
          >
            {{ nextLabel() }}
            @if (!isLastStep()) {
              <!-- ui-kit#103: no arrow-right icon -->
              <svg class="icon" viewBox="0 0 24 24" aria-hidden="true">
                <path d="M5 12h14" />
                <path d="m12 5 7 7-7 7" />
              </svg>
            }
          </generic-button>
        </div>
      </form>

      @if (!single()) {
        <ng-container [ngTemplateOutlet]="previewCard" />
      }
    </div>

    <!-- AI credits: what the reserve would take from the course, or why it cannot be made. -->
    <ng-template #aiCreditsReserveNotice>
      @if (aiCreditsBlockMessage(); as message) {
        <generic-callout tone="danger" [title]="'marketplace.offerForm.aiCreditsPoolTitle' | t">
          {{ message }}
        </generic-callout>
      } @else if (aiCreditsReserveNote(); as note) {
        <p class="note" role="status" aria-live="polite">{{ note }}</p>
      }
    </ng-template>

    <!-- Challenge scope and exam flag: shared by shields and XP/coin boosts. -->
    <ng-template #challengeScopeFields>
      <div class="tip-field">
        <app-field-tip
          [label]="'marketplace.offerForm.whereTerm' | t"
          [tip]="'marketplace.offerForm.tips.where' | t"
          [required]="true"
        />
        <generic-select
          [label]="'marketplace.offerForm.whereTerm' | t"
          [labelHidden]="true"
          [placeholder]="'marketplace.offerForm.wherePlaceholder' | t"
          [required]="true"
          [options]="applicableChallengesOptions()"
          [value]="applicableChallenges()"
          (valueChange)="onFieldChange('applicableChallenges', applicableChallenges, $event)"
          [error]="visibleError('applicableChallenges', applicableChallengesRawError())"
        />
      </div>
      <!-- The question is the field's title with its "i", like the others; the switch answers it. -->
      <div class="tip-field">
        <app-field-tip
          [label]="'marketplace.offerForm.usableInExamsTerm' | t"
          [tip]="'marketplace.offerForm.tips.usableInExams' | t"
        />
        <generic-switch
          [label]="'marketplace.offerForm.usableInExamsSwitch' | t"
          [checked]="usableInExams()"
          (checkedChange)="usableInExams.set($event)"
        />
      </div>
    </ng-template>

    <ng-template #challengeScopeSummary>
      <div>
        <dt>{{ 'marketplace.offerForm.whereTerm' | t }}</dt>
        <dd>{{ applicableChallengesDisplay() }}</dd>
      </div>
      <div>
        <dt>{{ 'marketplace.offerForm.usableInExamsTerm' | t }}</dt>
        <dd>
          {{
            (usableInExams()
              ? 'marketplace.effect.usableInExams.yes'
              : 'marketplace.effect.usableInExams.no'
            ) | t
          }}
        </dd>
      </div>
    </ng-template>

    <ng-template #descriptionField>
      <generic-textarea
        class="tpi-full"
        [label]="'marketplace.offerForm.descriptionLabel' | t"
        [placeholder]="'marketplace.offerForm.descriptionPlaceholder' | t"
        [hint]="'marketplace.offerForm.optional' | t"
        [rows]="4"
        [maxLength]="500"
        [showCount]="true"
        [countLabel]="'marketplace.offerForm.descriptionCount' | t"
        [value]="customDescription()"
        (valueChange)="onFieldChange('customDescription', customDescription, $event)"
        [error]="visibleError('customDescription', customDescriptionRawError())"
      />
    </ng-template>

    <ng-template #durationFields>
      <fieldset class="duration-fields tpi-full" [attr.aria-labelledby]="legendId('4')">
        <legend class="duration-heading">
          <span [id]="legendId('4')">
            {{ 'marketplace.offerForm.duration.title' | t }}
          </span>
          <app-help-hint [topic]="helpTopics.offerDuration" />
        </legend>
        <div class="duration-row">
          <div class="duration-pick">
            <!-- Off: on sale until the cohort ends. On: a week from now, then movable. -->
            <generic-checkbox
              [label]="'marketplace.offerForm.duration.enable' | t"
              [description]="'marketplace.offerForm.duration.enableHint' | t"
              [checked]="expiryOn()"
              [disabled]="durationDisabled()"
              (checkedChange)="toggleExpiry($event)"
            />
            @if (expiryOn()) {
              <fieldset class="until-fields">
                <legend class="tpi-sr-only">
                  {{ 'marketplace.offerForm.duration.until' | t }}
                </legend>
                <div class="until-row">
                  <generic-date-field
                    [label]="'marketplace.offerForm.duration.untilDate' | t"
                    [min]="untilMin().slice(0, 10)"
                    [max]="untilMax().slice(0, 10)"
                    [disabled]="durationDisabled()"
                    [error]="untilDateError()"
                    [placeholder]="'common.dateField.placeholder' | t"
                    [pickerLabel]="'common.dateField.picker' | t"
                    [previousMonthLabel]="'common.dateField.previousMonth' | t"
                    [nextMonthLabel]="'common.dateField.nextMonth' | t"
                    [invalidLabel]="'common.dateField.invalid' | t"
                    [outOfRangeLabel]="'common.dateField.outOfRange' | t"
                    [locale]="i18n.locale()"
                    [value]="untilDate()"
                    (valueChange)="onUntilPartsChange($event, untilTime())"
                  />
                  <generic-time-field
                    [label]="'marketplace.offerForm.duration.untilTime' | t"
                    [disabled]="durationDisabled()"
                    [error]="untilTimeError()"
                    [hourLabel]="'marketplace.professor.auctions.form.hourLabel' | t"
                    [minuteLabel]="'marketplace.professor.auctions.form.minuteLabel' | t"
                    [value]="untilTime()"
                    (valueChange)="onUntilPartsChange(untilDate(), $event)"
                  />
                </div>
                <p class="note">{{ 'marketplace.offerForm.duration.untilHint' | t }}</p>
              </fieldset>
            }
          </div>
          <!-- What the picked time means, first, and the cohort limit it has to fit in. -->
          <div class="duration-context">
            @if (durationPreview(); as preview) {
              <p class="duration-preview">
                <generic-icon name="clock" [size]="16" />
                <span>{{ preview }}</span>
              </p>
            }
            <p class="cohort-context">
              <generic-icon name="calendar" [size]="14" />
              <span>{{ cohortDeadlineText() }}</span>
            </p>
          </div>
        </div>
        @if (showRestartQuestion()) {
          <!-- TODO(ui-kit#152): use an inline orientation when GenericRadioGroup supports it. -->
          <generic-card class="restart-card" padding="sm">
            <generic-radio-group
              name="restartPublication"
              [label]="'marketplace.offerForm.duration.restartQuestion' | t"
              [options]="restartOptions()"
              [value]="restartChoice()"
              (valueChange)="restartChoice.set($event ?? 'keep')"
            />
          </generic-card>
        }
      </fieldset>
    </ng-template>

    <ng-template #activeField>
      @if (!isExpired() && !aiCreditsCreate()) {
        <div class="active-field tpi-full">
          <div class="active-row">
            <generic-switch
              [label]="'marketplace.offerForm.activeLabel' | t"
              [hint]="'marketplace.offerForm.activeHint' | t"
              [checked]="active()"
              (checkedChange)="active.set($event)"
            />
          </div>
          @if (publicationExpiry(); as expiry) {
            <p class="note">
              {{ 'marketplace.offerForm.publishedUntil' | t: { date: expiry } }}
            </p>
          }
          @if (serverErrors()['active']; as activeError) {
            <p class="toggle-error" role="alert">{{ activeError }}</p>
          }
        </div>
      }
    </ng-template>

    <ng-template #previewCard>
      <app-offer-preview
        [offer]="previewView()"
        [namePending]="previewNamePending()"
        [showStock]="previewShowsStock()"
        [paused]="!active()"
        [description]="customDescription().trim()"
      >
        @if (isEdit() && initialValue(); as offer) {
          @if (offer.unitsSold > 0) {
            <generic-callout
              class="protected-stock"
              tone="info"
              [title]="'marketplace.offerForm.protectedStockTitle' | t"
            >
              <strong>
                {{
                  (offer.unitsSold === 1
                    ? 'marketplace.offerForm.soldOne'
                    : 'marketplace.offerForm.soldMany'
                  ) | t: { n: offer.unitsSold }
                }}.
              </strong>
              {{ 'marketplace.offerForm.protectedStockBody' | t }}
            </generic-callout>
          }
        }
      </app-offer-preview>
    </ng-template>
  `,
  styleUrl: './offer-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OfferFormComponent {
  private readonly legendPrefix = 'offer-form-legend-' + nextLegendGroup++;

  /** Id of the title of a group that has a help button: the group is named by it, not by the whole legend. */
  protected legendId(key: string): string {
    return this.legendPrefix + '-' + key;
  }

  protected readonly helpTopics = MARKETPLACE_HELP_TOPICS;
  protected readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly cohortEndDate = input<string | null>(null);
  readonly cohortName = input<string | null>(null);
  readonly mode = input<'create' | 'edit'>('create');
  /**
   * `steps` is the four-step wizard; `single` puts every section on one screen, for the side panel:
   * the type first and, once one is chosen, information, price and mechanics below it.
   */
  readonly layout = input<'steps' | 'single'>('steps');
  readonly initialValue = input<CourseCatalogManageOffer | undefined>(undefined);
  /** Base templates to curate from; only used in create mode (US-945). */
  readonly templates = input<BaseTemplate[]>([]);
  /** Field errors mapped from the backend's last problem+json response. */
  readonly serverErrors = input<Record<string, string>>({});
  /** A publish or save request is in flight: the final action waits for it. */
  readonly saving = input(false);
  /**
   * The AI credits template on screen is the mock of a review build: saving it creates nothing, so
   * the pool notice says that instead of "saved paused".
   */
  readonly aiCreditsSimulated = input(false);
  /**
   * Item type the single layout opens on when it can be sold, e.g. AI credits when the teacher
   * comes from Créditos. Falls back to the first type on offer; ignored when editing.
   */
  readonly preferredType = input<ItemType | null>(null);
  /**
   * What the course pool allows an AI credits package: the credits left to reserve and whether the
   * course may sell them. `null` while unknown, which blocks nothing.
   */
  readonly aiCreditsPool = input<AiCreditsPoolView | null>(null);
  /** The professor left the editor from the first step. */
  readonly cancelled = output<void>();
  readonly formSubmit = output<CatalogOfferPublishRequest | CatalogOfferUpdateRequest>();
  /** A new AI credits package: published in three steps, with the packages LLM reserves. */
  readonly aiCreditsPublish = output<AiCreditsPublishSubmit>();

  readonly isEdit = computed(() => this.mode() === 'edit');

  /**
   * tpi-market rejects `active: true` for an offer whose publication deadline
   * passed, and such an offer still reports `active = true`: the switch is
   * hidden and `active` is left out of the update so other edits still save.
   */
  readonly isExpired = computed(
    () =>
      this.isEdit() &&
      !!this.initialValue() &&
      publicationState(this.initialValue()!, this.now()) === 'EXPIRED',
  );
  readonly publicationExpiry = computed(() =>
    this.formatExpiry(
      this.initialValue()?.publicationExpiresAt ?? this.initialValue()?.publicationExpiredAt,
    ),
  );

  readonly single = computed(() => this.layout() === 'single');

  /** The "Más opciones" section of the single layout is open (description, expiry, state). */
  readonly advancedOpen = signal(false);
  /** The "Así lo ven tus alumnos" section of the single layout is open. */
  readonly previewOpen = signal(false);

  /** The closed preview says whose card it is. */
  readonly previewSummary = computed(() => this.customName().trim());

  /** The sections on screen: the active step, or in the single layout all of them in order. */
  readonly shownSteps = computed((): readonly StepId[] => {
    if (!this.single()) return [this.activeStepId()];
    // Editing cannot change the type; a new offer shows the rest once a type is picked.
    if (this.isEdit()) return ['general', 'pricing', 'mechanics'];
    return this.templateId() ? STEP_IDS : ['template'];
  });

  readonly activeStepId = signal<StepId>('template');
  readonly activeStepIndex = computed(() => STEP_IDS.indexOf(this.activeStepId()));
  /** Furthest step the professor has been on; going back keeps what the preview already revealed. */
  private readonly furthestStepIndex = linkedSignal<number, number>({
    source: this.activeStepIndex,
    computation: (index, previous) => Math.max(index, previous?.value ?? 0),
  });
  readonly isLastStep = computed(
    () => this.single() || this.activeStepIndex() === STEP_IDS.length - 1,
  );

  /** Done steps can be revisited; the ones still ahead are locked until "Siguiente" validates. */
  readonly formSteps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return STEP_IDS.map((id, index) => ({
      id,
      label: this.stepLabel(index),
      locked: index > this.activeStepIndex(),
    }));
  });

  /** Step-level message of the footer: the type step has no field to flag. */
  readonly stepMessage = signal('');
  readonly footerError = computed(
    () =>
      this.stepMessage() ||
      (this.activeStepId() === 'template' ? (this.serverErrors()['templateId'] ?? '') : ''),
  );

  /** Editing opens past the type step, which cannot be changed: nothing to go back to before it. */
  private readonly firstReachableIndex = computed(() => (this.isEdit() ? 1 : 0));

  readonly backLabel = computed(() => {
    this.i18n.lang();
    const index = this.activeStepIndex();
    return this.single() || index <= this.firstReachableIndex()
      ? this.i18n.t('marketplace.offerForm.cancel')
      : this.i18n.t('marketplace.offerForm.backTo', {
          step: this.stepLabel(index - 1).toLowerCase(),
        });
  });

  readonly nextLabel = computed(() => {
    this.i18n.lang();
    if (!this.isLastStep()) {
      return this.i18n.t('marketplace.offerForm.nextTo', {
        step: this.stepLabel(this.activeStepIndex() + 1).toLowerCase(),
      });
    }
    if (this.saving()) {
      return this.i18n.t(
        this.isEdit() ? 'marketplace.offerForm.saving' : 'marketplace.offerForm.publishing',
      );
    }
    return this.i18n.t(
      this.isEdit() ? 'marketplace.offerForm.saveChanges' : 'marketplace.offerForm.publish',
    );
  });

  private stepLabel(index: number): string {
    return this.i18n.t(`marketplace.offerForm.step.${STEP_IDS[index]}`);
  }

  /** The radio cards of the type step: every template, or just the type of the offer being edited. */
  readonly cards = computed<TemplateCard[]>(() => {
    this.i18n.lang();
    if (this.isEdit()) {
      const offer = this.initialValue();
      return offer
        ? [
            cardOf(
              this.i18n,
              offer.templateId,
              describeItemType(this.i18n, offer.itemType),
              undefined,
              offer.itemType,
              offer.icon.shape,
            ),
          ]
        : [];
    }
    // A new offer starts on shape 1, so every template is drawn with it. The AI credits type is
    // offered only while the course may sell credits.
    const noSales =
      this.aiCreditsPool()?.salesEnabled === false
        ? this.i18n.t('marketplace.offerForm.aiCreditsSalesDisabled')
        : undefined;
    return this.templates().map(t =>
      cardOf(
        this.i18n,
        t.templateId,
        t.name,
        t.description,
        t.itemType,
        1,
        t.itemType === 'AI_CREDITS' ? noSales : undefined,
      ),
    );
  });

  readonly applicableChallengesOptions = computed(() =>
    this.optionsOf('applicable', APPLICABLE_CHALLENGES_VALUES, 'applicableChallenges'),
  );
  readonly boostModeOptions = computed(() =>
    this.optionsOf('boostMode', BOOST_MODE_VALUES, 'boostMode'),
  );
  readonly consumptionRuleOptions = computed(() =>
    this.optionsOf('consumption', CONSUMPTION_RULE_VALUES, 'consumptionRule'),
  );

  /**
   * The options of a select, in the active language, limited to the values the template allows.
   * @param group the dictionary group holding the labels (`marketplace.offerForm.<group>.<value>`)
   * @param values every value the select knows
   * @param param the template parameter that may restrict them
   * @returns the options to show
   */
  private optionsOf(
    group: string,
    values: readonly string[],
    param: string,
  ): GenericSelectOption[] {
    this.i18n.lang();
    const allowed = this.paramFor(param)?.allowedValues;
    return values
      .filter(value => !allowed || allowed.includes(value))
      .map(value => ({ value, label: this.i18n.t(`marketplace.offerForm.${group}.${value}`) }));
  }

  readonly selectedTemplate = computed<BaseTemplate | undefined>(() =>
    this.templates().find(template => template.templateId === this.templateId()),
  );

  readonly templateId = signal('');
  /** Example name of the offer: the one of AI credits packages once that type is chosen. */
  protected readonly namePlaceholder = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.itemType() === 'AI_CREDITS'
        ? 'marketplace.offerForm.namePlaceholderAiCredits'
        : 'marketplace.offerForm.namePlaceholder',
    );
  });
  readonly itemType = signal<ItemType>('SHIELD');
  /** Kit sprite of the item type, whose shapes and colours the icon picker offers. */
  readonly itemKind = computed(() => TYPE_KINDS[this.itemType()]);
  protected readonly maxIconShape = computed(() => MAX_ICON_SHAPE[this.itemType()]);
  protected readonly iconVariants = computed(() => pickableIconVariants(this.itemType()));
  /** Picked icon shape (the kit `tier`); back to 1 whenever the item type changes. */
  readonly iconShape = linkedSignal<ItemType, number>({
    source: this.itemType,
    computation: () => 1,
  });
  /** Picked icon colour; back to `default` whenever the item type changes. */
  readonly iconVariant = linkedSignal<ItemType, ItemIconColor>({
    source: this.itemType,
    computation: () => 'default',
  });
  readonly customName = signal('');
  private readonly nameInput = viewChild<GenericInput>('nameInput');
  private readonly nameInputHost = viewChild('nameInput', { read: ElementRef });
  /** Native cap on the name field, so typing and paste stop at the backend maximum. */
  protected readonly maxNameLength = MAX_NAME_LENGTH;
  protected readonly fieldLength = MARKET_FIELD_LENGTH;
  protected readonly digitChar = DIGIT_CHAR;
  protected readonly packagesMaxDigits = MAX_PACKAGES_DIGITS;
  protected readonly maxPackagesText = this.format.number(MAX_AI_CREDITS_PACKAGES);
  protected readonly decimalChar = DECIMAL_CHAR;
  readonly customDescription = signal('');
  readonly coinPrice = signal('');
  private readonly coinPriceInput = viewChild<GenericInput>('coinPriceInput');
  readonly coinPriceField = new StrictIntField({
    value: this.coinPrice,
    inputRef: this.coinPriceInput,
    maxDigits: 6,
    fieldName: 'coinPrice',
    rawError: (): string => this.coinPriceRawError(),
    touch: (field: string): void => this.touch(field),
    visibleError: (field: string, raw: string): string => this.visibleError(field, raw),
    i18n: this.i18n,
    isAllowedSpecial: (value: string): boolean =>
      this.isEdit() &&
      isLegacyOfferPrice(this.initialValue()?.coinPrice) &&
      value === String(this.initialValue()?.coinPrice),
    extraGuidance: (rejection: string): string =>
      rejection ? this.i18n.t('marketplace.offerForm.error.priceRange') : '',
  });
  readonly coinPriceRejectionCause = this.coinPriceField.rejectionCause;
  readonly legacyCoinPriceIntact = computed(() => {
    const original = this.initialValue()?.coinPrice;
    return this.isEdit() && isLegacyOfferPrice(original) && this.coinPrice() === String(original);
  });
  readonly coinPriceRejection = this.coinPriceField.rejection;
  readonly coinPriceError = this.coinPriceField.error;
  readonly coinPriceFeedback = computed(() => {
    this.i18n.lang();
    if (this.coinPriceRejectionCause()) return '';
    return !this.coinPriceRawError() && Number(this.coinPrice()) === MAX_OFFER_COIN_PRICE
      ? this.i18n.t('marketplace.offerForm.priceMaxReached')
      : '';
  });
  readonly totalStock = signal('');
  /** AI credits only: packages LLM reserves for the offer. Never sent to Mercado as stock. */
  readonly packages = signal('');
  private readonly packagesInput = viewChild<GenericInput>('packagesInput');
  readonly packagesField = new StrictIntField({
    value: this.packages,
    inputRef: this.packagesInput,
    maxDigits: (): number => this.packagesMaxDigits,
    fieldName: 'packages',
    rawError: (): string => this.packagesRawError(),
    touch: (field: string): void => this.touch(field),
    visibleError: (field: string, raw: string): string => this.visibleError(field, raw),
    i18n: this.i18n,
    overLimitMessage: (): string =>
      this.i18n.t('marketplace.offerForm.error.valueOverLimit', { max: this.maxPackagesText }),
  });
  readonly packagesRejectionCause = this.packagesField.rejectionCause;
  readonly packagesRejection = this.packagesField.rejection;
  readonly packagesError = this.packagesField.error;
  /** Why the last keystroke or paste into the stock was refused; cleared on the next value. */
  readonly stockNotice = signal('');
  /** Keyboard duration fields retain the exact accepted text. */
  readonly publicationDays = signal('');
  readonly publicationHours = signal('');
  readonly publicationMinutes = signal('');
  readonly durationUnits = ['days', 'hours', 'minutes'] as const;
  readonly now = signal(new Date());
  /** Fixed reference for the date picker; the live validation clock must not move a selection. */
  private readonly publicationReference = signal(new Date());
  readonly durationSubmitError = signal(false);
  readonly remainingMinutes = computed(() =>
    remainingPublicationMinutes(this.cohortEndDate(), this.now()),
  );
  readonly durationDisabled = computed(
    () => this.isExpired() || this.remainingMinutes() < 1 || this.saving(),
  );
  readonly publicationDuration = computed(
    () =>
      Number(this.publicationDays()) * 1440 +
      Number(this.publicationHours()) * 60 +
      Number(this.publicationMinutes()),
  );
  /** The expiry the duration fields add up to, for the picker; '' while there is no own duration. */
  readonly publicationUntil = computed(() => {
    const total = this.publicationDuration();
    return total
      ? toLocalInput(new Date(this.publicationReference().getTime() + total * 60000))
      : '';
  });
  /** The picker's halves: a cleared half stays empty on screen while the expiry is dropped. */
  readonly untilDate = linkedSignal(() => this.publicationUntil().slice(0, 10));
  readonly untilTime = linkedSignal(() => this.publicationUntil().slice(11, 16));
  /** The expiry was switched on but its date or time is empty or already past: nothing valid to save. */
  readonly untilCleared = signal(false);
  private readonly untilPast = signal(false);
  readonly expiryOn = computed(() => this.publicationDuration() > 0 || this.untilCleared());
  protected readonly untilDateError = computed(() =>
    this.durationSubmitError() && this.untilCleared() && !this.untilDate()
      ? this.i18n.t('marketplace.offerForm.duration.untilRequired')
      : '',
  );
  protected readonly untilTimeError = computed(() => {
    if (this.untilPast()) return this.i18n.t('marketplace.offerForm.duration.untilPast');
    return this.durationSubmitError() && this.untilCleared() && !this.untilTime()
      ? this.i18n.t('marketplace.offerForm.duration.untilRequired')
      : '';
  });
  readonly untilMin = computed(() => toLocalInput(new Date(this.now().getTime() + 60000)));
  /** Last minute the offer can be on sale: the cohort's cutoff is exclusive. */
  readonly untilMax = computed(() => {
    const cutoff = cohortPublicationCutoff(this.cohortEndDate());
    return cutoff ? toLocalInput(new Date(cutoff.getTime() - 60000)) : '';
  });
  readonly durationChanged = computed(
    () =>
      this.isEdit() &&
      this.publicationDuration() !== (this.initialValue()?.publicationDurationMinutes ?? 0),
  );
  readonly hasRealChanges = computed(() => {
    const offer = this.initialValue();
    return (
      !!offer &&
      (this.customName().trim() !== offer.customName ||
        this.customDescription().trim() !== (offer.customDescription ?? '') ||
        Number(this.coinPrice()) !== offer.coinPrice ||
        !this.stockUnchanged() ||
        this.active() !== offer.active ||
        this.durationChanged())
    );
  });
  readonly showRestartQuestion = computed(
    () =>
      this.isEdit() &&
      this.hasRealChanges() &&
      !this.durationChanged() &&
      !!this.initialValue()?.publicationDurationMinutes &&
      !this.isExpired(),
  );
  readonly restartChoice = linkedSignal({
    source: this.showRestartQuestion,
    computation: () => 'keep',
  });
  readonly pausedBalance = computed(() => {
    this.i18n.lang();
    const balance = this.initialValue()?.publicationRemainingMinutes;
    return !this.isExpired() && this.isEdit() && !this.active() && balance
      ? this.durationText(balance)
      : undefined;
  });
  readonly cohortDeadlineText = computed(() => {
    this.i18n.lang();
    const cutoff = cohortPublicationCutoff(this.cohortEndDate());
    return cutoff
      ? this.i18n.t('marketplace.offerForm.duration.cohortEnd', {
          name: this.cohortName() ?? this.i18n.t('marketplace.manage.cohortFallback'),
          date: this.formatDurationDate(new Date(cutoff.getTime() - 60000)),
          remaining: this.durationText(this.remainingMinutes()),
        })
      : this.i18n.t('marketplace.offerForm.duration.cohortDateMissing');
  });
  readonly durationPreview = computed(() => {
    this.i18n.lang();
    const total = this.publicationDuration();
    if (!total) return this.i18n.t('marketplace.offerForm.duration.previewUntilCohort');
    return this.i18n.t(
      this.active()
        ? 'marketplace.offerForm.duration.previewActive'
        : 'marketplace.offerForm.duration.previewInactive',
      {
        duration: this.durationText(total),
        date: this.expiryAfter(total),
      },
    );
  });
  readonly restartOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    const balance = this.initialValue()?.publicationRemainingMinutes ?? 0;
    return [
      {
        value: 'keep',
        label: this.i18n.t('marketplace.offerForm.duration.keepCompact', {
          balance: this.durationText(balance),
          expiry: this.balanceExpiry(),
        }),
      },
      {
        value: 'restart',
        label: this.i18n.t(
          this.active()
            ? 'marketplace.offerForm.duration.restartCompact'
            : 'marketplace.offerForm.duration.restartPausedCompact',
          {
            duration: this.durationText(this.publicationDuration()),
            date: this.expiryAfter(this.publicationDuration()),
          },
        ),
      },
    ];
  });
  readonly durationChangeWarning = computed(() => {
    this.i18n.lang();
    const balance = this.durationText(this.initialValue()?.publicationRemainingMinutes ?? 0);
    if (!this.publicationDuration()) {
      const cutoff = cohortPublicationCutoff(this.cohortEndDate());
      return this.i18n.t('marketplace.offerForm.duration.changedUntilCohort', {
        balance,
        date: cutoff ? this.formatDurationDate(new Date(cutoff.getTime() - 60000)) : '',
      });
    }
    return this.i18n.t('marketplace.offerForm.duration.changed', {
      duration: this.durationText(this.publicationDuration()),
      balance,
      timing: this.restartTiming(),
    });
  });
  readonly active = signal(true);

  readonly charges = signal('');
  readonly applicableChallenges = signal('');
  readonly usableInExams = signal(true);
  readonly multiplier = signal('');
  readonly boostMode = signal('');
  readonly durationMinutes = signal('');
  readonly attempts = signal('');
  readonly consumptionRule = signal('');
  readonly livesGranted = signal('');
  readonly creditsQuantity = signal('');
  private readonly creditsQuantityInput = viewChild<GenericInput>('creditsQuantityInput');
  readonly creditsQuantityField = new StrictIntField({
    value: this.creditsQuantity,
    inputRef: this.creditsQuantityInput,
    maxDigits: (): number => this.fieldLength.aiCredits,
    fieldName: 'creditsQuantity',
    rawError: (): string => this.creditsQuantityRawError(),
    touch: (field: string): void => this.touch(field),
    visibleError: (field: string, raw: string): string => this.visibleError(field, raw),
    i18n: this.i18n,
    overLimitMessage: (): string =>
      this.i18n.t('marketplace.offerForm.error.valueOverLimit', {
        max: this.format.number(MAX_AI_CREDITS_PACKAGE),
      }),
  });
  readonly creditsQuantityRejectionCause = this.creditsQuantityField.rejectionCause;
  readonly creditsQuantityRejection = this.creditsQuantityField.rejection;
  readonly creditsQuantityError = this.creditsQuantityField.error;

  readonly touchedFields = signal<ReadonlySet<string>>(new Set());
  readonly submitAttempted = signal(false);

  readonly isBoost = computed(
    () => this.itemType() === 'BOOST_XP' || this.itemType() === 'BOOST_COINS',
  );

  /** Price of the chosen template, shown as the price field's example; `null` without a template. */
  readonly suggestedPrice = computed(() => {
    const template = this.templates().find(t => t.templateId === this.templateId());
    return template ? template.defaultCoinPrice : null;
  });

  /** The price field's example ("Ej. 400"), empty until a template is chosen. */
  readonly pricePlaceholder = computed(() => {
    this.i18n.lang();
    const n = this.suggestedPrice();
    return n === null ? '' : this.i18n.t('marketplace.offerForm.pricePlaceholder', { n });
  });

  readonly parsedCoinPrice = computed(() => {
    return this.legacyCoinPriceIntact() || isOfferPriceText(this.coinPrice())
      ? Number(this.coinPrice())
      : null;
  });

  /**
   * The effect line of the preview. A value the line is built on that is still empty leaves the
   * line out ('' ) instead of an invented one; a boost mode without its number just drops the mode.
   */
  readonly previewEffectSummary = computed(() => {
    this.i18n.lang();
    switch (this.itemType()) {
      case 'SHIELD': {
        const c = this.charges().trim();
        return c
          ? this.i18n.t(`marketplace.offerForm.${pluralKey('summaryShield', c)}`, { n: c })
          : '';
      }
      case 'BOOST_XP':
      case 'BOOST_COINS': {
        const raw = this.multiplier().trim();
        if (!raw) return '';
        const m = withOneDecimal(raw);
        let mode = '';
        const minutes = this.durationMinutes().trim();
        const attempts = this.attempts().trim();
        if (this.boostMode() === 'TTL' && minutes) {
          mode = this.i18n.t('marketplace.offerForm.summaryMinutes', { n: minutes });
        } else if (this.boostMode() === 'PER_EXAM' && attempts) {
          mode = this.i18n.t(`marketplace.offerForm.${pluralKey('summaryAttempts', attempts)}`, {
            n: attempts,
          });
        }
        const target = this.i18n.t(
          this.itemType() === 'BOOST_XP'
            ? 'marketplace.offerForm.summaryXp'
            : 'marketplace.offerForm.summaryCoins',
        );
        return this.i18n.t('marketplace.offerForm.summaryBoost', { target, factor: m, mode });
      }
      case 'LIFE': {
        const l = this.livesGranted().trim();
        return l
          ? this.i18n.t(`marketplace.offerForm.${pluralKey('summaryLife', l)}`, { n: l })
          : '';
      }
      case 'AI_CREDITS': {
        const c = this.creditsQuantity().trim();
        return c ? this.i18n.t('marketplace.offerForm.summaryAiCredits', { n: c }) : '';
      }
      default:
        return '';
    }
  });

  /** Preview: the name shows once the professor wrote one, also when an edit clears it. */
  readonly previewNamePending = computed(() => !this.customName().trim());

  /** Preview: the price and the stock show once pricing was reached or their field was touched. */
  private readonly pricingRevealed = computed(
    () => this.isEdit() || this.single() || this.furthestStepIndex() >= STEP_IDS.indexOf('pricing'),
  );
  readonly previewShowsPrice = computed(
    () => this.pricingRevealed() || this.touchedFields().has('coinPrice'),
  );
  readonly previewShowsStock = computed(
    () =>
      this.pricingRevealed() ||
      this.touchedFields().has('totalStock') ||
      this.touchedFields().has('packages'),
  );

  /** Preview: the effect shows once mechanics was reached or one of its fields was touched. */
  readonly previewShowsEffect = computed(() => {
    if (
      this.isEdit() ||
      this.single() ||
      this.furthestStepIndex() >= STEP_IDS.indexOf('mechanics')
    ) {
      return true;
    }
    const touched = this.touchedFields();
    return STEP_FIELDS.mechanics.some(field => touched.has(field));
  });

  /** Whether there is something to preview: a type is picked, or the offer already has one. */
  readonly typeChosen = computed(() => this.isEdit() || !!this.templateId());

  readonly mechanicsTitle = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`marketplace.offerForm.mechanicsTitle.${this.itemType()}`);
  });

  /**
   * The form state as the student's card draws it, resolved by the same view the
   * catalog uses so the preview cannot drift from it. Undefined until a type is chosen.
   */
  readonly previewView = computed<CatalogOfferView<number | null> | undefined>(() => {
    this.i18n.lang();
    if (!this.typeChosen()) {
      return undefined;
    }
    const offer = this.initialValue();
    const unitsSold = offer?.unitsSold ?? 0;
    const rawStock = this.totalStock().trim();
    // An AI credits offer has no stock of its own: its packages are what the card tells.
    const aiPackages = this.aiCreditsCreate();
    // Only a stock that passed validation is drawn; anything else is flagged, never guessed.
    const stockInvalid = aiPackages
      ? !!this.packages().trim() && !!this.packagesRawError()
      : !!rawStock && !!this.totalStockRawError();
    const totalStock = rawStock && !stockInvalid && !aiPackages ? Number(rawStock) : undefined;
    const view = toCatalogOfferView(
      this.i18n,
      {
        id: offer?.id ?? 0,
        courseId: offer?.courseId ?? '',
        templateId: this.templateId(),
        itemType: this.itemType(),
        customName: this.customName().trim(),
        coinPrice: this.previewShowsPrice() ? this.parsedCoinPrice() : null,
        totalStock,
        unitsSold,
        availableStock: totalStock === undefined ? undefined : Math.max(0, totalStock - unitsSold),
        packagesAvailable: aiPackages
          ? (this.packagesCount() ?? undefined)
          : offer?.packagesAvailable,
        active: true,
        configuration: this.buildConfiguration(),
        icon: { shape: this.iconShape(), variant: this.iconVariant() },
        effectSummary: this.previewShowsEffect() ? this.previewEffectSummary() : '',
      },
      'ACTIVE',
    );
    if (!stockInvalid) {
      return view;
    }
    const stock = { text: this.i18n.t('marketplace.offerForm.previewStockInvalid'), urgent: true };
    return { ...view, stock };
  });

  readonly applicableChallengesDisplay = computed(() => {
    this.i18n.lang();
    const val = this.applicableChallenges();
    return val && APPLICABLE_CHALLENGES_VALUES.includes(val)
      ? this.i18n.t(`marketplace.offerForm.applicable.${val}`)
      : val || this.i18n.t('marketplace.offerForm.allChallenges');
  });

  /** Read-only summary of the stored boost mode; shows only real values, never defaults. */
  readonly boostModeDisplay = computed(() => {
    this.i18n.lang();
    if (this.boostMode() === 'TTL') {
      const mins = this.durationMinutes().trim();
      return mins
        ? this.i18n.t('marketplace.offerForm.byTimeMinutes', { minutes: mins })
        : this.i18n.t('marketplace.offerForm.byTime');
    }
    if (this.boostMode() === 'PER_EXAM') {
      const atts = this.attempts().trim();
      const mode = atts
        ? this.i18n.t(
            atts === '1'
              ? 'marketplace.offerForm.perExamAttemptsOne'
              : 'marketplace.offerForm.perExamAttemptsMany',
            { n: atts },
          )
        : this.i18n.t('marketplace.offerForm.perExam');
      const rule = CONSUMPTION_RULE_VALUES.includes(this.consumptionRule())
        ? this.i18n.t(`marketplace.offerForm.consumption.${this.consumptionRule()}`)
        : undefined;
      return rule ? `${mode} · ${rule}` : mode;
    }
    return this.i18n.t('marketplace.offerForm.unspecified');
  });

  // --- Raw (client-side) validation, independent of touched/submitted state ---

  readonly templateIdError = computed(() => {
    this.i18n.lang();
    return !this.isEdit() && !this.templateId()
      ? this.i18n.t('marketplace.offerForm.error.template')
      : '';
  });

  /** Edit mode: the name still matches the loaded offer, so it is neither checked nor sent. */
  readonly nameUnchanged = computed(() => {
    const offer = this.initialValue();
    return this.isEdit() && !!offer && this.customName() === offer.customName;
  });

  readonly customNameRawError = computed(() => {
    this.i18n.lang();
    const value = this.customName();
    if (!value.trim()) return this.i18n.t('marketplace.offerForm.error.nameRequired');
    // A legacy name above the cap stays valid until it is renamed. The length is the
    // entered text's: the trim only happens when the request is built.
    if (!this.nameUnchanged() && value.length > MAX_NAME_LENGTH) {
      return this.i18n.t('marketplace.offerForm.error.nameTooLong', { max: MAX_NAME_LENGTH });
    }
    return '';
  });

  /**
   * Informational, not an error: a valid name of exactly the cap, where the native maxlength
   * silently stops typing and paste, intact or edited. Above the cap there is none: it is either
   * the too-long error or an intact legacy name, which stays exempt.
   */
  readonly nameLimitNotice = computed(() => {
    this.i18n.lang();
    if (this.customName().length !== MAX_NAME_LENGTH || this.customNameRawError()) return '';
    return this.i18n.t('marketplace.offerForm.nameLimitReached', { max: MAX_NAME_LENGTH });
  });

  readonly customDescriptionRawError = computed(() => {
    this.i18n.lang();
    const value = this.customDescription().trim();
    if (value.length > 500) return this.i18n.t('marketplace.offerForm.error.descriptionTooLong');
    return '';
  });

  readonly isGeneralStepValid = computed(
    () => !this.customNameRawError() && !this.customDescriptionRawError(),
  );

  readonly coinPriceRawError = computed(() => {
    this.i18n.lang();
    const raw = this.coinPrice();
    if (!raw) return this.i18n.t('marketplace.offerForm.error.priceRequired');
    return this.legacyCoinPriceIntact() || isOfferPriceText(raw)
      ? ''
      : this.i18n.t('marketplace.offerForm.error.priceRange');
  });

  /**
   * Editing, whether the stock still reads as the loaded offer's. An untouched stock is
   * not sent, so a legacy offer above the cap can keep it while other fields change.
   */
  readonly stockUnchanged = computed(() => {
    const offer = this.initialValue();
    if (!this.isEdit() || !offer) return false;
    const loaded = offer.totalStock !== undefined ? String(offer.totalStock) : '';
    return this.totalStock().trim() === loaded;
  });

  /**
   * The stock field's message: its validation or backend error stays visible, and a refused
   * keystroke or paste adds its reason after it instead of hiding it.
   */
  readonly stockError = computed(() =>
    [this.visibleError('totalStock', this.totalStockRawError()), this.stockNotice()]
      .filter(Boolean)
      .join(' '),
  );

  readonly totalStockRawError = computed(() => {
    this.i18n.lang();
    const raw = this.totalStock().trim();
    if (!raw || this.stockUnchanged()) return '';
    // Checked as text before `Number`: "1e2", "1.5" or "-1" must not pass as a valid number.
    if (!STOCK_PATTERN.test(raw)) return this.i18n.t('marketplace.offerForm.error.stockInvalid');
    const value = Number(raw);
    if (value < 1) return this.i18n.t('marketplace.offerForm.error.stockInvalid');
    if (value > MAX_TOTAL_STOCK) {
      return this.i18n.t('marketplace.offerForm.error.stockMax', { max: MAX_TOTAL_STOCK });
    }
    const unitsSold = this.initialValue()?.unitsSold;
    if (this.isEdit() && unitsSold !== undefined && value < unitsSold) {
      return this.i18n.t('marketplace.offerForm.error.stockBelowSold', { sold: unitsSold });
    }
    return '';
  });

  readonly publicationDurationRawError = computed(() => {
    this.i18n.lang();
    if (this.isExpired()) return '';
    for (const unit of this.durationUnits) {
      const error = this.durationError(unit, this.durationField(unit)());
      if (error) return error;
    }
    return '';
  });

  readonly chargesRawError = computed(() => {
    this.i18n.lang();
    if (this.isEdit() || this.itemType() !== 'SHIELD') return '';
    const raw = this.charges().trim();
    if (!raw) return this.i18n.t('marketplace.offerForm.error.chargesRequired');
    const value = Number(raw);
    const min = this.paramFor('charges')?.minValue ?? 1;
    return Number.isInteger(value) && value >= min && value <= MAX_ITEM_CHARGES
      ? ''
      : this.i18n.t('marketplace.offerForm.error.chargesInvalid', { min, max: MAX_ITEM_CHARGES });
  });

  readonly applicableChallengesRawError = computed(() => {
    this.i18n.lang();
    if (this.isEdit() || (this.itemType() !== 'SHIELD' && !this.isBoost())) return '';
    return this.applicableChallenges()
      ? ''
      : this.i18n.t('marketplace.offerForm.error.whereRequired');
  });

  readonly multiplierRawError = computed(() => {
    this.i18n.lang();
    if (this.isEdit() || !this.isBoost()) return '';
    const raw = this.multiplier().trim();
    if (!raw) return this.i18n.t('marketplace.offerForm.error.multiplierRequired');
    const value = Number(raw);
    if (Number.isFinite(value) && !isBoostMultiplierWithinCap(value)) {
      return this.i18n.t('marketplace.offerForm.error.multiplierMax', {
        max: MAX_BOOST_MULTIPLIER,
      });
    }
    // The template minValue is inclusive (tpi-market: "lowest accepted value", x1.10).
    const min = this.paramFor('multiplier')?.minValue;
    if (min === undefined) {
      return Number.isFinite(value) && value > 0
        ? ''
        : this.i18n.t('marketplace.offerForm.error.multiplierPositive');
    }
    return Number.isFinite(value) && value >= min
      ? ''
      : this.i18n.t('marketplace.offerForm.error.multiplierMin', {
          min: withOneDecimal(String(min)),
        });
  });

  readonly boostModeRawError = computed(() => {
    this.i18n.lang();
    if (this.isEdit() || !this.isBoost()) return '';
    return this.boostMode() ? '' : this.i18n.t('marketplace.offerForm.error.modeRequired');
  });

  readonly durationMinutesRawError = computed(() => {
    this.i18n.lang();
    if (this.isEdit() || !this.isBoost() || this.boostMode() !== 'TTL') return '';
    const raw = this.durationMinutes().trim();
    if (!raw) return this.i18n.t('marketplace.offerForm.error.durationRequired');
    const value = Number(raw);
    return Number.isInteger(value) && value > 0 && value <= MAX_BOOST_DURATION_MINUTES
      ? ''
      : this.i18n.t('marketplace.offerForm.error.durationInvalid', {
          max: MAX_BOOST_DURATION_MINUTES,
        });
  });

  readonly attemptsRawError = computed(() => {
    this.i18n.lang();
    if (this.isEdit() || !this.isBoost() || this.boostMode() !== 'PER_EXAM') return '';
    const raw = this.attempts().trim();
    if (!raw) return this.i18n.t('marketplace.offerForm.error.attemptsRequired');
    const value = Number(raw);
    return Number.isInteger(value) && value > 0 && value <= MAX_ITEM_ATTEMPTS
      ? ''
      : this.i18n.t('marketplace.offerForm.error.attemptsInvalid', { max: MAX_ITEM_ATTEMPTS });
  });

  readonly consumptionRuleRawError = computed(() => {
    this.i18n.lang();
    if (this.isEdit() || !this.isBoost() || this.boostMode() !== 'PER_EXAM') return '';
    return this.consumptionRule() ? '' : this.i18n.t('marketplace.offerForm.error.ruleRequired');
  });

  readonly livesGrantedRawError = computed(() => {
    this.i18n.lang();
    if (this.isEdit() || this.itemType() !== 'LIFE') return '';
    const raw = this.livesGranted().trim();
    if (!raw) return this.i18n.t('marketplace.offerForm.error.livesRequired');
    const value = Number(raw);
    return Number.isInteger(value) && value > 0 && value <= MAX_ITEM_LIVES
      ? ''
      : this.i18n.t('marketplace.offerForm.error.livesInvalid', { max: MAX_ITEM_LIVES });
  });

  /** Says what one purchase gives the student, with the typed amount once it is a valid one. */
  readonly aiCreditsHint = computed(() => {
    this.i18n.lang();
    const n = aiCreditsPackageOf(this.creditsQuantity());
    const limits = { step: AI_CREDITS_STEP, max: MAX_AI_CREDITS_PACKAGE };
    return n === null
      ? this.i18n.t('marketplace.offerForm.aiCreditsHint', limits)
      : this.i18n.t('marketplace.offerForm.aiCreditsHintValue', { n, ...limits });
  });

  /** A whole positive multiple of 10 up to the front-end ceiling, as tpi-market accepts it. */
  readonly creditsQuantityRawError = computed(() => {
    this.i18n.lang();
    if (this.isEdit() || this.itemType() !== 'AI_CREDITS') return '';
    const raw = this.creditsQuantity().trim();
    if (!raw) return this.i18n.t('marketplace.offerForm.error.aiCreditsRequired');
    if (/[^0-9]/.test(raw))
      return this.i18n.t('marketplace.offerForm.error.priceSpecialCharacters');
    return aiCreditsPackageOf(raw) !== null
      ? ''
      : this.i18n.t('marketplace.offerForm.error.aiCreditsInvalid', {
          step: AI_CREDITS_STEP,
          max: MAX_AI_CREDITS_PACKAGE,
        });
  });

  /** A new AI credits package: its stock is the packages LLM reserves, asked for here. */
  readonly aiCreditsCreate = computed(() => !this.isEdit() && this.itemType() === 'AI_CREDITS');

  /** The packages typed, once they are a valid amount. */
  readonly packagesCount = computed(() => aiCreditsPackagesOf(this.packages()));

  /** Required whole number from 1 to the quota ceiling. */
  readonly packagesRawError = computed(() => {
    this.i18n.lang();
    if (!this.aiCreditsCreate()) return '';
    const raw = this.packages().trim();
    if (!raw) return this.i18n.t('marketplace.offerForm.error.packagesRequired');
    if (/[^0-9]/.test(raw))
      return this.i18n.t('marketplace.offerForm.error.priceSpecialCharacters');
    return this.packagesCount() !== null
      ? ''
      : this.i18n.t('marketplace.offerForm.error.packagesInvalid', {
          max: this.format.number(MAX_AI_CREDITS_PACKAGES),
        });
  });

  /** Credits the typed package size and packages would take out of the course pool. */
  readonly aiCreditsReserve = computed(() =>
    aiCreditsReserveOf(aiCreditsPackageOf(this.creditsQuantity()), this.packagesCount()),
  );

  /** What stops an AI credits publication: a course that cannot sell credits or too big a reserve. */
  readonly aiCreditsBlock = computed(() =>
    this.aiCreditsCreate()
      ? aiCreditsBlockOf(
          this.aiCreditsPool() ?? { distributable: null, salesEnabled: undefined },
          this.aiCreditsReserve(),
        )
      : null,
  );

  /** The live message of {@link aiCreditsBlock}, in the active language. */
  readonly aiCreditsBlockMessage = computed(() => {
    this.i18n.lang();
    switch (this.aiCreditsBlock()) {
      case 'salesDisabled':
        return this.i18n.t('marketplace.offerForm.aiCreditsSalesDisabled');
      case 'exceeds':
        return this.i18n.t('marketplace.offerForm.aiCreditsReserveExceeds', {
          reserve: this.format.number(this.aiCreditsReserve() ?? 0),
          available: this.format.number(this.aiCreditsPool()?.distributable ?? 0),
        });
      default:
        return '';
    }
  });

  /** How much the course has to give and, once the amounts are valid, how much this takes. */
  readonly aiCreditsPoolText = computed(() => {
    this.i18n.lang();
    const distributable = this.aiCreditsPool()?.distributable;
    return distributable === null || distributable === undefined
      ? this.i18n.t('marketplace.offerForm.aiCreditsPool')
      : this.i18n.t('marketplace.offerForm.aiCreditsPoolAvailable', {
          available: this.format.number(distributable),
        });
  });

  readonly aiCreditsReserveNote = computed(() => {
    this.i18n.lang();
    const reserve = this.aiCreditsReserve();
    return reserve === null || this.aiCreditsBlock()
      ? ''
      : this.i18n.t('marketplace.offerForm.aiCreditsReserveInfo', {
          reserve: this.format.number(reserve),
        });
  });

  /** "Publicar" waits while the reserve cannot be made; the message above says why. */
  readonly publishBlocked = computed(() => this.isLastStep() && this.aiCreditsBlock() !== null);

  readonly isValid = computed(
    () =>
      !this.templateIdError() &&
      !this.customNameRawError() &&
      !this.customDescriptionRawError() &&
      !this.coinPriceRawError() &&
      !this.totalStockRawError() &&
      !this.packagesRawError() &&
      !this.publicationDurationRawError() &&
      !this.chargesRawError() &&
      !this.applicableChallengesRawError() &&
      !this.multiplierRawError() &&
      !this.boostModeRawError() &&
      !this.durationMinutesRawError() &&
      !this.attemptsRawError() &&
      !this.consumptionRuleRawError() &&
      !this.livesGrantedRawError() &&
      !this.creditsQuantityRawError(),
  );

  private readonly rawErrors = computed<Record<string, string>>(() => ({
    templateId: this.templateIdError(),
    customName: this.customNameRawError(),
    customDescription: this.customDescriptionRawError(),
    coinPrice: this.coinPriceRawError(),
    totalStock: this.totalStockRawError(),
    packages: this.packagesRawError(),
    publicationDurationMinutes: this.publicationDurationRawError(),
    charges: this.chargesRawError(),
    applicableChallenges: this.applicableChallengesRawError(),
    multiplier: this.multiplierRawError(),
    boostMode: this.boostModeRawError(),
    durationMinutes: this.durationMinutesRawError(),
    attempts: this.attemptsRawError(),
    consumptionRule: this.consumptionRuleRawError(),
    livesGranted: this.livesGrantedRawError(),
    creditsQuantity: this.creditsQuantityRawError(),
  }));

  /** Every editable field, to tell whether the form differs from how it started. */
  private readonly snapshot = computed(() =>
    JSON.stringify([
      this.templateId(),
      this.itemType(),
      this.iconShape(),
      this.iconVariant(),
      this.customName(),
      this.customDescription(),
      this.coinPrice(),
      this.totalStock(),
      this.packages(),
      this.publicationDays(),
      this.publicationHours(),
      this.publicationMinutes(),
      this.active(),
      this.charges(),
      this.applicableChallenges(),
      this.multiplier(),
      this.boostMode(),
      this.durationMinutes(),
      this.attempts(),
      this.consumptionRule(),
      this.livesGranted(),
      this.creditsQuantity(),
      this.restartChoice(),
    ]),
  );
  /** The snapshot the form started with: the defaults, or the loaded offer. */
  private readonly pristine = signal(this.snapshot());
  /** True while the form differs from its initial value (the loaded offer when editing). */
  readonly isDirty = computed(() => this.snapshot() !== this.pristine());

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  constructor() {
    const clock = setInterval(() => this.now.set(new Date()), 30000);
    inject(DestroyRef).onDestroy(() => clearInterval(clock));
    effect(() => {
      const offer = this.initialValue();
      if (!offer) return;
      untracked(() => {
        this.applyInitialValue(offer);
        this.pristine.set(this.snapshot());
      });
    });

    // The single layout opens with the first type on offer already chosen, so the rest of the form
    // is there from the start. It is the form's own starting point, not an edit: the form stays clean.
    effect(() => {
      if (!this.single() || this.isEdit() || this.templateId()) return;
      const available = this.cards().filter(card => !card.unavailableReason);
      const preferred = this.preferredType();
      const first =
        available.find(
          card =>
            preferred !== null &&
            this.templates().find(t => t.templateId === card.id)?.itemType === preferred,
        ) ?? available[0];
      if (!first) return;
      untracked(() => {
        const template = this.templates().find(t => t.templateId === first.id);
        if (!template) return;
        this.templateId.set(template.templateId);
        this.itemType.set(template.itemType);
        this.applyDefaultConfiguration(template);
        this.pristine.set(this.snapshot());
      });
    });

    // Edit mode opens on the information step: the type is already chosen and cannot change.
    effect(() => {
      const isEdit = this.isEdit();
      untracked(() => {
        if (isEdit && this.activeStepId() === 'template') {
          this.activate('general');
        }
      });
    });

    // A field the backend rejected may live on another step than the one on screen.
    effect(() => {
      const errors = this.serverErrors();
      untracked(() => {
        this.revealAdvanced(Object.keys(errors));
        const step = STEP_IDS.find(id => STEP_FIELDS[id].some(field => errors[field]));
        if (step) {
          this.activate(step);
        }
      });
    });
  }

  /** Takes the current values as the saved ones, so the form stops counting as dirty. */
  markSaved(): void {
    this.pristine.set(this.snapshot());
  }

  /** Shows a field's error only once it has been touched or a submit was attempted. */
  visibleError(field: string, rawError: string): string {
    const serverError = this.serverErrors()[field];
    if (this.submitAttempted() || this.touchedFields().has(field)) {
      return rawError || serverError || '';
    }
    return serverError ?? '';
  }

  private touch(field: string): void {
    if (this.touchedFields().has(field)) return;
    this.touchedFields.update(set => new Set(set).add(field));
  }

  onNameChange(value: string): void {
    this.touch('customName');
    const capped =
      value.length > MAX_NAME_LENGTH && !this.nameUnchanged()
        ? value.slice(0, MAX_NAME_LENGTH)
        : value;
    this.customName.set(capped);
    if (capped !== value) {
      this.nameInput()?.value.set(capped);
      const native = (
        this.nameInputHost()?.nativeElement as HTMLElement | undefined
      )?.querySelector<HTMLInputElement>('input');
      if (native) native.value = capped;
    }
  }

  /**
   * One half of the expiry picker changed. An empty half, or a moment that is not at least a
   * minute ahead, drops the expiry instead of keeping the previous one behind an empty field.
   */
  onUntilPartsChange(date: string, time: string): void {
    this.untilDate.set(date);
    this.untilTime.set(time);
    const now = new Date();
    const target = date && time ? new Date(`${date}T${time}`).getTime() : NaN;
    const past = !Number.isNaN(target) && target < now.getTime() + 60000;
    this.untilPast.set(past);
    if (Number.isNaN(target) || past) {
      this.clearUntil();
      this.untilCleared.set(true);
      this.untilDate.set(date);
      this.untilTime.set(time);
      return;
    }
    this.untilCleared.set(false);
    this.onUntilChange(`${date}T${time}`);
  }

  onFieldChange(field: string, target: WritableSignal<string>, value: string): void {
    this.touch(field);
    target.set(value);
  }

  /** Keeps digits and a single `.` so a decimal typed into an integer field surfaces
   *  as a validation error instead of being silently rounded away (e.g. `2.5` -> `25`). */
  onIntFieldChange(field: string, target: WritableSignal<string>, value: string): void {
    this.touch(field);
    target.set(value.replace(/-/g, '').replace(/[^0-9.]/g, ''));
  }

  onDecimalFieldChange(field: string, target: WritableSignal<string>, value: string): void {
    this.touch(field);
    let clean = value
      .replace(/-/g, '')
      .replace(/[^0-9.,]/g, '')
      .replace(',', '.');
    const parts = clean.split('.');
    if (parts.length > 2) {
      clean = parts[0] + '.' + parts.slice(1).join('');
    }
    target.set(clean);
  }

  /** On leaving a decimal field, shows it with at least one decimal ("2" → "2.0"). */
  onDecimalFieldBlur(target: WritableSignal<string>): void {
    target.set(withOneDecimal(target()));
  }

  durationField(unit: 'days' | 'hours' | 'minutes'): WritableSignal<string> {
    return unit === 'days'
      ? this.publicationDays
      : unit === 'hours'
        ? this.publicationHours
        : this.publicationMinutes;
  }

  private durationError(unit: 'days' | 'hours' | 'minutes', value: string): string {
    const max = unit === 'hours' ? 23 : unit === 'minutes' ? 59 : Number.MAX_SAFE_INTEGER;
    if (!/^[0-9]*$/.test(value) || !Number.isSafeInteger(Number(value))) {
      return this.i18n.t('marketplace.offerForm.duration.wholeNumbers');
    }
    if (Number(value) > max) {
      return this.i18n.t('marketplace.offerForm.duration.range', { max });
    }
    const total = this.durationUnits.reduce(
      (sum, key) =>
        sum +
        Number(key === unit ? value : this.durationField(key)()) *
          (key === 'days' ? 1440 : key === 'hours' ? 60 : 1),
      0,
    );
    // Evaluate the proposed total so replacing text with the unchanged configured duration
    // can preserve the balance, even if that original duration now exceeds the cohort limit.
    const requiresCohortLimit =
      !this.isEdit() ||
      total !== (this.initialValue()?.publicationDurationMinutes ?? 0) ||
      this.restartChoice() === 'restart';
    return requiresCohortLimit && total > this.remainingMinutes()
      ? this.i18n.t('marketplace.offerForm.duration.overCutoffInsertion', {
          remaining: this.durationText(this.remainingMinutes()),
        })
      : '';
  }

  /**
   * The picker chose an expiry: the duration fields become the minutes from now to it, rounded up
   * so the picker shows the same minute back, and never past the cohort's limit. The picker is
   * `''` while only the date or only the time is set, which says nothing, so it is ignored.
   */
  onUntilChange(value: string): void {
    const now = new Date();
    this.now.set(now);
    const target = value ? new Date(value).getTime() : NaN;
    if (this.durationDisabled() || Number.isNaN(target)) return;
    this.setPublicationMinutes(
      Math.min(Math.ceil((target - now.getTime()) / 60000), this.remainingMinutes()),
      now,
    );
  }

  /** The checkbox gives the offer its own expiry, a week from now (or the cohort's limit), or drops it. */
  toggleExpiry(on: boolean): void {
    this.untilCleared.set(false);
    this.untilPast.set(false);
    if (!on) {
      this.clearUntil();
      return;
    }
    const now = new Date();
    this.now.set(now);
    if (this.durationDisabled()) return;
    this.setPublicationMinutes(Math.min(WEEK_MINUTES, this.remainingMinutes()), now);
  }

  /** Sets the own duration, read from `now`: the picker shows the expiry from that moment. */
  private setPublicationMinutes(minutes: number, now: Date): void {
    if (minutes < 1) return;
    this.publicationReference.set(now);
    const part = (n: number): string => (n ? String(n) : '');
    this.publicationDays.set(part(Math.floor(minutes / 1440)));
    this.publicationHours.set(part(Math.floor((minutes % 1440) / 60)));
    this.publicationMinutes.set(part(minutes % 60));
    this.durationSubmitError.set(false);
  }

  /** Back to no own expiry: the offer is available until the cohort ends. */
  clearUntil(): void {
    this.now.set(new Date());
    this.publicationDays.set('');
    this.publicationHours.set('');
    this.publicationMinutes.set('');
    this.durationSubmitError.set(false);
  }

  private formatDurationDate(date: Date): string {
    return this.format.dateTime(date);
  }

  private durationText(minutes: number): string {
    return this.i18n.t('marketplace.offerForm.duration.units', {
      days: Math.floor(minutes / 1440),
      hours: Math.floor((minutes % 1440) / 60),
      minutes: minutes % 60,
    });
  }

  /**
   * A deadline as the form shows it: one that reaches the cohort's exclusive cutoff reads as
   * the last minute on sale, the same instant `cohortDeadlineText` shows.
   */
  private formatExpiry(expiresAt: string | Date | null | undefined): string {
    const shown = publicationExpiryForDisplay(expiresAt, this.cohortEndDate());
    return shown ? this.formatDurationDate(shown) : '';
  }

  private expiryAfter(minutes: number): string {
    return this.formatExpiry(new Date(this.now().getTime() + minutes * 60000));
  }

  private balanceExpiry(): string {
    return this.active() && this.initialValue()?.publicationExpiresAt
      ? this.formatExpiry(this.initialValue()?.publicationExpiresAt)
      : this.active()
        ? this.expiryAfter(this.initialValue()?.publicationRemainingMinutes ?? 0)
        : this.i18n.t('marketplace.offerForm.duration.fromActivation');
  }

  private restartTiming(): string {
    return this.active()
      ? this.i18n.t('marketplace.offerForm.duration.fromSave', {
          date: this.expiryAfter(this.publicationDuration()),
        })
      : this.i18n.t('marketplace.offerForm.duration.fromActivation');
  }

  /** Stores the stock exactly as written: a bad value is flagged by validation, never rewritten. */
  onStockChange(value: string): void {
    this.touch('totalStock');
    this.stockNotice.set('');
    this.totalStock.set(value);
  }

  /**
   * Refuses a keystroke that would put a non-digit, or more than MAX_STOCK_DIGITS digits, into
   * the stock, and says why. Editing keys (Backspace, arrows, Tab...) and shortcuts such as Ctrl+V pass.
   */
  onStockKeydown(event: KeyboardEvent): void {
    if (event.key.length !== 1 || event.ctrlKey || event.metaKey || event.altKey) {
      return;
    }
    if (!/^[0-9]$/.test(event.key)) {
      this.refuseStockInput(event, 'stockDigitsOnly');
      return;
    }
    if (this.stockAfterInsert(event.target, event.key).length > MAX_STOCK_DIGITS) {
      this.refuseStockInput(event, 'stockMaxDigits');
    }
  }

  /**
   * Rejects a paste whole when the stock it would leave has a non-digit or more than
   * MAX_STOCK_DIGITS digits: the previous value stays and the reason is shown. Nothing is trimmed to fit.
   */
  onStockPaste(event: ClipboardEvent): void {
    const pasted = event.clipboardData?.getData('text') ?? '';
    const next = this.stockAfterInsert(event.target, pasted);
    if (!/^[0-9]*$/.test(next) || next.length > MAX_STOCK_DIGITS) {
      this.refuseStockInput(event, 'stockPasteRejected');
    }
  }

  /** The stock text once `inserted` replaces the input's current selection (or is appended). */
  private stockAfterInsert(target: EventTarget | null, inserted: string): string {
    if (!(target instanceof HTMLInputElement)) {
      return this.totalStock() + inserted;
    }
    const value = target.value;
    const start = target.selectionStart ?? value.length;
    const end = target.selectionEnd ?? start;
    return value.slice(0, start) + inserted + value.slice(end);
  }

  private refuseStockInput(
    event: Event,
    reason: 'stockDigitsOnly' | 'stockMaxDigits' | 'stockPasteRejected',
  ): void {
    event.preventDefault();
    this.stockNotice.set(
      this.i18n.t(`marketplace.offerForm.error.${reason}`, {
        digits: MAX_STOCK_DIGITS,
        max: MAX_TOTAL_STOCK,
      }),
    );
  }

  onTemplateChange(templateId: string | undefined): void {
    this.touch('templateId');
    this.stepMessage.set('');
    this.templateId.set(templateId ?? '');
    const template = this.templates().find(t => t.templateId === templateId);
    if (!template) return;

    this.itemType.set(template.itemType);
    // The price is not filled in for the professor: the card preview stays blank until they type
    // it, and the template's price only shows as the field's example (`suggestedPrice`).
    this.applyDefaultConfiguration(template);
  }

  /**
   * Seeds the mechanics fields from the template defaults. The branch is taken
   * from the template item type, not from the configuration: the backend sends
   * `defaultConfiguration` without an `itemType` discriminator and fills every
   * field that does not apply with `null`.
   *
   * @param template base template the professor just picked
   */
  private applyDefaultConfiguration(template: BaseTemplate): void {
    const config = template.defaultConfiguration;

    switch (template.itemType) {
      case 'SHIELD':
        this.charges.set(toFieldValue(config.charges));
        this.applicableChallenges.set(toFieldValue(config.applicableChallenges));
        this.usableInExams.set(config.usableInExams ?? true);
        break;
      case 'LIFE':
        this.livesGranted.set(toFieldValue(config.livesGranted));
        break;
      case 'AI_CREDITS':
        this.creditsQuantity.set(toFieldValue(config.creditsQuantity));
        break;
      case 'BOOST_XP':
      case 'BOOST_COINS':
        this.multiplier.set(withOneDecimal(toFieldValue(config.multiplier)));
        this.boostMode.set(toFieldValue(config.boostMode));
        this.durationMinutes.set(toFieldValue(config.durationMinutes));
        this.attempts.set(toFieldValue(config.attempts));
        this.consumptionRule.set(toFieldValue(config.consumptionRule));
        // Templates published before the boost scope existed send no value: tpi-market's default.
        this.applicableChallenges.set(toFieldValue(config.applicableChallenges ?? 'ALL'));
        this.usableInExams.set(config.usableInExams ?? true);
        break;
    }
  }

  onBoostModeChange(mode: string): void {
    this.touch('boostMode');
    this.boostMode.set(mode);
    if (mode === 'TTL') {
      this.attempts.set('');
      this.consumptionRule.set('');
    } else if (mode === 'PER_EXAM') {
      this.durationMinutes.set('');
    }
  }

  /** Fields of a step whose current value breaks a rule, in the order they appear. */
  private invalidFields(step: StepId): string[] {
    const errors = this.rawErrors();
    return STEP_FIELDS[step].filter(field => !!errors[field]);
  }

  private activate(step: StepId): void {
    this.stepMessage.set('');
    this.activeStepId.set(step);
  }

  private invalidSelector(): string {
    return this.single() ? FOCUS_INVALID_SINGLE : FOCUS_INVALID;
  }

  private focus(selector: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus(), {
      injector: this.injector,
    });
  }

  /** Fields that live in "Más opciones" of the single layout: a problem there opens it. */
  private revealAdvanced(fields: readonly string[]): void {
    if (this.single() && fields.some(field => ADVANCED_FIELDS.includes(field))) {
      this.advancedOpen.set(true);
    }
  }

  /** Lands on a step whose fields are invalid and makes the problem visible: messages and focus. */
  private reveal(step: StepId): void {
    this.revealAdvanced(this.invalidFields(step));
    this.activate(step);
    this.invalidFields(step).forEach(field => this.touch(field));
    if (step === 'template') {
      this.stepMessage.set(this.i18n.t('marketplace.offerForm.noType'));
    }
    this.focus(this.invalidSelector());
  }

  /**
   * Moves to a step. Going back is always allowed; going ahead stops at the first
   * step in between that is not valid yet, and shows what is wrong with it.
   */
  goToStep(target: StepId): void {
    const to = STEP_IDS.indexOf(target);
    for (let i = this.activeStepIndex(); i < to; i++) {
      if (this.invalidFields(STEP_IDS[i]).length) {
        this.reveal(STEP_IDS[i]);
        return;
      }
    }
    this.activate(target);
  }

  onStepClick(event: { step: GenericStep; index: number }): void {
    this.goToStep(event.step.id as StepId);
  }

  onBack(): void {
    const index = this.activeStepIndex();
    if (this.single() || index <= this.firstReachableIndex()) {
      this.cancelled.emit();
      return;
    }
    this.activate(STEP_IDS[index - 1]);
  }

  /** "Siguiente" and Enter: validates the step on screen, then moves on or, on the last one, submits. */
  onNext(event: Event): void {
    event.preventDefault();
    if (this.saving()) {
      return;
    }
    this.now.set(new Date());
    if (
      this.remainingMinutes() < 1 ||
      (!this.isExpired() && this.publicationDurationRawError()) ||
      this.untilCleared()
    ) {
      this.durationSubmitError.set(true);
      this.revealAdvanced(['publicationDurationMinutes']);
      this.activate('pricing');
      this.submitAttempted.set(true);
      this.focus(this.invalidSelector());
      return;
    }
    this.durationSubmitError.set(false);
    const step = this.activeStepId();
    // A refused coin price keystroke can leave a legacy price the professor did not type: moving
    // on would carry it into the offer, so say what was rejected first. Packages and credits
    // have no such gate: `invalidFields` already validates their value.
    if ((step === 'pricing' || this.single()) && this.coinPriceRejectionCause()) {
      this.reveal(this.single() ? 'pricing' : step);
      return;
    }
    if (this.invalidFields(step).length) {
      this.reveal(step);
      return;
    }
    if (!this.isLastStep()) {
      this.activate(STEP_IDS[this.activeStepIndex() + 1]);
      this.focus(FOCUS_FIRST);
      return;
    }

    this.submitAttempted.set(true);
    const firstInvalid = STEP_IDS.find(id => this.invalidFields(id).length);
    if (firstInvalid) {
      this.reveal(firstInvalid);
      return;
    }
    if (this.isEdit()) {
      this.formSubmit.emit(this.buildUpdateRequest());
      return;
    }
    const packages = this.packagesCount();
    if (this.aiCreditsCreate() && !this.aiCreditsSimulated() && packages !== null) {
      // Enter can submit while the button is disabled: the reserve check holds here too.
      if (this.aiCreditsBlock()) return;
      this.aiCreditsPublish.emit({ request: this.buildPublishRequest(), packages });
      return;
    }
    this.formSubmit.emit(this.buildPublishRequest());
  }

  private paramFor(name: string): TemplateParameter | undefined {
    return this.selectedTemplate()?.parameters.find(param => param.name === name);
  }

  private applyInitialValue(offer: CourseCatalogManageOffer): void {
    this.templateId.set(offer.templateId);
    this.itemType.set(offer.itemType);
    this.iconShape.set(offer.icon.shape);
    this.iconVariant.set(offer.icon.variant);
    this.customName.set(offer.customName);
    this.customDescription.set(offer.customDescription ?? '');
    this.coinPrice.set(String(offer.coinPrice));
    this.totalStock.set(offer.totalStock !== undefined ? String(offer.totalStock) : '');
    this.active.set(offer.active);
    const duration = offer.publicationDurationMinutes;
    this.publicationReference.set(new Date());
    this.publicationDays.set(duration == null ? '' : String(Math.floor(duration / 1440)));
    this.publicationHours.set(duration == null ? '' : String(Math.floor((duration % 1440) / 60)));
    this.publicationMinutes.set(duration == null ? '' : String(duration % 60));

    const config = offer.configuration;
    if (config.itemType === 'SHIELD') {
      this.charges.set(String(config.charges));
      this.applicableChallenges.set(config.applicableChallenges);
      this.usableInExams.set(config.usableInExams ?? true);
    } else if (config.itemType === 'LIFE') {
      this.livesGranted.set(String(config.livesGranted));
    } else if (config.itemType === 'AI_CREDITS') {
      this.creditsQuantity.set(String(config.creditsQuantity));
    } else if (config.itemType === 'ROBOT_SKIN') {
      // A skin has no parameters: the form does not edit it.
      return;
    } else {
      this.multiplier.set(withOneDecimal(String(config.multiplier)));
      this.boostMode.set(config.boostMode);
      this.durationMinutes.set(
        config.durationMinutes !== undefined ? String(config.durationMinutes) : '',
      );
      this.attempts.set(config.attempts !== undefined ? String(config.attempts) : '');
      this.consumptionRule.set(config.consumptionRule ?? '');
      this.applicableChallenges.set(config.applicableChallenges ?? 'ALL');
      this.usableInExams.set(config.usableInExams ?? true);
    }
  }

  buildConfiguration(): CatalogOfferConfiguration {
    const itemType = this.itemType();
    switch (itemType) {
      case 'SHIELD':
        return {
          itemType,
          charges: Number(this.charges()),
          applicableChallenges:
            this.applicableChallenges() as ShieldConfiguration['applicableChallenges'],
          usableInExams: this.usableInExams(),
        };
      case 'LIFE':
        return { itemType, livesGranted: Number(this.livesGranted()) };
      case 'AI_CREDITS':
        return { itemType, creditsQuantity: Number(this.creditsQuantity()) };
      case 'ROBOT_SKIN':
        return { itemType };
      case 'BOOST_XP':
      case 'BOOST_COINS': {
        const mode = this.boostMode() as BoostConfiguration['boostMode'];
        return {
          itemType,
          multiplier: Number(this.multiplier()),
          boostMode: mode,
          durationMinutes:
            mode === 'TTL' && this.durationMinutes().trim()
              ? Number(this.durationMinutes())
              : undefined,
          attempts:
            mode === 'PER_EXAM' && this.attempts().trim() ? Number(this.attempts()) : undefined,
          consumptionRule:
            mode === 'PER_EXAM'
              ? (this.consumptionRule() as BoostConfiguration['consumptionRule'])
              : undefined,
          applicableChallenges:
            this.applicableChallenges() as BoostConfiguration['applicableChallenges'],
          usableInExams: this.usableInExams(),
        };
      }
    }
  }

  buildPublishRequest(): CatalogOfferPublishRequest {
    return {
      templateId: this.templateId(),
      itemType: this.itemType(),
      customName: this.customName().trim(),
      customDescription: this.customDescription().trim() || undefined,
      coinPrice: Number(this.coinPrice()),
      // An AI credits offer is unlimited in Mercado: its real limit is the LLM quota.
      totalStock: this.aiCreditsCreate()
        ? null
        : this.totalStock().trim()
          ? Number(this.totalStock())
          : undefined,
      active: this.active(),
      publicationDurationMinutes: this.publicationDuration(),
      configuration: this.buildConfiguration(),
      iconShape: this.iconShape(),
      iconVariant: this.iconVariant(),
    };
  }

  buildUpdateRequest(): CatalogOfferUpdateRequest {
    const raw = this.totalStock().trim();
    return {
      publicationDurationMinutes: this.publicationDuration(),
      ...(this.showRestartQuestion() && this.restartChoice() === 'restart'
        ? { restartPublication: true }
        : {}),
      // An untouched name is left out so the backend keeps it (legacy names above 50 too).
      ...(this.nameUnchanged() ? {} : { customName: this.customName().trim() }),
      // "" clears the description on the backend; `undefined` would leave it unchanged.
      customDescription: this.customDescription().trim(),
      ...(this.legacyCoinPriceIntact() ? {} : { coinPrice: Number(this.coinPrice()) }),
      // An untouched stock is left out so the backend keeps it (legacy stocks above 500 too).
      ...(this.stockUnchanged()
        ? {}
        : raw
          ? { totalStock: Number(raw), unlimitedStock: false }
          : { unlimitedStock: true }),
      // Check the submission instant, including deadlines reached since the last clock tick.
      ...(this.initialValue()?.publicationExpiredAt ||
      isPublicationExpired(this.initialValue()?.publicationExpiresAt)
        ? {}
        : { active: this.active() }),
      // Always sent: the icon can change even after sales.
      iconShape: this.iconShape(),
      iconVariant: this.iconVariant(),
    };
  }
}
