import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';

import * as THREE from 'three';

import { releaseRenderer } from '../../../../core/three/release-renderer';

import { mentorAvatarConfig } from '../../domain/npc/mentor-look';
import type { AvatarModularConfig } from '../../../harbor/data-access/avatar-config';
import type { NpcCharacter } from '../../domain/npc/npc-dialogue';
import type { Biome } from '../../domain/world-gen/world-types';
import { AvatarModularService } from '../../engine/avatar-modular.service';

@Component({
  selector: 'app-npc-portrait',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './npc-portrait.component.html',
  styleUrl: './npc-portrait.component.css',
})
export class NpcPortraitComponent {
  readonly character = input<NpcCharacter | null>(null);
  readonly avatarConfig = input<AvatarModularConfig | null>(null);
  readonly fallbackEmoji = input('🧙');
  readonly biome = input<Biome | null>(null);

  private readonly canvas = viewChild<ElementRef<HTMLCanvasElement>>('canvas');
  private readonly avatars = inject(AvatarModularService, { optional: true });

  private renderer: THREE.WebGLRenderer | null = null;
  private readonly scene = new THREE.Scene();
  private readonly camera = new THREE.PerspectiveCamera(28, 1, 0.05, 50);
  private guide: THREE.Group | null = null;
  private destroyed = false;
  private renderToken = 0;
  private themeObserver: MutationObserver | null = null;

  /** Falls back to emoji if WebGL fails to initialize or render. */
  protected readonly webgl = signal(true);

  protected readonly isLibrarian = computed(() => this.character()?.kind === 'adventurer');

  constructor() {
    afterNextRender(() => {
      // `character` does not change while this component is alive: the dialogue recreates the
      // portrait with @if (dialogue()), so a portrait only ever talks to the character it opened with.
      if (this.isLibrarian()) {
        this.initThree();
      }
    });

    // Reactive update if avatarConfig or biome changes while portrait is alive
    effect(() => {
      const biome = this.biome();
      void this.avatarConfig();
      if (this.renderer && !this.destroyed && this.isLibrarian()) {
        void this.renderHead(biome);
      }
    });

    inject(DestroyRef).onDestroy(() => this.cleanupThree());
  }

  private initThree(): void {
    const canvasEl = this.canvas()?.nativeElement;
    if (!canvasEl || !this.avatars) return;

    try {
      this.renderer = new THREE.WebGLRenderer({
        canvas: canvasEl,
        antialias: true,
        alpha: false,
      });
    } catch {
      this.webgl.set(false);
      return;
    }

    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    this.renderer.setSize(80, 80, false);

    /* ui-review: 3D scene colors (WebGL clear color and lights), not UI theme tokens */
    this.refreshSceneBackground();

    if (typeof MutationObserver !== 'undefined' && typeof document !== 'undefined') {
      this.themeObserver = new MutationObserver(() => this.refreshSceneBackground());
      this.themeObserver.observe(document.documentElement, {
        attributes: true,
        attributeFilter: ['class', 'style', 'data-theme'],
      });
    }

    const hemi = new THREE.HemisphereLight(0xffedd5, 0x334155, 1.6);
    this.scene.add(hemi);
    const sun = new THREE.DirectionalLight(0xffffff, 2.2);
    sun.position.set(-1.5, 3, 2.5);
    this.scene.add(sun);

    void this.renderHead(this.biome());
  }

  private async renderHead(biome: Biome | null): Promise<void> {
    const token = ++this.renderToken;
    if (!this.avatars || this.destroyed || !this.renderer) return;

    let group: THREE.Group;
    try {
      const cfg = this.avatarConfig() ?? mentorAvatarConfig(biome ?? undefined);
      group = (await this.avatars.buildAvatar(cfg)).group;
    } catch {
      this.webgl.set(false);
      return;
    }

    if (this.destroyed || token !== this.renderToken) return;
    if (this.guide) {
      this.disposeGuide(this.guide);
      this.scene.remove(this.guide);
      this.guide = null;
    }

    // Turn slightly towards camera
    group.rotation.y = 0.22;
    this.guide = group;
    this.scene.add(group);

    // Frame the head / wizard hat
    const box = new THREE.Box3().setFromObject(group);
    const size = box.getSize(new THREE.Vector3());
    const center = box.getCenter(new THREE.Vector3());

    // Focus on head (upper 35% of avatar model)
    const headTargetY = box.max.y - size.y * 0.32;
    const distance = (size.y * 0.28) / Math.tan(THREE.MathUtils.degToRad(this.camera.fov / 2));

    this.camera.position.set(center.x, headTargetY, center.z + distance);
    this.camera.lookAt(center.x, headTargetY, center.z);

    this.refreshSceneBackground();
    this.renderer.render(this.scene, this.camera);
  }

  private refreshSceneBackground(): void {
    if (!this.renderer) return;
    const canvasEl = this.canvas()?.nativeElement;
    const bgColor = canvasEl
      ? getComputedStyle(canvasEl).getPropertyValue('--bg-surface-alt').trim()
      : '';
    this.scene.background = new THREE.Color(bgColor || 0x1e222d);
  }

  private disposeGuide(group: THREE.Group): void {
    // The avatar shares geometries/materials with AvatarModularService caches; do not dispose them.
    group.clear();
  }

  private cleanupThree(): void {
    this.destroyed = true;
    this.themeObserver?.disconnect();
    this.themeObserver = null;
    if (this.guide) {
      this.disposeGuide(this.guide);
      this.scene.remove(this.guide);
      this.guide = null;
    }
    if (this.renderer) {
      releaseRenderer(this.renderer);
      this.renderer = null;
    }
  }
}
