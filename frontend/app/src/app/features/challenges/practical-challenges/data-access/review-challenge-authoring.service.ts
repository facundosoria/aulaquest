import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { HttpResourceRef } from '@angular/common/http';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import {
  VpcrAnchorPreviewRequest,
  VpcrAnchorPreviewResponse,
  VpcrContentStatusResponse,
  VpcrReviewChallengeAuthoringResponse,
  VpcrReviewChallengePreviewResponse,
  VpcrReviewChallengeRequest,
} from './review-challenge.models';

const VPCR_API_PATH = '/practical-challenge';

const inlineErrors = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/** Reads and writes the private authoring content of a virtual peer code review challenge. */
@Injectable({ providedIn: 'root' })
export class ReviewChallengeAuthoringService {
  private readonly http = inject(HttpGenericService);

  /** Reads the current authoring aggregate, optionally for one content version. */
  getAuthoring(
    challengeId: () => string,
    version?: number,
  ): HttpResourceRef<VpcrReviewChallengeAuthoringResponse | undefined> {
    return this.http.resource<VpcrReviewChallengeAuthoringResponse>(() => {
      const id = challengeId();
      if (!id) return undefined;
      return {
        url: `${VPCR_API_PATH}/challenges/${id}/review-content`,
        context: inlineErrors(),
        ...(version === undefined ? {} : { params: { version } }),
      };
    });
  }

  /** Reads whether the authoring content is READY and which version carries it. */
  contentStatus(challengeId: () => string): HttpResourceRef<VpcrContentStatusResponse | undefined> {
    return this.http.resource<VpcrContentStatusResponse>(() => {
      const id = challengeId();
      if (!id) return undefined;
      return {
        url: `${VPCR_API_PATH}/challenges/${id}/review-content/status`,
        context: inlineErrors(),
      };
    });
  }

  /** Saves the draft. An existing draft must carry the lock version it was read with. */
  saveDraft(
    challengeId: string,
    request: VpcrReviewChallengeRequest,
  ): Observable<VpcrReviewChallengeAuthoringResponse> {
    return this.http.put<VpcrReviewChallengeAuthoringResponse, VpcrReviewChallengeRequest>(
      `${VPCR_API_PATH}/challenges/${challengeId}/review-content`,
      request,
      { context: inlineErrors() },
    );
  }

  /** Generates the structured preview without persisting it. */
  preview(
    challengeId: string,
    request: VpcrReviewChallengeRequest,
  ): Observable<VpcrReviewChallengePreviewResponse> {
    return this.http.post<VpcrReviewChallengePreviewResponse, VpcrReviewChallengeRequest>(
      `${VPCR_API_PATH}/challenges/${challengeId}/review-content/preview`,
      request,
      { context: inlineErrors() },
    );
  }

  /** Resolves the diff identity and fingerprint of one selected anchor range. */
  anchorPreview(
    challengeId: string,
    request: VpcrAnchorPreviewRequest,
  ): Observable<VpcrAnchorPreviewResponse> {
    return this.http.post<VpcrAnchorPreviewResponse, VpcrAnchorPreviewRequest>(
      `${VPCR_API_PATH}/challenges/${challengeId}/review-content/anchors/preview`,
      request,
      { context: inlineErrors() },
    );
  }

  /** Publishes the current draft as the next READY version. */
  markReady(challengeId: string): Observable<VpcrReviewChallengeAuthoringResponse> {
    return this.http.post<VpcrReviewChallengeAuthoringResponse, null>(
      `${VPCR_API_PATH}/challenges/${challengeId}/review-content/ready`,
      null,
      { context: inlineErrors() },
    );
  }
}
