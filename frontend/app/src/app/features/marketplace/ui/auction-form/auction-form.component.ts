import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  TemplateRef,
  afterNextRender,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  viewChildren,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericDateField,
  GenericDisclosure,
  GenericInput,
  GenericOptionCard,
  GenericOptionCards,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSearchField,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSelect,
  GenericSelectOption,
  GenericStep,
  GenericStepper,
  GenericSwitch,
  GenericTextarea,
  GenericTimeField,
  type ItemKind,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { ApplicableChallenges, ItemType } from '../../data-access/catalog-manage.models';
import {
  LOT_ICON_CHOICE_AVAILABLE,
  MAX_ICON_SHAPE,
  pickableIconVariants,
} from '../../data-access/item-icon';
import {
  AUCTION_FORM_STEPS,
  AuctionFormErrors,
  AuctionFormValue,
  AuctionOfferOption,
  auctionFormErrors,
  durationOf,
  emptyAuctionForm,
  localDateTimeValue,
  toLaunchRequest,
} from '../../data-access/auction-form';
import { AuctionLotConfiguration } from '../../data-access/auction-manage.models';
import {
  AUCTION_OPEN_NOW_AVAILABLE,
  auctionItemKind,
  auctionLotSummary,
  formatAuctionDuration,
  toAuctionCardView,
} from '../../data-access/auction-manage-view';
import {
  AI_CREDITS_STEP,
  aiCreditsPackageOf,
  MAX_AI_CREDITS_PACKAGE,
} from '../../data-access/market-input-limits';
import { MARKETPLACE_HELP_TOPICS } from '../../help-topics';
import { FieldTipComponent } from '../field-tip/field-tip.component';
import { AuctionCardComponent } from '../auction-card/auction-card.component';
import { ItemArtComponent } from '../item-art/item-art.component';
import { ItemIconPickerComponent } from '../item-icon-picker/item-icon-picker.component';
import {
  TemplateCard,
  TemplatePickerComponent,
} from '../template-picker/template-picker.component';
import { TYPE_TONES } from '../catalog-offer/catalog-offer-view';
import { describeItemType, describePrice } from '../../data-access/offer-effect.text';

/** A base template the professor can auction (lives are left out by the page). */
export interface AuctionTemplateOption {
  readonly templateId: string;
  readonly itemType: ItemType;
  readonly name: string;
  readonly description?: string;
  /** Where the template's shield or boost applies; absent or null falls back to all challenges. */
  readonly defaultApplicableChallenges?: ApplicableChallenges | null;
  /** Exam eligibility the template starts a shield or boost from; absent or null: allowed. */
  readonly defaultUsableInExams?: boolean | null;
  /** Credits the template's AI credits package starts from. */
  readonly defaultCreditsQuantity?: number | null;
}

/** Shop offers a list shows before the search earns its row. */
const OFFER_SEARCH_FROM = 5;

/** Lower case without accents, so "imán" matches "iman". */
function searchable(text: string): string {
  return text.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();
}

const AI_CREDITS_LIMITS = { step: AI_CREDITS_STEP, max: MAX_AI_CREDITS_PACKAGE };

const APPLIES = ['ALL', 'THEORETICAL_ONLY', 'PRACTICAL_ONLY'] as const;

/** Minutes between the time options of the opening. */
const START_MINUTE_STEP = 5;
/** Margin of the suggested opening, so it is still in the future when the form is sent. */
const START_LEAD_MINUTES = 10;

/** Today, `START_LEAD_MINUTES` ahead and rounded up to the next time option, in local time. */
function defaultStart(now: Date): string {
  const step = START_MINUTE_STEP * 60_000;
  const lead = now.getTime() + START_LEAD_MINUTES * 60_000;
  return localDateTimeValue(new Date(Math.ceil(lead / step) * step));
}

let nextLegendGroup = 0;

/**
 * Four-step editor of an auction (item type, details and mechanics, rules, opening) with the open
 * card as the students would see it. Presentational: it validates each step before moving on and
 * emits the whole form; the page turns it into requests.
 */
@Component({
  selector: 'app-auction-form',
  imports: [
    FieldTipComponent,
    HelpHintComponent,
    AuctionCardComponent,
    ItemArtComponent,
    ItemIconPickerComponent,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericDateField,
    GenericDisclosure,
    GenericInput,
    GenericOptionCards,
    GenericRadioGroup,
    GenericSearchField,
    GenericSegmented,
    GenericSelect,
    GenericStepper,
    GenericSwitch,
    GenericTextarea,
    GenericTimeField,
    NgTemplateOutlet,
    TemplatePickerComponent,
    TPipe,
  ],
  template: `
    @if (single()) {
      <div class="editor is-single">
        <ng-container [ngTemplateOutlet]="formTpl" />
      </div>
    } @else {
      <div class="editor">
        <generic-card class="form-card" padding="none">
          <ng-container [ngTemplateOutlet]="formTpl" />
        </generic-card>

        <!-- Beside the form, as in the offer editor: the card starts on the form's top line and its
           heading sits above it. -->
        <aside class="preview" aria-labelledby="auction-preview-title">
          <header class="preview-heading">
            <h2 id="auction-preview-title">{{ t('previewTitle') }}</h2>
            <p class="pane-sub">{{ t('previewHint') }}</p>
          </header>
          <app-auction-card [auction]="preview()" [preview]="true" [previewLeft]="previewLeft()" />
        </aside>
      </div>
    }

    <ng-template #formTpl>
      <form class="form" novalidate (submit)="$event.preventDefault()">
        @if (!single()) {
          <generic-stepper
            [steps]="steps()"
            [currentIndex]="step()"
            (stepClick)="goTo($event.index)"
          />
        }

        @if (single()) {
          <ng-container [ngTemplateOutlet]="singleBody" />
        } @else {
          @for (shown of shownSteps(); track shown) {
            @switch (shown) {
              @case (0) {
                <fieldset class="pane" tabindex="-1" [attr.aria-labelledby]="legendId('1')">
                  <legend class="pane-title">
                    <span [id]="legendId('1')">{{ t('typeTitle') }}</span>
                    <app-help-hint [topic]="helpTopics.auctionType" />
                  </legend>
                  <ng-container [ngTemplateOutlet]="lotSource" />
                  @if (value().source === 'OFFER') {
                    <ng-container [ngTemplateOutlet]="offerPicker" />
                  } @else {
                    <!-- TODO(ui-kit#pending): GenericOptionCards has no disabled option, so the life
                       template is left out instead of shown as "No disponible". -->
                    <generic-option-cards
                      name="auction-template"
                      [density]="single() ? 'compact' : 'comfortable'"
                      [infoLabel]="single() ? ('marketplace.offerForm.typeInfo' | t) : ''"
                      [label]="t('templateLabel')"
                      [options]="templateOptions()"
                      [value]="value().templateId || undefined"
                      (valueChange)="pickTemplate($event)"
                    />
                    <!-- TODO(ui-kit#pending): GenericOptionCards has no error input; the message is a
                       local alert line under the cards. -->
                    @if (errors().templateId) {
                      <p class="error" role="alert">{{ error('templateId') }}</p>
                    }
                  }
                </fieldset>
              }
              @case (1) {
                <fieldset
                  class="pane"
                  tabindex="-1"
                  [class.has-aside]="!!value().itemType"
                  [attr.aria-labelledby]="legendId('2')"
                >
                  <legend class="pane-title">
                    <span [id]="legendId('2')">{{ t('infoTitle') }}</span>
                    <app-help-hint [topic]="helpTopics.auctionInfo" />
                  </legend>
                  <p class="pane-sub">{{ t('requiredNote') }}</p>
                  <!-- The icon tile sits in the pane's top corner, beside the title (as in the offer form).
                     A lot from a shop offer keeps the offer's icon. -->
                  @if (
                    iconChoice && value().source === 'TEMPLATE' && value().itemType;
                    as itemType
                  ) {
                    <app-item-icon-picker
                      class="pane-aside"
                      [kind]="itemKind()"
                      [maxShape]="maxIconShape(itemType)"
                      [variants]="iconVariants(itemType)"
                      [shape]="value().iconShape"
                      [variant]="value().iconVariant"
                      (shapeSelect)="patch({ iconShape: $event })"
                      (variantSelect)="patch({ iconVariant: $event })"
                    />
                  }
                  <div class="grid">
                    <ng-container [ngTemplateOutlet]="nameField" />
                    <ng-container [ngTemplateOutlet]="descriptionField" />
                  </div>
                  <!-- The item's mechanics in a block of their own, like the goal reward. -->
                  <ng-container [ngTemplateOutlet]="mechanicsGroup" />
                </fieldset>
              }
              @case (2) {
                <fieldset class="pane" tabindex="-1" [attr.aria-labelledby]="legendId('3')">
                  <legend class="pane-title">
                    <span [id]="legendId('3')">{{ t('rulesTitle') }}</span>
                    <app-help-hint [topic]="helpTopics.auctionRules" />
                  </legend>
                  <p class="pane-sub">{{ t('requiredNote') }}</p>
                  <!-- The two mode cards and the timing side by side: the kit grid leaves the rest
                     of the row empty, so the timing takes it instead of a row of its own. -->
                  <div class="rules-top">
                    <ng-container [ngTemplateOutlet]="modeCards" />

                    <!-- Time first (how long it runs and when bids go blind), then the coin amounts. -->
                    <fieldset class="group timing-group">
                      <legend class="group-title">{{ t('timingGroup') }}</legend>
                      <!-- Close date and time, and the final phase, in three equal columns. The
                       duration tpi-market stores runs from the opening to this close. -->
                      <div class="timing-grid">
                        <ng-container [ngTemplateOutlet]="closesFields" />
                        @if (value().mode === 'VISIBLE') {
                          <ng-container [ngTemplateOutlet]="finalPhaseField" />
                        }
                      </div>
                    </fieldset>
                  </div>

                  <fieldset class="group">
                    <legend class="group-title">{{ t('amountsGroup') }}</legend>
                    <div class="group-grid">
                      <ng-container [ngTemplateOutlet]="baseField" />
                      @if (value().mode === 'VISIBLE') {
                        <ng-container [ngTemplateOutlet]="incrementField" />
                      }
                    </div>
                    @if (value().mode === 'BLIND') {
                      <ng-container [ngTemplateOutlet]="rebidSwitch" />
                    }
                    <ng-container [ngTemplateOutlet]="reservedNote" />
                  </fieldset>
                </fieldset>
              }
              @default {
                <fieldset class="pane" tabindex="-1" [attr.aria-labelledby]="legendId('4')">
                  <legend class="pane-title">
                    <span [id]="legendId('4')">{{ t('launchTitle') }}</span>
                    <app-help-hint [topic]="helpTopics.auctionLaunch" />
                  </legend>
                  <generic-radio-group
                    name="auction-launch"
                    [label]="t('launchLabel')"
                    [options]="launchOptions()"
                    [value]="value().launch"
                    (valueChange)="patchLaunch($event)"
                  />
                  @if (value().launch === 'SCHEDULED') {
                    <!-- Date always typed as dd/mm/aaaa and time in 24 h, whatever the browser locale. -->
                    <ng-container [ngTemplateOutlet]="startFields" />
                  }
                </fieldset>
              }
            }
          }
        }

        <div class="actions">
          <generic-button variant="ghost" [disabled]="saving()" (click)="back()">
            {{ t(single() || step() === 0 ? 'cancel' : 'back') }}
          </generic-button>
          @if (single()) {
            @if (hasLot()) {
              <generic-button variant="secondary" [disabled]="saving()" (click)="submitAs('DRAFT')">
                {{ saving() ? t('saving') : draftLabel() }}
              </generic-button>
              <generic-button
                variant="primary"
                [disabled]="saving()"
                (click)="submitAs(primaryLaunch())"
              >
                {{
                  saving()
                    ? t('saving')
                    : t(primaryLaunch() === 'OPEN' ? 'submitOpen' : 'submitScheduled')
                }}
              </generic-button>
            }
          } @else if (last()) {
            <generic-button variant="primary" [disabled]="saving()" (click)="submit()">
              {{ saving() ? t('saving') : submitLabel() }}
            </generic-button>
          } @else {
            <generic-button variant="primary" (click)="next()">{{ t('next') }}</generic-button>
          }
        </div>
      </form>
    </ng-template>

    <ng-template #startFields>
      <fieldset class="group">
        <legend class="group-title tpi-req">{{ t('startLabel') }}</legend>
        <div class="start-fields">
          <generic-date-field
            [label]="t('startDate')"
            [required]="true"
            [min]="minStart().slice(0, 10)"
            [hint]="t('startHint')"
            [error]="startDateError()"
            [placeholder]="'common.dateField.placeholder' | t"
            [pickerLabel]="'common.dateField.picker' | t"
            [previousMonthLabel]="'common.dateField.previousMonth' | t"
            [nextMonthLabel]="'common.dateField.nextMonth' | t"
            [invalidLabel]="'common.dateField.invalid' | t"
            [outOfRangeLabel]="'common.dateField.outOfRange' | t"
            [locale]="i18n.locale()"
            [value]="startDate()"
            (input)="onStartDateInput($event)"
            (focusout)="startDateTouched.set(true)"
            (valueChange)="setStart($event, startTime())"
          />
          <generic-time-field
            [label]="t('startTime')"
            [required]="true"
            [minuteStep]="startMinuteStep"
            [error]="startErrorOn() === 'time' ? error('start') : ''"
            [hourLabel]="t('hourLabel')"
            [minuteLabel]="t('minuteLabel')"
            [value]="startTime()"
            (valueChange)="setStart(startDate(), $event)"
          />
        </div>
      </fieldset>
    </ng-template>

    <ng-template #reservedNote>
      <generic-callout tone="info" [title]="t('reservedTitle')" [live]="false">
        <p>{{ t('reservedBody') }}</p>
      </generic-callout>
    </ng-template>

    <ng-template #rebidSwitch>
      <div class="switch-help">
        <generic-switch
          [label]="t('rebidAfterWithdrawalTerm')"
          [checked]="value().allowRebidAfterWithdrawal"
          (checkedChange)="patch({ allowRebidAfterWithdrawal: $event })"
        />
        <app-help-hint [topic]="helpTopics.auctionRebid" />
      </div>
    </ng-template>

    <ng-template #incrementField>
      <div class="tip-field">
        <app-field-tip [label]="t('increment')" [tip]="t('tips.increment')" />
        <generic-input
          type="text"
          inputmode="numeric"
          class="tpi-num"
          [label]="t('increment')"
          [labelHidden]="true"
          [hint]="t('incrementHint')"
          [error]="error('increment')"
          [value]="value().increment"
          (valueChange)="patch({ increment: $event })"
          (focusout)="touch('increment')"
        />
      </div>
    </ng-template>

    <ng-template #baseField>
      <div class="tip-field">
        <app-field-tip [label]="t('base')" [tip]="t('tips.base')" />
        <generic-input
          type="text"
          inputmode="numeric"
          class="tpi-num"
          [label]="t('base')"
          [labelHidden]="true"
          [hint]="single() ? '' : t('baseHint')"
          [error]="error('base')"
          [value]="value().base"
          (valueChange)="patch({ base: $event })"
          (focusout)="touch('base')"
        />
      </div>
    </ng-template>

    <ng-template #finalPhaseField>
      <generic-input
        type="text"
        inputmode="numeric"
        class="tpi-num"
        [label]="t('finalPhase')"
        [hint]="t('finalPhaseHint')"
        [required]="true"
        [error]="error('finalPhase')"
        [value]="value().finalPhase"
        (valueChange)="patch({ finalPhase: $event })"
        (focusout)="touch('finalPhase')"
      />
    </ng-template>

    <ng-template #closesFields>
      <fieldset class="duration">
        <legend class="tpi-sr-only">{{ t('closesLegend') }}</legend>
        <div class="duration-fields">
          <generic-date-field
            [label]="t('closesDate')"
            [required]="true"
            [min]="minStart().slice(0, 10)"
            [error]="closesDateError()"
            [placeholder]="'common.dateField.placeholder' | t"
            [pickerLabel]="'common.dateField.picker' | t"
            [previousMonthLabel]="'common.dateField.previousMonth' | t"
            [nextMonthLabel]="'common.dateField.nextMonth' | t"
            [invalidLabel]="'common.dateField.invalid' | t"
            [outOfRangeLabel]="'common.dateField.outOfRange' | t"
            [locale]="i18n.locale()"
            [value]="closesDate()"
            (input)="onClosesDateInput($event)"
            (focusout)="closesDateTouched.set(true)"
            (valueChange)="setCloses($event, closesTime())"
          />
          <generic-time-field
            [label]="t('closesTime')"
            [required]="true"
            [minuteStep]="startMinuteStep"
            [error]="errors().duration && !closesTime() ? error('duration') : ''"
            [hourLabel]="t('hourLabel')"
            [minuteLabel]="t('minuteLabel')"
            [value]="closesTime()"
            (valueChange)="setCloses(closesDate(), $event)"
          />
        </div>
        <p class="hint" aria-live="polite">{{ durationSummary() }}</p>
      </fieldset>
    </ng-template>

    <ng-template #modeCards>
      <generic-option-cards
        class="mode-cards"
        name="auction-mode"
        [label]="t('modeLabel')"
        [options]="modeOptions()"
        [value]="value().mode"
        (valueChange)="patch({ mode: $event === 'BLIND' ? 'BLIND' : 'VISIBLE' })"
      />
    </ng-template>

    <ng-template #mechanicsGroup>
      @if (value().source === 'OFFER') {
        <!-- tpi-market copies the offer as it is: its mechanics are shown, never edited here. -->
        <generic-callout
          class="offer-mechanics"
          tone="info"
          [live]="false"
          [title]="t('offerMechanicsTitle')"
        >
          @if (offerMechanics(); as mechanics) {
            <p class="offer-mechanics-line">{{ mechanics }}</p>
          }
          <p>{{ t('offerMechanicsBody') }}</p>
        </generic-callout>
      } @else {
        <ng-container [ngTemplateOutlet]="mechanicsFields" />
      }
    </ng-template>

    <!-- The art of each listed shop offer, in its shape and its shop colour. The kit option card
       draws an \`item\` without its colour (it has no variant or tint), so every card takes its own
       art; each template keeps the offer of its loop turn. -->
    @for (offer of matchingOffers(); track offer.id) {
      <ng-template #offerArt>
        <app-item-art
          [kind]="itemKindOf(offer.itemType)"
          [tier]="offer.iconShape"
          [color]="offer.iconVariant"
          [size]="28"
        />
      </ng-template>
    }

    <!-- The source of the lot: a base template, or an offer of the course shop as it is. -->
    <ng-template #lotSource>
      @if (sourceLocked()) {
        <!-- A scheduled auction keeps its source (tpi-market#450): it is said, not offered. -->
        <p class="hint lot-source">
          {{
            t('sourceLockedNote', {
              source: t(value().source === 'OFFER' ? 'sourceOffer' : 'sourceTemplate'),
            })
          }}
        </p>
      } @else {
        <generic-segmented
          class="lot-source"
          [fullWidth]="single()"
          [label]="t('sourceLabel')"
          [options]="sourceSegments()"
          [value]="value().source"
          (valueChange)="pickSource($event)"
        />
      }
    </ng-template>

    <ng-template #offerPicker>
      @if (offersFailed()) {
        <generic-callout tone="danger" [live]="true" [title]="t('offersFailed')">
          <generic-button variant="ghost" size="sm" (click)="offersRetry.emit()">
            {{ 'marketplace.manage.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else if (offersLoading() && offers().length === 0) {
        <p class="hint" role="status">{{ t('offersLoading') }}</p>
      } @else if (offerCards().length === 0 && !offerTerm()) {
        <generic-callout tone="warning" [live]="false" [title]="t('noOffers')">
          <p>{{ t('noOffersBody') }}</p>
        </generic-callout>
      } @else {
        @if (!sourceLocked() && offers().length >= offerSearchFrom) {
          <generic-search-field
            [label]="t('offerSearchLabel')"
            [placeholder]="t('offerSearchPlaceholder')"
            [clearLabel]="t('offerSearchClear')"
            [value]="offerTerm()"
            (valueChange)="offerTerm.set($event)"
          />
        }
        <generic-option-cards
          class="offer-list"
          name="auction-offer"
          [density]="single() ? 'compact' : 'comfortable'"
          [label]="t('offerLabel')"
          [options]="offerCards()"
          [value]="selectedOfferValue()"
          (valueChange)="pickOffer($event)"
        />
        @if (offerNoMatch()) {
          <p class="hint" role="status">{{ t('offerNoMatch') }}</p>
        }
      }
      @if (errors().offerId) {
        <p class="error" role="alert">{{ error('offerId') }}</p>
      }
    </ng-template>

    <ng-template #mechanicsFields>
      <fieldset class="group mechanics-group">
        <legend class="group-title">{{ t('mechanicsGroup') }}</legend>
        <div class="grid group-body">
          @if (value().itemType === 'AI_CREDITS') {
            <!-- Same field, rules and texts as the AI credits offer. -->
            <generic-input
              type="text"
              inputmode="numeric"
              class="tpi-num"
              [label]="i18n.t('marketplace.offerForm.aiCreditsTerm')"
              [hint]="creditsHint()"
              [required]="true"
              [error]="error('credits')"
              [value]="value().credits"
              (valueChange)="patch({ credits: $event })"
              (focusout)="touch('credits')"
            />
          } @else if (value().itemType === 'SHIELD') {
            <generic-input
              type="text"
              inputmode="numeric"
              class="tpi-num"
              [label]="t('charges')"
              [hint]="t('chargesHint')"
              [required]="true"
              [error]="error('charges')"
              [value]="value().charges"
              (valueChange)="patch({ charges: $event })"
              (focusout)="touch('charges')"
            />
          } @else {
            <generic-input
              inputmode="decimal"
              class="tpi-num"
              [label]="t('multiplier')"
              [hint]="t('multiplierHint')"
              [required]="true"
              [error]="error('multiplier')"
              [value]="value().multiplier"
              (valueChange)="patch({ multiplier: $event })"
              (focusout)="touch('multiplier')"
            />
            <generic-radio-group
              name="auction-boost-mode"
              [label]="t('boostMode')"
              [options]="boostModeOptions()"
              [value]="value().boostMode"
              (valueChange)="patch({ boostMode: $event === 'PER_EXAM' ? 'PER_EXAM' : 'TTL' })"
            />
            @if (value().boostMode === 'TTL') {
              <generic-input
                type="text"
                inputmode="numeric"
                class="tpi-num"
                [label]="t('boostDuration')"
                [hint]="t('boostDurationHint')"
                [required]="true"
                [error]="error('boostDuration')"
                [value]="value().boostDuration"
                (valueChange)="patch({ boostDuration: $event })"
                (focusout)="touch('boostDuration')"
              />
            } @else {
              <generic-input
                type="text"
                inputmode="numeric"
                class="tpi-num"
                [label]="t('attempts')"
                [hint]="t('attemptsHint')"
                [required]="true"
                [error]="error('attempts')"
                [value]="value().attempts"
                (valueChange)="patch({ attempts: $event })"
                (focusout)="touch('attempts')"
              />
              <generic-select
                [label]="t('consumption')"
                [options]="consumptionOptions()"
                [value]="value().consumption"
                (valueChange)="patchConsumption($event)"
              />
            }
          }
          @if (value().itemType !== 'AI_CREDITS') {
            <!-- Shields and boosts both choose where they apply and whether in exams. -->
            <generic-select
              [label]="t('applies')"
              [options]="appliesOptions()"
              [value]="value().applies"
              (valueChange)="patchApplies($event)"
            />
            <generic-switch
              [label]="i18n.t('marketplace.offerForm.usableInExamsTerm')"
              [hint]="single() ? '' : i18n.t('marketplace.offerForm.usableInExamsHint')"
              [checked]="value().usableInExams"
              (checkedChange)="patch({ usableInExams: $event })"
            />
          }
        </div>
      </fieldset>
    </ng-template>

    <ng-template #descriptionField>
      <generic-textarea
        class="full"
        [label]="t('description')"
        [placeholder]="t('descriptionPlaceholder')"
        [maxLength]="500"
        [showCount]="true"
        [error]="error('description')"
        [value]="value().description"
        (valueChange)="patch({ description: $event })"
      />
    </ng-template>

    <ng-template #nameField>
      <generic-input
        class="full"
        [label]="t('name')"
        [placeholder]="t('namePlaceholder', { name: sourceName() })"
        [hint]="single() ? '' : t('nameHint')"
        [maxlength]="150"
        [error]="error('name')"
        [value]="value().name"
        (valueChange)="patch({ name: $event })"
      />
    </ng-template>

    <ng-template #singleBody>
      <fieldset class="pane" tabindex="-1" [attr.aria-labelledby]="legendId('1')">
        <legend class="pane-title">
          <span [id]="legendId('1')">{{ t('typeTitle') }}</span>
          <app-help-hint [topic]="helpTopics.auctionType" />
        </legend>
        <ng-container [ngTemplateOutlet]="lotSource" />
        @if (value().source === 'OFFER') {
          <ng-container [ngTemplateOutlet]="offerPicker" />
        } @else {
          <app-template-picker
            [compact]="true"
            [cards]="pickerCards()"
            [selectedId]="value().templateId"
            (templateSelect)="pickTemplate($event)"
          />
          @if (errors().templateId) {
            <p class="error" role="alert">{{ error('templateId') }}</p>
          }
        }
      </fieldset>

      @if (hasLot()) {
        <fieldset class="pane" tabindex="-1" [attr.aria-labelledby]="legendId('2')">
          <legend class="tpi-sr-only">{{ t('infoTitle') }}</legend>
          @if (iconChoice && value().source === 'TEMPLATE' && value().itemType; as itemType) {
            <app-item-icon-picker
              class="pane-aside"
              [kind]="itemKind()"
              [maxShape]="maxIconShape(itemType)"
              [variants]="iconVariants(itemType)"
              [shape]="value().iconShape"
              [variant]="value().iconVariant"
              (shapeSelect)="patch({ iconShape: $event })"
              (variantSelect)="patch({ iconVariant: $event })"
            />
          }
          <div class="single-row">
            <ng-container [ngTemplateOutlet]="nameField" />
            <ng-container [ngTemplateOutlet]="baseField" />
          </div>
          <ng-container [ngTemplateOutlet]="mechanicsGroup" />
        </fieldset>

        <fieldset class="pane" tabindex="-1" [attr.aria-labelledby]="legendId('3')">
          <legend class="pane-title">
            <span [id]="legendId('3')">{{ t('howBidTitle') }}</span>
            <app-help-hint [topic]="helpTopics.auctionRules" />
          </legend>
          <generic-segmented
            fullWidth
            [label]="t('modeLabel')"
            [options]="modeSegments()"
            [value]="value().mode"
            (valueChange)="patch({ mode: $event === 'BLIND' ? 'BLIND' : 'VISIBLE' })"
          />
          <p class="mode-hint">
            {{ t(value().mode === 'BLIND' ? 'blindDescription' : 'visibleDescription') }}
          </p>
          <div class="single-row">
            <ng-container [ngTemplateOutlet]="closesFields" />
          </div>
          @if (!openNowAvailable) {
            <ng-container [ngTemplateOutlet]="startFields" />
          }
        </fieldset>

        <div class="single-extras">
          <generic-disclosure
            flush
            density="compact"
            [title]="'marketplace.offerForm.advanced.title' | t"
            [summary]="'marketplace.offerForm.advanced.optional' | t"
            [(open)]="extrasOpen"
          >
            <div class="extras-body">
              <ng-container [ngTemplateOutlet]="descriptionField" />
              @if (value().mode === 'VISIBLE') {
                <div class="single-row">
                  <ng-container [ngTemplateOutlet]="finalPhaseField" />
                  <ng-container [ngTemplateOutlet]="incrementField" />
                </div>
              } @else {
                <ng-container [ngTemplateOutlet]="rebidSwitch" />
              }
              @if (openNowAvailable) {
                <generic-switch
                  [label]="t('launchScheduled')"
                  [hint]="t('launchScheduledDescription')"
                  [checked]="value().launch === 'SCHEDULED'"
                  (checkedChange)="patchLaunch($event ? 'SCHEDULED' : 'DRAFT')"
                />
                @if (value().launch === 'SCHEDULED') {
                  <ng-container [ngTemplateOutlet]="startFields" />
                }
              }
              <ng-container [ngTemplateOutlet]="reservedNote" />
            </div>
          </generic-disclosure>
          <generic-disclosure
            flush
            density="compact"
            [title]="t('previewTitle')"
            [summary]="preview().name"
            [(open)]="previewOpen"
          >
            <app-auction-card
              [auction]="preview()"
              [preview]="true"
              [previewLeft]="previewLeft()"
            />
          </generic-disclosure>
        </div>
      }
    </ng-template>
  `,
  styleUrl: './auction-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionFormComponent {
  private readonly legendPrefix = 'auction-form-legend-' + nextLegendGroup++;

  /** Id of the title of a group that has a help button: the group is named by it, not by the whole legend. */
  protected legendId(key: string): string {
    return this.legendPrefix + '-' + key;
  }

  protected readonly helpTopics = MARKETPLACE_HELP_TOPICS;
  protected readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** Templates that can be auctioned (shields and boosters). */
  readonly templates = input<readonly AuctionTemplateOption[]>([]);
  /** Shop offers of the course that can be auctioned as they are (shields and boosters). */
  readonly offers = input<readonly AuctionOfferOption[]>([]);
  /** The shop offers are still on their way. */
  readonly offersLoading = input(false);
  /** The shop offers could not be read; the form offers a retry next to the list. */
  readonly offersFailed = input(false);
  /** Asks the page to read the shop offers again. */
  readonly offersRetry = output<void>();
  /** Saved values when editing a draft or a scheduled auction. */
  readonly initial = input<AuctionFormValue | null>(null);
  /** Editing an existing auction: the last step saves instead of creating. */
  readonly editing = input(false);
  /**
   * The lot keeps its source and its shop offer: a draft can change them, a scheduled auction
   * cannot (tpi-market#450). A template can still be swapped for another template.
   */
  readonly sourceLocked = input(false);
  readonly saving = input(false);

  readonly submitted = output<AuctionFormValue>();
  readonly cancelled = output<void>();

  /** The values the form started with: the defaults, or the saved auction. */
  private readonly pristine = computed(() => this.initial() ?? emptyAuctionForm());
  readonly value = linkedSignal(() => this.pristine());
  /** True while the form differs from the values it started with. */
  readonly isDirty = computed(
    () => JSON.stringify(this.value()) !== JSON.stringify(this.pristine()),
  );
  readonly step = signal(0);

  /**
   * `steps` is the four-step wizard; `single` puts the sections on one screen, for the side
   * panel: the type first and, once picked, details, rules and opening below it, with the preview
   * folded and the actions always in view.
   */
  readonly layout = input<'steps' | 'single'>('steps');
  protected readonly single = computed(() => this.layout() === 'single');
  protected readonly previewOpen = signal(false);
  protected readonly extrasOpen = signal(false);
  /** Opening right away exists: otherwise every auction is scheduled, and the date is asked up front. */
  protected readonly openNowAvailable = AUCTION_OPEN_NOW_AVAILABLE;

  /** The types the picker offers, as the offer form's cards. */
  protected readonly pickerCards = computed((): TemplateCard[] => {
    this.i18n.lang();
    return this.templates().map(template => ({
      id: template.templateId,
      name: template.name,
      blurb: template.description ?? '',
      typeLabel: describeItemType(this.i18n, template.itemType),
      tone: TYPE_TONES[template.itemType],
      kind: auctionItemKind(template.itemType),
      tier: 2,
    }));
  });

  /** How the main button starts the auction: now, or on the scheduled date. */
  protected readonly primaryLaunch = computed((): 'OPEN' | 'SCHEDULED' =>
    this.openNowAvailable && this.value().launch !== 'SCHEDULED' ? 'OPEN' : 'SCHEDULED',
  );

  protected readonly draftLabel = computed(() =>
    this.t(this.editing() ? 'submitEdit' : 'submitDraft'),
  );

  /** Saves the form to start the way the pressed button says (single layout). */
  protected submitAs(launch: 'DRAFT' | 'OPEN' | 'SCHEDULED'): void {
    this.patchLaunch(launch);
    this.submit();
  }

  /** The lot is chosen: a template, or a shop offer. The rest of the single layout waits for it. */
  protected readonly hasLot = computed(() => {
    const value = this.value();
    return value.source === 'OFFER' ? value.offerId !== null : !!value.templateId;
  });

  /** The sections on screen: the active step, or in the single layout all of them in order. */
  protected readonly shownSteps = computed((): readonly number[] => {
    if (!this.single()) return [this.step()];
    return this.hasLot() ? AUCTION_FORM_STEPS.map((_, index) => index) : [0];
  });
  /** Errors of the step the professor tried to leave; cleared when it passes. */
  readonly errors = signal<AuctionFormErrors>({});
  /** Fields blurred by the professor: their inline error shows immediately without waiting for Next. */
  private readonly touchedFields = signal<ReadonlySet<keyof AuctionFormErrors>>(new Set());
  /** Raw typed text in the date fields, so an impossible date like 31/02 shows the invalid-date message. */
  private readonly closesDateRaw = signal('');
  protected readonly closesDateTouched = signal(false);
  private readonly startDateRaw = signal('');
  protected readonly startDateTouched = signal(false);

  protected readonly startMinuteStep = START_MINUTE_STEP;

  protected readonly last = computed(
    () => this.single() || this.step() === AUCTION_FORM_STEPS.length - 1,
  );

  protected t(key: string, params?: Record<string, string | number>): string {
    this.i18n.lang();
    return this.i18n.t(`marketplace.professor.auctions.form.${key}`, params);
  }

  protected touch(field: keyof AuctionFormErrors): void {
    this.touchedFields.update(current => new Set(current).add(field));
  }

  /** Live errors of every section on screen, shown for the fields already blurred. */
  private readonly liveErrors = computed((): AuctionFormErrors => {
    const value = this.value();
    return this.shownSteps().reduce<AuctionFormErrors>(
      (all, step) => ({ ...all, ...auctionFormErrors(value, step) }),
      {},
    );
  });

  protected error(field: keyof AuctionFormErrors): string {
    const key =
      this.errors()[field] ?? (this.touchedFields().has(field) ? this.liveErrors()[field] : '');
    if (!key) return '';
    // The credits of a package share the offer form's texts.
    return field === 'credits'
      ? this.i18n.t(`marketplace.offerForm.error.${key}`, AI_CREDITS_LIMITS)
      : this.t(`errors.${key}`);
  }

  protected onClosesDateInput(event: Event): void {
    const target = event.target as HTMLInputElement | null;
    if (target) this.closesDateRaw.set(target.value);
  }

  protected onStartDateInput(event: Event): void {
    const target = event.target as HTMLInputElement | null;
    if (target) this.startDateRaw.set(target.value);
  }

  protected readonly closesDateError = computed(() => {
    this.i18n.lang();
    const invalidTyped = this.closesDateRaw().trim() !== '' && !this.closesDate();
    if (invalidTyped && (this.closesDateTouched() || !!this.errors().duration)) {
      return this.i18n.t('common.dateField.invalid');
    }
    return this.errors().duration && this.closesTime() ? this.error('duration') : '';
  });

  protected readonly startDateError = computed(() => {
    this.i18n.lang();
    const invalidTyped = this.startDateRaw().trim() !== '' && !this.startDate();
    if (invalidTyped && (this.startDateTouched() || !!this.errors().start)) {
      return this.i18n.t('common.dateField.invalid');
    }
    return this.startErrorOn() === 'date' ? this.error('start') : '';
  });

  /** What one purchase of the package gives the student, with the typed amount once valid. */
  protected readonly creditsHint = computed(() => {
    this.i18n.lang();
    const n = aiCreditsPackageOf(this.value().credits);
    return n === null
      ? this.i18n.t('marketplace.offerForm.aiCreditsHint', AI_CREDITS_LIMITS)
      : this.i18n.t('marketplace.offerForm.aiCreditsHintValue', { n, ...AI_CREDITS_LIMITS });
  });

  protected readonly steps = computed((): GenericStep[] =>
    AUCTION_FORM_STEPS.map(id => ({ id, label: this.t(`steps.${id}`) })),
  );

  protected readonly templateOptions = computed((): GenericOptionCard[] =>
    this.templates().map(template => ({
      value: template.templateId,
      title: template.name,
      description: template.description,
      item: auctionItemKind(template.itemType),
      itemTier: 2,
    })),
  );

  /** Kit sprite of the picked template's item type, whose shapes and colours the picker offers. */
  protected readonly itemKind = computed(() => auctionItemKind(this.value().itemType || undefined));
  /** Whether the lot icon can be picked; off until tpi-market stores it. */
  protected readonly iconChoice = LOT_ICON_CHOICE_AVAILABLE;

  protected maxIconShape(itemType: ItemType): number {
    return MAX_ICON_SHAPE[itemType];
  }
  protected iconVariants(itemType: ItemType): ReturnType<typeof pickableIconVariants> {
    return pickableIconVariants(itemType);
  }

  /** Name the lot takes when the professor types none: the template's, or the shop offer's. */
  protected readonly sourceName = computed(() =>
    this.value().source === 'OFFER'
      ? (this.selectedOffer()?.name ?? this.value().name)
      : (this.templates().find(template => template.templateId === this.value().templateId)?.name ??
        ''),
  );

  protected readonly offerSearchFrom = OFFER_SEARCH_FROM;

  protected readonly sourceSegments = computed((): GenericSegmentedOption[] => [
    { value: 'TEMPLATE', label: this.t('sourceTemplate') },
    { value: 'OFFER', label: this.t('sourceOffer') },
  ]);

  /** What the professor typed in the search of the shop offers. */
  protected readonly offerTerm = signal('');

  /** The picked shop offer, while the page lists it. */
  protected readonly selectedOffer = computed(() => {
    const id = this.value().offerId;
    return id === null ? undefined : this.offers().find(offer => offer.id === id);
  });

  protected readonly selectedOfferValue = computed(() => {
    const id = this.value().offerId;
    return id === null ? undefined : String(id);
  });

  /** Art of each card of {@link matchingOffers}, in the same order. */
  private readonly offerArts = viewChildren('offerArt', { read: TemplateRef });

  protected itemKindOf(itemType: ItemType): ItemKind {
    return auctionItemKind(itemType);
  }

  /** The shop offers the search matches by name or description; the picked one always stays. */
  protected readonly matchingOffers = computed(() => {
    const term = searchable(this.offerTerm().trim());
    const picked = this.value().offerId;
    if (!term) return this.offers();
    return this.offers().filter(
      offer =>
        offer.id === picked ||
        searchable(`${offer.name} ${offer.description ?? ''}`).includes(term),
    );
  });

  /** A search that matches no offer: said under the list, which keeps the picked one. */
  protected readonly offerNoMatch = computed(
    () => !!this.offerTerm().trim() && this.matchingOffers().length === 0,
  );

  /** The shop offers as compact cards: art, name and type · price, and the state when not on sale. */
  protected readonly offerCards = computed((): GenericOptionCard[] => {
    this.i18n.lang();
    const arts = this.offerArts();
    const locked = this.sourceLocked();
    const cards: GenericOptionCard[] = this.matchingOffers().map((offer, index) => ({
      value: String(offer.id),
      title: offer.name,
      description: [
        describeItemType(this.i18n, offer.itemType),
        describePrice(this.i18n, offer.coinPrice),
        ...(offer.state === 'ACTIVE' ? [] : [this.t(`offerState.${offer.state}`)]),
      ].join(' · '),
      // The kit sprite until the coloured art is rendered, then the art in the shop colour.
      ...(arts[index] ? { art: arts[index] } : { item: auctionItemKind(offer.itemType) }),
      itemTier: offer.iconShape,
      // A saved auction keeps its offer: the others are listed but cannot be picked.
      disabled: locked && offer.id !== this.value().offerId,
    }));
    // A saved draft whose offer the page no longer lists still shows what it auctions.
    const picked = this.value().offerId;
    if (picked !== null && !this.offersLoading() && !this.selectedOffer()) {
      cards.unshift({
        value: String(picked),
        title: this.value().name || `#${picked}`,
        description: this.t('offerMissing'),
        item: auctionItemKind(this.value().itemType || undefined),
      });
    }
    return cards;
  });

  /**
   * Mechanics of the lot of a shop offer: the offer's, or, while the page does not list it, the
   * ones the saved draft froze.
   */
  private readonly offerConfiguration = computed((): AuctionLotConfiguration | undefined => {
    const value = this.value();
    if (value.source !== 'OFFER') return undefined;
    return (
      this.selectedOffer()?.configuration ??
      toLaunchRequest({ ...value, source: 'TEMPLATE' }).lot.configuration
    );
  });

  /** One line with the mechanics the lot copies from the shop offer. */
  protected readonly offerMechanics = computed(() => {
    this.i18n.lang();
    const itemType = this.value().itemType;
    return itemType
      ? auctionLotSummary(this.i18n, { itemType, configuration: this.offerConfiguration() })
      : '';
  });

  protected readonly appliesOptions = computed((): GenericSelectOption[] => {
    this.i18n.lang();
    return APPLIES.map(value => ({
      value,
      label: this.i18n.t(`marketplace.professor.auctions.lot.applies.${value}`),
    }));
  });

  protected readonly boostModeOptions = computed((): GenericRadioOption[] => [
    { value: 'TTL', label: this.t('boostTtl') },
    { value: 'PER_EXAM', label: this.t('boostPerExam') },
  ]);

  protected readonly consumptionOptions = computed((): GenericSelectOption[] => [
    { value: 'ALWAYS_CONSUME', label: this.t('consumptionAlways') },
    { value: 'CONSUME_ON_PASS_ONLY', label: this.t('consumptionOnPass') },
  ]);

  protected readonly modeOptions = computed((): GenericOptionCard[] => [
    {
      value: 'VISIBLE',
      title: this.i18n.t('marketplace.professor.auctions.mode.VISIBLE'),
      description: this.t('visibleDescription'),
      icon: 'eye',
    },
    {
      value: 'BLIND',
      title: this.i18n.t('marketplace.professor.auctions.mode.BLIND'),
      description: this.t('blindDescription'),
      icon: 'lock',
    },
  ]);

  protected readonly modeSegments = computed((): GenericSegmentedOption[] => [
    { value: 'VISIBLE', label: this.i18n.t('marketplace.professor.auctions.mode.VISIBLE') },
    { value: 'BLIND', label: this.i18n.t('marketplace.professor.auctions.mode.BLIND') },
  ]);

  protected readonly launchOptions = computed((): GenericRadioOption[] => [
    { value: 'DRAFT', label: this.t('launchDraft'), description: this.t('launchDraftDescription') },
    {
      value: 'SCHEDULED',
      label: this.t('launchScheduled'),
      description: this.t('launchScheduledDescription'),
    },
    // Opening right away hides with the rest of "Open now" (see `AUCTION_OPEN_NOW_AVAILABLE`).
    ...(AUCTION_OPEN_NOW_AVAILABLE
      ? [
          {
            value: 'OPEN',
            label: this.t('launchOpen'),
            description: this.t('launchOpenDescription'),
          },
        ]
      : []),
  ]);

  protected readonly submitLabel = computed(() => {
    const launch = this.value().launch;
    if (this.editing() && launch === 'DRAFT') return this.t('submitEdit');
    return this.t(
      launch === 'OPEN' ? 'submitOpen' : launch === 'SCHEDULED' ? 'submitScheduled' : 'submitDraft',
    );
  });

  /** Earliest opening offered: now in local time, to the minute, read again on every step change. */
  protected readonly minStart = linkedSignal({
    source: this.step,
    computation: () => localDateTimeValue(new Date()),
  });

  /** The open card the students would see, built from what is typed so far. */
  protected readonly preview = computed(() => {
    this.i18n.lang();
    const value = this.value();
    const request = toLaunchRequest(value);
    const hasItem = !!value.itemType;
    // A lot from a shop offer shows the offer's mechanics and icon, as tpi-market will copy them.
    const offer = this.selectedOffer();
    const configuration = this.offerConfiguration() ?? request.lot.configuration;
    return toAuctionCardView(this.i18n, this.format, {
      id: 'preview',
      status: 'OPEN',
      mode: value.mode,
      lot: {
        templateId: value.templateId,
        itemType: value.itemType || undefined,
        name: hasItem ? value.name.trim() || this.sourceName() : this.t('previewEmptyName'),
        configuration: hasItem ? configuration : {},
        iconShape: offer?.iconShape ?? value.iconShape,
        iconVariant: offer?.iconVariant ?? value.iconVariant,
      },
      baseAmount: request.baseAmount ?? null,
      minIncrement: request.minIncrement ?? null,
      allowRebidAfterWithdrawal: value.allowRebidAfterWithdrawal,
      bestBid: null,
      inFinalPhase: false,
    });
  });

  /** Ticks every 30 s: the duration a picked close makes shrinks while the form sits open. */
  private readonly clock = signal(Date.now());

  constructor() {
    const timer = setInterval(() => this.clock.set(Date.now()), 30_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  protected readonly previewLeft = computed(() => {
    this.clock();
    const duration = toLaunchRequest(this.value()).durationMinutes;
    const text = formatAuctionDuration(this.i18n, duration);
    return text ? this.t('previewLeft', { duration: text }) : '';
  });

  patch(changes: Partial<AuctionFormValue>): void {
    this.value.update(current => ({ ...current, ...changes }));
    if (Object.keys(this.errors()).length > 0) {
      this.errors.set(auctionFormErrors(this.value(), this.step()));
    }
  }

  /**
   * Switches between a template and a shop offer. The item picked from the other source belongs to
   * it, so it is cleared; the name, the description and the rules typed so far stay.
   */
  protected pickSource(source: string | undefined): void {
    if (source !== 'TEMPLATE' && source !== 'OFFER') return;
    if (this.sourceLocked() || source === this.value().source) return;
    this.offerTerm.set('');
    this.patch({ source, offerId: null, templateId: '', itemType: '' });
  }

  /** Picks a shop offer: the lot takes its item type, mechanics and icon as they are. */
  protected pickOffer(value: string | undefined): void {
    const offer = this.offers().find(candidate => String(candidate.id) === value);
    if (offer && !this.sourceLocked()) {
      this.patch({ source: 'OFFER', offerId: offer.id, itemType: offer.itemType });
    }
  }

  protected pickTemplate(templateId: string | undefined): void {
    const template = this.templates().find(candidate => candidate.templateId === templateId);
    if (template) {
      this.patch({
        templateId: template.templateId,
        itemType: template.itemType,
        iconShape: 1,
        iconVariant: 'default',
        applies: template.defaultApplicableChallenges ?? 'ALL',
        usableInExams: template.defaultUsableInExams ?? true,
        credits: template.defaultCreditsQuantity?.toString() ?? '',
      });
    }
  }

  protected patchApplies(value: string): void {
    const applies = APPLIES.find(candidate => candidate === value);
    if (applies) this.patch({ applies });
  }

  protected patchConsumption(value: string): void {
    this.patch({
      consumption: value === 'CONSUME_ON_PASS_ONLY' ? 'CONSUME_ON_PASS_ONLY' : 'ALWAYS_CONSUME',
    });
  }

  protected patchLaunch(value: string | undefined): void {
    if (value !== 'DRAFT' && value !== 'SCHEDULED' && value !== 'OPEN') return;
    // Scheduling starts from today, a few minutes ahead, so the professor only moves what differs.
    const start = value === 'SCHEDULED' && !this.value().start ? defaultStart(new Date()) : null;
    this.patch(start ? { launch: value, start } : { launch: value });
  }

  /**
   * Day (`yyyy-MM-dd`) and time (`HH:mm`) of the opening, read from the combined value. While one
   * half is missing the value is `''`, and each field keeps what was already picked in it.
   */
  protected readonly startDate = linkedSignal<string, string>({
    source: () => this.value().start,
    computation: (start, previous) => (start ? start.slice(0, 10) : (previous?.value ?? '')),
  });
  protected readonly startTime = linkedSignal<string, string>({
    source: () => this.value().start,
    computation: (start, previous) => (start ? start.slice(11, 16) : (previous?.value ?? '')),
  });

  /**
   * The field the opening error belongs to, so its message and `aria-invalid` sit on the control
   * to fix: the half that is missing, else the time when the day is today (an hour already gone),
   * else the day.
   */
  protected readonly startErrorOn = computed((): 'date' | 'time' | null => {
    if (!this.errors().start) return null;
    if (!this.startDate()) return 'date';
    if (!this.startTime()) return 'time';
    return this.startDate() === localDateTimeValue(new Date()).slice(0, 10) ? 'time' : 'date';
  });

  /** Day and time of the close, split like the opening's. */
  protected readonly closesDate = linkedSignal<string, string>({
    source: () => this.value().closes,
    computation: (closes, previous) => (closes ? closes.slice(0, 10) : (previous?.value ?? '')),
  });
  protected readonly closesTime = linkedSignal<string, string>({
    source: () => this.value().closes,
    computation: (closes, previous) => (closes ? closes.slice(11, 16) : (previous?.value ?? '')),
  });

  protected setCloses(date: string, time: string): void {
    if (date) this.closesDateRaw.set('');
    this.closesDate.set(date);
    this.closesTime.set(time);
    this.patch({ closes: date && time ? `${date}T${time}` : '' });
  }

  /** How long the picked close makes the auction last, with the allowed range. */
  protected readonly durationSummary = computed(() => {
    const text = formatAuctionDuration(this.i18n, durationOf(this.value(), this.clock()));
    return text ? this.t('closesDuration', { duration: text }) : this.t('durationHint');
  });

  /** Keeps each half while the other one is incomplete; the opening exists once both are set. */
  protected setStart(date: string, time: string): void {
    if (date) this.startDateRaw.set('');
    this.startDate.set(date);
    this.startTime.set(time);
    this.patch({ start: date && time ? `${date}T${time}` : '' });
  }

  /** Moves on only when the current step is valid. */
  next(): void {
    const errors = auctionFormErrors(this.value(), this.step());
    this.errors.set(errors);
    if (Object.keys(errors).length === 0) {
      this.step.update(step => Math.min(step + 1, AUCTION_FORM_STEPS.length - 1));
    }
    this.focusStep();
  }

  back(): void {
    this.errors.set({});
    if (this.single() || this.step() === 0) {
      this.cancelled.emit();
    } else {
      this.step.update(step => step - 1);
      this.focusStep();
    }
  }

  /** A step header goes back freely; forward only through valid steps. */
  goTo(index: number): void {
    for (let step = this.step(); step < index; step++) {
      const errors = auctionFormErrors(this.value(), step);
      if (Object.keys(errors).length > 0) {
        this.step.set(step);
        this.errors.set(errors);
        this.focusStep();
        return;
      }
    }
    this.errors.set({});
    this.step.set(index);
    this.focusStep();
  }

  /** Checks every step and emits the form, or opens the first step with errors. */
  submit(): void {
    if (this.saving()) return;
    for (let step = 0; step < AUCTION_FORM_STEPS.length; step++) {
      const errors = auctionFormErrors(this.value(), step);
      if (Object.keys(errors).length > 0) {
        if (
          this.single() &&
          ['description', 'finalPhase', 'increment', 'start'].some(f => f in errors)
        ) {
          this.extrasOpen.set(true);
        }
        this.step.set(step);
        this.errors.set(errors);
        this.focusStep();
        return;
      }
    }
    this.submitted.emit(this.value());
  }

  /**
   * After the step changes or a check fails, the swapped content would leave the focus on a
   * removed button: it goes to the first invalid field of the step, or to the step itself.
   */
  private focusStep(): void {
    afterNextRender(
      () => {
        if (this.single()) {
          this.host.nativeElement.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus();
          return;
        }
        const pane = this.host.nativeElement.querySelector<HTMLElement>('.pane');
        (pane?.querySelector<HTMLElement>('[aria-invalid="true"]') ?? pane)?.focus();
      },
      { injector: this.injector },
    );
  }
}
