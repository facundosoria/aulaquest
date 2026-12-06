import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import {
  BaseGuideDiff,
  BaseGuideHistory,
  BaseGuideVersion,
  RevertBaseGuide,
  SaveBaseGuide,
} from './evaluator-base-guide.models';

/** The base guide of the evaluator of the organization, through the Gateway. */
export const EVALUATOR_BASE_GUIDE_BASE = '/llm/evaluator-base-guide';

/** The screen tells every failure itself, so the interceptor stays quiet. */
const quiet = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/** Reads and changes the base guide of the evaluator (`/llm/evaluator-base-guide`). */
@Injectable({ providedIn: 'root' })
export class EvaluatorBaseGuideService {
  private readonly http = inject(HttpGenericService);

  /** @returns the version in force */
  currentResource(): HttpResourceRef<BaseGuideVersion | undefined> {
    return this.http.resource<BaseGuideVersion>(() => ({
      url: EVALUATOR_BASE_GUIDE_BASE,
      context: quiet(),
    }));
  }

  /** @returns every version, newest first */
  historyResource(): HttpResourceRef<BaseGuideHistory | undefined> {
    return this.http.resource<BaseGuideHistory>(() => ({
      url: `${EVALUATOR_BASE_GUIDE_BASE}/history`,
      context: quiet(),
    }));
  }

  /**
   * @param range the two versions to compare; no request while it is null
   * @returns the lines that differ between them
   */
  diffResource(
    range: () => { readonly from: number; readonly to: number } | null,
  ): HttpResourceRef<BaseGuideDiff | undefined> {
    return this.http.resource<BaseGuideDiff>(() => {
      const current = range();
      return current
        ? {
            url: `${EVALUATOR_BASE_GUIDE_BASE}/diff`,
            params: { from: current.from, to: current.to },
            context: quiet(),
          }
        : undefined;
    });
  }

  /**
   * @param change the new text, why, and the version the editor had loaded
   * @returns the version now in force
   */
  save(change: SaveBaseGuide): Observable<BaseGuideVersion> {
    return this.http.post<BaseGuideVersion, SaveBaseGuide>(
      `${EVALUATOR_BASE_GUIDE_BASE}/versions`,
      change,
      { context: quiet() },
    );
  }

  /**
   * @param change the version to go back to, why, and the version the editor had loaded
   * @returns the version now in force, a copy of the chosen one
   */
  revert(change: RevertBaseGuide): Observable<BaseGuideVersion> {
    return this.http.post<BaseGuideVersion, RevertBaseGuide>(
      `${EVALUATOR_BASE_GUIDE_BASE}/revert`,
      change,
      { context: quiet() },
    );
  }
}
