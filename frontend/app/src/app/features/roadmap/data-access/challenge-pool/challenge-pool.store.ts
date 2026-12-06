import { HttpContext, type HttpResourceRef } from '@angular/common/http';
import { computed, inject, Injectable, signal } from '@angular/core';

import { HttpGenericService } from '../../../../core/http/http-generic.service';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { RoadmapStore } from '../roadmap/roadmap.store';
import type { BackendChallengePoolItem } from './backend-challenge-pool.dto';
import { backendChallengePoolToItems } from './challenge-pool-mapper';
import type {
  ChallengePoolCatalog,
  ChallengePoolChoices,
  ChallengePoolItem,
  ChallengePoolType,
} from './challenge-pool.models';

type PoolResource = HttpResourceRef<ChallengePoolItem[] | undefined>;

/**
 * Motor challenge pool (HU-47) of the course whose roadmap is open, read with one `httpResource`
 * per modality: the node type can change inside the dialog, so both are read together. Changing
 * course cancels the request in flight, so a late answer of the previous course never lands.
 *
 * Not `providedIn: 'root'`: it reads `RoadmapStore`, so it lives in the roadmap route injector.
 */
@Injectable()
export class ChallengePoolStore {
  private readonly http = inject(HttpGenericService);
  private readonly roadmapStore = inject(RoadmapStore);
  private readonly permissions = inject(PermissionsService);

  /**
   * Whether a screen that actually offers challenges asked for the pool. Every screen of the course
   * injects this store, but only the node dialog and the wizard use it: without this flag, opening a
   * unit, the map or the admin settings asked for both modalities of a course nobody was editing.
   */
  private readonly enabled = signal(false);
  private readonly roadmapEditorAllowed = signal(false);
  private readonly canReadPool = computed(
    () =>
      this.permissions.can('readChallengePool') ||
      (this.roadmapEditorAllowed() && this.permissions.can('editRoadmap')),
  );

  /**
   * Allows the read and starts it. Called when the screen that offers challenges opens; calling it
   * again is harmless.
   */
  enable(allowRoadmapEditor = false): void {
    if (allowRoadmapEditor) this.roadmapEditorAllowed.set(true);
    // A student has no business reading the pool (the backend answers 403): the screen may call
    // this on mount, so the role is checked here and never becomes a failed request.
    if (!this.canReadPool()) return;
    this.enabled.set(true);
  }

  /**
   * Course to read, once its roadmap is open: nothing is fetched for the seed course id. The pool
   * is staff-only (the backend answers a student 403), so a student never asks for it.
   */
  private readonly courseCohortId = computed(() => {
    if (!this.enabled() || !this.canReadPool()) return '';
    // The course of the screen, which `open()` sets before loading the roadmap: waiting for the
    // roadmap made the pool depend on a read it does not need (and left it empty when that read
    // was failing).
    return this.roadmapStore.courseCohortId() ?? '';
  });

  private readonly practical = this.poolOf('PRACTICAL');
  private readonly theoretical = this.poolOf('THEORETICAL');

  /** Both modalities at once, for the dialog and the wizard. */
  readonly catalog = computed<ChallengePoolCatalog>(() => ({
    PRACTICAL: choicesOf(this.practical, this.enabled()),
    THEORETICAL: choicesOf(this.theoretical, this.enabled()),
  }));

  /** Reads both modalities again: after a failure, or to pick up challenges created in the Motor. */
  reload(): void {
    // Asking for a retry is itself asking for the pool: a screen that forgot to `enable()` it still
    // answers the person who pressed the button.
    this.enable();
    if (!this.canReadPool()) return;
    // With no course there is nothing to ask: retrying means reading the roadmap again, which is
    // what failed and left the pool unreadable.
    if (!this.courseCohortId()) {
      this.roadmapStore.reload();
      return;
    }
    this.practical.reload();
    this.theoretical.reload();
  }

  private poolOf(type: ChallengePoolType): PoolResource {
    return this.http.resource<ChallengePoolItem[]>(
      () => {
        const id = this.courseCohortId();
        return id
          ? {
              url: `/roadmap/courses/${encodeURIComponent(id)}/challenge-pool`,
              params: { type },
              // The picker shows its own failure with a retry: a toast on top would say it twice,
              // and a 403 (a role without the pool) is not something the person can act on.
              context: new HttpContext().set(SKIP_ERROR_TOAST, true),
            }
          : undefined;
      },
      {
        // The selector must never offer a challenge of the other modality, even if the backend
        // ignores the `type` filter.
        parse: raw =>
          backendChallengePoolToItems(raw as ApiResponse<BackendChallengePoolItem[]> | null).filter(
            item => item.type === type,
          ),
      },
    );
  }
}

/** Loading/empty/error/ready state the editor shows for one modality. */
function choicesOf(pool: PoolResource, enabled: boolean): ChallengePoolChoices {
  if (pool.isLoading()) return { status: 'loading', challenges: [] };
  if (pool.error()) return { status: 'error', challenges: [] };
  // `idle` is «no request was made». A screen that asked for the pool but has no open course is
  // not «there are no challenges»: the course read is what failed, and saying «empty» hides it.
  if (pool.status() === 'idle') return { status: enabled ? 'error' : 'empty', challenges: [] };
  const items = pool.value();
  if (!items) return { status: 'loading', challenges: [] };
  return items.length > 0
    ? { status: 'ready', challenges: items }
    : { status: 'empty', challenges: [] };
}
