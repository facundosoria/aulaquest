import {
  AfterViewInit,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  inject,
  viewChild,
} from '@angular/core';
import * as THREE from 'three';
import { AssetCacheService } from '../../engine/asset-cache.service';
import { RewardChest, REWARD_CHEST_MODEL } from '../../engine/reward-chest';

/** Decorative reward preview: does not own shared GLB geometry or textures. */
@Component({
  selector: 'app-chest-reveal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: '<canvas #canvas aria-hidden="true"></canvas>',
  styles:
    ':host { display: block; height: 11rem; } canvas { display: block; width: 100%; height: 100%; }',
})
export class ChestRevealComponent implements AfterViewInit {
  private readonly assets = inject(AssetCacheService);
  private readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('canvas');
  private readonly destroyRef = inject(DestroyRef);
  ngAfterViewInit(): void {
    void this.initialize();
  }
  private async initialize(): Promise<void> {
    let renderer: THREE.WebGLRenderer;
    try {
      renderer = new THREE.WebGLRenderer({
        canvas: this.canvas().nativeElement,
        alpha: true,
        antialias: true,
      });
    } catch {
      return;
    } // The textual reward remains usable without WebGL.
    const scene = new THREE.Scene();
    const camera = new THREE.PerspectiveCamera(35, 1, 0.01, 30);
    camera.position.set(2, 1.65, 3.1);
    camera.lookAt(0, 0.55, 0);
    const light = new THREE.DirectionalLight(0xffffff, 3);
    light.position.set(2, 4, 3);
    scene.add(light, new THREE.HemisphereLight(0xffffff, 0x555555, 3));
    let chest: RewardChest | undefined;
    const resize = new ResizeObserver(() => {
      if (this.destroyRef.destroyed) return;
      const element = this.canvas().nativeElement;
      renderer.setSize(element.clientWidth, element.clientHeight, false);
      camera.aspect = element.clientWidth / Math.max(1, element.clientHeight);
      camera.updateProjectionMatrix();
    });
    resize.observe(this.canvas().nativeElement);
    this.destroyRef.onDestroy(() => {
      resize.disconnect();
      renderer.setAnimationLoop(null);
      chest?.dispose();
      scene.clear();
      light.dispose();
      renderer.dispose();
    });
    try {
      const [model, clips] = await Promise.all([
        this.assets.load(REWARD_CHEST_MODEL),
        this.assets.loadClips(REWARD_CHEST_MODEL),
      ]);
      if (this.destroyRef.destroyed) return;
      chest = new RewardChest(model, clips);
      scene.add(model);
      chest.reveal(!!window.matchMedia?.('(prefers-reduced-motion: reduce)').matches);
      let last = performance.now();
      renderer.setAnimationLoop(now => {
        chest?.update(Math.min(0.05, Math.max(0, (now - last) / 1000)));
        last = now;
        renderer.render(scene, camera);
      });
    } catch {
      /* A failed decorative preview does not hide the earned reward. */
    }
  }
}
