import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import * as THREE from 'three';
import { TPipe } from '../../../../core/i18n';
import { releaseRenderer } from '../../../../core/three/release-renderer';
import {
  AvatarModularService,
  type PetPreviewBuild,
} from '../../../harbor/data-access/avatar-modular.service';

/** The equipped pet alone; no character rig, clothing or unrelated pet is loaded. */
@Component({
  selector: 'app-menu-pet-preview',
  imports: [TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (loaded() && !hasPet()) {
      <p>{{ 'worldMenu.noPet' | t }}</p>
    } @else {
      <canvas #canvas role="img" [attr.aria-label]="'worldMenu.petPreview' | t"></canvas>
      @if (!webgl()) {
        <p>{{ 'mentorEditor.noPreview' | t }}</p>
      }
    }
  `,
  styleUrl: './menu-pet-preview.component.css',
})
export class MenuPetPreviewComponent {
  private readonly avatars = inject(AvatarModularService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly canvas = viewChild<ElementRef<HTMLCanvasElement>>('canvas');
  protected readonly config = signal(this.avatars.read());
  protected readonly loaded = signal(false);
  protected readonly webgl = signal(true);
  protected readonly hasPet = (): boolean => !!this.config()?.pet && this.config()?.pet !== 'none';
  private renderer: THREE.WebGLRenderer | null = null;
  private readonly scene = new THREE.Scene();
  private readonly camera = new THREE.PerspectiveCamera(35, 1, 0.01, 100);
  private preview: PetPreviewBuild | null = null;
  private frame = 0;
  private fitted = false;
  private lastTime = 0;
  private observer: ResizeObserver | null = null;

  constructor() {
    // Read the shared saved appearance again on every visit, including after editing it in Profile.
    void this.avatars
      .load()
      .catch(() => undefined)
      .then(() => {
        if (this.destroyRef.destroyed) return;
        this.config.set(this.avatars.read());
        this.loaded.set(true);
      });
    afterNextRender(() => this.start());
    effect(() => {
      const config = this.config();
      if (!this.loaded() || !this.renderer || !config || !this.hasPet()) return;
      if (this.preview) this.scene.remove(this.preview.group);
      this.preview?.detach();
      this.preview = this.avatars.buildPetPreview(config);
      this.preview.tick(0, 0);
      this.scene.add(this.preview.group);
      this.fitted = false;
    });
    this.destroyRef.onDestroy(() => {
      cancelAnimationFrame(this.frame);
      this.observer?.disconnect();
      this.preview?.detach();
      this.scene.clear();
      releaseRenderer(this.renderer);
      this.renderer = null;
    });
  }

  private start(): void {
    const canvas = this.canvas()?.nativeElement;
    if (!canvas) return;
    try {
      this.renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true });
    } catch {
      this.webgl.set(false);
      return;
    }
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    // ui-review: WebGL lighting and transparent clear color, not UI theme colors.
    this.renderer.setClearColor(0x000000, 0);
    this.scene.add(new THREE.HemisphereLight(0xffffff, 0x334155, 2));
    const light = new THREE.DirectionalLight(0xffffff, 2);
    light.position.set(2, 4, 3);
    this.scene.add(light);
    const resize = (): void => {
      const bounds = canvas.getBoundingClientRect();
      this.renderer?.setSize(bounds.width || 96, bounds.height || 96, false);
      this.camera.aspect = (bounds.width || 96) / (bounds.height || 96);
      this.camera.updateProjectionMatrix();
      this.fitted = false;
    };
    resize();
    if (typeof ResizeObserver !== 'undefined') {
      this.observer = new ResizeObserver(resize);
      this.observer.observe(canvas);
    }
    // Trigger the effect after renderer initialization even when the avatar was already cached.
    const config = this.avatars.read();
    this.config.set(config ? { ...config } : null);
    const still = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false;
    const loop = (milliseconds: number): void => {
      if (this.destroyRef.destroyed || !this.renderer || (this.loaded() && !this.hasPet())) return;
      const time = milliseconds / 1000;
      const delta = Math.min(time - (this.lastTime || time), 0.1);
      this.lastTime = time;
      if (!still) this.preview?.tick(time, delta);
      if (!this.fitted && this.preview) {
        const box = new THREE.Box3().setFromObject(this.preview.group);
        // GLB pets arrive asynchronously; frame only once the actual mesh is present.
        if (!box.isEmpty()) {
          const size = box.getSize(new THREE.Vector3());
          const center = box.getCenter(new THREE.Vector3());
          const span = Math.max(size.y, size.x / this.camera.aspect, size.z);
          const distance =
            (span / (2 * Math.tan(THREE.MathUtils.degToRad(this.camera.fov / 2)))) * 1.4;
          this.camera.position.set(center.x, center.y + span * 0.1, center.z + distance);
          this.camera.lookAt(center);
          this.fitted = true;
        }
      }
      this.renderer.render(this.scene, this.camera);
      this.frame = requestAnimationFrame(loop);
    };
    this.frame = requestAnimationFrame(loop);
  }
}
