import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { map, type Observable } from 'rxjs';
import { skipErrorToast } from '../../../../core/http';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import type { CourseChestConfig } from '../../domain/chest-game';

/**
 * Request DTO in camelCase; `caseConverterInterceptor` converts keys to snake_case
 * (`cooldown_minutes`, `expiration_minutes`, `show_countdown`, etc.) on the wire.
 */
export interface SaveChestConfigRequest {
  enabled: boolean;
  rewardCoins: number;
  cooldownHours: number;
  cooldownMinutes?: number;
  expirationMinutes?: number;
  showCountdown?: boolean;
  jitterPercent: number;
  expirationHours: number | null;
}

/**
 * Service to manage teacher configuration for the course chest game.
 * Responses arrive in camelCase after `caseConverterInterceptor` (same wire convention as `HttpRoadmapAdapter`).
 */
@Injectable({
  providedIn: 'root',
})
export class CourseChestConfigService {
  private readonly http = inject(HttpClient);

  private configUrl(courseCohortId: string): string {
    return `/api/roadmap/courses/${encodeURIComponent(courseCohortId)}/chest-game/config`;
  }

  fetch(courseCohortId: string): Observable<CourseChestConfig> {
    return this.http
      .get<ApiResponse<CourseChestConfig>>(this.configUrl(courseCohortId), {
        context: skipErrorToast(),
      })
      .pipe(map(res => res.data));
  }

  save(courseCohortId: string, request: SaveChestConfigRequest): Observable<CourseChestConfig> {
    return this.http
      .put<ApiResponse<CourseChestConfig>>(this.configUrl(courseCohortId), request, {
        context: skipErrorToast(),
      })
      .pipe(map(res => res.data));
  }
}
