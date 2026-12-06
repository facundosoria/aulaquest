import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  TemplateRef,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
  viewChildren,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericDateField,
  GenericDisclosure,
  GenericFilterChips,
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
  GenericStatusIcon,
  GenericSwitch,
  GenericStepper,
  GenericStep,
  GenericDataList,
  GenericItemIcon,
  GenericTextarea,
  GenericTimeField,
  GenericTooltip,
  type ItemKind,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { RegionalFormatService } from '../../../../core/format';
import { CodeFieldDirective } from '../../../../core/ui/code-field/code-field.directive';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import {
  ApplicableChallenges,
  BaseTemplate,
  ConsumptionRule,
  CourseCatalogManageOffer,
  ItemType,
} from '../../data-access/catalog-manage.models';
import { mapOffer } from '../../data-access/catalog-manage.service';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { EXTERNAL_ICON_KINDS, externalBenefitIconOf } from '../../data-access/goal-benefit-art';
import { goalClosingDate } from '../../data-access/goal-manage-display';
import { OfferPicker } from '../../data-access/offer-picker';
import {
  itemIconOf,
  LOT_ICON_CHOICE_AVAILABLE,
  MAX_ICON_SHAPE,
  pickableIconVariants,
  type ItemIconColor,
} from '../../data-access/item-icon';
import { describeItemType, describeOfferEffect } from '../../data-access/offer-effect.text';
import type { StorefrontOfferConfiguration } from '../../data-access/offer-detail.models';
import { FieldTipComponent } from '../field-tip/field-tip.component';
import { TYPE_KINDS, TYPE_TONES } from '../catalog-offer/catalog-offer-view';
import { ItemArtComponent } from '../item-art/item-art.component';
import { ItemIconPickerComponent } from '../item-icon-picker/item-icon-picker.component';
import { MarketItemCardComponent } from '../market-item-card/market-item-card.component';
import {
  GoalBenefitType,
  GoalContributionMode,
  GoalCreateRequest,
  GoalFailurePolicy,
  GoalProfessorView,
  GoalRewardItem,
  GoalUpdateRequest,
} from '../../data-access/course-goals-manage.models';
import {
  checkGoalReachability,
  CLOSES_AT_DURATION_EXCEEDED_KEY,
  defaultGoalClosesAtValue,
  GoalFormErrors,
  goalMaxClosesAt,
  isRewardItemAllowed,
  MAX_DESCRIPTION_LENGTH,
  MAX_GOAL_COIN_AMOUNT,
  MAX_TITLE_LENGTH,
  parseGoalAmountText,
  toDateTimeLocalValue,
  validateGoalCreate,
  validateGoalUpdate,
} from '../../data-access/course-goals-manage-rules';
import { GoalApiFieldErrors } from '../../data-access/course-goals-manage.service';
import { toLocalDateTimeInput, toMarketDateTime } from '../../data-access/goal-closes-at';
import {
  DECIMAL_CHAR,
  DIGIT_CHAR,
  MARKET_FIELD_LENGTH,
} from '../../data-access/market-input-limits';
import { publicationState } from '../../data-access/offer-publication';
import { MARKETPLACE_HELP_TOPICS } from '../../help-topics';

let nextGoalFormId = 0;

/** Reward offers the select lists for a search; more matches ask the professor to refine it. */
export const GOAL_REWARD_PICKER_SIZE = 20;

/** How often the offers' expiry is re-evaluated while the form stays open. */
const OFFER_CLOCK_TICK_MS = 30000;

/** A typed amount to clamp, or undefined while empty or invalid: validation flags that text. */
function parseAmount(raw: string): number | undefined {
  const value = parseGoalAmountText(raw);
  return value === undefined || Number.isNaN(value) ? undefined : value;
}

/**
 * Presentational form for creating and editing collective goals (US-9465, US-9480).
 * Implements §3.1 cross-validations, CA2 reward item restrictions, and CA3 student-protection
 * restricted edit rules (D12) when contributions exist.
 */
@Component({
  selector: 'app-goal-form',
  standalone: true,
  imports: [
    HelpHintComponent,
    CodeFieldDirective,
    ItemArtComponent,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericDateField,
    GenericDisclosure,
    GenericFilterChips,
    GenericInput,
    GenericOptionCards,
    NgTemplateOutlet,
    GenericRadioGroup,
    GenericSearchField,
    GenericSegmented,
    GenericSelect,
    GenericSwitch,
    GenericTextarea,
    GenericTimeField,
    GenericStepper,
    GenericDataList,
    GenericItemIcon,
    GenericStatusIcon,
    GenericTooltip,
    FieldTipComponent,
    ItemIconPickerComponent,
    MarketItemCardComponent,
    TPipe,
  ],
  template: `
    <form
      class="goal-form tpi-card"
      [class.is-single]="single()"
      data-fit-viewport
      (submit)="$event.preventDefault()"
    >
      @if (hasContributions()) {
        <generic-callout
          tone="info"
          [title]="'marketplace.goals.manage.form.restrictedNotice' | t"
        />
      }

      @if (!single()) {
        <generic-stepper
          [steps]="steps()"
          [currentIndex]="step()"
          (stepClick)="goToStep($event.index)"
        />
      }
      <!-- Step 1: Goal Information -->
      <div class="form-section" [hidden]="(!single() && step() !== 0) || builderOpen()">
        <fieldset class="pane data-pane" tabindex="-1" [attr.aria-labelledby]="legendId('1')">
          <legend class="pane-title">
            <span [id]="legendId('1')">{{ 'marketplace.goals.manage.form.legend' | t }}</span>
            <app-help-hint [topic]="helpTopics.goalInfo" />
          </legend>

          <generic-input
            [label]="'marketplace.goals.manage.form.title' | t"
            [required]="true"
            [maxlength]="maxTitleLength"
            [placeholder]="'marketplace.goals.manage.form.titlePlaceholder' | t"
            [error]="fieldError('title')"
            [disabled]="submitting()"
            [(value)]="title"
          />

          <generic-input
            type="text"
            inputmode="numeric"
            class="tpi-num"
            [maxlength]="fieldLength.goalAmount"
            [label]="'marketplace.goals.manage.form.targetAmount' | t"
            [required]="true"
            [placeholder]="'marketplace.goals.manage.form.targetAmountPlaceholder' | t"
            [error]="fieldError('targetAmount')"
            [hint]="
              hasContributions()
                ? ('marketplace.goals.manage.form.studentFavorHelp' | t)
                : ('marketplace.goals.manage.form.amountMaxHint' | t)
            "
            [disabled]="submitting()"
            [value]="targetAmountStr()"
            (valueChange)="onTargetAmountChange($event)"
            (focusout)="clampTargetAmount()"
            (keydown)="rejectNonDigits($event)"
            (paste)="rejectNonDigits($event)"
            (beforeinput)="rejectNonDigits($event)"
          />
          @if (!single()) {
            <ng-container [ngTemplateOutlet]="descriptionField" />
          }
        </fieldset>
      </div>
      <!-- Step 2: Benefit Type & Details -->
      <div class="form-section" [hidden]="(!single() && step() !== 1) || builderOpen()">
        <fieldset class="pane benefit-pane" tabindex="-1" [attr.aria-labelledby]="legendId('2')">
          <legend class="pane-title">
            <span [id]="legendId('2')">
              {{ 'marketplace.goals.manage.form.benefitType' | t }}
            </span>
            <app-help-hint [topic]="helpTopics.goalBenefit" />
          </legend>

          <!-- The kit control has no description input: the wrapper group carries it. -->
          <div
            role="group"
            class="control-group"
            [attr.aria-label]="'marketplace.goals.manage.form.benefitType' | t"
            [attr.aria-describedby]="describedBy('benefitType', hasContributions())"
            [attr.data-invalid]="fieldError('benefitType') ? '' : null"
          >
            <generic-segmented
              [label]="'marketplace.goals.manage.form.benefitType' | t"
              [options]="benefitTypeOptions()"
              [(value)]="benefitType"
            />
            @if (fieldError('benefitType')) {
              <p class="field-error" role="alert" [id]="errorId('benefitType')">
                {{ fieldError('benefitType') }}
              </p>
            }
            @if (hasContributions()) {
              <p class="help-text" [id]="helpId('benefitType')">
                {{ 'marketplace.goals.manage.form.restrictedLockedHelp' | t }}
              </p>
            }
          </div>

          @if (benefitType() === 'ITEM') {
            <!-- The reward card builds up beside its fields, inside the step. -->
            <div class="reward-layout">
              <div class="nested-fields" [class.has-aside]="showIconPicker() && !single()">
                <!-- A template item gets its icon picked in the box's corner, as in the offer form. -->
                @if (showIconPicker() && !single()) {
                  <app-item-icon-picker
                    class="fields-aside"
                    [kind]="iconKind()"
                    [maxShape]="maxIconShape()"
                    [variants]="iconVariants()"
                    [shape]="iconShape()"
                    [variant]="iconVariant()"
                    (shapeSelect)="iconShape.set($event)"
                    (variantSelect)="iconVariant.set($event)"
                  />
                }
                <!-- One reward-level error for the whole source choice, linked to the group. -->
                <div
                  role="group"
                  class="control-group"
                  [attr.aria-label]="'marketplace.goals.manage.form.rewardItemSource' | t"
                  [attr.aria-describedby]="describedBy('rewardItem', hasContributions())"
                  [attr.data-invalid]="fieldError('rewardItem') ? '' : null"
                >
                  @if (single()) {
                    <generic-segmented
                      [label]="'marketplace.goals.manage.form.rewardItemSource' | t"
                      [options]="sourceSegments()"
                      [(value)]="rewardItemSource"
                    />
                    @if (fieldError('rewardItem'); as message) {
                      <p class="field-error" role="alert">{{ message }}</p>
                    }
                  } @else {
                    <generic-radio-group
                      name="rewardItemSource"
                      orientation="horizontal"
                      [label]="'marketplace.goals.manage.form.rewardItemSource' | t"
                      [options]="rewardSourceOptions()"
                      [(value)]="rewardItemSource"
                      [error]="fieldError('rewardItem')"
                    />
                  }
                  @if (hasContributions()) {
                    <p class="help-text" [id]="helpId('rewardItem')">
                      {{ 'marketplace.goals.manage.form.restrictedLockedHelp' | t }}
                    </p>
                  }
                </div>

                @if (rewardItemSource() === 'offer') {
                  @if (offersLoadFailed()) {
                    <generic-callout
                      tone="danger"
                      [live]="true"
                      [title]="'marketplace.goals.manage.form.offersLoadFailed' | t"
                    >
                      <generic-button variant="ghost" size="sm" (click)="rewardPicker()?.reload()">
                        {{ 'marketplace.manage.retry' | t }}
                      </generic-button>
                    </generic-callout>
                  } @else if (offersLoadingFirst()) {
                    <p class="help-text" role="status">
                      {{ 'marketplace.goals.manage.form.offersLoading' | t }}
                    </p>
                  } @else if (noEligibleOffers()) {
                    <generic-callout
                      tone="warning"
                      [title]="'marketplace.goals.manage.form.noEligibleOffers' | t"
                    />
                  } @else {
                    <div class="tip-field wide">
                      <app-field-tip
                        [label]="'marketplace.goals.manage.form.selectOffer' | t"
                        [required]="true"
                        [tip]="'marketplace.goals.manage.form.tips.selectOffer' | t"
                      />
                      <!-- The server searches the offers; the select lists the first matches. -->
                      @if (
                        !submitting() && !hasContributions() && (!single() || showOfferSearch())
                      ) {
                        <generic-search-field
                          [label]="'marketplace.goals.manage.form.offerSearchLabel' | t"
                          [placeholder]="'marketplace.goals.manage.form.offerSearchPlaceholder' | t"
                          [clearLabel]="'marketplace.goals.manage.form.offerSearchClear' | t"
                          [value]="rewardPicker()?.term() ?? ''"
                          (valueChange)="onOfferSearch($event)"
                        />
                      }
                      @if (single()) {
                        <!-- The art of each listed offer, in its shape and its shop colour. The kit
                           option card draws an \`item\` without its colour (it has no variant or
                           tint), so every card takes its own art; each template keeps the offer of
                           its loop turn. -->
                        @for (offer of listedOffers(); track offer.id) {
                          <ng-template #offerArt>
                            <app-item-art
                              [kind]="typeKinds[offer.itemType]"
                              [tier]="offer.icon.shape"
                              [color]="offer.icon.variant"
                              [size]="28"
                            />
                          </ng-template>
                        }
                        <generic-option-cards
                          class="offer-list"
                          density="compact"
                          name="goal-reward-offer"
                          [label]="'marketplace.goals.manage.form.selectOffer' | t"
                          [options]="offerCards()"
                          [value]="selectedOfferIdStr()"
                          (valueChange)="onOfferSelected($event ?? '')"
                        />
                      } @else {
                        <generic-select
                          [label]="'marketplace.goals.manage.form.selectOffer' | t"
                          [labelHidden]="true"
                          [options]="offerSelectOptions()"
                          [hint]="offerSelectHint()"
                          [disabled]="submitting() || hasContributions()"
                          [value]="selectedOfferIdStr()"
                          (valueChange)="onOfferSelected($event)"
                        />
                      }
                      @if (offerNoMatch()) {
                        <p class="help-text" role="status">
                          {{ 'marketplace.goals.manage.form.offerNoMatch' | t }}
                        </p>
                      } @else if (offerRefineHint(); as hint) {
                        <p class="help-text" role="status">{{ hint }}</p>
                      }
                    </div>
                    @if (offerStatusNotice()) {
                      <generic-callout
                        tone="danger"
                        density="compact"
                        [live]="true"
                        [title]="offerStatusNotice()"
                      />
                    }
                  }
                } @else if (single()) {
                  <div class="reward-summary">
                    @if (rewardPreview(); as item) {
                      <generic-item-icon [kind]="item.kind" [size]="40" />
                      <div class="reward-summary-text">
                        <strong>{{ item.name }}</strong>
                        <span>
                          {{ item.typeLabel }} ·
                          {{ 'marketplace.goals.manage.form.onlyThisGoal' | t }}
                        </span>
                      </div>
                    } @else {
                      <p class="help-text">
                        {{ 'marketplace.goals.manage.form.itemNotBuilt' | t }}
                      </p>
                    }
                    <generic-button
                      variant="secondary"
                      size="sm"
                      [disabled]="submitting()"
                      (click)="openBuilder()"
                    >
                      {{
                        (rewardPreview()
                          ? 'marketplace.goals.manage.form.editItem'
                          : 'marketplace.goals.manage.form.buildItem'
                        ) | t
                      }}
                    </generic-button>
                  </div>
                  @if (fieldError('rewardItem'); as message) {
                    <p class="field-error" role="alert">{{ message }}</p>
                  }
                } @else {
                  <ng-container [ngTemplateOutlet]="templateSelect" />
                  <ng-container [ngTemplateOutlet]="templateFields" />
                }
              </div>
              @if (!single()) {
                <ng-container [ngTemplateOutlet]="rewardCard" />
              }
            </div>
          } @else {
            <!-- One field under the other: side by side, the input and the taller textarea never
                 lined up. -->
            <div class="nested-fields stacked">
              <generic-input
                [maxlength]="maxTitleLength"
                [label]="'marketplace.goals.manage.form.externalBenefit' | t"
                [required]="true"
                [placeholder]="'marketplace.goals.manage.form.externalBenefitPlaceholder' | t"
                [error]="fieldError('externalBenefitTitle') || fieldError('externalBenefit')"
                [hint]="
                  hasContributions()
                    ? ('marketplace.goals.manage.form.restrictedLockedHelp' | t)
                    : ''
                "
                [disabled]="submitting() || hasContributions()"
                [(value)]="externalBenefitTitle"
              />

              <generic-textarea
                [rows]="2"
                [maxLength]="maxDescriptionLength"
                [showCount]="true"
                [label]="'marketplace.goals.manage.form.externalDesc' | t"
                [placeholder]="'marketplace.goals.manage.form.externalDescPlaceholder' | t"
                [error]="fieldError('externalBenefitDescription')"
                [hint]="
                  hasContributions()
                    ? ('marketplace.goals.manage.form.restrictedLockedHelp' | t)
                    : ''
                "
                [disabled]="submitting() || hasContributions()"
                [(value)]="externalBenefitDescription"
              />

              <!-- Optional: students see the sprite on the goal; without a pick a trophy shows. -->
              @if (!hasContributions()) {
                <div class="image-card">
                  <app-item-icon-picker
                    kind="trophy"
                    noteKey="marketplace.goals.manage.form.externalIcon.note"
                    changeAriaKey="marketplace.goals.manage.form.externalIcon.changeAria"
                    [showColors]="false"
                    [shapeKinds]="externalIconKinds"
                    [shapeNameKeys]="externalIconNameKeys"
                    [shape]="externalIconShape()"
                    (shapeSelect)="onExternalIconShape($event)"
                  />
                  <p class="help-text">
                    {{ 'marketplace.goals.manage.form.externalIcon.hint' | t }}
                  </p>
                </div>
              }
            </div>
          }
        </fieldset>
      </div>
      <!-- Step 3: Modality, Limits & Policy -->
      <div class="form-section" [hidden]="(!single() && step() !== 2) || builderOpen()">
        <fieldset class="pane contributions-pane" tabindex="-1">
          <legend class="pane-title" [class.tpi-sr-only]="single()">
            {{ 'marketplace.goals.manage.form.contributionMode' | t }}
          </legend>

          @if (!single()) {
            <ng-container [ngTemplateOutlet]="contributionFields" />
          }
          <div class="policy-fields">
            <div class="divider"></div>

            <div
              role="group"
              class="control-group"
              [attr.aria-label]="'marketplace.goals.manage.form.onFailure' | t"
              [attr.aria-describedby]="describedBy('onFailure', hasContributions())"
              [attr.data-invalid]="fieldError('onFailure') ? '' : null"
            >
              <p class="policy-title" aria-hidden="true">
                {{ 'marketplace.goals.manage.form.onFailure' | t }}
              </p>
              @if (single()) {
                <generic-segmented
                  [label]="'marketplace.goals.manage.form.onFailure' | t"
                  [options]="onFailureSegments()"
                  [(value)]="onFailure"
                />
                <p class="help-text">{{ onFailureTip(onFailure()) }}</p>
                @if (fieldError('onFailure'); as message) {
                  <p class="field-error" role="alert">{{ message }}</p>
                }
              } @else {
                <!-- Both options on one line. The kit's radios take no extra content, so a layer
                       with the same grid puts a small "i" right after each label: an invisible copy of
                       the label holds its place. -->
                <div class="policy-choice">
                  <generic-radio-group
                    name="onFailurePolicy"
                    orientation="horizontal"
                    distribute="equal"
                    [options]="onFailureOptions()"
                    [(value)]="onFailure"
                    [error]="fieldError('onFailure')"
                  />
                  <div class="policy-tips">
                    @for (option of onFailureOptions(); track option.value) {
                      <span class="policy-tip">
                        <span class="policy-tip-text" aria-hidden="true">{{ option.label }}</span>
                        <generic-tooltip
                          appearance="surface"
                          position="top"
                          [text]="onFailureTip(option.value)"
                        >
                          <button
                            genericButton
                            variant="quiet"
                            size="sm"
                            type="button"
                            class="policy-tip-button"
                            [attr.aria-label]="option.label + ': ' + onFailureTip(option.value)"
                          >
                            <generic-status-icon tone="info" [size]="12" />
                          </button>
                        </generic-tooltip>
                      </span>
                    }
                  </div>
                </div>
              }
              @if (hasContributions()) {
                <p class="help-text" [id]="helpId('onFailure')">
                  {{ 'marketplace.goals.manage.form.studentFavorHelp' | t }}
                </p>
              }
            </div>

            <div class="divider"></div>
            <!-- The closing date uses DD/MM/YYYY and 24 h time regardless of browser locale. -->
            <fieldset class="closes-fields">
              <legend class="closes-legend tpi-req">
                {{ 'marketplace.goals.manage.form.closesAt' | t }}
              </legend>
              <div class="closes-row">
                <generic-date-field
                  [label]="'marketplace.goals.manage.form.closesDate' | t"
                  [required]="true"
                  [disabled]="submitting() || hasContributions()"
                  [max]="maxClosesAtValue().slice(0, 10)"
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
                  [label]="'marketplace.goals.manage.form.closesTime' | t"
                  [required]="true"
                  [disabled]="submitting() || hasContributions()"
                  [error]="closesTimeError()"
                  [hourLabel]="'marketplace.professor.auctions.form.hourLabel' | t"
                  [minuteLabel]="'marketplace.professor.auctions.form.minuteLabel' | t"
                  [value]="closesTime()"
                  (valueChange)="setCloses(closesDate(), $event)"
                />
              </div>
              <p class="help-text">
                {{
                  (hasContributions()
                    ? 'marketplace.goals.manage.form.restrictedLockedHelp'
                    : 'marketplace.goals.manage.form.closesAtHelp'
                  ) | t
                }}
              </p>
            </fieldset>
          </div>

          @if (reachabilityWarning(); as warning) {
            <generic-callout
              class="reachability-warning"
              [tone]="warning.forfeit ? 'danger' : 'warning'"
              [title]="'marketplace.goals.manage.form.unreachableTitle' | t"
            >
              <p>{{ reachabilityMessage() }}</p>
            </generic-callout>
          }
          @if (single()) {
            <generic-disclosure
              flush
              density="compact"
              [title]="'marketplace.offerForm.advanced.title' | t"
              [summary]="'marketplace.offerForm.advanced.optional' | t"
              [(open)]="extrasOpen"
            >
              <div class="extras-body">
                <ng-container [ngTemplateOutlet]="descriptionField" />
                <ng-container [ngTemplateOutlet]="contributionFields" />
              </div>
            </generic-disclosure>
            <generic-disclosure
              flush
              density="compact"
              [title]="'marketplace.goals.manage.form.studentView' | t"
              [(open)]="studentViewOpen"
            >
              <div class="student-view-card">
                <generic-item-icon [kind]="rewardPreview()?.kind ?? 'coin'" [size]="40" />
                <div class="student-view-text">
                  <strong>
                    {{ title() || ('marketplace.goals.manage.form.titlePlaceholder' | t) }}
                  </strong>
                  <span>{{ studentViewLine() }}</span>
                </div>
              </div>
            </generic-disclosure>
          }
        </fieldset>
      </div>
      <div class="form-section" [hidden]="single() || step() !== 3">
        <fieldset class="pane" tabindex="-1">
          <legend class="pane-title">
            {{ 'marketplace.goals.manage.form.steps.review' | t }}
          </legend>
          @if (reachabilityWarning(); as warning) {
            <generic-callout
              [tone]="warning.forfeit ? 'danger' : 'warning'"
              [title]="'marketplace.goals.manage.form.unreachableTitle' | t"
            >
              <p>{{ reachabilityMessage() }}</p>
            </generic-callout>
          }
          <generic-data-list [items]="reviewItems()" [columns]="3" />
        </fieldset>
      </div>
      @if (single() && builderOpen()) {
        <div class="builder">
          <generic-button class="builder-back" variant="link" size="sm" (click)="closeBuilder()">
            ‹ {{ 'marketplace.goals.manage.form.backToGoal' | t }}
          </generic-button>
          <generic-filter-chips
            appearance="pill"
            [label]="'marketplace.goals.manage.form.selectTemplate' | t"
            [multiple]="false"
            [options]="templateChips()"
            [value]="[selectedTemplateId()]"
            (valueChange)="onTemplateChip($event)"
          />
          @if (showIconPicker()) {
            <div class="image-card">
              <app-item-icon-picker
                [kind]="iconKind()"
                [maxShape]="maxIconShape()"
                [variants]="iconVariants()"
                [shape]="iconShape()"
                [variant]="iconVariant()"
                (shapeSelect)="iconShape.set($event)"
                (variantSelect)="iconVariant.set($event)"
              />
              <p class="help-text">{{ 'marketplace.goals.manage.form.imageAuto' | t }}</p>
            </div>
          }
          <div class="builder-fields reward-layout">
            <div class="nested-fields">
              <ng-container [ngTemplateOutlet]="templateFields" />
            </div>
          </div>
        </div>
      }
      <!-- Action buttons -->
      <div class="actions">
        @if (single() && builderOpen()) {
          <generic-button variant="ghost" (click)="closeBuilder()">
            {{ 'marketplace.goals.manage.form.back' | t }}
          </generic-button>
          <generic-button variant="primary" (click)="finishBuilder()">
            {{ 'marketplace.goals.manage.form.useItem' | t }}
          </generic-button>
        } @else {
          <generic-button variant="ghost" [disabled]="submitting()" (click)="cancelled.emit()">
            {{ 'marketplace.goals.manage.form.cancel' | t }}
          </generic-button>

          @if (!single() && step() > 0) {
            <generic-button
              variant="ghost"
              [disabled]="submitting()"
              (click)="goToStep(step() - 1)"
            >
              {{ 'marketplace.goals.manage.form.previous' | t }}
            </generic-button>
          }
          @if (!single() && step() < 3) {
            <generic-button
              variant="primary"
              [disabled]="submitting()"
              (click)="goToStep(step() + 1)"
            >
              {{ 'marketplace.goals.manage.form.next' | t }}
            </generic-button>
          }
          <span class="review-actions" [hidden]="!single() && step() !== 3">
            @if (!isEdit()) {
              <generic-button
                variant="secondary"
                [disabled]="submitting()"
                (click)="submitCreate(false)"
              >
                {{
                  (isSubmitting('draft')
                    ? 'marketplace.goals.manage.form.savingDraft'
                    : 'marketplace.goals.manage.form.saveDraft'
                  ) | t
                }}
              </generic-button>

              <generic-button
                variant="primary"
                [disabled]="submitting()"
                (click)="submitCreate(true)"
              >
                {{
                  (isSubmitting('publish')
                    ? 'marketplace.goals.manage.form.publishingGoal'
                    : 'marketplace.goals.manage.form.publishGoal'
                  ) | t
                }}
              </generic-button>
            } @else {
              @if (isDraft()) {
                <generic-button
                  variant="secondary"
                  [disabled]="submitting()"
                  (click)="submitSaveAndPublish()"
                >
                  {{ 'marketplace.goals.manage.form.saveAndPublish' | t }}
                </generic-button>
              }

              <generic-button variant="primary" [disabled]="submitting()" (click)="submitUpdate()">
                {{
                  (isSubmitting('update')
                    ? 'marketplace.goals.manage.form.savingChanges'
                    : 'marketplace.goals.manage.form.saveChanges'
                  ) | t
                }}
              </generic-button>
            }
          </span>
        }
      </div>
    </form>

    @if (unreachableConfirmOpen()) {
      <generic-confirm-modal
        [destructive]="reachabilityWarning()?.forfeit ?? false"
        [(open)]="unreachableConfirmOpen"
        [title]="'marketplace.goals.manage.form.unreachableConfirmTitle' | t"
        [message]="reachabilityMessage()"
        [confirmLabel]="'marketplace.goals.manage.form.unreachableConfirmAction' | t"
        [cancelLabel]="'marketplace.goals.manage.form.unreachableConfirmCancel' | t"
        (confirmed)="confirmUnreachablePublish()"
        (cancelled)="cancelUnreachablePublish()"
      />
    }

    <ng-template #rewardCard>
      <div class="reward-card-col">
        @if (rewardPreview(); as item) {
          <!-- The full card, with the item turning in 3D: it fills its column beside the fields. -->
          <app-market-item-card
            class="reward-preview"
            density="full"
            [art3d]="true"
            [artSize]="140"
            [clampName]="false"
            [interactive]="false"
            [name]="item.name"
            [typeLabel]="item.typeLabel"
            [tone]="item.tone"
            [kind]="item.kind"
            [tier]="item.tier"
            [variant]="item.variant"
            [effect]="item.description"
          >
            <!-- What the student gets, line by line, as the shop explains it. -->
            <dl notes class="reward-lines">
              @for (line of item.lines; track line.label) {
                <div>
                  <dt>{{ line.label }}</dt>
                  <dd>{{ line.value }}</dd>
                </div>
              }
            </dl>
            <!-- A template copy never was on sale: only an existing offer has a shop price. -->
            @if (item.price; as price) {
              <dl facts class="reward-price">
                <dt>{{ 'marketplace.goals.manage.form.storePrice' | t }}</dt>
                <dd>
                  <generic-item-icon kind="coin" [size]="18" />
                  <span class="tpi-num">{{ price }}</span>
                </dd>
              </dl>
            }
          </app-market-item-card>
        } @else {
          <p class="preview-empty">
            {{ 'marketplace.goals.manage.form.previewEmpty' | t }}
          </p>
        }
      </div>
    </ng-template>

    <ng-template #descriptionField>
      <generic-textarea
        [rows]="2"
        [label]="'marketplace.goals.manage.form.description' | t"
        [maxLength]="maxDescriptionLength"
        [showCount]="true"
        [placeholder]="'marketplace.goals.manage.form.descriptionPlaceholder' | t"
        [error]="fieldError('description')"
        [disabled]="submitting()"
        [(value)]="description"
      />
    </ng-template>

    <ng-template #templateSelect>
      <div class="tip-field wide">
        <app-field-tip
          [label]="'marketplace.goals.manage.form.selectTemplate' | t"
          [required]="true"
          [tip]="'marketplace.goals.manage.form.tips.selectTemplate' | t"
        />
        <generic-select
          [label]="'marketplace.goals.manage.form.selectTemplate' | t"
          [labelHidden]="true"
          [options]="templateSelectOptions()"
          [hint]="
            hasContributions() ? ('marketplace.goals.manage.form.restrictedLockedHelp' | t) : ''
          "
          [disabled]="submitting() || hasContributions()"
          [(value)]="selectedTemplateId"
        />
      </div>
    </ng-template>

    <ng-template #templateFields>
      @if (selectedTemplateItemType()) {
        <!-- The item is named and described first, then its mechanics. -->
        <div class="tip-field wide">
          <app-field-tip
            [label]="'marketplace.goals.manage.form.customName' | t"
            [tip]="'marketplace.goals.manage.form.tips.customName' | t"
          />
          <generic-input
            [maxlength]="maxTitleLength"
            [label]="'marketplace.goals.manage.form.customName' | t"
            [labelHidden]="true"
            [placeholder]="rewardPreview()?.name ?? ''"
            [error]="fieldError('rewardCustomName')"
            [hint]="
              hasContributions() ? ('marketplace.goals.manage.form.restrictedLockedHelp' | t) : ''
            "
            [disabled]="submitting() || hasContributions()"
            [(value)]="rewardCustomName"
          />
        </div>
        <generic-textarea
          [rows]="2"
          [maxLength]="maxDescriptionLength"
          [showCount]="true"
          [label]="'marketplace.goals.manage.form.customDescription' | t"
          [placeholder]="templateDescription()"
          [error]="fieldError('rewardCustomDescription')"
          [hint]="
            hasContributions()
              ? ('marketplace.goals.manage.form.restrictedLockedHelp' | t)
              : ('marketplace.goals.manage.form.tips.customDescription' | t)
          "
          [disabled]="submitting() || hasContributions()"
          [(value)]="rewardCustomDescription"
        />
      }

      @if (selectedTemplateItemType() === 'SHIELD') {
        <div class="tip-field">
          <app-field-tip
            [label]="'marketplace.goals.manage.form.charges' | t"
            [required]="true"
            [tip]="'marketplace.goals.manage.form.tips.charges' | t"
          />
          <generic-input
            type="text"
            inputmode="numeric"
            class="tpi-num"
            [appCodeField]="digitChar"
            [maxlength]="fieldLength.charges"
            [label]="'marketplace.goals.manage.form.charges' | t"
            [labelHidden]="true"
            [error]="fieldError('rewardCharges')"
            [hint]="
              hasContributions()
                ? ('marketplace.goals.manage.form.restrictedLockedHelp' | t)
                : ('marketplace.goals.manage.form.chargesHint' | t)
            "
            [disabled]="submitting() || hasContributions()"
            [(value)]="rewardChargesStr"
          />
        </div>
      } @else if (
        selectedTemplateItemType() === 'BOOST_XP' || selectedTemplateItemType() === 'BOOST_COINS'
      ) {
        <div class="tip-field">
          <app-field-tip
            [label]="'marketplace.goals.manage.form.multiplier' | t"
            [required]="true"
            [tip]="'marketplace.goals.manage.form.tips.multiplier' | t"
          />
          <generic-input
            type="text"
            inputmode="decimal"
            class="tpi-num"
            [appCodeField]="decimalChar"
            [maxlength]="fieldLength.multiplier"
            [label]="'marketplace.goals.manage.form.multiplier' | t"
            [labelHidden]="true"
            [error]="fieldError('rewardMultiplier')"
            [hint]="
              hasContributions()
                ? ('marketplace.goals.manage.form.restrictedLockedHelp' | t)
                : ('marketplace.goals.manage.form.multiplierHint' | t)
            "
            [disabled]="submitting() || hasContributions()"
            [(value)]="rewardMultiplierStr"
          />
        </div>
        <div class="tip-field">
          <app-field-tip
            [label]="'marketplace.goals.manage.form.attempts' | t"
            [required]="true"
            [tip]="'marketplace.goals.manage.form.tips.attempts' | t"
          />
          <generic-input
            type="text"
            inputmode="numeric"
            class="tpi-num"
            [appCodeField]="digitChar"
            [maxlength]="fieldLength.attempts"
            [label]="'marketplace.goals.manage.form.attempts' | t"
            [labelHidden]="true"
            [error]="fieldError('rewardAttempts')"
            [hint]="
              hasContributions()
                ? ('marketplace.goals.manage.form.restrictedLockedHelp' | t)
                : ('marketplace.goals.manage.form.attemptsHint' | t)
            "
            [disabled]="submitting() || hasContributions()"
            [(value)]="rewardAttemptsStr"
          />
        </div>
        <div class="tip-field">
          <app-field-tip
            [label]="'marketplace.offerForm.ruleLabel' | t"
            [tip]="'marketplace.offerForm.tips.rule' | t"
          />
          <generic-select
            [label]="'marketplace.offerForm.ruleLabel' | t"
            [labelHidden]="true"
            [options]="consumptionOptions()"
            [disabled]="submitting() || hasContributions()"
            [(value)]="rewardConsumption"
          />
        </div>
      }
      @if (rewardHasChallengeScope()) {
        <!-- Shields and boosts both choose where they apply and whether in exams. -->
        <div class="tip-field">
          <app-field-tip
            [label]="'marketplace.offerForm.whereTerm' | t"
            [tip]="'marketplace.offerForm.tips.where' | t"
          />
          <generic-select
            [label]="'marketplace.offerForm.whereTerm' | t"
            [labelHidden]="true"
            [options]="appliesOptions()"
            [disabled]="submitting() || hasContributions()"
            [(value)]="rewardApplies"
          />
        </div>
        <generic-switch
          [label]="'marketplace.offerForm.usableInExamsTerm' | t"
          [hint]="
            hasContributions()
              ? ('marketplace.goals.manage.form.restrictedLockedHelp' | t)
              : ('marketplace.offerForm.usableInExamsHint' | t)
          "
          [disabled]="submitting() || hasContributions()"
          [(checked)]="rewardUsableInExams"
        />
      }
    </ng-template>

    <ng-template #contributionFields>
      <div class="contribution-fields">
        <div
          role="group"
          class="control-group"
          [attr.aria-label]="'marketplace.goals.manage.form.contributionMode' | t"
          [attr.aria-describedby]="describedBy('contributionMode', hasContributions())"
          [attr.data-invalid]="fieldError('contributionMode') ? '' : null"
        >
          <generic-segmented
            [label]="'marketplace.goals.manage.form.contributionMode' | t"
            [options]="contributionModeOptions()"
            [value]="contributionMode()"
            (valueChange)="onContributionModeChange($event)"
          />
          @if (fieldError('contributionMode')) {
            <p class="field-error" role="alert" [id]="errorId('contributionMode')">
              {{ fieldError('contributionMode') }}
            </p>
          }
          @if (hasContributions()) {
            <p class="help-text" [id]="helpId('contributionMode')">
              {{ 'marketplace.goals.manage.form.restrictedLockedHelp' | t }}
            </p>
          }
        </div>

        @if (contributionMode() === 'FREE') {
          <p class="help-text">{{ 'marketplace.goals.manage.form.modeFreeDesc' | t }}</p>
          <div class="fields-row">
            <div class="field-container">
              <app-field-tip
                class="contribution-tip"
                [label]="'marketplace.goals.manage.form.minContribution' | t"
                [tip]="'marketplace.goals.manage.form.tips.minContribution' | t"
              />
              <generic-input
                type="text"
                inputmode="numeric"
                class="tpi-num"
                [maxlength]="fieldLength.goalAmount"
                [label]="'marketplace.goals.manage.form.minContribution' | t"
                [labelHidden]="true"
                [placeholder]="'marketplace.goals.manage.form.minContributionPlaceholder' | t"
                [error]="fieldError('minContribution')"
                [hint]="
                  hasContributions()
                    ? initialMinContribution() !== undefined
                      ? ('marketplace.goals.manage.form.studentFavorHelp' | t)
                      : ('marketplace.goals.manage.form.restrictedLockedHelp' | t)
                    : ('marketplace.goals.manage.form.amountMaxHint' | t)
                "
                [disabled]="
                  submitting() || (hasContributions() && initialMinContribution() === undefined)
                "
                [value]="minContributionStr()"
                (valueChange)="onMinContributionChange($event)"
                (focusout)="clampMinContribution()"
                (keydown)="rejectNonDigits($event)"
                (paste)="rejectNonDigits($event)"
                (beforeinput)="rejectNonDigits($event)"
              />
            </div>

            <div class="field-container">
              <app-field-tip
                class="contribution-tip"
                [label]="'marketplace.goals.manage.form.maxPerStudent' | t"
                [tip]="'marketplace.goals.manage.form.tips.maxPerStudent' | t"
              />
              <generic-input
                type="text"
                inputmode="numeric"
                class="tpi-num"
                [maxlength]="fieldLength.goalAmount"
                [label]="'marketplace.goals.manage.form.maxPerStudent' | t"
                [labelHidden]="true"
                [placeholder]="'marketplace.goals.manage.form.maxPerStudentPlaceholder' | t"
                [error]="fieldError('maxPerStudent')"
                [hint]="
                  hasContributions()
                    ? initialMaxPerStudent() !== undefined
                      ? ('marketplace.goals.manage.form.studentFavorHelp' | t)
                      : ('marketplace.goals.manage.form.restrictedLockedHelp' | t)
                    : ('marketplace.goals.manage.form.amountMaxHint' | t)
                "
                [disabled]="
                  submitting() || (hasContributions() && initialMaxPerStudent() === undefined)
                "
                [value]="maxPerStudentStr()"
                (valueChange)="onMaxPerStudentChange($event)"
                (focusout)="clampMaxPerStudent()"
                (keydown)="rejectNonDigits($event)"
                (paste)="rejectNonDigits($event)"
                (beforeinput)="rejectNonDigits($event)"
              />
            </div>
          </div>
        } @else {
          <p class="help-text">{{ 'marketplace.goals.manage.form.modeFixedDesc' | t }}</p>
          <div class="field-container">
            <app-field-tip
              class="contribution-tip"
              [label]="'marketplace.goals.manage.form.fixedAmount' | t"
              [required]="true"
              [tip]="'marketplace.goals.manage.form.tips.fixedAmount' | t"
            />
            <generic-input
              type="text"
              inputmode="numeric"
              class="tpi-num"
              [maxlength]="fieldLength.goalAmount"
              [label]="'marketplace.goals.manage.form.fixedAmount' | t"
              [labelHidden]="true"
              [placeholder]="'marketplace.goals.manage.form.fixedAmountPlaceholder' | t"
              [error]="fieldError('fixedAmount')"
              [hint]="
                hasContributions()
                  ? ('marketplace.goals.manage.form.restrictedLockedHelp' | t)
                  : ('marketplace.goals.manage.form.amountMaxHint' | t)
              "
              [disabled]="submitting() || hasContributions()"
              [(value)]="fixedAmountStr"
              (keydown)="rejectNonDigits($event)"
              (paste)="rejectNonDigits($event)"
              (beforeinput)="rejectNonDigits($event)"
            />
          </div>
        }
      </div>
    </ng-template>
  `,
  styleUrl: './goal-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalFormComponent {
  private readonly legendPrefix = 'goal-form-legend-' + nextGoalFormId++;

  /** Id of the title of a group that has a help button: the group is named by it, not by the whole legend. */
  protected legendId(key: string): string {
    return this.legendPrefix + '-' + key;
  }

  protected readonly helpTopics = MARKETPLACE_HELP_TOPICS;
  protected readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);

  readonly courseId = input.required<string>();
  readonly initialGoal = input<GoalProfessorView | null | undefined>(null);
  readonly templates = input<BaseTemplate[]>([]);
  /**
   * The offers that can be a goal reward, searched and paged by the server
   * (`purpose=GOAL_REWARD`, tpi-market#353). The page owns the request.
   */
  readonly rewardPicker = input<OfferPicker | null>(null);
  /** Enrolled students count in the cohort, used to warn when the target is unreachable. */
  readonly enrolledStudents = input<number | null>(null);
  /** The live offer the stored reward came from, read by id; `null` when there is none. */
  readonly storedOffer = input<CourseCatalogManageOffer | null>(null);
  /** The stored reward's offer no longer exists (the read by id answered 404). */
  readonly storedOfferMissing = input(false);
  readonly submitting = input(false);

  /** Submit button last pressed: while `submitting`, that button shows the busy text. */
  private readonly submitKind = signal<'draft' | 'publish' | 'update'>('draft');
  readonly serverFieldErrors = input<GoalApiFieldErrors>({});

  readonly saveDraft = output<GoalCreateRequest>();
  readonly publishGoal = output<GoalCreateRequest>();
  readonly saveChanges = output<GoalUpdateRequest>();
  readonly saveAndPublish = output<GoalUpdateRequest>();
  readonly cancelled = output<void>();

  /**
   * `steps` is the four-step wizard; `single` puts data, benefit and contributions on one screen,
   * for the side panel, with the reward card folded and the actions always in view.
   */
  readonly layout = input<'steps' | 'single'>('steps');
  protected readonly single = computed(() => this.layout() === 'single');
  protected readonly previewOpen = signal(false);
  protected readonly extrasOpen = signal(false);
  protected readonly studentViewOpen = signal(false);
  /** The sub-screen that builds the reward item from a template (single layout). */
  protected readonly builderOpen = signal(false);

  protected openBuilder(): void {
    if (!this.selectedTemplateId()) {
      const first = this.eligibleTemplates()[0];
      if (first) this.selectedTemplateId.set(first.templateId);
    }
    this.builderOpen.set(true);
    this.focusVisibleField();
  }

  protected closeBuilder(): void {
    this.builderOpen.set(false);
  }

  /** "Listo": back to the goal, unless the item still has errors. */
  protected finishBuilder(): void {
    this.touched.set(true);
    if (this.rewardFieldInvalid()) {
      this.focusVisibleField();
      return;
    }
    this.builderOpen.set(false);
  }

  private rewardFieldInvalid(): boolean {
    return Object.keys(this.validationErrors()).some(field => {
      const key = field.replace(/_/g, '').toLowerCase();
      return (
        key.startsWith('reward') ||
        ['customname', 'customdescription', 'charges', 'multiplier', 'attempts'].includes(key)
      );
    });
  }

  protected readonly templateChips = computed(() =>
    this.eligibleTemplates().map(template => ({
      value: template.templateId,
      label: template.name,
    })),
  );

  protected onTemplateChip(values: string[]): void {
    const id = values[0];
    if (id && id !== this.selectedTemplateId()) this.selectedTemplateId.set(id);
  }

  protected readonly sourceSegments = computed(() =>
    this.rewardSourceOptions().map(option => ({
      value: option.value,
      label: option.label,
      disabled: option.disabled,
    })),
  );

  protected readonly onFailureSegments = computed(() =>
    this.onFailureOptions().map(option => ({
      value: option.value,
      label: option.label,
      disabled: option.disabled,
    })),
  );

  protected readonly typeKinds = TYPE_KINDS;

  /** Art of each card of {@link listedOffers}, in the same order. */
  private readonly offerArts = viewChildren('offerArt', { read: TemplateRef });

  /** The reward offers as compact cards: art, name and type · price. */
  protected readonly offerCards = computed((): GenericOptionCard[] => {
    this.i18n.lang();
    const states = this.offerStates();
    const disabled = this.submitting() || this.hasContributions();
    const arts = this.offerArts();
    const cards: GenericOptionCard[] = this.listedOffers().map((offer, index) => {
      const state = states.get(offer.id);
      const status =
        state && state !== 'ACTIVE'
          ? ` · ${this.i18n.t(`marketplace.goals.manage.form.offerStatus.${state}`)}`
          : '';
      return {
        value: String(offer.id),
        title: offer.customName,
        description: `${describeItemType(this.i18n, offer.itemType)} · ${this.formatCoinsWithUnit(offer.coinPrice)}${status}`,
        // The kit sprite until the coloured art is rendered, then the art in the shop colour.
        ...(arts[index] ? { art: arts[index] } : { item: TYPE_KINDS[offer.itemType] }),
        itemTier: offer.icon.shape,
        disabled,
      };
    });
    const missingId = this.missingStoredOfferId();
    if (missingId !== undefined) {
      const name = this.initialGoal()?.rewardItem?.customName ?? `#${missingId}`;
      cards.push({
        value: String(missingId),
        title: name,
        description: this.i18n.t('marketplace.goals.manage.form.offerStatus.missing'),
        disabled,
      });
    }
    return cards;
  });

  /** The search only earns its row when the list is long or already filtered. */
  protected readonly showOfferSearch = computed(
    () => (this.rewardPicker()?.total() ?? 0) > 4 || !!this.rewardPicker()?.term(),
  );

  /** "Así lo ven tus alumnos": reward, progress and closing in one line. */
  protected readonly studentViewLine = computed(() => {
    this.i18n.lang();
    const t = (key: string, params?: Record<string, string>): string =>
      this.i18n.t(`marketplace.goals.manage.form.${key}`, params);
    const reward =
      this.benefitType() === 'ITEM' ? this.rewardPreview()?.name : this.externalBenefitTitle();
    const closes = this.closesAt() ? new Date(this.closesAt()) : null;
    return [
      reward ? t('studentViewReward', { name: reward }) : '',
      t('studentViewProgress', {
        target: this.targetAmountStr() || '0',
        closes: closes && !Number.isNaN(closes.getTime()) ? this.format.dateTime(closes) : '—',
      }),
    ]
      .filter(Boolean)
      .join(' · ');
  });

  readonly step = signal(0);
  readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return ['data', 'benefit', 'contributions', 'review'].map(id => ({
      id,
      label: this.i18n.t(`marketplace.goals.manage.form.steps.${id}`),
      locked: this.submitting(),
    }));
  });
  readonly reviewItems = computed(() => {
    this.i18n.lang();
    const label = (key: string): string => this.i18n.t(`marketplace.goals.manage.form.${key}`);
    const coins = (text: string): string => {
      const amount = parseAmount(text);
      return amount === undefined ? label('reviewNoLimit') : this.formatCoinsWithUnit(amount);
    };
    const free = this.contributionMode() === 'FREE';
    const reward =
      this.benefitType() === 'ITEM' ? this.rewardPreview()?.name : this.externalBenefitTitle();
    const closesAt = toMarketDateTime(this.closesAt());
    return [
      { label: label('title'), value: this.title() },
      { label: label('targetAmount'), value: coins(this.targetAmountStr()) },
      {
        label: label('closesAt'),
        value: closesAt ? goalClosingDate(this.i18n, this.format, closesAt) : '—',
      },
      {
        label: label('benefitType'),
        value: this.i18n.t(`marketplace.goals.manage.benefitType.${this.benefitType()}`),
      },
      { label: label('reviewReward'), value: (reward ?? '') || '—' },
      { label: label('contributionMode'), value: label(free ? 'modeFree' : 'modeFixed') },
      ...(free
        ? [
            { label: label('reviewMinContribution'), value: coins(this.minContributionStr()) },
            { label: label('reviewMaxPerStudent'), value: coins(this.maxPerStudentStr()) },
          ]
        : [{ label: label('fixedAmount'), value: coins(this.fixedAmountStr()) }]),
      {
        label: label('onFailure'),
        value: label(this.onFailure() === 'FORFEIT' ? 'onFailureForfeit' : 'onFailureRefund'),
      },
      { label: label('reviewDescription'), value: this.description().trim() || '—' },
    ];
  });

  /** Each contract field belongs to exactly one step, including snake_case server names. */
  private fieldStep(field: string): number {
    const key = field.replace(/_/g, '').toLowerCase();
    if (
      key.startsWith('reward') ||
      key.startsWith('external') ||
      key === 'benefittype' ||
      key === 'customname' ||
      key === 'customdescription' ||
      key === 'charges' ||
      key === 'multiplier' ||
      key === 'attempts'
    )
      return 1;
    if (key === 'closesat') return 2;
    if (
      ['contributionmode', 'mincontribution', 'maxperstudent', 'fixedamount', 'onfailure'].includes(
        key,
      )
    )
      return 2;
    return 0;
  }

  goToStep(target: number): void {
    if (this.submitting() || target < 0 || target > 3 || target === this.step()) return;
    if (target > this.step()) {
      this.touched.set(true);
      const invalid = Object.keys(this.validationErrors()).find(
        field => this.fieldStep(field) < target,
      );
      if (invalid) {
        this.step.set(this.fieldStep(invalid));
        this.focusVisibleField();
        return;
      }
    }
    this.step.set(target);
    this.focusVisibleField();
  }

  private focusVisibleField(): void {
    afterNextRender(
      () => {
        const pane = this.host.nativeElement.querySelector<HTMLElement>(
          this.single() ? '.goal-form' : '.form-section:not([hidden]) .pane',
        );
        (
          pane?.querySelector<HTMLElement>(
            '[aria-invalid="true"], .control-group[data-invalid] input:not(:disabled), .control-group[data-invalid] button:not(:disabled)',
          ) ?? pane
        )?.focus();
      },
      { injector: this.injector },
    );
  }

  readonly isEdit = computed(() => !!this.initialGoal());
  /** Only a draft can still be published, so the edit form offers it just then. */
  readonly isDraft = computed(() => this.initialGoal()?.status === 'DRAFT');
  readonly hasContributions = computed(() => {
    const goal = this.initialGoal();
    if (!goal) return false;
    return (
      goal.hasContributions || (goal.committedAmount !== undefined && goal.committedAmount > 0)
    );
  });

  /**
   * The offers the server answered for the current search (`purpose=GOAL_REWARD`, tpi-market#353):
   * shields and `PER_EXAM` boosts only (CA2 / D28), so nothing is filtered here.
   */
  private readonly pageOffers = computed<CourseCatalogManageOffer[]>(() =>
    (this.rewardPicker()?.offers() ?? []).map(raw =>
      // An offer without configuration still gets its option instead of breaking the select.
      mapOffer({ ...raw, configuration: raw.configuration ?? {} }),
    ),
  );

  /**
   * The offer picked in the select, as it was when picked: a later search may leave it out of the
   * answered page, and it must stay selected and previewed.
   */
  private readonly pickedOffer = signal<CourseCatalogManageOffer | null>(null);

  /** The selected reward offer: from the visible page, else as picked, else the stored one. */
  readonly selectedOffer = computed<CourseCatalogManageOffer | undefined>(() => {
    const id = Number(this.selectedOfferIdStr());
    if (!id) return undefined;
    return (
      this.pageOffers().find(offer => offer.id === id) ??
      [this.pickedOffer(), this.storedOffer()].find(offer => offer?.id === id) ??
      undefined
    );
  });

  /** The options of the select: the visible page, plus the selected offer when it is not on it. */
  protected readonly listedOffers = computed<CourseCatalogManageOffer[]>(() => {
    const page = this.pageOffers();
    const selected = this.selectedOffer();
    return selected && !page.some(offer => offer.id === selected.id) ? [selected, ...page] : page;
  });

  /** Picks an offer of the select and keeps it as it is now (see {@link pickedOffer}). */
  protected onOfferSelected(value: string): void {
    this.selectedOfferIdStr.set(value);
    const id = Number(value);
    const offer = this.pageOffers().find(candidate => candidate.id === id);
    if (offer) this.pickedOffer.set(offer);
  }

  /** The search of the reward offers; it reaches the server once the typing stops. */
  protected onOfferSearch(term: string): void {
    this.rewardPicker()?.term.set(term);
  }

  /** The first answer of the reward offers is still on its way. */
  protected readonly offersLoadingFirst = computed(
    () => !!this.rewardPicker()?.loading() && this.rewardPicker()?.total() === undefined,
  );

  /**
   * The reward offers could not be read. The form says so with its own words and a retry: a
   * backend `detail` never reaches the professor (AGENTS.md FORBIDDEN #12).
   */
  protected readonly offersLoadFailed = computed(() => !!this.rewardPicker()?.error());

  /**
   * The course has no offer that can be a reward: the server found none without a search, and no
   * stored reward is selected. Not while a request runs (the total may be the one of a search).
   */
  protected readonly noEligibleOffers = computed(() => {
    const picker = this.rewardPicker();
    return (
      !picker?.loading() &&
      (picker?.total() ?? 0) === 0 &&
      (picker?.unfiltered() ?? true) &&
      this.selectedOffer() === undefined &&
      this.missingStoredOfferId() === undefined
    );
  });

  /** "Se muestran 20 de 35": the server found more offers than the select lists. */
  protected readonly offerRefineHint = computed(() => {
    const picker = this.rewardPicker();
    const total = picker?.total() ?? 0;
    if (!picker || total <= picker.size) return '';
    this.i18n.lang();
    return this.i18n.t('marketplace.goals.manage.form.offerRefine', {
      shown: picker.offers().length,
      total,
    });
  });

  /** A search that matches nothing: said under the select, which keeps the selected offer. */
  protected readonly offerNoMatch = computed(() => {
    const picker = this.rewardPicker();
    return !!picker && !picker.loading() && !picker.unfiltered() && picker.total() === 0;
  });

  // A template reward is always saved as a PER_EXAM boost (see the reward payload), whatever the
  // template's own default mode, so only its item type decides whether it can be a reward.
  readonly eligibleTemplates = computed(() =>
    this.templates().filter(template => isRewardItemAllowed(template.itemType, 'PER_EXAM')),
  );

  /** The picked reward item as the student's shop shows it: icon, name, description and price. */
  readonly rewardPreview = computed(() => {
    this.i18n.lang();
    if (this.benefitType() !== 'ITEM') return null;
    const item = (
      itemType: ItemType,
      name: string,
      description: string,
      price: number | null,
      configuration: StorefrontOfferConfiguration,
      tier = 1,
      variant: ItemIconColor = 'default',
    ) => ({
      name,
      description,
      price: price === null ? null : formatCoinAmount(this.i18n, price),
      lines: describeOfferEffect(this.i18n, { itemType, configuration }),
      tier,
      variant,
      typeLabel: describeItemType(this.i18n, itemType),
      tone: TYPE_TONES[itemType],
      kind: TYPE_KINDS[itemType],
    });
    if (this.rewardItemSource() === 'offer') {
      const offer = this.selectedOffer();
      return offer
        ? item(
            offer.itemType,
            offer.customName,
            // An empty custom description falls back to the effect, like the shop card.
            (offer.customDescription ?? '') || (offer.effectSummary ?? ''),
            offer.coinPrice,
            // A reward is never a skin (isRewardItemAllowed), so there are no extra parameters.
            offer.configuration as StorefrontOfferConfiguration,
            offer.icon.shape,
            offer.icon.variant,
          )
        : null;
    }
    const tpl = this.eligibleTemplates().find(t => t.templateId === this.selectedTemplateId());
    return tpl
      ? item(
          tpl.itemType,
          this.rewardCustomName() || tpl.name,
          this.rewardCustomDescription() || (tpl.description ?? ''),
          null,
          // What the professor is setting up, read live from the fields.
          {
            charges: Number(this.rewardChargesStr()) || null,
            applicableChallenges: this.rewardApplies() as ApplicableChallenges,
            usableInExams: this.rewardUsableInExams(),
            multiplier: Number(this.rewardMultiplierStr().replace(',', '.')) || null,
            boostMode: 'PER_EXAM',
            attempts: Number(this.rewardAttemptsStr()) || null,
            consumptionRule: this.rewardConsumption() as ConsumptionRule,
          },
          this.iconShape(),
          this.iconVariant(),
        )
      : null;
  });

  // Form signals
  readonly title = signal('');
  readonly description = signal('');
  protected readonly maxTitleLength = MAX_TITLE_LENGTH;
  protected readonly maxDescriptionLength = MAX_DESCRIPTION_LENGTH;
  protected readonly fieldLength = MARKET_FIELD_LENGTH;
  protected readonly digitChar = DIGIT_CHAR;
  protected readonly decimalChar = DECIMAL_CHAR;

  readonly targetAmountStr = signal('');
  readonly benefitType = signal<string>('ITEM');

  readonly rewardItemSource = signal<'offer' | 'template'>('offer');
  readonly selectedOfferIdStr = signal('');
  readonly selectedTemplateId = signal('');
  readonly rewardCustomName = signal('');
  readonly rewardCustomDescription = signal('');
  readonly rewardChargesStr = signal('1');
  readonly rewardMultiplierStr = signal('2');
  readonly rewardAttemptsStr = signal('1');
  readonly rewardConsumption = signal<string>('ALWAYS_CONSUME');

  /**
   * Challenges a template shield or boost applies to. Starts from the template's default (all
   * challenges when it has none) whenever the template changes; a loaded goal sets its own value.
   */
  readonly rewardApplies = linkedSignal<string, string>({
    source: this.selectedTemplateId,
    computation: templateId =>
      untracked(
        () =>
          this.eligibleTemplates().find(t => t.templateId === templateId)?.defaultConfiguration
            .applicableChallenges ?? 'ALL',
      ),
  });

  /**
   * Whether a template shield or boost also works in exams. Starts from the template's default
   * (allowed when it has none) whenever the template changes; a loaded goal sets its own value.
   */
  readonly rewardUsableInExams = linkedSignal<string, boolean>({
    source: this.selectedTemplateId,
    computation: templateId =>
      untracked(
        () =>
          this.eligibleTemplates().find(t => t.templateId === templateId)?.defaultConfiguration
            .usableInExams ?? true,
      ),
  });

  /** Picked icon shape of a template item (the kit `tier`); back to 1 whenever the template changes. */
  readonly iconShape = linkedSignal<string, number>({
    source: this.selectedTemplateId,
    computation: () => 1,
  });
  /** Picked icon colour of a template item; back to `default` whenever the template changes. */
  readonly iconVariant = linkedSignal<string, ItemIconColor>({
    source: this.selectedTemplateId,
    computation: () => 'default',
  });
  /** The icon is picked only for a new template item: offers bring theirs, a locked reward keeps it. */
  protected readonly showIconPicker = computed(
    () =>
      LOT_ICON_CHOICE_AVAILABLE &&
      this.rewardItemSource() === 'template' &&
      !!this.selectedTemplateItemType() &&
      !this.hasContributions(),
  );
  /** Kit sprite of the template's item type, whose shapes and colours the icon picker offers. */
  protected readonly iconKind = computed(
    () => TYPE_KINDS[this.selectedTemplateItemType() ?? 'SHIELD'],
  );
  protected readonly maxIconShape = computed(
    () => MAX_ICON_SHAPE[this.selectedTemplateItemType() ?? 'SHIELD'],
  );
  protected readonly iconVariants = computed(() =>
    pickableIconVariants(this.selectedTemplateItemType() ?? 'SHIELD'),
  );

  /** Options of the template's "where it works" and "usage rule", with the offer form's names. */
  protected readonly appliesOptions = computed<GenericSelectOption[]>(() =>
    this.optionsOf('applicable', ['ALL', 'THEORETICAL_ONLY', 'PRACTICAL_ONLY', 'NO_EXAMS']),
  );
  protected readonly consumptionOptions = computed<GenericSelectOption[]>(() =>
    this.optionsOf('consumption', ['ALWAYS_CONSUME', 'CONSUME_ON_PASS_ONLY']),
  );

  private optionsOf(group: string, values: readonly string[]): GenericSelectOption[] {
    this.i18n.lang();
    return values.map(value => ({
      value,
      label: this.i18n.t(`marketplace.offerForm.${group}.${value}`),
    }));
  }

  readonly externalBenefitTitle = signal('');
  readonly externalBenefitDescription = signal('');
  /** Sprite picked for an external benefit; null until the professor picks one (a trophy shows). */
  readonly externalIcon = signal<ItemKind | null>(null);
  protected readonly externalIconKinds = EXTERNAL_ICON_KINDS;
  protected readonly externalIconNameKeys = EXTERNAL_ICON_KINDS.map(
    kind =>
      `marketplace.goals.manage.form.externalIcon.shapes.${kind.replace(/-(\w)/g, (_, c: string) => c.toUpperCase())}`,
  );
  /** 1-based position of the shown sprite in the picker: the picked one, or the default trophy. */
  protected readonly externalIconShape = computed(
    () => EXTERNAL_ICON_KINDS.indexOf(externalBenefitIconOf({ icon: this.externalIcon() })) + 1,
  );

  protected onExternalIconShape(shape: number): void {
    this.externalIcon.set(EXTERNAL_ICON_KINDS[shape - 1] ?? null);
  }

  readonly contributionMode = signal<string>('FREE');
  readonly minContributionStr = signal('');
  readonly maxPerStudentStr = signal('');
  readonly fixedAmountStr = signal('');
  readonly onFailure = signal<string>('REFUND');
  /**
   * Closing time in local `yyyy-MM-ddTHH:mm` format. A new goal defaults to 7 days from today at
   * 23:59 (well inside the two-month limit); the loaded goal replaces it when editing.
   */
  readonly closesAt = signal(defaultGoalClosesAtValue());
  protected readonly closesDate = linkedSignal<string, string>({
    source: () => this.closesAt(),
    computation: (closesAt, previous) =>
      closesAt ? closesAt.slice(0, 10) : (previous?.value ?? ''),
  });
  protected readonly closesTime = linkedSignal<string, string>({
    source: () => this.closesAt(),
    computation: (closesAt, previous) =>
      closesAt ? closesAt.slice(11, 16) : (previous?.value ?? ''),
  });
  private readonly closesDateRaw = signal('');
  protected readonly closesDateTouched = signal(false);

  protected onClosesDateInput(event: Event): void {
    const target = event.target as HTMLInputElement | null;
    if (target) this.closesDateRaw.set(target.value);
  }

  protected setCloses(date: string, time: string): void {
    if (date) this.closesDateRaw.set('');
    this.closesDate.set(date);
    this.closesTime.set(time);
    this.closesAt.set(date && time ? `${date}T${time}` : '');
  }

  protected readonly closesDateError = computed(() => {
    this.i18n.lang();
    const invalidTyped = this.closesDateRaw().trim() !== '' && !this.closesDate();
    if (invalidTyped && (this.closesDateTouched() || this.touched())) {
      return this.i18n.t('common.dateField.invalid');
    }
    const err = this.fieldError('closesAt');
    return err && (this.closesTime() || !this.closesDate()) ? err : '';
  });

  protected readonly closesTimeError = computed(() => {
    const err = this.fieldError('closesAt');
    return err && !this.closesTime() && !!this.closesDate() ? err : '';
  });

  /** Warning when the goal target cannot be reached by the enrolled students under the set cap/quota. */
  readonly reachabilityWarning = computed(() =>
    checkGoalReachability({
      enrolledStudents: this.enrolledStudents(),
      targetAmount: parseAmount(this.targetAmountStr()),
      contributionMode: this.contributionMode() as GoalContributionMode,
      maxPerStudent: parseAmount(this.maxPerStudentStr()),
      fixedAmount: parseAmount(this.fixedAmountStr()),
      onFailure: this.onFailure() as GoalFailurePolicy,
    }),
  );

  readonly reachabilityMessage = computed(() => {
    this.i18n.lang();
    const warning = this.reachabilityWarning();
    if (!warning) return '';
    const students = this.i18n.t(
      warning.enrolledStudents === 1
        ? 'marketplace.goals.manage.units.studentOne'
        : 'marketplace.goals.manage.units.studentMany',
      { count: warning.enrolledStudents },
    );
    const maxCoins = this.formatCoinsWithUnit(warning.maxCollectible);
    const base = this.i18n.t('marketplace.goals.manage.form.unreachableMessage', {
      students,
      maxCoins,
    });
    return warning.forfeit
      ? `${base} ${this.i18n.t('marketplace.goals.manage.form.unreachableForfeitExtra')}`
      : base;
  });

  readonly unreachableConfirmOpen = signal(false);
  private pendingUnreachableAction: (() => void) | null = null;

  protected confirmUnreachablePublish(): void {
    const action = this.pendingUnreachableAction;
    this.pendingUnreachableAction = null;
    this.unreachableConfirmOpen.set(false);
    action?.();
  }

  protected cancelUnreachablePublish(): void {
    this.pendingUnreachableAction = null;
    this.unreachableConfirmOpen.set(false);
  }

  private formatCoinsWithUnit(amount: number): string {
    const unit = this.i18n.t(
      amount === 1
        ? 'marketplace.goals.manage.units.coinOne'
        : 'marketplace.goals.manage.units.coins',
    );
    return `${formatCoinAmount(this.i18n, amount)} ${unit}`;
  }

  // Initial bounds for restricted edit (D12)
  readonly initialMinContribution = computed(
    () => this.initialGoal()?.minContribution ?? undefined,
  );
  readonly initialMaxPerStudent = computed(() => this.initialGoal()?.maxPerStudent ?? undefined);
  readonly initialTargetAmount = computed(() => this.initialGoal()?.targetAmount ?? undefined);
  readonly committedAmount = computed(() => this.initialGoal()?.committedAmount ?? 0);

  // Restricted edit clamps (D12) run when the field loses focus, once the number is
  // complete: clamping per keystroke would rewrite the first digit of "400" into the
  // committed amount, and a value clamped back to the last rendered one would never
  // reach the kit control. While typing, the validation error explains the bound.

  /**
   * Refuses a typed character, an inserted text (IME, drop, browsers that skip keydown) or
   * a paste that is not digits, so "e", signs and decimal separators never reach an amount.
   * Editing keys and shortcuts pass; whatever still gets in is flagged by validation, not coerced.
   */
  rejectNonDigits(event: KeyboardEvent | ClipboardEvent | InputEvent): void {
    let inserted: string;
    if (event instanceof InputEvent) {
      inserted = event.data ?? '';
    } else if (event instanceof KeyboardEvent) {
      const plainKey = event.key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey;
      inserted = plainKey ? event.key : '';
    } else {
      inserted = event.clipboardData?.getData('text').trim() ?? '';
    }
    if (/[^0-9]/.test(inserted)) event.preventDefault();
  }

  onTargetAmountChange(val: string): void {
    this.targetAmountStr.set(val);
  }

  clampTargetAmount(): void {
    if (!this.hasContributions()) return;
    const num = parseAmount(this.targetAmountStr());
    if (num === undefined) return;
    const max = this.initialTargetAmount();
    const min = Math.max(1, this.committedAmount());
    if (max !== undefined && num > max) {
      this.targetAmountStr.set(String(max));
    } else if (num < min) {
      this.targetAmountStr.set(String(min));
    }
  }

  onMinContributionChange(val: string): void {
    this.minContributionStr.set(val);
  }

  clampMinContribution(): void {
    if (!this.hasContributions()) return;
    const num = parseAmount(this.minContributionStr());
    if (num === undefined) return;
    const max = this.initialMinContribution();
    if (max !== undefined && num > max) {
      this.minContributionStr.set(String(max));
    } else if (num < 1) {
      this.minContributionStr.set('1');
    }
  }

  onMaxPerStudentChange(val: string): void {
    this.maxPerStudentStr.set(val);
  }

  clampMaxPerStudent(): void {
    if (!this.hasContributions()) return;
    const num = parseAmount(this.maxPerStudentStr());
    if (num === undefined) return;
    const min = this.initialMaxPerStudent();
    if (min !== undefined && num < min) {
      this.maxPerStudentStr.set(String(min));
    }
  }

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** Unique per form instance, so help/error ids never collide between two forms. */
  private readonly idPrefix = `goal-form-${nextGoalFormId++}`;

  helpId(field: string): string {
    return `${this.idPrefix}-${field}-help`;
  }

  errorId(field: string): string {
    return `${this.idPrefix}-${field}-error`;
  }

  /** `aria-describedby` for a wrapped group control: its help (when shown) and its error. */
  describedBy(field: string, hasHelp: boolean): string | null {
    const ids = [
      hasHelp ? this.helpId(field) : '',
      this.fieldError(field) ? this.errorId(field) : '',
    ].filter(Boolean);
    return ids.length > 0 ? ids.join(' ') : null;
  }

  readonly touched = signal(false);

  /** Every editable field, to tell whether the form differs from how it started. */
  private readonly snapshot = computed(() =>
    JSON.stringify([
      this.title(),
      this.description(),
      this.targetAmountStr(),
      this.benefitType(),
      this.rewardItemSource(),
      this.selectedOfferIdStr(),
      this.selectedTemplateId(),
      this.rewardCustomName(),
      this.rewardCustomDescription(),
      this.rewardChargesStr(),
      this.rewardMultiplierStr(),
      this.rewardAttemptsStr(),
      this.rewardApplies(),
      this.rewardUsableInExams(),
      this.rewardConsumption(),
      this.iconShape(),
      this.iconVariant(),
      this.externalBenefitTitle(),
      this.externalBenefitDescription(),
      this.externalIcon(),
      this.contributionMode(),
      this.minContributionStr(),
      this.maxPerStudentStr(),
      this.fixedAmountStr(),
      this.onFailure(),
      this.closesAt(),
    ]),
  );
  /** The snapshot the form started with: the defaults, or the loaded goal. */
  private readonly pristine = signal(this.snapshot());
  /** True while the form differs from its initial value (the loaded goal when editing). */
  readonly isDirty = computed(() => this.snapshot() !== this.pristine());

  /**
   * Moves focus to the first control with an error, in document order. It waits for the
   * next render: the errors of the submit that just failed are not in the DOM yet.
   */
  focusFirstInvalid(): void {
    const fields = [
      ...Object.keys(this.serverFieldErrors()),
      ...Object.keys(this.validationErrors()),
    ];
    if (this.single()) {
      const keys = fields.map(field => field.replace(/_/g, '').toLowerCase());
      const extras = [
        'description',
        'contributionmode',
        'mincontribution',
        'maxperstudent',
        'fixedamount',
      ];
      if (keys.some(key => extras.includes(key))) {
        this.extrasOpen.set(true);
      } else if (this.rewardItemSource() === 'template' && this.rewardFieldInvalid()) {
        this.builderOpen.set(true);
      }
    }
    if (!this.single() && fields.length > 0)
      this.step.set(Math.min(...fields.map(field => this.fieldStep(field))));
    this.focusVisibleField();
  }

  constructor() {
    const clock = setInterval(() => this.now.set(new Date()), OFFER_CLOCK_TICK_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(clock));
    effect(() => {
      const serverErrors = this.serverFieldErrors();
      if (Object.keys(serverErrors).length > 0) {
        untracked(() => this.focusFirstInvalid());
      }
    });

    effect(() => {
      const goal = this.initialGoal();
      if (!goal) return;
      untracked(() => {
        this.title.set(goal.title);
        this.description.set(goal.description ?? '');
        this.targetAmountStr.set(String(goal.targetAmount));
        this.benefitType.set(goal.benefitType);
        this.contributionMode.set(goal.contributionMode);
        this.minContributionStr.set(
          goal.minContribution !== undefined && goal.minContribution !== null
            ? String(goal.minContribution)
            : '',
        );
        this.maxPerStudentStr.set(
          goal.maxPerStudent !== undefined && goal.maxPerStudent !== null
            ? String(goal.maxPerStudent)
            : '',
        );
        this.fixedAmountStr.set(
          goal.fixedAmount !== undefined && goal.fixedAmount !== null
            ? String(goal.fixedAmount)
            : '',
        );
        this.onFailure.set(goal.onFailure);
        this.closesAt.set(toLocalDateTimeInput(goal.closesAt));

        if (goal.benefitType === 'ITEM' && goal.rewardItem) {
          if (goal.rewardItem.sourceOfferId) {
            this.rewardItemSource.set('offer');
            this.selectedOfferIdStr.set(String(goal.rewardItem.sourceOfferId));
          } else if (goal.rewardItem.templateId) {
            this.rewardItemSource.set('template');
            this.selectedTemplateId.set(goal.rewardItem.templateId);
            this.rewardCustomName.set(goal.rewardItem.customName ?? '');
            this.rewardCustomDescription.set(goal.rewardItem.customDescription ?? '');
            const cfg = goal.rewardItem.configuration;
            const icon = itemIconOf(goal.rewardItem.itemType, goal.rewardItem, cfg);
            this.iconShape.set(icon.shape);
            this.iconVariant.set(icon.variant);
            if (cfg) {
              if (cfg.charges !== undefined && cfg.charges !== null) {
                this.rewardChargesStr.set(String(cfg.charges));
              }
              if (cfg.multiplier !== undefined && cfg.multiplier !== null) {
                this.rewardMultiplierStr.set(String(cfg.multiplier));
              }
              if (cfg.attempts !== undefined && cfg.attempts !== null) {
                this.rewardAttemptsStr.set(String(cfg.attempts));
              }
              if (cfg.applicableChallenges) this.rewardApplies.set(cfg.applicableChallenges);
              if (cfg.usableInExams != null) this.rewardUsableInExams.set(cfg.usableInExams);
              if (cfg.consumptionRule) this.rewardConsumption.set(cfg.consumptionRule);
            }
          }
        } else if (goal.benefitType === 'EXTERNAL' && goal.externalBenefit) {
          this.externalBenefitTitle.set(goal.externalBenefit.title);
          this.externalBenefitDescription.set(goal.externalBenefit.description ?? '');
          this.externalIcon.set(
            goal.externalBenefit.icon ? externalBenefitIconOf(goal.externalBenefit) : null,
          );
        }
        this.pristine.set(this.snapshot());
      });
    });
  }

  readonly selectedTemplateItemType = computed((): ItemType | undefined => {
    const tpl = this.eligibleTemplates().find(t => t.templateId === this.selectedTemplateId());
    return tpl?.itemType;
  });

  /** Shields and XP/coin boosts choose the challenges they apply to; lives do not. */
  readonly rewardHasChallengeScope = computed(() => {
    const type = this.selectedTemplateItemType();
    return type === 'SHIELD' || type === 'BOOST_XP' || type === 'BOOST_COINS';
  });

  /** An empty custom description is saved as the template's, so the field shows it as a hint. */
  readonly templateDescription = computed(() => {
    const tpl = this.eligibleTemplates().find(t => t.templateId === this.selectedTemplateId());
    return tpl?.description ?? '';
  });

  readonly benefitTypeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const disabled = this.submitting() || this.hasContributions();
    return [
      {
        value: 'ITEM',
        label: this.i18n.t('marketplace.goals.manage.form.benefitTypeItem'),
        disabled,
      },
      {
        value: 'EXTERNAL',
        label: this.i18n.t('marketplace.goals.manage.form.benefitTypeExternal'),
        disabled,
      },
    ];
  });

  readonly rewardSourceOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    const disabled = this.submitting() || this.hasContributions();
    return [
      {
        value: 'offer',
        label: this.i18n.t('marketplace.goals.manage.form.fromOffer'),
        description: this.i18n.t('marketplace.goals.manage.form.tips.fromOffer'),
        disabled,
      },
      {
        value: 'template',
        label: this.i18n.t('marketplace.goals.manage.form.fromTemplate'),
        description: this.i18n.t('marketplace.goals.manage.form.tips.fromTemplate'),
        disabled,
      },
    ];
  });

  /**
   * Publication state of every eligible offer. A paused or expired offer stays
   * selectable (the goal stores a copy, D27) but is labelled and listed last.
   * Expired wins over paused, as in `publicationState`.
   */
  /** Ticking clock so an offer that expires while the form is open is relabelled. */
  readonly now = signal(new Date());

  private readonly offerStates = computed(() => {
    const now = this.now();
    return new Map(this.listedOffers().map(offer => [offer.id, publicationState(offer, now)]));
  });

  /**
   * Offer the stored reward points at when it is no longer in the course catalog: the page read
   * it by id and got a 404. Derived from the goal, not from the selection, so it stays pickable.
   */
  private readonly missingStoredOfferId = computed(() => {
    const id = this.initialGoal()?.rewardItem?.sourceOfferId;
    return id && this.storedOfferMissing() ? id : undefined;
  });

  readonly offerSelectOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const states = this.offerStates();
    const label = (offer: CourseCatalogManageOffer): string => {
      const state = states.get(offer.id);
      const suffix =
        state && state !== 'ACTIVE'
          ? ` (${this.i18n.t(`marketplace.goals.manage.form.offerStatus.${state}`)})`
          : '';
      return `${offer.customName} (${this.formatCoinsWithUnit(offer.coinPrice)})${suffix}`;
    };
    // The server lists active offers first; the selected one leads when the search left it out.
    const options: GenericSelectOption[] = this.listedOffers().map(offer => ({
      value: String(offer.id),
      label: label(offer),
    }));
    const missingId = this.missingStoredOfferId();
    if (missingId !== undefined) {
      const name = this.initialGoal()?.rewardItem?.customName ?? `#${missingId}`;
      options.push({
        value: String(missingId),
        label: `${name} (${this.i18n.t('marketplace.goals.manage.form.offerStatus.missing')})`,
      });
    }
    return options;
  });

  /** Locked-policy help plus the explanation for a paused, expired or missing selected offer. */
  readonly offerSelectHint = computed(() => {
    this.i18n.lang();
    return this.hasContributions()
      ? this.i18n.t('marketplace.goals.manage.form.restrictedLockedHelp')
      : '';
  });

  /** Status of the selected reward offer (paused, expired or gone), shown as a danger notice under the select. */
  readonly offerStatusNotice = computed(() => {
    this.i18n.lang();
    const parts: string[] = [];
    const selectedId = Number(this.selectedOfferIdStr());
    const state = this.offerStates().get(selectedId);
    if (state && state !== 'ACTIVE') {
      parts.push(
        this.i18n.t('marketplace.goals.manage.form.offerStatusHint', {
          status: this.i18n.t(`marketplace.goals.manage.form.offerStatus.${state}`),
        }),
      );
    } else if (selectedId === this.missingStoredOfferId()) {
      parts.push(this.i18n.t('marketplace.goals.manage.form.offerMissingHint'));
    }
    return parts.join(' ');
  });

  readonly templateSelectOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return this.eligibleTemplates().map(template => {
      const typeKey = `marketplace.effect.itemType.${template.itemType}`;
      const typeLabel = this.i18n.has(typeKey) ? this.i18n.t(typeKey) : template.itemType;
      return {
        value: template.templateId,
        label: `${template.name} (${typeLabel})`,
      };
    });
  });

  readonly contributionModeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const disabled = this.submitting() || this.hasContributions();
    return [
      {
        value: 'FREE',
        label: this.i18n.t('marketplace.goals.manage.form.modeFree'),
        disabled,
      },
      {
        value: 'FIXED',
        label: this.i18n.t('marketplace.goals.manage.form.modeFixed'),
        disabled,
      },
    ];
  });

  /**
   * What each policy means, for the small "i" beside it; the forfeit one also warns that the
   * students lose their coins (it replaces the warning box).
   */
  protected onFailureTip(value: string): string {
    const t = (key: string): string => this.i18n.t(`marketplace.goals.manage.form.${key}`);
    return value === 'FORFEIT'
      ? `${t('onFailureForfeitDesc')} ${t('forfeitWarningText')}`
      : t('onFailureRefundDesc');
  }

  readonly onFailureOptions = computed((): GenericRadioOption[] => {
    this.i18n.lang();
    const hasContribs = this.hasContributions();
    const canForfeit = !hasContribs || this.initialGoal()?.onFailure === 'FORFEIT';
    return [
      {
        value: 'REFUND',
        label: this.i18n.t('marketplace.goals.manage.form.onFailureRefundShort'),
        disabled: this.submitting(),
      },
      {
        value: 'FORFEIT',
        label: this.i18n.t('marketplace.goals.manage.form.onFailureForfeitShort'),
        disabled: this.submitting() || !canForfeit,
        disabledReason:
          hasContribs && !canForfeit
            ? this.i18n.t('marketplace.goals.manage.form.studentFavorHelp')
            : undefined,
      },
    ];
  });

  onContributionModeChange(mode: string): void {
    this.contributionMode.set(mode);
    if (mode === 'FREE') {
      this.fixedAmountStr.set('');
    } else if (mode === 'FIXED') {
      this.minContributionStr.set('');
      this.maxPerStudentStr.set('');
    }
  }

  private buildRewardItem(): GoalRewardItem | undefined {
    if (this.benefitType() !== 'ITEM') return undefined;

    if (this.rewardItemSource() === 'offer') {
      const offerId = Number(this.selectedOfferIdStr());
      if (!offerId || isNaN(offerId) || offerId <= 0) return undefined;
      return {
        sourceOfferId: offerId,
      };
    }

    const tpl = this.eligibleTemplates().find(t => t.templateId === this.selectedTemplateId());
    const itemType = tpl?.itemType;
    const existingCfg = this.initialGoal()?.rewardItem?.configuration;

    return {
      templateId: this.selectedTemplateId() || undefined,
      itemType,
      customName: this.rewardCustomName() || tpl?.name,
      // Template copies need an explicit description (GoalRewardItemDto rejects null; '' is valid).
      customDescription: this.rewardCustomDescription() || (tpl?.description ?? ''),
      configuration: {
        charges: itemType === 'SHIELD' ? Number(this.rewardChargesStr()) || undefined : undefined,
        multiplier:
          itemType === 'BOOST_XP' || itemType === 'BOOST_COINS'
            ? Number(this.rewardMultiplierStr().replace(',', '.')) || undefined
            : undefined,
        attempts:
          itemType === 'BOOST_XP' || itemType === 'BOOST_COINS'
            ? Number(this.rewardAttemptsStr()) || undefined
            : undefined,
        boostMode: existingCfg?.boostMode ?? 'PER_EXAM',
        usableInExams: this.rewardUsableInExams(),
        consumptionRule: this.rewardConsumption() as ConsumptionRule,
        applicableChallenges: this.rewardApplies() as ApplicableChallenges,
        durationMinutes: existingCfg?.durationMinutes,
        livesGranted: existingCfg?.livesGranted,
      },
      // tpi-market ignores the reward icon until it stores it (LOT_ICON_CHOICE_AVAILABLE).
      ...(LOT_ICON_CHOICE_AVAILABLE
        ? { iconShape: this.iconShape(), iconVariant: this.iconVariant() }
        : {}),
    };
  }

  private isRewardUnchanged(): boolean {
    const initial = this.initialGoal();
    if (initial?.benefitType !== 'ITEM' || this.benefitType() !== 'ITEM') return false;
    const orig = initial.rewardItem;
    if (!orig) return false;

    if (this.rewardItemSource() === 'offer') {
      return (
        orig.sourceOfferId !== undefined && orig.sourceOfferId === Number(this.selectedOfferIdStr())
      );
    }

    if (this.rewardItemSource() === 'template') {
      if (orig.templateId !== this.selectedTemplateId()) return false;
      if ((orig.customName ?? '') !== this.rewardCustomName()) return false;
      if ((orig.customDescription ?? '') !== this.rewardCustomDescription()) return false;
      const cfg = orig.configuration;
      const itemType = this.selectedTemplateItemType();
      const icon = itemIconOf(itemType, orig, cfg);
      if (icon.shape !== this.iconShape() || icon.variant !== this.iconVariant()) return false;
      if ((cfg?.applicableChallenges ?? 'ALL') !== this.rewardApplies()) return false;
      if ((cfg?.usableInExams ?? true) !== this.rewardUsableInExams()) return false;
      if ((cfg?.consumptionRule ?? 'ALWAYS_CONSUME') !== this.rewardConsumption()) return false;
      if (itemType === 'SHIELD') {
        const charges = cfg?.charges != null ? String(cfg.charges) : '';
        if (charges !== this.rewardChargesStr()) return false;
      } else if (itemType === 'BOOST_XP' || itemType === 'BOOST_COINS') {
        const mult = cfg?.multiplier != null ? String(cfg.multiplier) : '';
        const att = cfg?.attempts != null ? String(cfg.attempts) : '';
        if (mult !== this.rewardMultiplierStr() || att !== this.rewardAttemptsStr()) return false;
      }
      return true;
    }
    return false;
  }

  /** The closing time the goal had when the form opened, as the input shows it. */
  readonly initialClosesAtInput = computed(() =>
    toLocalDateTimeInput(this.initialGoal()?.closesAt),
  );

  /**
   * The closing time to send: tpi-market reads `closes_at` as UTC without offset,
   * so the local time of the input is converted. An untouched field resends the
   * original value as is, keeping the seconds the input does not show. An
   * unreadable value goes out empty, so the validation says it is required.
   */
  readonly closesAtForRequest = computed((): string => {
    const goal = this.initialGoal();
    if (goal?.closesAt && this.closesAt() === this.initialClosesAtInput()) {
      return goal.closesAt;
    }
    return toMarketDateTime(this.closesAt()) ?? '';
  });

  readonly currentCreatePayload = computed((): Partial<GoalCreateRequest> => {
    // The raw text is validated, never coerced: Number() would read "1e3" as 1000.
    const target = parseGoalAmountText(this.targetAmountStr());
    const minC = parseGoalAmountText(this.minContributionStr());
    const maxP = parseGoalAmountText(this.maxPerStudentStr());
    const fixed = parseGoalAmountText(this.fixedAmountStr());
    const mode = this.contributionMode() as GoalContributionMode;

    return {
      title: this.title(),
      description: this.description() || undefined,
      benefitType: this.benefitType() as GoalBenefitType,
      rewardItem: this.buildRewardItem(),
      externalBenefit:
        this.benefitType() === 'EXTERNAL'
          ? {
              title: this.externalBenefitTitle(),
              description: this.externalBenefitDescription() || undefined,
              icon: this.externalIcon() ?? undefined,
            }
          : undefined,
      targetAmount: target,
      contributionMode: mode,
      minContribution: mode === 'FREE' ? minC : undefined,
      maxPerStudent: mode === 'FREE' ? maxP : undefined,
      fixedAmount: mode === 'FIXED' ? fixed : undefined,
      onFailure: this.onFailure() as GoalFailurePolicy,
      closesAt: this.closesAtForRequest(),
    };
  });

  /**
   * The time the form is validated at, read again whenever an answer changes. The validation
   * and the max closing date both read it, so the picker limit and the error message never
   * drift from the boundary that is checked.
   */
  private readonly validationNow = computed(() => {
    this.currentCreatePayload();
    this.initialGoal();
    this.touched();
    return new Date();
  });

  /** Latest closing date accepted, the one the validation checks against. */
  readonly maxClosesAt = computed(() =>
    goalMaxClosesAt(this.initialGoal()?.publishedAt, this.validationNow()),
  );
  readonly maxClosesAtValue = computed(() => toDateTimeLocalValue(this.maxClosesAt()));

  readonly validationErrors = computed((): GoalFormErrors => {
    if (!this.touched()) return {};
    const now = this.validationNow();
    const payload = this.currentCreatePayload();
    const initial = this.initialGoal();
    if (initial) {
      const hasContribs = this.hasContributions();
      const patch: GoalUpdateRequest = {
        title: payload.title,
        description: payload.description,
        targetAmount: payload.targetAmount,
        onFailure: payload.onFailure,
        ...(hasContribs
          ? {}
          : {
              benefitType: payload.benefitType,
              ...(this.isRewardUnchanged() ? {} : { rewardItem: payload.rewardItem }),
              externalBenefit: payload.externalBenefit,
              contributionMode: payload.contributionMode,
              closesAt: payload.closesAt,
            }),
        minContribution: payload.contributionMode === 'FREE' ? payload.minContribution : undefined,
        maxPerStudent: payload.contributionMode === 'FREE' ? payload.maxPerStudent : undefined,
        fixedAmount:
          !hasContribs && payload.contributionMode === 'FIXED' ? payload.fixedAmount : undefined,
      };
      return validateGoalUpdate(initial, patch, now);
    }
    return validateGoalCreate(payload, now);
  });

  fieldError(field: string): string {
    const serverErrors = this.serverFieldErrors();
    const serverMsg =
      serverErrors[field] ??
      (field === 'onFailure'
        ? (serverErrors['on_failure'] ?? serverErrors['onFailure'])
        : undefined) ??
      (field === 'benefitType'
        ? (serverErrors['benefit_type'] ?? serverErrors['benefitType'])
        : undefined) ??
      (field === 'contributionMode'
        ? (serverErrors['contribution_mode'] ?? serverErrors['contributionMode'])
        : undefined) ??
      (field === 'targetAmount'
        ? (serverErrors['target_amount'] ?? serverErrors['targetAmount'])
        : undefined) ??
      (field === 'minContribution'
        ? (serverErrors['min_contribution'] ?? serverErrors['minContribution'])
        : undefined) ??
      (field === 'maxPerStudent'
        ? (serverErrors['max_per_student'] ?? serverErrors['maxPerStudent'])
        : undefined) ??
      (field === 'fixedAmount'
        ? (serverErrors['fixed_amount'] ?? serverErrors['fixedAmount'])
        : undefined) ??
      (field === 'closesAt'
        ? (serverErrors['closes_at'] ?? serverErrors['closesAt'])
        : undefined) ??
      (field === 'externalBenefitTitle'
        ? (serverErrors['externalBenefit.title'] ??
          serverErrors['external_benefit.title'] ??
          serverErrors['externalBenefitTitle'])
        : undefined) ??
      (field === 'externalBenefitDescription'
        ? (serverErrors['externalBenefit.description'] ??
          serverErrors['external_benefit.description'] ??
          serverErrors['externalBenefitDescription'])
        : undefined) ??
      (field === 'externalBenefit'
        ? (serverErrors['externalBenefit'] ??
          serverErrors['external_benefit'] ??
          serverErrors['externalBenefit.title'] ??
          serverErrors['external_benefit.title'])
        : undefined) ??
      (field === 'rewardCustomName'
        ? (serverErrors['rewardItem.customName'] ??
          serverErrors['reward_item.custom_name'] ??
          serverErrors['customName'] ??
          serverErrors['rewardCustomName'])
        : undefined) ??
      (field === 'rewardCustomDescription'
        ? (serverErrors['rewardItem.customDescription'] ??
          serverErrors['reward_item.custom_description'] ??
          serverErrors['customDescription'] ??
          serverErrors['rewardCustomDescription'])
        : undefined) ??
      (field === 'rewardCharges'
        ? (serverErrors['rewardItem.configuration.charges'] ??
          serverErrors['reward_item.configuration.charges'] ??
          serverErrors['charges'] ??
          serverErrors['rewardCharges'])
        : undefined) ??
      (field === 'rewardMultiplier'
        ? (serverErrors['rewardItem.configuration.multiplier'] ??
          serverErrors['reward_item.configuration.multiplier'] ??
          serverErrors['multiplier'] ??
          serverErrors['rewardMultiplier'])
        : undefined) ??
      (field === 'rewardAttempts'
        ? (serverErrors['rewardItem.configuration.attempts'] ??
          serverErrors['reward_item.configuration.attempts'] ??
          serverErrors['attempts'] ??
          serverErrors['rewardAttempts'])
        : undefined) ??
      (field === 'rewardItem'
        ? (serverErrors['rewardItem'] ??
          serverErrors['reward_item'] ??
          serverErrors['rewardItem.sourceOfferId'] ??
          serverErrors['reward_item.source_offer_id'] ??
          serverErrors['sourceOfferId'] ??
          serverErrors['source_offer_id'] ??
          serverErrors['rewardItem.templateId'] ??
          serverErrors['reward_item.template_id'] ??
          serverErrors['templateId'] ??
          serverErrors['template_id'] ??
          serverErrors['rewardItem.itemType'] ??
          serverErrors['reward_item.item_type'])
        : undefined);

    // mapGoalApiError leaves tpi-market's 2-month rejection as its key: the text names the max date.
    if (serverMsg === CLOSES_AT_DURATION_EXCEEDED_KEY) {
      return this.i18n.t(serverMsg, { date: this.formattedMaxClosesAt() });
    }
    if (serverMsg) return serverMsg;

    const validation = this.validationErrors();
    const clientKey = validation[field];
    if (clientKey === CLOSES_AT_DURATION_EXCEEDED_KEY) {
      return this.i18n.t(clientKey, { date: this.formattedMaxClosesAt() });
    }
    if (clientKey) {
      return this.i18n.t(clientKey, { max: formatCoinAmount(this.i18n, MAX_GOAL_COIN_AMOUNT) });
    }
    return '';
  }

  /** The max closing date as dd/mm/yyyy hh:mm, in the order of the active locale. */
  private formattedMaxClosesAt(): string {
    return this.format.dateTime(this.maxClosesAt());
  }

  /**
   * @param kind a submit button of the form
   * @returns whether the form is submitting from that button
   */
  isSubmitting(kind: 'draft' | 'publish' | 'update'): boolean {
    return this.submitting() && this.submitKind() === kind;
  }

  submitCreate(publish: boolean): void {
    this.submitKind.set(publish ? 'publish' : 'draft');
    this.touched.set(true);
    const payload = this.currentCreatePayload();
    const errors = validateGoalCreate(payload);
    if (Object.keys(errors).length > 0) {
      this.focusFirstInvalid();
      return;
    }

    const req: GoalCreateRequest = {
      title: payload.title!,
      description: payload.description,
      benefitType: payload.benefitType!,
      rewardItem: payload.rewardItem,
      externalBenefit: payload.externalBenefit,
      targetAmount: payload.targetAmount!,
      contributionMode: payload.contributionMode!,
      minContribution: payload.minContribution,
      maxPerStudent: payload.maxPerStudent,
      fixedAmount: payload.fixedAmount,
      onFailure: payload.onFailure,
      closesAt: payload.closesAt!,
      publish,
    };

    if (publish) {
      if (this.reachabilityWarning()) {
        this.pendingUnreachableAction = (): void => this.publishGoal.emit(req);
        this.unreachableConfirmOpen.set(true);
        return;
      }
      this.publishGoal.emit(req);
    } else {
      this.saveDraft.emit(req);
    }
  }

  submitUpdate(): void {
    this.submitKind.set('update');
    const patch = this.validUpdatePatch();
    if (!patch) return;
    if (!this.isDraft() && this.reachabilityWarning()) {
      this.pendingUnreachableAction = (): void => this.saveChanges.emit(patch);
      this.unreachableConfirmOpen.set(true);
      return;
    }
    this.saveChanges.emit(patch);
  }

  submitSaveAndPublish(): void {
    if (!this.isDraft()) return;
    this.submitKind.set('update');
    const patch = this.validUpdatePatch();
    if (!patch) return;
    if (this.reachabilityWarning()) {
      this.pendingUnreachableAction = (): void => this.saveAndPublish.emit(patch);
      this.unreachableConfirmOpen.set(true);
      return;
    }
    this.saveAndPublish.emit(patch);
  }

  /** The PATCH for the edit form, or undefined (focusing the first invalid field) when it fails validation. */
  private validUpdatePatch(): GoalUpdateRequest | undefined {
    this.touched.set(true);
    const initial = this.initialGoal();
    if (!initial) return undefined;

    const payload = this.currentCreatePayload();
    const hasContribs = this.hasContributions();

    const patch: GoalUpdateRequest = {
      title: payload.title,
      description: payload.description,
      targetAmount: payload.targetAmount,
      onFailure: payload.onFailure,
      ...(hasContribs
        ? {}
        : {
            benefitType: payload.benefitType,
            ...(this.isRewardUnchanged() ? {} : { rewardItem: payload.rewardItem }),
            externalBenefit: payload.externalBenefit,
            contributionMode: payload.contributionMode,
            closesAt: payload.closesAt,
          }),
      minContribution: payload.contributionMode === 'FREE' ? payload.minContribution : undefined,
      maxPerStudent: payload.contributionMode === 'FREE' ? payload.maxPerStudent : undefined,
      fixedAmount:
        !hasContribs && payload.contributionMode === 'FIXED' ? payload.fixedAmount : undefined,
    };

    const errors = validateGoalUpdate(initial, patch);
    if (Object.keys(errors).length > 0) {
      this.focusFirstInvalid();
      return undefined;
    }

    return patch;
  }
}
