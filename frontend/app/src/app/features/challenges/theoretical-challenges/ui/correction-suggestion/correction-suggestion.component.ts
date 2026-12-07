import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  model,
  TemplateRef,
} from '@angular/core';

import {
  GenericBadge,
  GenericCallout,
  GenericDisclosure,
  GenericIcon,
  GenericProgress,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import {
  aiUnavailableNoticeKeys,
  SuggestionView,
} from '../../data-access/correction-suggestion.rules';

type RubricView = Extract<SuggestionView, { kind: 'rubric' }>;
type TermsView = Extract<SuggestionView, { kind: 'terms' }>;

let nextId = 0;

/** The one-line message of each case without a usable suggestion; `unavailable` says why. */
const NOTICE_KEYS: Partial<Record<SuggestionView['kind'], string>> = {
  requested: 'manualCorrection.suggestion.requested',
  noMaterial: 'manualCorrection.suggestion.noMaterial',
  review: 'manualCorrection.suggestion.review',
};

/**
 * The Servicio de LLM / Inteligencia Artificial suggestion of an open answer, as the professor reads it in the
 * correction queue (HU123): the verdict, the points and the reasons, all in
 * sight, so grading needs no extra click. Presentational: the queue decides
 * what to do with it. The verdict is always text, never color alone, and
 * everything that comes from the service is shown as text.
 */
@Component({
  selector: 'app-correction-suggestion',
  imports: [
    GenericBadge,
    GenericCallout,
    GenericDisclosure,
    GenericIcon,
    GenericProgress,
    NgTemplateOutlet,
    TPipe,
  ],
  template: `
    @if (suspect()) {
      <generic-callout
        tone="warning"
        density="compact"
        [title]="'manualCorrection.suggestion.suspectTitle' | t"
      >
        <p>{{ 'manualCorrection.suggestion.suspectBody' | t }}</p>
      </generic-callout>
    }

    @if (layout() === 'panels' && rubric(); as rubric) {
      <!--
        The queue's layout: the points on a bar with what can be done with them, then why the AI
        gave them beside how each criterion scored, all in sight.
      -->
      <div class="panels-view">
        <div class="score-strip">
          <p class="score-big">
            <strong class="score-value" [class.met]="rubric.met">{{ rubric.points }}</strong>
            <span class="score-scale">/ {{ max() }}</span>
          </p>
          <div class="score-bar">
            <generic-progress
              size="md"
              [value]="rubric.percent"
              [max]="100"
              [tone]="rubric.met ? 'success' : 'gold'"
              [ariaLabel]="'manualCorrection.suggestion.scoreLabel' | t"
              [valueText]="
                'manualCorrection.suggestion.points' | t: { points: rubric.points, scale: max() }
              "
              [showValue]="false"
            />
            <p class="score-ends" aria-hidden="true">
              <span>0</span>
              <span>{{ max() }}</span>
            </p>
          </div>
          @if (actions(); as actions) {
            <div class="score-actions">
              <ng-container [ngTemplateOutlet]="actions" />
            </div>
          }
        </div>
        <!--
          Why the AI gave those points and how each criterion scored, closed until asked for: the
          points and the actions above are enough to grade. Its content stays in the page.
        -->
        <generic-disclosure
          class="breakdown"
          density="compact"
          [title]="'manualCorrection.suggestion.breakdown' | t"
          [(open)]="breakdownOpen"
        >
          <div class="panels">
            <section class="panel why" [attr.aria-labelledby]="whyTitleId">
              <h4 class="panel-title" [id]="whyTitleId">
                {{ 'manualCorrection.suggestion.why' | t }}
              </h4>
              @if (rubric.justification) {
                <p class="justification">{{ rubric.justification }}</p>
              }
              @if (reasons(rubric); as reasons) {
                @if (reasons.good.length > 0) {
                  <p class="why-label good">{{ 'manualCorrection.suggestion.good' | t }}</p>
                  <ul class="why-list">
                    @for (reason of reasons.good; track reason.key) {
                      <li>
                        <generic-icon class="why-mark good" name="check" [size]="16" label="" />
                        <span>
                          <strong>{{ reason.name }}:</strong>
                          {{ reason.justification }}
                        </span>
                      </li>
                    }
                  </ul>
                }
                @if (reasons.missing.length > 0) {
                  <p class="why-label missing">
                    {{ 'manualCorrection.suggestion.missingPart' | t }}
                  </p>
                  <ul class="why-list">
                    @for (reason of reasons.missing; track reason.key) {
                      <li>
                        <generic-icon class="why-mark missing" name="minus" [size]="16" label="" />
                        <span>
                          <strong>{{ reason.name }}:</strong>
                          {{ reason.justification }}
                        </span>
                      </li>
                    }
                  </ul>
                }
              }
            </section>
            <section class="panel score" [attr.aria-labelledby]="criteriaTitleId">
              <h4 class="panel-title" [id]="criteriaTitleId">
                {{ 'manualCorrection.suggestion.criteria.byCriterion' | t }}
              </h4>
              @if (rubric.criteria.length > 0) {
                <ul class="criteria-list">
                  @for (criterion of rubric.criteria; track criterion.key) {
                    <li class="criterion">
                      <p class="criterion-head">
                        <span class="criterion-name">{{ criterion.name }}</span>
                        <span class="criterion-points">
                          {{
                            criterion.points !== null && criterion.max !== null
                              ? ('manualCorrection.suggestion.criteria.points'
                                | t: { points: criterion.points, max: criterion.max })
                              : ('manualCorrection.suggestion.criteria.score'
                                | t: { score: criterion.score })
                          }}
                        </span>
                      </p>
                      <generic-progress
                        size="sm"
                        [value]="criterion.percent"
                        [max]="100"
                        [tone]="toneOf(criterion.percent)"
                        [ariaLabel]="criterion.name"
                        [valueText]="
                          'manualCorrection.suggestion.criteria.score'
                            | t: { score: criterion.score }
                        "
                        [showValue]="false"
                      />
                    </li>
                  }
                </ul>
              }
              @if (rubric.penalties; as penalties) {
                <p class="block-head subtotal-row">
                  <span>{{ 'manualCorrection.suggestion.penalties.subtotal' | t }}</span>
                  <span class="subtotal">
                    {{
                      'manualCorrection.suggestion.penalties.outOf'
                        | t: { points: penalties.rubricPoints ?? rubric.points, scale: max() }
                    }}
                  </span>
                </p>
                <ul class="criteria-list penalties">
                  @for (penalty of penalties.rows; track penalty.key) {
                    <li class="criterion">
                      <p class="criterion-head">
                        <span class="criterion-name">{{ penalty.name }}</span>
                        @if (penalty.applied) {
                          <strong class="deduction">
                            {{
                              'manualCorrection.suggestion.penalties.minus'
                                | t: { points: penalty.points }
                            }}
                          </strong>
                        } @else {
                          <span class="criterion-numbers">
                            {{ 'manualCorrection.suggestion.penalties.none' | t }}
                          </span>
                        }
                      </p>
                      <p class="criterion-numbers">{{ penalty.justification }}</p>
                    </li>
                  }
                </ul>
              }
              <p class="block-head total-row">
                <strong>{{ 'manualCorrection.suggestion.total' | t }}</strong>
                <strong class="final-points">
                  {{
                    'manualCorrection.suggestion.penalties.outOf'
                      | t: { points: rubric.points, scale: max() }
                  }}
                </strong>
              </p>
              @if (rubric.penalties?.floored) {
                <p class="private">{{ 'manualCorrection.suggestion.penalties.floored' | t }}</p>
              }
            </section>
          </div>
        </generic-disclosure>
      </div>
    } @else if (rubric(); as rubric) {
      <div class="suggestion">
        <span class="source">{{ 'manualCorrection.suggestion.rubricSource' | t }}</span>
        <p class="verdict">
          <generic-badge [tone]="rubric.met ? 'success' : 'danger'" appearance="soft" size="sm">
            {{
              (rubric.met
                ? 'manualCorrection.suggestion.rubricMet'
                : 'manualCorrection.suggestion.rubricNotMet'
              ) | t
            }}
          </generic-badge>
          <strong>
            {{ 'manualCorrection.suggestion.points' | t: { points: rubric.points, scale: max() } }}
          </strong>
        </p>
        @if (rubric.justification) {
          <p class="justification">{{ rubric.justification }}</p>
        }
        @if (rubric.criteria.length > 0 || rubric.penalties) {
          <!--
            How the AI reached its points, closed until asked for: the verdict and its reason above
            are enough to grade, the breakdown justifies them. Its content stays in the page, so the
            browser's search finds it and opens it.
          -->
          <generic-disclosure
            class="breakdown"
            density="compact"
            [title]="'manualCorrection.suggestion.breakdown' | t"
            [(open)]="breakdownOpen"
          >
            <div class="breakdown-body">
              <!-- What the rubric gave: the criteria add up to it, before any penalty. -->
              <section class="criteria" [attr.aria-labelledby]="criteriaTitleId">
                <div class="block-head">
                  <h4 class="criteria-title" [id]="criteriaTitleId">
                    {{
                      (rubric.criteria.length > 0
                        ? 'manualCorrection.suggestion.criteria.title'
                        : 'manualCorrection.suggestion.penalties.subtotal'
                      ) | t
                    }}
                  </h4>
                  <strong class="block-total subtotal">
                    {{
                      'manualCorrection.suggestion.penalties.outOf'
                        | t
                          : {
                              points: rubric.penalties?.rubricPoints ?? rubric.points,
                              scale: max(),
                            }
                    }}
                  </strong>
                </div>
                @if (rubric.criteria.length > 0) {
                  <ul class="criteria-list">
                    @for (criterion of rubric.criteria; track criterion.key) {
                      <li class="criterion">
                        <p class="criterion-head">
                          <strong class="criterion-name">{{ criterion.name }}</strong>
                          @if (criterion.points !== null && criterion.max !== null) {
                            <strong class="criterion-points">
                              {{
                                'manualCorrection.suggestion.criteria.points'
                                  | t: { points: criterion.points, max: criterion.max }
                              }}
                            </strong>
                          }
                        </p>
                        <generic-progress
                          size="sm"
                          [value]="criterion.percent"
                          [max]="100"
                          [tone]="criterion.percent >= 100 ? 'success' : 'primary'"
                          [ariaLabel]="criterion.name"
                          [valueText]="
                            'manualCorrection.suggestion.criteria.score'
                              | t: { score: criterion.score }
                          "
                        />
                        <p class="criterion-numbers">
                          {{
                            (criterion.points !== null
                              ? 'manualCorrection.suggestion.criteria.score'
                              : 'manualCorrection.suggestion.criteria.numbers'
                            ) | t: { weight: criterion.weight, score: criterion.score }
                          }}
                        </p>
                        <p class="justification criterion-reason">{{ criterion.justification }}</p>
                      </li>
                    }
                  </ul>
                }
              </section>
              @if (rubric.penalties; as penalties) {
                <!--
                  Each broken rule and what it took off, then the final points. They are the back's
                  numbers: the subtraction is shown only when it adds up to the cent as written.
                -->
                <section class="criteria penalties" [attr.aria-labelledby]="penaltiesTitleId">
                  <h4 class="criteria-title" [id]="penaltiesTitleId">
                    {{ 'manualCorrection.suggestion.penalties.title' | t }}
                  </h4>
                  <ul class="criteria-list">
                    @for (penalty of penalties.rows; track penalty.key) {
                      <li class="criterion">
                        <p class="criterion-head">
                          <strong class="criterion-name">{{ penalty.name }}</strong>
                          @if (penalty.applied) {
                            <strong class="deduction">
                              {{
                                'manualCorrection.suggestion.penalties.minus'
                                  | t: { points: penalty.points }
                              }}
                            </strong>
                          } @else {
                            <span class="criterion-numbers">
                              {{ 'manualCorrection.suggestion.penalties.none' | t }}
                            </span>
                          }
                        </p>
                        <p class="criterion-numbers">
                          {{
                            (penalty.applied
                              ? penalty.max === null
                                ? 'manualCorrection.suggestion.penalties.appliedOn100'
                                : 'manualCorrection.suggestion.penalties.applied'
                              : penalty.max === null
                                ? 'manualCorrection.suggestion.penalties.keptOn100'
                                : 'manualCorrection.suggestion.penalties.kept'
                            )
                              | t
                                : {
                                    max: penalty.max ?? '',
                                    weight: penalty.weight,
                                    breach: penalty.breach,
                                  }
                          }}
                        </p>
                        <p class="justification criterion-reason">{{ penalty.justification }}</p>
                      </li>
                    }
                  </ul>
                  <p class="block-head taken">
                    <span>{{ 'manualCorrection.suggestion.penalties.taken' | t }}</span>
                    <strong class="deduction">
                      {{
                        'manualCorrection.suggestion.penalties.minus'
                          | t: { points: penalties.taken }
                      }}
                    </strong>
                  </p>
                </section>
                <div class="final">
                  <p class="block-head">
                    <strong>{{ 'manualCorrection.suggestion.penalties.finalTitle' | t }}</strong>
                    <strong class="final-points" [class.met]="rubric.met">
                      {{
                        'manualCorrection.suggestion.penalties.outOf'
                          | t: { points: rubric.points, scale: max() }
                      }}
                    </strong>
                  </p>
                  @if (penalties.closes && penalties.rubricPoints) {
                    <p class="criterion-numbers final-sum">
                      {{
                        'manualCorrection.suggestion.penalties.finalSum'
                          | t
                            : {
                                rubric: penalties.rubricPoints,
                                taken: penalties.taken,
                                points: rubric.points,
                              }
                      }}
                    </p>
                  }
                  @if (penalties.floored) {
                    <p class="private">
                      {{ 'manualCorrection.suggestion.penalties.floored' | t }}
                    </p>
                  }
                </div>
              }
            </div>
          </generic-disclosure>
        }
        <p class="private">{{ 'manualCorrection.suggestion.private' | t }}</p>
      </div>
    } @else if (terms(); as terms) {
      <div class="suggestion">
        @if (aiFailedKeys(); as keys) {
          <!--
            The AI failed: this is the fallback by key terms, so it is flagged before the verdict,
            with why the AI could not grade it.
          -->
          <generic-callout tone="warning" density="compact">
            <p data-ai-unavailable>
              @for (key of keys; track key; let first = $first) {
                @if (!first) {
                  &ngsp;
                }
                {{ key | t }}
              }
            </p>
          </generic-callout>
        }
        <span class="source">{{ 'manualCorrection.suggestion.termsSource' | t }}</span>
        <p class="verdict">
          <generic-badge [tone]="terms.correct ? 'success' : 'danger'" appearance="soft" size="sm">
            {{
              (terms.correct
                ? 'manualCorrection.suggestion.correct'
                : 'manualCorrection.suggestion.incorrect'
              ) | t
            }}
          </generic-badge>
          <strong>
            {{ 'manualCorrection.suggestion.points' | t: { points: terms.points, scale: max() } }}
          </strong>
        </p>
        @if (terms.matchedTerms.length > 0) {
          <div class="terms">
            <span class="terms-label">{{ 'manualCorrection.suggestion.matched' | t }}</span>
            <ul class="term-list">
              @for (term of terms.matchedTerms; track term) {
                <li>
                  <generic-badge tone="neutral" appearance="outline" size="sm">
                    {{ term }}
                  </generic-badge>
                </li>
              }
            </ul>
          </div>
        }
        @if (terms.missingTerms.length > 0) {
          <div class="terms">
            <span class="terms-label">{{ 'manualCorrection.suggestion.missing' | t }}</span>
            <ul class="term-list">
              @for (term of terms.missingTerms; track term) {
                <li>
                  <generic-badge tone="neutral" appearance="outline" size="sm">
                    {{ term }}
                  </generic-badge>
                </li>
              }
            </ul>
          </div>
        }
        <!-- The queue says it once, in the header of its card. -->
        @if (layout() !== 'panels') {
          <p class="private">{{ 'manualCorrection.suggestion.private' | t }}</p>
        }
      </div>
    } @else if (noticeKeys(); as keys) {
      <generic-callout tone="info" density="compact">
        <p>
          @for (key of keys; track key; let first = $first) {
            @if (!first) {
              &ngsp;
            }
            {{ key | t }}
          }
        </p>
      </generic-callout>
    }
    <!-- Without a rubric score there is no bar to sit by: the actions close the suggestion. -->
    @if (layout() === 'panels' && !rubric() && actions(); as actions) {
      <div class="score-actions">
        <ng-container [ngTemplateOutlet]="actions" />
      </div>
    }
  `,
  styleUrl: './correction-suggestion.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CorrectionSuggestionComponent {
  /** What the professor sees of the suggestion. */
  readonly view = input.required<SuggestionView>();
  /**
   * The maximum of the question, already written in the content's scale (e.g. "50,00"). The
   * suggested points are in the same unit, so every "X / Y" here divides by it, not by the scale.
   */
  readonly max = input.required<string>();
  /** Whether the answer seems to carry instructions for a model. */
  readonly suspect = input(false);
  /** Whether the breakdown of the evaluation is open; closed until the professor asks for it. */
  readonly breakdownOpen = model(false);
  /**
   * `stacked` reads top to bottom with the breakdown folded (the attempt page); `panels` is the
   * correction queue's: the points on a bar, and why beside the score of each criterion, open.
   */
  readonly layout = input<'stacked' | 'panels'>('stacked');
  /** In `panels`, what the professor can do with the suggestion, next to its points. */
  readonly actions = input<TemplateRef<unknown> | null>(null);

  /** Names the panel with the reasons of the suggestion for screen readers. */
  protected readonly whyTitleId = `suggestion-why-${nextId++}`;

  /**
   * The reason of each criterion, split by what the answer fully meets and what it misses in part
   * or in whole, so "why" reads as what is good and what is missing.
   * @param rubric the suggestion by the rubric
   * @returns the criteria with a reason, met and not met
   */
  protected reasons(rubric: RubricView): {
    good: RubricView['criteria'];
    missing: RubricView['criteria'];
  } {
    const withReason = rubric.criteria.filter(criterion => criterion.justification.trim());
    return {
      good: withReason.filter(criterion => criterion.percent >= 100),
      missing: withReason.filter(criterion => criterion.percent < 100),
    };
  }

  /**
   * The colour of a criterion's bar by how much of it the answer meets; the number beside it says
   * it too, so the colour is never the only cue.
   * @param percent the share of the criterion met, 0 to 100
   * @returns the tone of the bar
   */
  protected toneOf(percent: number): 'success' | 'gold' | 'danger' {
    if (percent >= 70) return 'success';
    return percent >= 40 ? 'gold' : 'danger';
  }

  /** Names the breakdown by criterion for screen readers; one per suggestion on the page. */
  protected readonly criteriaTitleId = `suggestion-criteria-${nextId++}`;
  /** Names the penalties for screen readers, as the criteria. */
  protected readonly penaltiesTitleId = `${this.criteriaTitleId}-penalties`;

  /** The suggestion by the professor's rubric, if that is the case. */
  protected readonly rubric = computed((): RubricView | null => {
    const view = this.view();
    return view.kind === 'rubric' ? view : null;
  });

  /** The suggestion by the key terms, if that is the case. */
  protected readonly terms = computed((): TermsView | null => {
    const view = this.view();
    return view.kind === 'terms' ? view : null;
  });

  /** Why the AI could not grade an answer suggested by key terms, then what to do; or null. */
  protected readonly aiFailedKeys = computed((): readonly string[] | null => {
    const view = this.view();
    return view.kind === 'terms' ? aiUnavailableNoticeKeys(view) : null;
  });

  /** The message of a case without a usable suggestion; none for an answer without one. */
  protected readonly noticeKeys = computed((): readonly string[] | null => {
    const view = this.view();
    if (view.kind === 'unavailable') {
      return aiUnavailableNoticeKeys(view);
    }
    const key = NOTICE_KEYS[view.kind];
    return key ? [key] : null;
  });
}
