import { Injectable, computed, inject, signal } from '@angular/core';

import { API } from '../../../core/config/api.config';
import { HttpGenericService, skipErrorToast } from '../../../core/http';

import { RobotSkinId, robotSkinIdOf } from './robot-skin';

/** Answer of `GET /api/market/students/me/robot-skins`: paid skins only, never the blue one. */
export interface RobotSkinPossession {
  readonly owned?: readonly string[] | null;
}

/**
 * Robot skins the student already bought, to mark them as already owned in the shop.
 *
 * Provided per screen (not global): each shop visit asks for the ownership once, and only when a
 * skin is on screen. After a confirmed purchase the screen calls `refresh`. If the request fails
 * nothing is blocked: the card looks buyable and the backend (duplicate check before the hold)
 * remains the barrier.
 */
@Injectable()
export class RobotSkinOwnershipService {
  private readonly httpService = inject(HttpGenericService);
  private readonly requested = signal(false);

  private readonly possession = this.httpService.resource<RobotSkinPossession>(() =>
    this.requested() ? { url: API.marketMyRobotSkins, context: skipErrorToast() } : undefined,
  );

  /** Paid skins the student owns; empty while loading or if the request failed. */
  readonly owned = computed<ReadonlySet<RobotSkinId>>(() => {
    const value = this.possession.hasValue() ? this.possession.value() : undefined;
    const ids = (value?.owned ?? []).map(robotSkinIdOf);
    return new Set(ids.filter((id): id is RobotSkinId => id !== null));
  });

  /** The request failed: the shop keeps working without the ownership state. */
  readonly failed = computed(() => this.possession.error() !== undefined);

  /** Asks for the ownership the first time; later calls do not repeat the request. */
  request(): void {
    this.requested.set(true);
  }

  /** Asks again (after a confirmed purchase); does nothing if it was never asked. */
  refresh(): void {
    if (this.requested()) this.possession.reload();
  }

  /**
   * Whether the student already owns the skin of an offer.
   * @param skinId `robot_skin_id` of the offer
   * @returns true only when the ownership arrived and includes that skin
   */
  owns(skinId: string | null | undefined): boolean {
    const id = robotSkinIdOf(skinId);
    return id !== null && this.owned().has(id);
  }
}
