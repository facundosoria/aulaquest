import { Injectable, ResourceRef, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Observable, finalize, map, shareReplay } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { SpringPagedModel } from '../../../core/pagination/pagination';
import { CATALOG_MAX_PAGE_SIZE, loadAllCatalogPages, withQuery } from './catalog-paging';
import {
  ApplicableChallenges,
  BaseTemplate,
  BoostMode,
  CatalogOfferConfiguration,
  CatalogOfferPublishRequest,
  CatalogOfferUpdateRequest,
  ConsumptionRule,
  CourseCatalogManageOffer,
  ItemType,
} from './catalog-manage.models';
import { itemIconOf } from './item-icon';
import { marketProblemOf } from './market-api-error';

/**
 * Raw shape returned by tpi-market (`/api/market`), after the case-converter
 * interceptor has turned its snake_case keys into camelCase. The backend names
 * the display fields `name`/`description`, so this raw shape is mapped to the
 * FE `CourseCatalogManageOffer` model below.
 */
interface RawManageOfferConfiguration {
  charges?: number;
  applicableChallenges?: ApplicableChallenges;
  usableInExams?: boolean;
  multiplier?: number;
  boostMode?: BoostMode;
  durationMinutes?: number;
  attempts?: number;
  consumptionRule?: ConsumptionRule;
  livesGranted?: number;
  creditsQuantity?: number;
  packagesAvailable?: number;
  effectSummary?: string;
}

/** Raw tpi-market manage offer. `totalStock`/`availableStock` null mean unlimited. */
interface RawManageOffer {
  id: number;
  courseId: string;
  templateId: string;
  itemType: ItemType;
  /** ROBOT_SKIN only: the skin the offer sells. */
  robotSkinId?: string | null;
  name: string;
  description?: string | null;
  coinPrice: number;
  totalStock?: number | null;
  availableStock?: number | null;
  unitsSold: number;
  limitedStock: boolean;
  active: boolean;
  publicationExpiresAt?: string | null;
  publicationDurationMinutes?: number | null;
  publicationRemainingMinutes?: number | null;
  publicationExpiredAt?: string | null;
  configuration: RawManageOfferConfiguration;
  /** AI_CREDITS: credits per package; tpi-market sends it at the root and in `configuration`. */
  creditsQuantity?: number | null;
  /** AI_CREDITS: packages left in the linked LLM pool; null when LLM could not be asked. */
  packagesAvailable?: number | null;
  /** AI_CREDITS: id of the linked LLM quota; null until the offer is activated with one. */
  capacityPoolId?: string | null;
  /** Absent on a tpi-market older than DEC-046. */
  iconShape?: number | null;
  iconVariant?: string | null;
  updatedAt?: string;
}

/** Orders the manage listing accepts; without one the server puts active offers first. */
export type ManageCatalogSort = 'recent' | 'sold' | 'price_asc' | 'price_desc' | 'name';

/** Publication states the manage listing filters by; `ALL` (or none) keeps every offer. */
export type ManageCatalogStatus = 'ALL' | 'ACTIVE' | 'INACTIVE' | 'EXPIRED';

/**
 * What the offers of a manage page are for (tpi-market#353). The server keeps only the offers
 * that use would accept: `CHEST_PRIZE` the chest save (`ChestPrizeResolver`, with its flags),
 * `GOAL_REWARD` the goal save (shields and `PER_EXAM` boosts, D28).
 */
export type CatalogPurpose = 'CHEST_PRIZE' | 'GOAL_REWARD';

/** One page of the manage listing, as the server answers it. */
export type ManageCatalogPage = SpringPagedModel<RawManageOffer>;

/** What a manage page is asked for; every part is read reactively and optional but the course. */
export interface ManageCatalogQuery {
  readonly courseId: () => string | undefined;
  readonly itemType?: () => ItemType | undefined;
  readonly status?: () => ManageCatalogStatus | undefined;
  /** Free text over name, description and effect; accent- and case-insensitive on the server. */
  readonly q?: () => string;
  readonly sort?: () => ManageCatalogSort | undefined;
  /** Only the offers a chest prize or a goal reward can be; `total_elements` counts only those. */
  readonly purpose?: () => CatalogPurpose | undefined;
  /** Zero-based. */
  readonly page?: () => number;
  readonly size?: () => number;
}

/** Rebuilds the discriminated configuration union by injecting `itemType` from the offer. */
export function mapConfiguration(
  raw: RawManageOfferConfiguration,
  itemType: ItemType,
): CatalogOfferConfiguration {
  switch (itemType) {
    case 'SHIELD':
      return {
        itemType,
        charges: raw.charges ?? 0,
        applicableChallenges: raw.applicableChallenges ?? 'ALL',
        usableInExams: raw.usableInExams ?? true,
      };
    case 'LIFE':
      return { itemType, livesGranted: raw.livesGranted ?? 1 };
    case 'BOOST_XP':
    case 'BOOST_COINS':
      return {
        itemType,
        multiplier: raw.multiplier ?? 1,
        boostMode: raw.boostMode ?? 'PER_EXAM',
        durationMinutes: raw.durationMinutes,
        attempts: raw.attempts,
        consumptionRule: raw.consumptionRule,
        applicableChallenges: raw.applicableChallenges ?? 'ALL',
        usableInExams: raw.usableInExams ?? true,
      };
    case 'AI_CREDITS':
      return { itemType, creditsQuantity: raw.creditsQuantity ?? 0 };
    case 'ROBOT_SKIN':
      return { itemType };
  }
}

/** Maps a raw tpi-market manage offer to the FE model. Exported for focused unit testing. */
export function mapOffer(raw: RawManageOffer): CourseCatalogManageOffer {
  return {
    id: raw.id,
    courseId: raw.courseId,
    templateId: raw.templateId,
    itemType: raw.itemType,
    robotSkinId: raw.robotSkinId ?? undefined,
    customName: raw.name,
    customDescription: raw.description ?? undefined,
    coinPrice: raw.coinPrice,
    totalStock: raw.totalStock ?? undefined,
    unitsSold: raw.unitsSold,
    // null means unlimited stock; keep it undefined rather than a misleading 0.
    availableStock: raw.availableStock ?? undefined,
    active: raw.active,
    publicationExpiresAt: raw.publicationExpiresAt ?? undefined,
    publicationDurationMinutes: raw.publicationDurationMinutes ?? undefined,
    publicationRemainingMinutes: raw.publicationRemainingMinutes ?? undefined,
    publicationExpiredAt: raw.publicationExpiredAt ?? undefined,
    configuration: mapConfiguration(
      {
        ...raw.configuration,
        creditsQuantity: raw.configuration.creditsQuantity ?? raw.creditsQuantity ?? undefined,
      },
      raw.itemType,
    ),
    icon: itemIconOf(raw.itemType, raw, raw.configuration),
    effectSummary: raw.configuration.effectSummary,
    // An explicit null at the root means LLM could not be asked: keep it unknown rather than
    // falling back to a stale count in the configuration.
    packagesAvailable:
      raw.packagesAvailable !== undefined
        ? (raw.packagesAvailable ?? undefined)
        : raw.configuration.packagesAvailable,
    capacityPoolId: raw.capacityPoolId,
    updatedAt: raw.updatedAt,
  };
}

/** Field-level errors keyed by the flat field name the offer form understands. */
export type ApiFieldErrors = Record<string, string>;

/** Parsed shape of a tpi-market problem+json error response. */
export interface ApiErrorDetails {
  /** Human-readable explanation of the problem (RFC 9457 `detail`). */
  detail?: string;
  /** Field errors keyed by field name, with the `configuration.` prefix stripped. */
  fieldErrors: ApiFieldErrors;
}

/**
 * Maps a tpi-market error (usually the `ApiError` thrown by `authInterceptor`,
 * see {@link marketProblemOf}) with a problem+json body
 * (`{ detail, errors: [{ field, message }] }`) into a shape the offer form
 * can apply directly to its fields. Exported for focused unit testing.
 */
export function mapApiError(error: unknown): ApiErrorDetails {
  const problem = marketProblemOf(error);
  const fieldErrors: ApiFieldErrors = {};
  for (const fieldError of problem?.errors ?? []) {
    const field = fieldError.field.replace(/^configuration\./, '');
    fieldErrors[field] = fieldError.message;
  }
  return { detail: problem?.detail, fieldErrors };
}

/** What the store sold in a window, as `GET .../sales/summary` answers it. */
export interface CourseSalesSummary {
  readonly confirmedOrders: number;
  readonly totalCoinsSpent: number;
}

/**
 * Data access for the course catalog manage endpoints of tpi-market.
 * Requires the calling user to have the PROFESSOR, ADMIN or GESTOR role;
 * in local dev the identity headers are injected by `proxy.conf.json`
 * (there is no API Gateway running locally).
 */
@Injectable({ providedIn: 'root' })
export class CatalogManageService {
  private readonly httpService = inject(HttpGenericService);
  /** Walks in progress by course: every section of a screen asks for the same list at once. */
  private readonly catalogWalks = new Map<string, Observable<RawManageOffer[]>>();

  private catalogPath(courseId: string): string {
    return `/api/market/courses/${courseId}/catalog/manage`;
  }

  /** The screens show their own error for the catalog, so the interceptor stays quiet. */
  private quiet(): HttpContext {
    return new HttpContext().set(SKIP_ERROR_TOAST, true);
  }

  /** One page of a course's manage offers; re-fetches when any part of the query changes. */
  catalogPageResource(query: ManageCatalogQuery): HttpResourceRef<ManageCatalogPage | undefined> {
    return this.httpService.resource<ManageCatalogPage>(() => {
      const id = query.courseId();
      return id
        ? {
            url: withQuery(this.catalogPath(id), {
              item_type: query.itemType?.(),
              status: query.status?.(),
              q: query.q?.().trim(),
              sort: query.sort?.(),
              purpose: query.purpose?.(),
              page: query.page?.() ?? 0,
              size: query.size?.(),
            }),
            context: this.quiet(),
          }
        : undefined;
    });
  }

  /**
   * One manage offer of a course, the same row the listing shows for it (paused, expired and
   * legacy deleted included). Answers 404 for an unknown id or an offer of another course.
   * Stays idle while either id is missing; re-fetches when one changes.
   */
  catalogOfferResource(
    courseId: () => string | undefined,
    offerId: () => number | undefined,
  ): HttpResourceRef<RawManageOffer | undefined> {
    return this.httpService.resource<RawManageOffer>(() => {
      const course = courseId();
      const offer = offerId();
      return course && offer !== undefined
        ? { url: `${this.catalogPath(course)}/${offer}`, context: this.quiet() }
        : undefined;
    });
  }

  /**
   * How many manage offers match a type and a status: the `total_elements` of a page of one.
   * For the counts next to the filters.
   */
  catalogTotalResource(
    query: Pick<ManageCatalogQuery, 'courseId' | 'itemType' | 'status'>,
  ): HttpResourceRef<ManageCatalogPage | undefined> {
    return this.catalogPageResource({ ...query, page: () => 0, size: () => 1 });
  }

  /**
   * Orders and coins the course's store sold between two days (`yyyy-MM-dd`), for the overview
   * strip: one small request instead of walking the sales history. Idle while the course or the
   * window is missing; quiet because the strip shows a dash when it cannot be read.
   */
  salesSummaryResource(
    query: () => { courseId: string; from: string; to: string } | undefined,
  ): HttpResourceRef<CourseSalesSummary | undefined> {
    return this.httpService.resource<CourseSalesSummary>(() => {
      const window = query();
      return window
        ? {
            url: withQuery(`/api/market/courses/${window.courseId}/sales/summary`, {
              from: window.from,
              to: window.to,
            }),
            context: this.quiet(),
          }
        : undefined;
    });
  }

  /**
   * Every manage offer of a course, all pages walked. For the screens outside the market that
   * still need the whole list (sales, selectors of Accounting and Roadmap), and for the auction
   * form, whose lot can copy any shield or boost and has no listing `purpose` to page with; the
   * other market screens page with {@link catalogPageResource} or read one offer with
   * {@link catalogOfferResource}.
   * Re-fetches when `courseId()` changes.
   */
  catalogResource(courseId: () => string | undefined): ResourceRef<RawManageOffer[] | undefined> {
    return rxResource({
      params: courseId,
      stream: ({ params: id }) => this.catalogWalk(id),
    });
  }

  /** One walk per course while it runs; a request made after it ends starts a fresh one. */
  private catalogWalk(id: string): Observable<RawManageOffer[]> {
    let walk = this.catalogWalks.get(id);
    if (!walk) {
      walk = loadAllCatalogPages(page =>
        this.httpService.get<ManageCatalogPage>(
          withQuery(this.catalogPath(id), { page, size: CATALOG_MAX_PAGE_SIZE }),
          { context: this.quiet() },
        ),
      ).pipe(
        finalize(() => this.catalogWalks.delete(id)),
        shareReplay({ bufferSize: 1, refCount: true }),
      );
      this.catalogWalks.set(id, walk);
    }
    return walk;
  }

  /**
   * Reactive query for the platform-wide base templates professors curate offers from (US-945).
   * Stays idle (no request) while `enabled()` is false, e.g. when the caller
   * lacks `editCourseCatalog` and the page must not hit tpi-market at all.
   */
  templatesResource(
    enabled: () => boolean = () => true,
  ): HttpResourceRef<BaseTemplate[] | undefined> {
    return this.httpService.resource<BaseTemplate[]>(() =>
      enabled() ? { url: '/api/market/templates', context: this.quiet() } : undefined,
    );
  }

  /**
   * Publishes a new catalog offer for a course. Quiet on failure: the publish form shows the
   * refusal above the form and on its fields.
   */
  publish(
    courseId: string,
    payload: CatalogOfferPublishRequest,
  ): Observable<CourseCatalogManageOffer> {
    return this.httpService
      .post<RawManageOffer, CatalogOfferPublishRequest>(this.catalogPath(courseId), payload, {
        context: this.quiet(),
      })
      .pipe(map(offer => mapOffer(offer)));
  }

  /**
   * Updates an existing catalog offer. Only mutable fields are sent. Quiet on failure: the
   * pause/activate toggle and the edit form show their own message.
   */
  update(
    courseId: string,
    offerId: number,
    payload: CatalogOfferUpdateRequest,
  ): Observable<CourseCatalogManageOffer> {
    return this.httpService
      .patch<RawManageOffer, CatalogOfferUpdateRequest>(
        `${this.catalogPath(courseId)}/${offerId}`,
        payload,
        { context: this.quiet() },
      )
      .pipe(map(offer => mapOffer(offer)));
  }
}
