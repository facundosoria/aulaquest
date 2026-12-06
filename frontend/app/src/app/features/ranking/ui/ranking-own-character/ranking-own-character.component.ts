import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  inject,
  Injector,
  input,
  NgZone,
  signal,
  viewChild,
} from '@angular/core';

import * as THREE from 'three';

import { releaseRenderer } from '../../../../core/three/release-renderer';
import { AvatarAnimationsService } from '../../../harbor/data-access/avatar-animations.service';

// Avatar assembly stays owned by the harbor editor; reuse its cache and backend contract here.
import {
  AvatarModularService,
  type AvatarBuild,
} from '../../../harbor/data-access/avatar-modular.service';

/** Width of the canvas against its height: the whole body and the pet beside it. */
const ASPECT = 1.35;
const PODIUM_SCALE = 0.8;

/**
 * The student's own 3D character, with its pet, as "My character" draws it, standing on its step
 * of the podium. Only the own one: the backend serves no other student's character. The projected
 * content (the photo or the initials) shows while it loads, without WebGL or without a character.
 * Decorative: the step already says who holds it.
 */
@Component({
  selector: 'app-ranking-own-character',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <canvas
      #canvas
      class="character"
      [class.ready]="ready()"
      [style.height.px]="height()"
      aria-hidden="true"
    ></canvas>
    @if (!ready()) {
      <ng-content />
    }
  `,
  styleUrl: './ranking-own-character.component.css',
})
export class RankingOwnCharacterComponent {
  /** Height of the character in CSS pixels. */
  readonly height = input(120);

  /** True once the character is drawn; until then the projected fallback shows. */
  protected readonly ready = signal(false);

  private readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('canvas');
  private readonly injector = inject(Injector);
  private readonly zone = inject(NgZone);

  private renderer: THREE.WebGLRenderer | null = null;
  private readonly scene = new THREE.Scene();
  private readonly camera = new THREE.OrthographicCamera(-ASPECT, ASPECT, 1, -1, 0.05, 50);
  private build: AvatarBuild | null = null;
  private mixer: THREE.AnimationMixer | null = null;
  private resizeObserver: ResizeObserver | null = null;
  private viewAspect = ASPECT;
  private frame = 0;
  private destroyed = false;

  constructor() {
    afterNextRender(() => void this.draw());
    inject(DestroyRef).onDestroy(() => this.cleanup());
  }

  private async draw(): Promise<void> {
    const canvas = this.canvas().nativeElement;
    // No WebGL (an old device, or the test DOM): the fallback stays, and the avatar service, which
    // needs the backend, is never asked.
    if (typeof WebGL2RenderingContext === 'undefined') return;
    try {
      this.renderer = this.createRenderer(canvas);
    } catch {
      return;
    }
    const height = this.height();
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    const width = canvas.clientWidth || Math.round(height * ASPECT);
    this.viewAspect = width / height;
    this.renderer.setSize(width, height, false);

    /* ui-review: 3D scene lights (WebGL), not UI theme tokens */
    this.scene.add(new THREE.HemisphereLight(0xffedd5, 0x334155, 1.6));
    const sun = new THREE.DirectionalLight(0xffffff, 2.2);
    sun.position.set(-1.5, 3, 2.5);
    this.scene.add(sun);

    const avatars = this.injector.get(AvatarModularService);
    try {
      await avatars.load();
      const config = avatars.read();
      if (!config || this.destroyed) return;
      // In the ranking the character stands alone: nothing in the hands.
      const build = await avatars.buildAvatar({
        ...config,
        rightHandItem: 'none',
        leftHandItem: 'none',
      });
      if (this.destroyed) {
        build.detach();
        return;
      }
      this.build = build;
    } catch {
      return;
    }
    if (this.destroyed || !this.renderer) return;

    const { group, groundPet } = this.build;
    // As in the harbor, animate the body: the assembler alone leaves the rig in T-pose.
    try {
      const animations = await this.injector.get(AvatarAnimationsService).loadClips();
      if (this.destroyed) return;
      const idle = THREE.AnimationClip.findByName(animations, 'Idle_A') ?? animations[0];
      if (idle) {
        this.mixer = new THREE.AnimationMixer(this.build.body);
        this.mixer.clipAction(idle).play();
        // Evaluate the relaxed pose even when reduced motion disables the frame loop.
        this.mixer.update(0);
      }
    } catch {
      // Animation loading is optional; keep the assembled avatar available offline.
    }
    if (this.destroyed || !this.renderer) return;
    // Update bone transforms before computing the bounds of the posed model.
    group.updateMatrixWorld(true);
    group.rotation.y = 0;
    this.scene.add(group);
    if (groundPet) this.scene.add(groundPet);
    // Pets have not entered their orbit/floor position until their first tick.
    this.build.tick(0, 0);
    const objects = groundPet ? [group, groundPet] : [group];
    this.frameBody(objects);
    this.renderer.render(this.scene, this.camera);
    this.ready.set(true);
    if (typeof ResizeObserver !== 'undefined') {
      this.resizeObserver = new ResizeObserver(([entry]) => {
        if (!this.renderer || this.destroyed || !entry) return;
        const { width, height } = entry.contentRect;
        if (!width || !height) return;
        this.viewAspect = width / height;
        this.renderer.setSize(width, height, false);
        this.frameBody(objects);
        this.renderer.render(this.scene, this.camera);
      });
      this.resizeObserver.observe(canvas);
    }

    if (matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    // Body, pet and cosmetic animations run outside Angular.
    this.zone.runOutsideAngular(() => {
      let last = performance.now();
      const loop = (now: number): void => {
        if (!this.renderer || !this.build) return;
        const dt = Math.min(0.1, (now - last) / 1000);
        last = now;
        this.mixer?.update(dt);
        this.build.tick(now / 1000, dt);
        this.renderer.render(this.scene, this.camera);
        this.frame = requestAnimationFrame(loop);
      };
      this.frame = requestAnimationFrame(loop);
    });
  }

  /** Creates the WebGL renderer; a test seam that keeps the real renderer in production. */
  private createRenderer(canvas: HTMLCanvasElement): THREE.WebGLRenderer {
    return new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true });
  }

  /** Points the camera at the whole body (and the pet), feet at the bottom of the canvas. */
  private frameBody(objects: THREE.Object3D[]): void {
    const box = new THREE.Box3();
    for (const object of objects) box.union(this.visibleBounds(object));
    if (box.isEmpty()) return;
    const bodyBox = this.build ? this.visibleBounds(this.build.body) : box.clone();
    const bodyHeight = bodyBox.max.y - bodyBox.min.y;
    for (const object of objects) {
      const origin = object.getWorldPosition(new THREE.Vector3());
      object.traverseVisible(child => {
        if (!child.name.startsWith('pet_')) return;
        const petBox = this.visibleBounds(child);
        if (petBox.isEmpty()) return;
        const position = child.getWorldPosition(new THREE.Vector3());
        // Flight banks/tilts, but never inverts. A sphere around the root wrongly reserves the
        // entire downward tractor beam above the saucer too, making the character miniature.
        const horizontalRadius = Math.hypot(
          Math.max(Math.abs(petBox.min.x - position.x), Math.abs(petBox.max.x - position.x)),
          Math.max(Math.abs(petBox.min.z - position.z), Math.abs(petBox.max.z - position.z)),
        );
        const verticalReach = Math.max(
          Math.abs(petBox.min.y - position.y),
          Math.abs(petBox.max.y - position.y),
        );
        const bankSin = Math.sin(0.65);
        const orbitRadius = Math.hypot(position.x - origin.x, position.z - origin.z) * 1.25;
        const extent = orbitRadius + horizontalRadius + verticalReach * bankSin;
        box.min.x = Math.min(box.min.x, origin.x - extent);
        box.max.x = Math.max(box.max.x, origin.x + extent);
        box.min.z = Math.min(box.min.z, origin.z - extent);
        box.max.z = Math.max(box.max.z, origin.z + extent);
        box.max.y = Math.max(
          box.max.y,
          petBox.max.y + horizontalRadius * bankSin + bodyHeight * 0.1,
        );
      });
    }
    // The body defines the floor, rather than the pet's initial beam or orbit position.
    box.min.y = bodyBox.min.y;
    const size = box.getSize(new THREE.Vector3());
    const center = box.getCenter(new THREE.Vector3());
    const viewHeight = (Math.max(size.y, size.x / this.viewAspect) * 1.04) / PODIUM_SCALE;
    this.camera.left = (-viewHeight * this.viewAspect) / 2;
    this.camera.right = (viewHeight * this.viewAspect) / 2;
    this.camera.bottom = -size.y / 2;
    this.camera.top = viewHeight - size.y / 2;
    const distance = size.z + 2;
    this.camera.far = distance + size.z + 10;
    this.camera.position.set(center.x, center.y, center.z + distance);
    this.camera.lookAt(center);
    this.camera.updateProjectionMatrix();
    this.camera.updateMatrixWorld(true);
  }

  private visibleBounds(object: THREE.Object3D): THREE.Box3 {
    const box = new THREE.Box3();
    object.updateMatrixWorld(true);
    // Box3.setFromObject also counts hidden modular alternatives and stale bind-pose bounds.
    // Frame only rendered meshes, updating the skin after evaluating Idle_A.
    object.traverseVisible(child => {
      if (!(child instanceof THREE.Mesh)) return;
      const mesh = child as THREE.Mesh<THREE.BufferGeometry, THREE.Material | THREE.Material[]>;
      const materials = Array.isArray(mesh.material) ? mesh.material : [mesh.material];
      if (materials.every(material => !material.visible)) return;
      let bounds: THREE.Box3 | null;
      if (child instanceof THREE.SkinnedMesh) {
        child.skeleton.update();
        child.computeBoundingBox();
        bounds = child.boundingBox;
      } else {
        if (!mesh.geometry.boundingBox) mesh.geometry.computeBoundingBox();
        bounds = mesh.geometry.boundingBox;
      }
      if (bounds) box.union(bounds.clone().applyMatrix4(child.matrixWorld));
    });
    return box;
  }

  private cleanup(): void {
    this.destroyed = true;
    cancelAnimationFrame(this.frame);
    this.resizeObserver?.disconnect();
    this.resizeObserver = null;
    if (this.mixer) {
      this.mixer.stopAllAction();
      this.mixer.uncacheRoot(this.mixer.getRoot());
      this.mixer = null;
    }
    // The parts are shared with the avatar service caches: release them, never dispose them.
    this.build?.detach();
    this.build = null;
    this.scene.clear();
    if (this.renderer) {
      releaseRenderer(this.renderer);
      this.renderer = null;
    }
  }
}
