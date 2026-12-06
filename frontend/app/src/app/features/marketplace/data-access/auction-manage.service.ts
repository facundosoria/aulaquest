import { Injectable, inject } from '@angular/core';
import { HttpContext, HttpResourceRef } from '@angular/common/http';

import { Observable, of, switchMap, throwError } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import {
  AuctionBidHistoryPage,
  AuctionCancelRequest,
  AuctionCloseRequest,
  AuctionDetail,
  AuctionDraftSort,
  AuctionLaunchRequest,
  AuctionListPage,
  AuctionMode,
  AuctionOpenRequest,
  AuctionPatchRequest,
  AuctionResponse,
  AuctionScheduleRequest,
} from './auction-manage.models';
import { AuctionStatusGroup } from './auction-manage-view';

/** Paging of a staff auction list; every part is optional and read reactively. */
export interface AuctionPageQuery {
  readonly page?: () => number;
  readonly size?: () => number;
}

/** Paging plus the filters of `GET /auctions/manage`; an unset filter is left off the wire. */
export interface AuctionManageQuery extends AuctionPageQuery {
  readonly status?: () => AuctionStatusGroup | undefined;
  readonly mode?: () => AuctionMode | undefined;
  readonly q?: () => string;
  readonly sort?: () => AuctionDraftSort | undefined;
}

/** The screens show their own error or toast for every call, so the interceptor stays quiet. */
function quiet(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}

function pageParams(query: AuctionPageQuery): Record<string, string> {
  return { page: String(query.page?.() ?? 0), size: String(query.size?.() ?? 20) };
}

/**
 * Professor side of the tpi-market auctions of one course: reads as `httpResource` queries that
 * stay idle without a course, commands as Observables. Bodies and answers follow the swagger
 * (see `auction-manage.models.ts`); the case-converter interceptor maps snake_case.
 */
@Injectable({ providedIn: 'root' })
export class AuctionManageService {
  private readonly http = inject(HttpGenericService);

  /**
   * `GET /auctions/manage`: every auction of the course (open, scheduled, drafts, ended and
   * cancelled) filtered, ordered and paged by the server; an open one carries its best bid.
   */
  manageList(
    courseId: () => string | undefined,
    query: AuctionManageQuery = {},
  ): HttpResourceRef<AuctionListPage | undefined> {
    return this.http.resource<AuctionListPage>(() => {
      const id = courseId();
      if (!id) return undefined;
      const params = pageParams(query);
      const filters: Record<string, string | undefined> = {
        status: query.status?.(),
        mode: query.mode?.(),
        q: query.q?.().trim(),
        sort: query.sort?.(),
      };
      for (const [key, value] of Object.entries(filters)) {
        if (value) params[key] = value;
      }
      return { url: API.marketAuctionManage(id), params, context: quiet() };
    });
  }

  /** `GET /auctions/{id}/detail`: one auction with its best bid and phase. */
  detail(
    courseId: () => string | undefined,
    auctionId: () => string | undefined,
  ): HttpResourceRef<AuctionDetail | undefined> {
    return this.http.resource<AuctionDetail>(() => {
      const id = courseId();
      const auction = auctionId();
      return id && auction
        ? { url: API.marketAuctionDetail(id, auction), context: quiet() }
        : undefined;
    });
  }

  /**
   * `GET /auctions/{id}/bids`: every bid of the auction, newest first, with the student's name.
   * shortcut: one page of 100 that the table pages locally; ask the server per page if an auction
   * ever gets more bids than that.
   */
  bids(
    courseId: () => string | undefined,
    auctionId: () => string | undefined,
  ): HttpResourceRef<AuctionBidHistoryPage | undefined> {
    return this.http.resource<AuctionBidHistoryPage>(() => {
      const id = courseId();
      const auction = auctionId();
      return id && auction
        ? {
            url: API.marketAuctionBids(id, auction),
            params: { page: '0', size: '100' },
            context: quiet(),
          }
        : undefined;
    });
  }

  /** `GET /auctions/{id}`: the staff copy in any state, with the version edits must send. */
  auction(
    courseId: () => string | undefined,
    auctionId: () => string | undefined,
  ): HttpResourceRef<AuctionResponse | undefined> {
    return this.http.resource<AuctionResponse>(() => {
      const id = courseId();
      const auction = auctionId();
      return id && auction ? { url: API.marketAuction(id, auction), context: quiet() } : undefined;
    });
  }

  /** `POST /auctions`: launches the auction right away. */
  launch(courseId: string, body: AuctionLaunchRequest): Observable<AuctionResponse> {
    return this.http.post<AuctionResponse, AuctionLaunchRequest>(
      API.marketAuctions(courseId),
      body,
      { context: quiet() },
    );
  }

  /** `POST /auctions/drafts`: saves a draft that opens no bidding and holds no coins. */
  createDraft(courseId: string, body: AuctionLaunchRequest): Observable<AuctionResponse> {
    return this.http.post<AuctionResponse, AuctionLaunchRequest>(
      API.marketAuctionDrafts(courseId),
      body,
      { context: quiet() },
    );
  }

  /** `PATCH /auctions/{id}`: edits a draft or a scheduled auction (merge patch + version). */
  update(
    courseId: string,
    auctionId: string,
    body: AuctionPatchRequest,
  ): Observable<AuctionResponse> {
    return this.http.patch<AuctionResponse, AuctionPatchRequest>(
      API.marketAuction(courseId, auctionId),
      body,
      { context: quiet() },
    );
  }

  /** `POST /auctions/{id}/schedule`: schedules a complete draft. */
  schedule(
    courseId: string,
    auctionId: string,
    body: AuctionScheduleRequest,
  ): Observable<AuctionResponse> {
    return this.http.post<AuctionResponse, AuctionScheduleRequest>(
      API.marketAuctionSchedule(courseId, auctionId),
      body,
      { context: quiet() },
    );
  }

  /** `POST /auctions/{id}/cancel`: cancels a draft, scheduled or open auction. */
  cancel(
    courseId: string,
    auctionId: string,
    body: AuctionCancelRequest,
  ): Observable<AuctionResponse> {
    return this.http.post<AuctionResponse, AuctionCancelRequest>(
      API.marketAuctionCancel(courseId, auctionId),
      body,
      { context: quiet() },
    );
  }

  /** `POST /auctions/{id}/close`: closes an open auction now; the highest bid wins. */
  close(
    courseId: string,
    auctionId: string,
    body: AuctionCloseRequest,
  ): Observable<AuctionResponse> {
    return this.http.post<AuctionResponse, AuctionCloseRequest>(
      API.marketAuctionClose(courseId, auctionId),
      body,
      { context: quiet() },
    );
  }

  /** `POST /auctions/{id}/open`: opens a complete draft now; bidding starts at once. */
  openNow(
    courseId: string,
    auctionId: string,
    body: AuctionOpenRequest,
  ): Observable<AuctionResponse> {
    return this.http.post<AuctionResponse, AuctionOpenRequest>(
      API.marketAuctionOpen(courseId, auctionId),
      body,
      { context: quiet() },
    );
  }

  /** `GET /auctions/{id}` once, for the version a command must send. */
  fetch(courseId: string, auctionId: string): Observable<AuctionResponse> {
    return this.http.get<AuctionResponse>(API.marketAuction(courseId, auctionId), {
      context: quiet(),
    });
  }

  /**
   * The version a command must send: the one in hand, or else the one `GET /{id}` guarantees (the
   * list and `/detail` copies may lack it). It is never guessed: without a version it fails.
   */
  versionOf(courseId: string, auctionId: string, known?: number | null): Observable<number> {
    if (known != null) return of(known);
    return this.fetch(courseId, auctionId).pipe(
      switchMap(auction =>
        auction.version != null
          ? of(auction.version)
          : throwError(() => new Error('The auction came back without a version.')),
      ),
    );
  }
}
