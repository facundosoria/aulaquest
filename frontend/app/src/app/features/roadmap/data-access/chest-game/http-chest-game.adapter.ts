import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { skipErrorToast } from '../../../../core/http';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import type {
  ChestAttempt,
  ChestAttemptDetails,
  ChestAttemptState,
  ChestAttemptStatus,
  ChestGame,
  ChestPickResult,
  ChestReward,
  ChestRewardStatus,
  ChestStartResult,
  StudentChestStatus,
} from '../../domain/chest-game';

/**
 * Backend DTOs read after `caseConverterInterceptor` (registered in `app.config.ts`),
 * which converts `snake_case` wire keys (`attempt_id`, `card_count`, `balance_after`, etc.)
 * into `camelCase` before the adapter receives `res.data`.
 */
interface BackendCardView {
  id: string;
  symbol: string;
}

interface BackendAttemptOpened {
  attemptId: string;
  cards: BackendCardView[];
}

interface BackendCardsDealt {
  cardCount: number;
}

interface BackendRewardView {
  status: ChestRewardStatus;
  amount?: number | null;
  balanceAfter?: number | null;
}

interface BackendCardPicked {
  state: ChestAttemptState;
  symbol: string;
  reward: BackendRewardView;
}

interface BackendAttemptStatus {
  state: ChestAttemptStatus;
  reward: BackendRewardView;
}

interface BackendStudentChestStatus {
  showCountdown?: boolean;
  enabled: boolean;
  rewardCoins: number;
  available: boolean;
  cooldownRemainingSeconds: number;
  nextAvailableAt: string | null;
  expiresAt: string | null;
}

function toChestReward(reward: BackendRewardView): ChestReward {
  return {
    status: reward.status,
    amount:
      reward.amount !== null && reward.amount !== undefined ? Number(reward.amount) : reward.amount,
    balanceAfter:
      reward.balanceAfter !== null && reward.balanceAfter !== undefined
        ? Number(reward.balanceAfter)
        : undefined,
  };
}

/**
 * Authoritative HTTP adapter for the roadmap matching chest game.
 * Communicates with `tpi-roadmap` endpoints via API Gateway; responses arrive in camelCase
 * after `caseConverterInterceptor` (same wire convention as `HttpRoadmapAdapter`).
 */
@Injectable({
  providedIn: 'root',
})
export class HttpChestGame implements ChestGame {
  private readonly http = inject(HttpClient);

  private basePath(courseId: string): string {
    return `/api/roadmap/courses/${encodeURIComponent(courseId)}/chest-game/attempts`;
  }

  async open(courseId: string): Promise<ChestAttempt> {
    const res = await firstValueFrom(
      this.http.post<ApiResponse<BackendAttemptOpened>>(
        this.basePath(courseId),
        {},
        { context: skipErrorToast() },
      ),
    );
    return {
      attemptId: res.data.attemptId,
      cards: res.data.cards,
    };
  }

  async begin(courseId: string, attemptId: string): Promise<ChestStartResult> {
    const res = await firstValueFrom(
      this.http.post<ApiResponse<BackendCardsDealt>>(
        `${this.basePath(courseId)}/${encodeURIComponent(attemptId)}/start`,
        {},
        { context: skipErrorToast() },
      ),
    );
    return {
      cardCount: res.data.cardCount,
    };
  }

  async pick(courseId: string, attemptId: string, index: number): Promise<ChestPickResult> {
    const res = await firstValueFrom(
      this.http.post<ApiResponse<BackendCardPicked>>(
        `${this.basePath(courseId)}/${encodeURIComponent(attemptId)}/picks`,
        { index },
        { context: skipErrorToast() },
      ),
    );
    return {
      state: res.data.state,
      symbol: res.data.symbol,
      reward: toChestReward(res.data.reward),
    };
  }

  async getAttempt(courseId: string, attemptId: string): Promise<ChestAttemptDetails> {
    const res = await firstValueFrom(
      this.http.get<ApiResponse<BackendAttemptStatus>>(
        `${this.basePath(courseId)}/${encodeURIComponent(attemptId)}`,
        { context: skipErrorToast() },
      ),
    );
    return {
      state: res.data.state,
      reward: toChestReward(res.data.reward),
    };
  }

  async getStatus(courseId: string): Promise<StudentChestStatus> {
    const res = await firstValueFrom(
      this.http.get<ApiResponse<BackendStudentChestStatus>>(
        `/api/roadmap/courses/${encodeURIComponent(courseId)}/chest-game/status`,
        { context: skipErrorToast() },
      ),
    );
    return {
      showCountdown: res.data.showCountdown ?? true,
      enabled: res.data.enabled,
      rewardCoins: Number(res.data.rewardCoins),
      available: res.data.available,
      cooldownRemainingSeconds: Number(res.data.cooldownRemainingSeconds),
      nextAvailableAt: res.data.nextAvailableAt ?? null,
      expiresAt: res.data.expiresAt ?? null,
    };
  }

  close(_courseId: string, _attemptId: string): void {
    // No-op: abandoned or resolved attempts have no negative side-effects on backend.
  }
}
