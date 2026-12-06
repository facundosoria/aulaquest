import { Injectable } from '@angular/core';

import {
  unlockBaselineKey,
  type UnlockContext,
  type UnlockKind,
  type UnlockSnapshot,
} from '../../domain/unlock-celebration';

/**
 * Last unlock state each screen saw in this session (`UnlockSnapshot`), so coming back to the units
 * view still celebrates what opened while the student was inside a unit or in another tab.
 *
 * It lives in memory on purpose: a fresh load has no baseline and therefore never animates what was
 * already open. One entry per screen kind (unit list or the nodes of a unit) and per roadmap,
 * commission and open unit, so another context never leaks into the current one.
 */
@Injectable({ providedIn: 'root' })
export class UnlockBaselineStore {
  private readonly baselines = new Map<string, UnlockSnapshot>();

  /** Baseline the last visit of that screen saw, or null when it was never open in this session. */
  read(kind: UnlockKind, context: UnlockContext): UnlockSnapshot | null {
    return this.baselines.get(unlockBaselineKey(kind, context)) ?? null;
  }

  /** Keeps the state the screen shows now, for the next time it opens. */
  write(kind: UnlockKind, snapshot: UnlockSnapshot): void {
    this.baselines.set(unlockBaselineKey(kind, snapshot.context), snapshot);
  }

  /** Forgets every baseline (signing out, or a test). */
  clear(): void {
    this.baselines.clear();
  }
}
