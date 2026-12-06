import { Injectable, inject } from '@angular/core';
import { HttpContext, HttpResourceRef } from '@angular/common/http';

import { Observable } from 'rxjs';

import { I18nPort } from '../../../core/i18n';
import { HttpGenericService } from '../../../core/http';
import { snakeToCamel } from '../../../core/utils/case-converter.util';
import {
  MarketFieldError,
  extractMarketSlug,
  marketErrorMessage,
  marketProblemOf,
} from './market-api-error';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { CLOSES_AT_DURATION_EXCEEDED_KEY } from './course-goals-manage-rules';
import {
  GoalBenefitType,
  GoalContributors,
  GoalCreateRequest,
  GoalMutationResponse,
  GoalPageResponse,
  GoalProfessorView,
  GoalStatus,
  GoalUpdateRequest,
} from './course-goals-manage.models';

/** Optional server-side filters; totals and pagination use the same predicates. */
export interface GoalListFilters {
  benefitType?: GoalBenefitType;
  search?: string;
}

/** Field-level errors keyed by field name. */
export type GoalApiFieldErrors = Record<string, string>;

/** Parsed shape of a tpi-market problem+json error response for goals. */
export interface GoalApiErrorDetails {
  status?: number;
  slug?: string;
  detail?: string;
  fieldErrors: GoalApiFieldErrors;
}

/**
 * Normalizes backend error field paths (both snake_case and camelCase, top-level and nested)
 * to form control error identifiers.
 */
function camelToSnake(str: string): string {
  return str.replace(/[A-Z]/g, letter => `_${letter.toLowerCase()}`);
}

/**
 * Normalizes backend field paths from validation errors into all candidate keys
 * that UI components and form controls may listen to, while strictly avoiding
 * clobbering top-level fields (e.g. external_benefit.title does NOT clobber title).
 */
export function normalizeGoalErrorField(rawField: string): string[] {
  const trimmed = rawField.trim();
  const lower = trimmed.toLowerCase();

  if (lower === 'reward_item.source_offer_id' || lower === 'rewarditem.sourceofferid') {
    return [
      'reward_item.source_offer_id',
      'rewardItem.sourceOfferId',
      'sourceOfferId',
      'source_offer_id',
      'rewardSourceOfferId',
    ];
  }
  if (lower === 'reward_item.template_id' || lower === 'rewarditem.templateid') {
    return [
      'reward_item.template_id',
      'rewardItem.templateId',
      'templateId',
      'template_id',
      'rewardTemplateId',
    ];
  }
  if (lower === 'reward_item.custom_name' || lower === 'rewarditem.customname') {
    return [
      'reward_item.custom_name',
      'rewardItem.customName',
      'customName',
      'custom_name',
      'rewardCustomName',
    ];
  }
  if (lower === 'reward_item.custom_description' || lower === 'rewarditem.customdescription') {
    return [
      'reward_item.custom_description',
      'rewardItem.customDescription',
      'customDescription',
      'custom_description',
      'rewardCustomDescription',
    ];
  }
  if (lower === 'reward_item.item_type' || lower === 'rewarditem.itemtype') {
    return [
      'reward_item.item_type',
      'rewardItem.itemType',
      'itemType',
      'item_type',
      'rewardItemType',
    ];
  }
  if (lower === 'external_benefit.title' || lower === 'externalbenefit.title') {
    return ['external_benefit.title', 'externalBenefit.title', 'externalBenefitTitle'];
  }
  if (lower === 'external_benefit.description' || lower === 'externalbenefit.description') {
    return [
      'external_benefit.description',
      'externalBenefit.description',
      'externalBenefitDescription',
    ];
  }
  if (lower === 'title') {
    return ['title'];
  }
  if (lower === 'target_amount' || lower === 'targetamount') {
    return ['target_amount', 'targetAmount'];
  }
  if (lower === 'min_contribution' || lower === 'mincontribution') {
    return ['min_contribution', 'minContribution'];
  }
  if (lower === 'max_per_student' || lower === 'maxperstudent') {
    return ['max_per_student', 'maxPerStudent'];
  }
  if (lower === 'fixed_amount' || lower === 'fixedamount') {
    return ['fixed_amount', 'fixedAmount'];
  }
  if (lower === 'closes_at' || lower === 'closesat') {
    return ['closes_at', 'closesAt'];
  }
  if (lower === 'on_failure' || lower === 'onfailure') {
    return ['on_failure', 'onFailure'];
  }
  if (lower === 'benefit_type' || lower === 'benefittype') {
    return ['benefit_type', 'benefitType'];
  }
  if (lower === 'contribution_mode' || lower === 'contributionmode') {
    return ['contribution_mode', 'contributionMode'];
  }
  // GoalRewardItemDto's @AssertTrue (offer id alone, or a complete template copy) fails on
  // its own Bean Validation path: it explains the reward as a whole, so it lands there.
  if (
    lower === 'reward_item' ||
    lower === 'rewarditem' ||
    lower === 'reward_item.specification_valid' ||
    lower === 'rewarditem.specificationvalid'
  ) {
    return ['reward_item', 'rewardItem'];
  }
  if (lower === 'external_benefit' || lower === 'externalbenefit') {
    return ['external_benefit', 'externalBenefit'];
  }

  const camel = snakeToCamel(trimmed);
  const snake = camelToSnake(trimmed);
  return Array.from(new Set([trimmed, camel, snake]));
}

/**
 * Texts for the closing time rejections whose backend message does not say what
 * happened (`@Future` answers a raw "debe ser una fecha futura"), keyed by code.
 */
const CLOSES_AT_MESSAGES: Readonly<Record<string, string>> = {
  VALIDATION_INVALID_VALUE: 'marketplace.goals.validation.closesAtMustBeFuture',
  MARKET_GOAL_DURATION_EXCEEDED: CLOSES_AT_DURATION_EXCEEDED_KEY,
};

/**
 * The text shown for one field error: a translated one for known closing time codes.
 * The 2-month rejection stays as its key: its text names the max date, which only the
 * goal form knows, so the form translates it (see `GoalFormComponent.fieldError`).
 */
function fieldErrorText(
  fieldError: MarketFieldError,
  aliases: readonly string[],
  i18n: I18nPort | undefined,
): string {
  const key = fieldError.code ? CLOSES_AT_MESSAGES[fieldError.code] : undefined;
  if (!i18n || !key || !aliases.includes('closes_at')) return fieldError.message;
  return key === CLOSES_AT_DURATION_EXCEEDED_KEY ? key : i18n.t(key);
}

/**
 * Maps a tpi-market error with a problem+json body into a normalized error shape
 * keyed by both raw field paths and normalized form field IDs.
 *
 * @param i18n when given, the closing time rejections are explained in the active
 *   language instead of with the backend's validation message
 */
export function mapGoalApiError(error: unknown, i18n?: I18nPort): GoalApiErrorDetails {
  const problem = marketProblemOf(error);
  const fieldErrors: GoalApiFieldErrors = {};
  for (const fieldError of problem?.errors ?? []) {
    const rawField = fieldError.field;
    const aliases = normalizeGoalErrorField(rawField);
    const text = fieldErrorText(fieldError, aliases, i18n);
    fieldErrors[rawField] = text;
    for (const key of aliases) {
      fieldErrors[key] = text;
    }
  }
  return {
    status: problem?.status,
    slug: extractMarketSlug(error),
    detail: problem?.detail,
    fieldErrors,
  };
}

/**
 * Returns a translated user-facing error message for a collective goal operation,
 * checking known goal problem type slugs first, falling back to RFC 9457 detail, status code, or fallback.
 */
export function goalErrorMessage(
  i18n: I18nPort,
  error: unknown,
  defaultMessage = 'Ocurrió un error inesperado.',
): string {
  return marketErrorMessage(i18n, error, defaultMessage);
}

/**
 * Service managing collective goals for course cohorts (US-9465, US-9478, US-9480).
 */
@Injectable({ providedIn: 'root' })
export class CourseGoalsManageService {
  private readonly httpService = inject(HttpGenericService);

  private goalsBasePath(courseId: string): string {
    return `/api/market/courses/${courseId}/goals`;
  }

  /**
   * Reactive query for the collective goals of a course.
   */
  list(
    courseId: () => string | undefined,
    status: () => GoalStatus | undefined = () => undefined,
    page: () => number = () => 0,
    size: () => number = () => 20,
    filters: () => GoalListFilters = () => ({}),
  ): HttpResourceRef<GoalPageResponse | undefined> {
    return this.httpService.resource<GoalPageResponse>(() => {
      const id = courseId();
      if (!id) return undefined;
      const params: Record<string, string> = {
        page: String(page()),
        size: String(size()),
      };
      const currentStatus = status();
      if (currentStatus) {
        params['status'] = currentStatus;
      }
      const currentFilters = filters();
      if (currentFilters.benefitType) params['benefit_type'] = currentFilters.benefitType;
      if (currentFilters.search?.trim()) params['q'] = currentFilters.search.trim();
      return {
        url: this.goalsBasePath(id),
        params,
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      };
    });
  }

  /**
   * Reactive query for the full details of a collective goal in professor view.
   */
  get(
    courseId: () => string | undefined,
    goalId: () => number | string | undefined,
  ): HttpResourceRef<GoalProfessorView | undefined> {
    return this.httpService.resource<GoalProfessorView>(() => {
      const id = courseId();
      const gid = goalId();
      return id && gid
        ? {
            url: `${this.goalsBasePath(id)}/${gid}`,
            context: new HttpContext().set(SKIP_ERROR_TOAST, true),
          }
        : undefined;
    });
  }

  /**
   * Reactive query for the contributors and non-contributors to a collective goal.
   */
  getContributors(
    courseId: () => string | undefined,
    goalId: () => number | string | undefined,
  ): HttpResourceRef<GoalContributors | undefined> {
    return this.httpService.resource<GoalContributors>(() => {
      const id = courseId();
      const gid = goalId();
      return id && gid
        ? {
            url: `${this.goalsBasePath(id)}/${gid}/contributors`,
            context: new HttpContext().set(SKIP_ERROR_TOAST, true),
          }
        : undefined;
    });
  }

  /**
   * Creates a collective goal for a course cohort (as DRAFT or published immediately). Quiet on
   * failure: the new-goal form shows the refusal above the form and on its fields.
   */
  create(courseId: string, payload: GoalCreateRequest): Observable<GoalMutationResponse> {
    return this.httpService.post<GoalMutationResponse, GoalCreateRequest>(
      this.goalsBasePath(courseId),
      payload,
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /**
   * Updates an existing collective goal (PATCH). Quiet on failure: the edit form shows the
   * refusal above the form and on its fields.
   */
  update(
    courseId: string,
    goalId: number | string,
    payload: GoalUpdateRequest,
  ): Observable<GoalMutationResponse> {
    return this.httpService.patch<GoalMutationResponse, GoalUpdateRequest>(
      `${this.goalsBasePath(courseId)}/${goalId}`,
      payload,
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /**
   * Publishes a draft collective goal to OPEN status. Quiet on failure, like `cancel` and
   * `discard`: the goals list and the goal detail show their own message.
   */
  publish(courseId: string, goalId: number | string): Observable<GoalMutationResponse> {
    return this.httpService.post<GoalMutationResponse, void>(
      `${this.goalsBasePath(courseId)}/${goalId}/publish`,
      undefined,
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /**
   * Cancels an open collective goal (D11).
   */
  cancel(courseId: string, goalId: number | string): Observable<GoalMutationResponse> {
    return this.httpService.post<GoalMutationResponse, void>(
      `${this.goalsBasePath(courseId)}/${goalId}/cancel`,
      undefined,
      { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
    );
  }

  /**
   * Discards a draft collective goal (DELETE).
   */
  discard(courseId: string, goalId: number | string): Observable<void> {
    return this.httpService.delete<void>(`${this.goalsBasePath(courseId)}/${goalId}`, {
      context: new HttpContext().set(SKIP_ERROR_TOAST, true),
    });
  }
}
