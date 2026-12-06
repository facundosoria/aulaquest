import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import type { EdgeCustomRoute, EdgeSide } from '../../domain/map-layout/edge-custom-route';
import type { RegionOffset } from '../../domain/map-layout/manual-map-layout';
import {
  edgeGeometry,
  layoutDocument,
  layoutMaps,
  mergeLayoutDocuments,
  type EdgeGeometry,
  type LayoutEdgeIdentity,
  type RoadmapLayoutDocument,
} from '../../domain/roadmap-layout.models';
import { RoadmapDataPort } from './roadmap-data.port';

/** Shared layout with a browser fallback until the roadmap layout endpoints are live. */
@Injectable()
export class RoadmapLayoutStore {
  private readonly port = inject(RoadmapDataPort, { optional: true });
  private readonly destroy = inject(DestroyRef);
  readonly regionOffsets = signal<ReadonlyMap<string, RegionOffset>>(new Map());
  readonly edgeRoutes = signal<ReadonlyMap<string, EdgeCustomRoute>>(new Map());
  private identities: ReadonlyMap<string, LayoutEdgeIdentity> = new Map();
  /** Drawn geometry of the routes, as the canvas last reported it. */
  private geometries = new Map<string, EdgeGeometry>();
  /** Geometry that came with the saved document, for routes not on screen right now. */
  private savedGeometries = new Map<string, EdgeGeometry>();
  /** The document this editor last read or saved: what a merge after a 412 compares against. */
  private base: RoadmapLayoutDocument | null = null;
  private roadmapId = '';
  private key = '';
  private canWrite = false;
  private etag: string | null = null;
  private remote = false;
  private timer: ReturnType<typeof setTimeout> | undefined;
  private revision = 0;
  private generation = 0;
  private saving = false;
  private activeSave: Promise<void> | null = null;
  private missing = false;
  private migrating = false;
  private beforeDestroy: (() => void) | null = null;

  /** Flush a canvas gesture before the store checks for pending saves. */
  setBeforeDestroy(flush: (() => void) | null): void {
    this.beforeDestroy = flush;
  }

  constructor() {
    this.destroy.onDestroy(() => {
      this.beforeDestroy?.();
      this.beforeDestroy = null;
      const pending = !!this.timer || this.saving;
      if (this.timer) clearTimeout(this.timer);
      // Leaving inside the debounce window must not lose the edit: keep a local copy and send it
      // now (the request outlives the component). A save already in flight only gets the copy.
      if (pending && this.remote && this.canWrite) {
        this.writeLocal();
        if (!this.hasPending(this.key)) this.writePending();
        if (!this.saving) void this.save(this.generation);
      }
      this.generation++;
    });
  }

  configure(
    id: string,
    key: string,
    canWrite: boolean,
    identities: ReadonlyMap<string, LayoutEdgeIdentity>,
  ): void {
    this.identities = identities;
    this.canWrite = canWrite;
    if (id === this.roadmapId && key === this.key) {
      if (
        this.missing &&
        canWrite &&
        !this.migrating &&
        (this.regionOffsets().size || this.edgeRoutes().size)
      )
        void this.migrate(this.generation);
      return;
    }
    if (this.timer) clearTimeout(this.timer);
    this.roadmapId = id;
    this.key = key;
    this.etag = null;
    this.base = null;
    this.remote = false;
    this.missing = false;
    this.revision = 0;
    const generation = ++this.generation;
    this.regionOffsets.set(this.readMap<RegionOffset>(key));
    this.edgeRoutes.set(this.readRoutes(key ? `${key}.routes` : ''));
    if (id && this.port) void this.load(generation);
  }

  private readMap<T>(key: string): ReadonlyMap<string, T> {
    if (!key || typeof localStorage === 'undefined') return new Map();
    try {
      const value: unknown = JSON.parse(localStorage.getItem(key) ?? '[]');
      return new Map(
        Array.isArray(value)
          ? value.filter(
              e => Array.isArray(e) && typeof e[0] === 'string' && e[1] && typeof e[1] === 'object',
            )
          : [],
      );
    } catch {
      return new Map();
    }
  }

  private readRoutes(key: string): ReadonlyMap<string, EdgeCustomRoute> {
    type Legacy = Partial<EdgeCustomRoute> & { sourceSide?: EdgeSide; targetSide?: EdgeSide };
    return new Map(
      [...this.readMap<Legacy>(key)].map(([id, route]) => [
        id,
        {
          sourceAnchor: route.sourceAnchor ?? { side: route.sourceSide ?? 'right', t: 0.5 },
          targetAnchor: route.targetAnchor ?? { side: route.targetSide ?? 'left', t: 0.5 },
          waypoints: route.waypoints ?? [],
        },
      ]),
    );
  }

  private async load(generation: number): Promise<void> {
    try {
      const result = await firstValueFrom(this.port!.loadLayout(this.roadmapId));
      if (generation !== this.generation) return;
      if (result) {
        this.etag = result.etag;
        const backupBase = this.readPending();
        // Empty server documents have opaque tags, so only an unsynced browser can migrate.
        if (
          !result.document.regions.length &&
          !result.document.edges.length &&
          this.canWrite &&
          !backupBase &&
          !this.hasSynced() &&
          this.revision === 0 &&
          (this.regionOffsets().size || this.edgeRoutes().size)
        ) {
          this.missing = true;
          await this.migrate(generation);
          return;
        }
        this.writeSynced(this.key);
        this.remote = true;
        this.base = result.document;
        this.savedGeometries = new Map(result.document.edges.map(e => [e.key, edgeGeometry(e)]));
        if (backupBase && this.canWrite && this.revision === 0) {
          // A save on leaving never reached the server: what is on screen is the newer copy.
          // Keep what it changed since `backupBase` and what others saved meanwhile, then resend.
          this.adopt(mergeLayoutDocuments(backupBase, this.document(), result.document));
          this.revision++;
          this.schedule();
        } else if (this.revision === 0) {
          const maps = layoutMaps(result.document);
          this.regionOffsets.set(maps.offsets);
          this.edgeRoutes.set(maps.routes);
          if (!backupBase) this.clearLocal();
        } else this.schedule();
      } else {
        this.missing = true;
        if (this.canWrite && (this.regionOffsets().size || this.edgeRoutes().size))
          await this.migrate(generation);
      }
    } catch {
      /* Keep local data when the endpoint is unavailable. */
    }
  }

  private document(): RoadmapLayoutDocument {
    const known = new Map(this.savedGeometries);
    for (const [key, geometry] of this.geometries) known.set(key, geometry);
    return layoutDocument(this.regionOffsets(), this.edgeRoutes(), this.identities, known);
  }

  /** The canvas reports the drawn path and end rectangles of each route it shows. */
  setGeometries(geometries: ReadonlyMap<string, EdgeGeometry>): void {
    for (const [key, geometry] of geometries) this.geometries.set(key, geometry);
  }

  private async migrate(generation: number): Promise<void> {
    const document = this.document();
    // Never delete a legacy route that cannot yet be represented by the shared contract.
    if (
      document.edges.length !== this.edgeRoutes().size ||
      document.regions.length !== this.regionOffsets().size
    )
      return;
    const revision = this.revision;
    this.migrating = true;
    try {
      const result = await firstValueFrom(
        this.port!.saveLayout(this.roadmapId, document, this.etag ?? '*'),
      );
      if (generation !== this.generation) return;
      this.writeSynced(this.key);
      this.etag = result.etag;
      this.remote = true;
      this.missing = false;
      if (revision === this.revision) this.clearLocal();
      else this.schedule();
    } catch {
      /* A failed migration must retain all local data. */
    } finally {
      this.migrating = false;
    }
  }

  setOffsets(offsets: ReadonlyMap<string, RegionOffset>): void {
    if (!this.canWrite) return;
    this.regionOffsets.set(offsets);
    this.changed();
  }
  setRoutes(routes: ReadonlyMap<string, EdgeCustomRoute>): void {
    if (!this.canWrite) return;
    this.edgeRoutes.set(routes);
    this.changed();
  }
  private changed(): void {
    this.revision++;
    if (this.remote) {
      // Browser reload can terminate the page without running Angular destruction hooks.
      // Keep the original merge base until this batch is confirmed by the server.
      this.writeLocal();
      if (!this.hasPending(this.key)) this.writePending();
      this.schedule();
    } else {
      this.writeLocal();
      if (this.missing && !this.migrating) {
        if (this.timer) clearTimeout(this.timer);
        this.timer = setTimeout(() => {
          void this.migrate(this.generation);
        }, 600);
      }
    }
  }
  private schedule(): void {
    if (!this.canWrite || !this.remote) return;
    if (this.timer) clearTimeout(this.timer);
    this.timer = setTimeout(() => {
      if (this.saving) {
        this.schedule();
        return;
      }
      const operation = this.save(this.generation);
      this.activeSave = operation;
      void operation.finally(() => {
        if (this.activeSave === operation) this.activeSave = null;
      });
    }, 600);
  }
  private async save(generation: number): Promise<void> {
    if (!this.port || !this.etag || !this.canWrite || generation !== this.generation) return;
    if (this.saving) {
      this.schedule();
      return;
    }
    this.saving = true;
    const revision = this.revision;
    const document = this.document();
    const backupKey = this.key;
    try {
      let result;
      try {
        result = await firstValueFrom(this.port.saveLayout(this.roadmapId, document, this.etag));
      } catch (error) {
        if (
          generation !== this.generation ||
          !error ||
          typeof error !== 'object' ||
          !('status' in error) ||
          error.status !== 412
        )
          throw error;
        const latest = await firstValueFrom(this.port.loadLayout(this.roadmapId));
        if (!latest || generation !== this.generation) throw error;
        // Someone else saved first: keep their changes and apply only ours on top.
        const merged = mergeLayoutDocuments(this.base, document, latest.document);
        result = await firstValueFrom(this.port.saveLayout(this.roadmapId, merged, latest.etag));
        if (generation === this.generation) {
          // Edits made while the 412 was resolved stay on top of what the server now holds.
          this.adopt(
            revision === this.revision
              ? result.document
              : mergeLayoutDocuments(document, this.document(), result.document),
          );
        }
      }
      if (generation === this.generation) {
        this.etag = result.etag;
        this.base = result.document;
      }
      this.writeSynced(backupKey);
      // Revisions restart when switching maps. Only the current editor can confirm its backup.
      if (
        generation === this.generation &&
        revision === this.revision &&
        this.hasPending(backupKey)
      )
        this.settlePending(backupKey);
    } catch {
      if (generation === this.generation) {
        this.remote = false;
        this.writeLocal();
      }
    } finally {
      this.saving = false;
      if (generation === this.generation && this.remote && revision !== this.revision)
        this.schedule();
    }
  }
  /** Takes in what another editor saved, keeping the local routes the document cannot carry. */
  private adopt(document: RoadmapLayoutDocument): void {
    const maps = layoutMaps(document);
    this.regionOffsets.set(maps.offsets);
    const routes = new Map(maps.routes);
    for (const [key, route] of this.edgeRoutes()) if (!routes.has(key)) routes.set(key, route);
    this.edgeRoutes.set(routes);
  }
  async reset(): Promise<void> {
    if (!this.canWrite) return;
    if (this.timer) clearTimeout(this.timer);
    const id = this.roadmapId,
      generation = this.generation;
    if (this.activeSave) await this.activeSave;
    if (generation !== this.generation || !this.canWrite) return;
    const etag = this.etag;
    this.regionOffsets.set(new Map());
    this.edgeRoutes.set(new Map());
    this.revision++;
    if (this.remote && etag && this.port) {
      try {
        try {
          await firstValueFrom(this.port.resetLayout(id, etag));
        } catch (error) {
          if (!error || typeof error !== 'object' || !('status' in error) || error.status !== 412)
            throw error;
          const latest = await firstValueFrom(this.port.loadLayout(id));
          if (!latest || generation !== this.generation) throw error;
          await firstValueFrom(this.port.resetLayout(id, latest.etag));
        }
        if (generation === this.generation) {
          this.writeSynced(this.key);
          this.remote = false;
          this.etag = null;
          this.base = null;
          this.missing = true;
          this.clearLocal();
        }
      } catch {
        if (generation === this.generation) {
          this.remote = false;
          this.writeLocal();
        }
      }
    } else this.clearLocal();
  }
  private hasSynced(): boolean {
    if (!this.key || typeof localStorage === 'undefined') return false;
    try {
      return localStorage.getItem(`${this.key}.synced`) !== null;
    } catch {
      return false;
    }
  }
  private writeSynced(key: string): void {
    if (!key || typeof localStorage === 'undefined') return;
    try {
      localStorage.setItem(`${key}.synced`, '1');
    } catch {
      /* Session only. */
    }
  }
  /** Marks the local copy as newer than the server's, with the document it was edited from. */
  private writePending(): void {
    if (!this.key || typeof localStorage === 'undefined') return;
    try {
      localStorage.setItem(
        `${this.key}.pending`,
        JSON.stringify(this.base ?? { regions: [], edges: [] }),
      );
    } catch {
      /* Session only. */
    }
  }
  private readPending(): RoadmapLayoutDocument | null {
    if (!this.key || typeof localStorage === 'undefined') return null;
    try {
      const raw = localStorage.getItem(`${this.key}.pending`);
      return raw ? (JSON.parse(raw) as RoadmapLayoutDocument) : null;
    } catch {
      return null;
    }
  }
  private hasPending(key: string): boolean {
    return !!key && typeof localStorage !== 'undefined' && !!localStorage.getItem(`${key}.pending`);
  }
  /** The server has what the backup held: nothing is left to recover. */
  private settlePending(key: string): void {
    try {
      for (const suffix of ['', '.edges', '.routes', '.pending'])
        localStorage.removeItem(key + suffix);
    } catch {
      /* Session only. */
    }
  }
  private writeLocal(): void {
    if (!this.key || typeof localStorage === 'undefined') return;
    try {
      localStorage.setItem(this.key, JSON.stringify([...this.regionOffsets()]));
      localStorage.setItem(`${this.key}.routes`, JSON.stringify([...this.edgeRoutes()]));
    } catch {
      /* Session only. */
    }
  }
  private clearLocal(): void {
    if (!this.key || typeof localStorage === 'undefined') return;
    try {
      localStorage.removeItem(this.key);
      localStorage.removeItem(`${this.key}.edges`);
      localStorage.removeItem(`${this.key}.routes`);
      localStorage.removeItem(`${this.key}.pending`);
    } catch {
      /* Session only. */
    }
  }
}
