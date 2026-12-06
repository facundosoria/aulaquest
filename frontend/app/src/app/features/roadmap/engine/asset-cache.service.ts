import { Injectable } from '@angular/core';
import * as THREE from 'three';
import { GLTFLoader, type GLTF } from 'three/examples/jsm/loaders/GLTFLoader.js';
import * as SkeletonUtils from 'three/examples/jsm/utils/SkeletonUtils.js';
import { batchDesertBuilding } from './desert-buildings';
import { stripSnowBuildingScenery } from './snow-buildings';
import { stripLavaBuildingScenery } from './lava-buildings';
import { AssetLoadCancelledError, isAssetLoadCancelled } from './asset-load-cancelled';

// A page provides one cache alongside its World3dService; never share GPU ownership across worlds.
@Injectable()
export class AssetCacheService {
  private generation = 0;
  private ownsThreeCache = false;
  private readonly loader = new GLTFLoader();
  private readonly gltfCache = new Map<string, GLTF>();
  private readonly inFlightGltfs = new Map<string, Promise<GLTF>>();
  private readonly buildingCache = new Map<string, THREE.Group>();
  private readonly clipCache = new Map<string, THREE.AnimationClip[]>();

  private assertCurrent(generation: number): void {
    if (generation !== this.generation) throw new AssetLoadCancelledError();
  }

  private normalizeUrl(url: string): string {
    if (url.startsWith('http://') || url.startsWith('https://') || url.startsWith('/')) {
      return url;
    }
    return '/' + url;
  }

  private loadGltf(url: string): Promise<GLTF> {
    const generation = this.generation;
    if (!THREE.Cache.enabled) {
      // Separate GLTFs often reference the same .bin or texture URL. Share those dependencies too.
      THREE.Cache.enabled = true;
      this.ownsThreeCache = true;
    }

    const hit = this.gltfCache.get(url);
    if (hit) return Promise.resolve(hit);
    let pending = this.inFlightGltfs.get(url);
    if (!pending) {
      pending = this.loader
        .loadAsync(url)
        .then(gltf => {
          if (this.inFlightGltfs.get(url) === pending) this.inFlightGltfs.delete(url);
          if (generation !== this.generation) {
            this.releaseGroups([gltf.scene]);
            this.assertCurrent(generation);
          }
          this.gltfCache.set(url, gltf);
          return gltf;
        })
        .catch(error => {
          if (this.inFlightGltfs.get(url) === pending) this.inFlightGltfs.delete(url);
          // Preserve network/parse failures even when their requesting world has since closed.
          throw error;
        });
      this.inFlightGltfs.set(url, pending);
    }
    return pending;
  }

  /**
   * Starts downloading and parsing every model of `urls` at once, without waiting for them. The
   * later `load` calls join the request already in flight, so a build that awaits its models one
   * by one no longer downloads them one by one. Failures and cancellations are left to those
   * calls: a model that failed here is simply asked for again by whoever needs it.
   */
  preload(urls: Iterable<string>): void {
    for (const url of urls) {
      this.loadGltf(this.normalizeUrl(url)).catch(() => undefined);
    }
  }

  async load(url: string): Promise<THREE.Group> {
    const normUrl = this.normalizeUrl(url);
    const generation = this.generation;
    const gltf = await this.loadGltf(normUrl);
    this.assertCurrent(generation);
    return SkeletonUtils.clone(gltf.scene) as THREE.Group;
  }

  async loadClips(url: string): Promise<THREE.AnimationClip[]> {
    const normUrl = this.normalizeUrl(url);
    const generation = this.generation;
    const hit = this.clipCache.get(normUrl);
    if (hit) {
      await Promise.resolve();
      this.assertCurrent(generation);
      return hit;
    }
    try {
      const gltf = await this.loadGltf(normUrl);
      this.assertCurrent(generation);
      this.clipCache.set(normUrl, gltf.animations);
      return gltf.animations;
    } catch (error) {
      if (isAssetLoadCancelled(error) || generation !== this.generation) throw error;
      return [];
    }
  }

  async loadDesertBuilding(url: string): Promise<THREE.Group> {
    return this.loadStaticBuilding(url);
  }

  /** Thematic building GLBs share safe static batching and world-scoped ownership. */
  async loadStaticBuilding(url: string): Promise<THREE.Group> {
    const normUrl = this.normalizeUrl(url);
    const generation = this.generation;
    const cached = this.buildingCache.get(normUrl);
    if (cached) {
      await Promise.resolve();
      this.assertCurrent(generation);
      return cached.clone(true);
    }
    const gltf = await this.loadGltf(normUrl);
    this.assertCurrent(generation);
    // Recheck after awaiting: concurrent annexes must share one set of merged buffers.
    let model = this.buildingCache.get(normUrl);
    if (!model) {
      model = gltf.scene.clone(true);
      stripSnowBuildingScenery(model, normUrl);
      stripLavaBuildingScenery(model, normUrl);
      batchDesertBuilding(model);
      this.buildingCache.set(normUrl, model);
    }
    return model.clone(true);
  }

  private releaseGroups(groups: Iterable<THREE.Group>): void {
    const geometries = new Set<THREE.BufferGeometry>();
    const materials = new Set<THREE.Material>();
    for (const group of groups) {
      group.traverse(obj => {
        if ((obj as THREE.Mesh).isMesh) {
          const mesh = obj as THREE.Mesh;
          geometries.add(mesh.geometry);
          if (Array.isArray(mesh.material)) {
            mesh.material.forEach(m => materials.add(m));
          } else {
            materials.add(mesh.material);
          }
        }
      });
    }
    geometries.forEach(geometry => geometry.dispose());
    materials.forEach(material => material.dispose());
  }

  /** Ends a world's asset lifetime: all returned clones must be detached before this call. */
  dispose(): void {
    this.generation++;
    this.releaseGroups([
      ...this.buildingCache.values(),
      ...[...this.gltfCache.values()].map(gltf => gltf.scene),
    ]);
    this.buildingCache.clear();
    this.gltfCache.clear();
    this.clipCache.clear();
    this.inFlightGltfs.clear();
    if (this.ownsThreeCache) {
      THREE.Cache.clear();
      THREE.Cache.enabled = false;
      this.ownsThreeCache = false;
    }
  }
}
