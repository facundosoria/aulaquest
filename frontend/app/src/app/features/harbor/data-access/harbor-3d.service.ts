import { inject, Injectable, NgZone, signal } from '@angular/core';
import * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';

import { releaseRenderer } from '../../../core/three/release-renderer';

import { AvatarAnimationsService } from './avatar-animations.service';
import { AvatarModularService, type AvatarBuild } from './avatar-modular.service';
import { sanitizeModularConfig, type AvatarModularConfig } from './avatar-config';
import { loadAvatarDance } from './avatar-dance-loader';
import { AvatarDancePlayback } from './avatar-dance-playback';
import type { AvatarDanceId } from './avatar-dances';
import { createCloudSky, type CloudSkyInstance } from './cloud-sky';
import { createRopeTubeMesh, createRopeCollarMesh } from './rope-material';
import { LoggerService } from '../../../core/logger/logger.service';
import {
  atmosphereBlendAt,
  type AtmosphereBlend,
  type AtmosphereMode as TimeAtmosphereMode,
} from '../../../core/time-of-day/atmosphere-cycle';

interface Seagull {
  group: THREE.Group;
  wingL: THREE.Group;
  wingR: THREE.Group;
  cx: number;
  cz: number;
  r: number;
  alt: number;
  speed: number;
  angle: number;
  phase: number;
}

export interface Harbor3dCallbacks {
  onPlayerClick?: () => void;
}

export type AtmosphereMode = TimeAtmosphereMode;

const blendValue = (from: number, to: number, progress: number): number =>
  from + (to - from) * progress;

const blendHexColor = (from: number, to: number, progress: number): number => {
  const red = Math.round(blendValue((from >> 16) & 255, (to >> 16) & 255, progress));
  const green = Math.round(blendValue((from >> 8) & 255, (to >> 8) & 255, progress));
  const blue = Math.round(blendValue(from & 255, to & 255, progress));
  return (red << 16) | (green << 8) | blue;
};

/** Avatar editor section receiving camera focus: head, body, back, hands, pet, or full view. */
export type HudCategory = 'head' | 'body' | 'back' | 'hands' | 'pet' | 'dances' | 'general';

/* ui-review: 3D scene atmosphere, lighting, and material colors (domain 3D data, not UI theme tokens) */
const ATMOSPHERE_3D = {
  day: {
    fogColor: 0xbae6fd,
    fogDensity: 0.008,
    hemiSky: 0xffedd5,
    hemiGround: 0x0284c7,
    hemiIntensity: 1.15,
    sunColor: 0xffedd5,
    sunIntensity: 2.35,
    sunPos: [-10, 16, 14] as [number, number, number],
    fillColor: 0x7dd3fc,
    fillIntensity: 0.75,
    baseLantern: 3.8,
    basePierLantern2: 3.0,
    glassEmissiveColor: 0xf59e0b,
    glassEmissiveIntensity: 2.2,
    playerLightColor: 0xffedd5,
    playerLightIntensity: 0.65,
    waterColor: 0x0ea5e9,
    waterRoughness: 0.12,
    waterMetalness: 0.18,
  },
  sunset: {
    fogColor: 0xea580c,
    fogDensity: 0.009,
    hemiSky: 0xfb923c,
    hemiGround: 0x312e81,
    hemiIntensity: 1.25,
    sunColor: 0xf97316,
    sunIntensity: 2.7,
    sunPos: [-14, 7.5, 16] as [number, number, number],
    fillColor: 0xa855f7,
    fillIntensity: 0.75,
    baseLantern: 5.4,
    basePierLantern2: 4.2,
    glassEmissiveColor: 0xf97316,
    glassEmissiveIntensity: 3.8,
    playerLightColor: 0xfed7aa,
    playerLightIntensity: 0.85,
    waterColor: 0x0284c7,
    waterRoughness: 0.14,
    waterMetalness: 0.25,
  },
  night: {
    fogColor: 0x0c1b33,
    fogDensity: 0.01,
    hemiSky: 0x1e293b,
    hemiGround: 0x020617,
    hemiIntensity: 0.45,
    sunColor: 0x93c5fd,
    sunIntensity: 0.95,
    sunPos: [-10, 16, 14] as [number, number, number],
    fillColor: 0x1e3a8a,
    fillIntensity: 0.35,
    baseLantern: 8.0,
    basePierLantern2: 6.5,
    glassEmissiveColor: 0xfbbf24,
    glassEmissiveIntensity: 7.0,
    playerLightColor: 0x93c5fd,
    playerLightIntensity: 0.4,
    waterColor: 0x06182a,
    waterRoughness: 0.08,
    waterMetalness: 0.35,
  },
};

@Injectable({
  providedIn: 'root',
})
export class Harbor3dService {
  readonly danceState = signal<'idle' | 'loading' | 'playing' | 'error'>('idle');
  readonly danceReducedMotion = signal(false);
  private playerDance: AvatarDancePlayback | null = null;
  private danceRequest = 0;
  private canvas!: HTMLCanvasElement;
  private renderer!: THREE.WebGLRenderer;
  private scene!: THREE.Scene;
  private camera!: THREE.PerspectiveCamera;
  private animId = 0;
  private running = false;
  private callbacks?: Harbor3dCallbacks;

  private cloudSky: CloudSkyInstance | null = null;
  private currentAtmosphere: AtmosphereMode = 'day';
  private reducedMotion = false;
  private readonly atmosphereClock = new Date();
  private readonly atmosphereBlend: AtmosphereBlend = {
    from: 'day',
    to: 'day',
    progress: 0,
  };

  private raycaster = new THREE.Raycaster();
  private mouseVector = new THREE.Vector2();
  private isHoveringPlayer = false;
  private playerCollider: THREE.Mesh | null = null;
  private isEditMode = false;

  private gltfLoader = new GLTFLoader();
  private clock = new THREE.Clock();
  private liveAvatarBuildId = 0;

  // Main groups
  private worldGroup!: THREE.Group;
  private pierGroup!: THREE.Group;
  private boatGroup!: THREE.Group;
  private playerGroup!: THREE.Group;
  private wildlifeGroup!: THREE.Group;

  // Dynamic lights
  private hemiLight!: THREE.HemisphereLight;
  private sunLight!: THREE.DirectionalLight;
  private fillLight!: THREE.DirectionalLight;
  private lanternLight!: THREE.PointLight;
  private pierLantern2Light!: THREE.PointLight;
  private playerLight!: THREE.DirectionalLight;
  private baseLanternIntensity = 3.8;
  private basePierLantern2Intensity = 3.0;
  private lanternGlassMat1: THREE.MeshStandardMaterial | null = null;
  private lanternGlassMat2: THREE.MeshStandardMaterial | null = null;

  // Boat and buoyancy
  private boatBasePos = new THREE.Vector3(1.85, 0.12, 0.4);
  private boatHeading = 0.05;

  // Dynamic mooring ropes
  private mooringRopes: {
    line: THREE.Line;
    startDock: THREE.Vector3;
    endShipOffset: THREE.Vector3;
  }[] = [];

  // Character and rotation
  private readonly AVATAR_TARGET_HEIGHT = 1.6;
  private readonly CANONICAL_BASE_HEIGHT = 0.5824;
  private readonly FALLBACK_MODEL_HEIGHT = 1.82;
  private playerMesh: THREE.Object3D | null = null;
  private playerMixer: THREE.AnimationMixer | null = null;
  private customAvatarBuild: AvatarBuild | null = null;
  private currentAvatarConfig: AvatarModularConfig | null = null;
  private groundPet: THREE.Group | null = null;
  private basePlayerRotY = 0;

  // Ocean and waves
  private waterMesh!: THREE.Mesh;
  private waterGeo!: THREE.PlaneGeometry;
  private baseWaterPositions: Float32Array | null = null;

  // Sea life
  private seagulls: Seagull[] = [];
  private dolphinMesh: THREE.Object3D | null = null;
  private dolphinMixer: THREE.AnimationMixer | null = null;
  private whaleMesh: THREE.Object3D | null = null;
  private whaleMixer: THREE.AnimationMixer | null = null;
  private splashes: { mesh: THREE.Mesh; startTime: number; duration: number }[] = [];

  // Smooth camera framing and transitions (view showing full dock extending to screen edge and closer character)
  private readonly DEFAULT_CAM_FOV = 50;
  private readonly camDefaultPos = new THREE.Vector3(-2.9, 3.0, 7.6);
  private readonly camDefaultLook = new THREE.Vector3(-0.9, 1.3, 1.4);
  private targetCamPos = this.camDefaultPos.clone();
  private targetCamLook = this.camDefaultLook.clone();
  private curCamLook = this.camDefaultLook.clone();
  private targetCamFov = this.DEFAULT_CAM_FOV;
  private sidebarWidth = 0;

  // Listeners and teardown
  private disposers: (() => void)[] = [];

  private readonly ngZone = inject(NgZone);
  private readonly avatarModular = inject(AvatarModularService);
  private readonly avatarAnimations = inject(AvatarAnimationsService);
  private readonly logger = inject(LoggerService);

  async init(
    canvas: HTMLCanvasElement,
    callbacks?: Harbor3dCallbacks,
    skyCanvas?: HTMLCanvasElement,
  ): Promise<void> {
    this.canvas = canvas;
    this.callbacks = callbacks;
    this.running = true;
    this.clock.start();
    try {
      this.reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
      this.danceReducedMotion.set(this.reducedMotion);
    } catch {
      this.reducedMotion = false;
    }

    // 1. Transparent WebGL renderer setup (shows the procedural CloudSky behind)
    this.renderer = new THREE.WebGLRenderer({
      canvas: this.canvas,
      antialias: true,
      alpha: true,
      powerPreference: 'high-performance',
    });
    this.renderer.setSize(
      Math.max(1, this.canvas.clientWidth),
      Math.max(1, this.canvas.clientHeight),
      false,
    );
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    this.renderer.shadowMap.enabled = true;
    this.renderer.shadowMap.type = THREE.PCFSoftShadowMap;
    this.renderer.outputColorSpace = THREE.SRGBColorSpace;
    this.renderer.toneMapping = THREE.ACESFilmicToneMapping;
    this.renderer.toneMappingExposure = 1.18;
    this.renderer.setClearColor(0x000000, 0);

    // Scene and fog
    this.scene = new THREE.Scene();
    this.scene.background = null;
    this.scene.fog = new THREE.FogExp2(0xbae6fd, 0.008);

    // Boot Originkit CloudSky on the sky canvas when provided
    const targetSkyCanvas =
      skyCanvas ??
      this.canvas.parentElement?.querySelector<HTMLCanvasElement>('#harbor-sky-canvas') ??
      this.canvas.parentElement?.querySelector<HTMLCanvasElement>('.harbor-sky-canvas');

    if (targetSkyCanvas) {
      try {
        this.cloudSky = createCloudSky(targetSkyCanvas, {
          background: '#38bdf8',
          baseColor: '#bae6fd',
          accentColor: '#ffffff',
          density: 85,
          speed: 46,
          size: 90,
          altitude: 0.55,
          sun: { x: 75, y: 88, glow: 'rgba(254, 240, 138, 0.95)' },
        });
      } catch (e) {
        this.logger.warn('[Harbor3D] CloudSky fallback', e);
      }
    }

    // 4. Camera
    const aspect = this.canvas.clientWidth / Math.max(1, this.canvas.clientHeight);
    this.camera = new THREE.PerspectiveCamera(this.DEFAULT_CAM_FOV, aspect, 0.1, 250);
    this.camera.position.copy(this.camDefaultPos);
    this.camera.lookAt(this.camDefaultLook);
    this.updateCameraProjection();

    // Scene groups
    this.worldGroup = new THREE.Group();
    this.pierGroup = new THREE.Group();
    this.boatGroup = new THREE.Group();
    this.playerGroup = new THREE.Group();
    this.wildlifeGroup = new THREE.Group();

    this.scene.add(this.worldGroup);
    this.worldGroup.add(this.pierGroup);
    this.worldGroup.add(this.boatGroup);
    this.worldGroup.add(this.playerGroup);
    this.worldGroup.add(this.wildlifeGroup);

    // Environment and lighting setup
    this.setupLighting();
    this.setupEnvironment();
    this.setupWater();
    this.setupPier();

    // Async model setup (boat, player, sea life)
    await Promise.allSettled([this.setupBoat(), this.setupPlayer(), this.setupMarineLife()]);

    // Flying seagulls
    this.setupSeagulls();

    // 9. Listeners
    this.setupListeners();

    this.updateAtmosphereForLocalTime();

    // 11. Continuous animation loop outside NgZone
    this.ngZone.runOutsideAngular(() => {
      this.animate();
    });
  }

  // -------------------------------------------------------------
  // Atmosphere (day, sunset, night)
  // -------------------------------------------------------------
  private updateAtmosphereForLocalTime(): void {
    if (!this.scene) return;

    this.atmosphereClock.setTime(Date.now());
    const blend = atmosphereBlendAt(this.atmosphereClock, this.reducedMotion, this.atmosphereBlend);
    const from = ATMOSPHERE_3D[blend.from];
    const to = ATMOSPHERE_3D[blend.to];
    const progress = blend.progress;
    this.currentAtmosphere = blend.to;

    if (this.scene.fog instanceof THREE.FogExp2) {
      this.scene.fog.color.setHex(blendHexColor(from.fogColor, to.fogColor, progress));
      this.scene.fog.density = blendValue(from.fogDensity, to.fogDensity, progress);
    }
    this.hemiLight.color.setHex(blendHexColor(from.hemiSky, to.hemiSky, progress));
    this.hemiLight.groundColor.setHex(blendHexColor(from.hemiGround, to.hemiGround, progress));
    this.hemiLight.intensity = blendValue(from.hemiIntensity, to.hemiIntensity, progress);
    this.sunLight.color.setHex(blendHexColor(from.sunColor, to.sunColor, progress));
    this.sunLight.intensity = blendValue(from.sunIntensity, to.sunIntensity, progress);
    this.sunLight.position.set(
      blendValue(from.sunPos[0], to.sunPos[0], progress),
      blendValue(from.sunPos[1], to.sunPos[1], progress),
      blendValue(from.sunPos[2], to.sunPos[2], progress),
    );
    this.fillLight.color.setHex(blendHexColor(from.fillColor, to.fillColor, progress));
    this.fillLight.intensity = blendValue(from.fillIntensity, to.fillIntensity, progress);

    this.baseLanternIntensity = blendValue(from.baseLantern, to.baseLantern, progress);
    this.basePierLantern2Intensity = blendValue(
      from.basePierLantern2,
      to.basePierLantern2,
      progress,
    );
    this.lanternLight.intensity = this.baseLanternIntensity;
    this.pierLantern2Light.intensity = this.basePierLantern2Intensity;

    const glassColor = blendHexColor(from.glassEmissiveColor, to.glassEmissiveColor, progress);
    const glassIntensity = blendValue(
      from.glassEmissiveIntensity,
      to.glassEmissiveIntensity,
      progress,
    );
    if (this.lanternGlassMat1) {
      this.lanternGlassMat1.emissiveIntensity = glassIntensity;
      this.lanternGlassMat1.emissive.setHex(glassColor);
    }
    if (this.lanternGlassMat2) {
      this.lanternGlassMat2.emissiveIntensity = glassIntensity;
      this.lanternGlassMat2.emissive.setHex(glassColor);
    }

    this.playerLight.color.setHex(
      blendHexColor(from.playerLightColor, to.playerLightColor, progress),
    );
    this.playerLight.intensity = blendValue(
      from.playerLightIntensity,
      to.playerLightIntensity,
      progress,
    );

    if (this.waterMesh?.material) {
      const mat = this.waterMesh.material as THREE.MeshStandardMaterial;
      mat.color.setHex(blendHexColor(from.waterColor, to.waterColor, progress));
      mat.roughness = blendValue(from.waterRoughness, to.waterRoughness, progress);
      mat.metalness = blendValue(from.waterMetalness, to.waterMetalness, progress);
    }

    if (this.cloudSky) {
      this.cloudSky.applyBlend(blend.from, blend.to, progress);
    }
  }

  getAtmosphere(): AtmosphereMode {
    return this.currentAtmosphere;
  }

  // -------------------------------------------------------------
  // Avatar editor mode and camera
  // -------------------------------------------------------------
  setSidebarWidth(width: number): void {
    this.sidebarWidth = Math.max(0, width);
    this.updateCameraProjection();
  }

  private updateCameraProjection(): void {
    if (!this.canvas || !this.camera) return;
    const w = this.canvas.clientWidth;
    const h = this.canvas.clientHeight;
    if (!w || !h) return;

    this.camera.aspect = w / h;

    if (this.sidebarWidth > 0 && !this.isEditMode) {
      // Shifts the optical axis left by sidebarWidth / 2 to center the scene in the visible area without stretching aspect ratio
      this.camera.setViewOffset(w, h, this.sidebarWidth / 2, 0, w, h);
    } else {
      this.camera.clearViewOffset();
    }

    this.camera.updateProjectionMatrix();
  }

  startAvatarEditor(): void {
    this.isEditMode = true;
    if (this.canvas) this.canvas.style.cursor = 'grab';
    this.avatarModular.preloadEditorAssets();
    this.updateCameraProjection();
    this.focusCamera('head');
  }

  endAvatarEditor(): void {
    this.stopAvatarDance();
    this.isEditMode = false;
    if (this.canvas) this.canvas.style.cursor = 'default';
    this.updateCameraProjection();
    this.focusCamera('general');
  }

  focusCamera(category: HudCategory): void {
    if (category !== 'dances') this.stopAvatarDance();
    if (category === 'head') {
      this.targetCamPos.set(-3.75, 2.05, 5.45);
      this.targetCamLook.set(-0.95, 1.45, 1.4);
      this.targetCamFov = 42;
    } else if (category === 'body' || category === 'dances') {
      this.targetCamPos.set(-4.35, 1.95, 6.2);
      this.targetCamLook.set(-0.95, 1.15, 1.4);
      this.targetCamFov = 44;
      if (category === 'dances' && this.playerMesh)
        this.playerMesh.rotation.y = this.basePlayerRotY;
    } else if (category === 'back') {
      this.targetCamPos.set(-4.35, 1.95, 6.2);
      this.targetCamLook.set(-0.95, 1.15, 1.4);
      this.targetCamFov = 44;
      if (this.playerMesh) {
        this.playerMesh.rotation.y = this.basePlayerRotY + Math.PI;
      }
    } else if (category === 'hands') {
      this.targetCamPos.set(-4.05, 1.85, 5.85);
      this.targetCamLook.set(-0.95, 1.15, 1.4);
      this.targetCamFov = 43;
    } else if (category === 'pet') {
      this.targetCamPos.set(-4.35, 1.9, 6.15);
      this.targetCamLook.set(-0.55, 1.1, 1.4);
      this.targetCamFov = 44;
    } else {
      this.targetCamPos.copy(this.camDefaultPos);
      this.targetCamLook.copy(this.camDefaultLook);
      this.targetCamFov = this.DEFAULT_CAM_FOV;
      if (this.playerMesh) {
        this.playerMesh.rotation.y = this.basePlayerRotY;
      }
    }
  }

  rotatePlayer(delta: number): void {
    if (this.playerMesh) {
      this.playerMesh.rotation.y += delta;
    }
  }

  async previewDance(id: AvatarDanceId): Promise<void> {
    if (!this.running || !this.playerMixer || !this.playerDance) return;
    const reduced =
      typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches;
    this.danceReducedMotion.set(reduced);
    if (reduced) return;
    const request = ++this.danceRequest;
    const player = this.playerDance;
    this.danceState.set('loading');
    try {
      const clip = await loadAvatarDance(id);
      if (request !== this.danceRequest || !this.running || player !== this.playerDance) return;
      this.focusCamera('dances');
      player.play(clip);
      this.danceState.set('playing');
    } catch {
      if (request === this.danceRequest && this.running) this.danceState.set('error');
    }
  }

  stopAvatarDance(): void {
    this.danceRequest++;
    this.playerDance?.stop();
    this.danceState.set('idle');
  }

  resetPlayerRotation(): void {
    if (this.playerMesh) {
      this.playerMesh.rotation.y = this.basePlayerRotY;
    }
  }

  async updateLiveAvatar(newConfig: AvatarModularConfig): Promise<void> {
    if (!this.running) return;
    const buildId = ++this.liveAvatarBuildId;
    try {
      const scaleFactor = this.AVATAR_TARGET_HEIGHT / this.CANONICAL_BASE_HEIGHT;

      // Fast path: update parts, accessories, gear, or pets in place without rebuilding the rig or restarting the idle mixer
      if (
        this.customAvatarBuild?.updateInPlace &&
        this.currentAvatarConfig?.topStyle === newConfig.topStyle
      ) {
        const prevSnapshot = structuredClone(this.currentAvatarConfig);
        this.currentAvatarConfig = structuredClone(newConfig);
        await this.customAvatarBuild.updateInPlace(prevSnapshot, newConfig);
        if (buildId !== this.liveAvatarBuildId || !this.running) return;

        const prevRotY = this.playerMesh ? this.playerMesh.rotation.y : this.basePlayerRotY;
        if (this.groundPet && this.groundPet !== this.customAvatarBuild.groundPet) {
          this.scene.remove(this.groundPet);
          this.groundPet = null;
        }
        if (this.customAvatarBuild.groundPet) {
          this.groundPet = this.customAvatarBuild.groundPet;
          this.groundPet.scale.setScalar(scaleFactor);
          this.groundPet.position.set(-0.95 + 0.38 * scaleFactor, 0.58, 1.4 + 0.18 * scaleFactor);
          this.groundPet.rotation.y = prevRotY - 0.35;
          if (!this.scene.children.includes(this.groundPet)) {
            this.scene.add(this.groundPet);
          }
        }
        this.applyPlayerShadows();
        return;
      }

      const generalAnims = await this.avatarAnimations.loadClips();
      if (buildId !== this.liveAvatarBuildId || !this.running) return;

      const newBuild = await this.avatarModular.buildAvatar(newConfig);
      if (buildId !== this.liveAvatarBuildId || !this.running) {
        newBuild.detach();
        return;
      }

      const prevRotY = this.playerMesh ? this.playerMesh.rotation.y : this.basePlayerRotY;

      if (this.customAvatarBuild) {
        this.customAvatarBuild.detach();
        this.customAvatarBuild = null;
      }
      if (this.groundPet) {
        this.scene.remove(this.groundPet);
        this.groundPet = null;
      }
      this.stopAvatarDance();
      this.playerDance = null;
      if (this.playerMixer) {
        this.playerMixer.stopAllAction();
        this.playerMixer = null;
      }
      if (this.playerMesh && this.playerGroup.children.includes(this.playerMesh)) {
        this.playerGroup.remove(this.playerMesh);
      }

      this.customAvatarBuild = newBuild;
      this.currentAvatarConfig = structuredClone(newConfig);
      this.playerMesh = newBuild.group;

      if (this.customAvatarBuild.groundPet) {
        this.groundPet = this.customAvatarBuild.groundPet;
        this.scene.add(this.groundPet);
      }

      // Constant humanoid reference scale: prevents avatar from jumping or shrinking when hats/heads change!
      this.playerMesh.scale.setScalar(scaleFactor);

      if (this.groundPet) {
        this.groundPet.scale.setScalar(scaleFactor);
        this.groundPet.position.set(-0.95 + 0.38 * scaleFactor, 0.58, 1.4 + 0.18 * scaleFactor);
        this.groundPet.rotation.y = prevRotY - 0.35;
      }

      this.playerMesh.position.set(-0.95, 0.58, 1.4);
      this.playerMesh.rotation.y = prevRotY;

      this.applyPlayerShadows();

      this.playerGroup.add(this.playerMesh);

      const animTarget = this.customAvatarBuild.body ?? this.playerMesh;
      this.playerMixer = new THREE.AnimationMixer(animTarget);
      const idle = THREE.AnimationClip.findByName(generalAnims, 'Idle_A') ?? generalAnims[0];
      if (idle) this.playerMixer.clipAction(idle).play();
      this.playerDance = new AvatarDancePlayback(
        this.playerMixer,
        idle ? this.playerMixer.clipAction(idle) : null,
      );
    } catch (err) {
      this.logger.warn('[Harbor3D] Live avatar update failed', err);
    }
  }

  private applyPlayerShadows(): void {
    this.playerMesh?.traverse(c => {
      if (c instanceof THREE.Mesh) {
        c.castShadow = true;
        c.receiveShadow = true;
        const mats = Array.isArray(c.material) ? c.material : [c.material];
        mats.forEach(m => {
          if (m instanceof THREE.MeshStandardMaterial) m.roughness = 0.65;
        });
      }
    });
  }

  async reloadPlayer(): Promise<void> {
    const config = this.avatarModular.read() ?? sanitizeModularConfig(null);
    await this.updateLiveAvatar(config);
  }

  // -------------------------------------------------------------
  // Lighting
  // -------------------------------------------------------------
  private setupLighting(): void {
    this.hemiLight = new THREE.HemisphereLight(0xffedd5, 0x0284c7, 1.15);
    this.scene.add(this.hemiLight);

    this.sunLight = new THREE.DirectionalLight(0xffedd5, 2.35);
    this.sunLight.position.set(-10, 16, 14);
    this.sunLight.castShadow = true;
    this.sunLight.shadow.mapSize.set(2048, 2048);
    this.sunLight.shadow.camera.near = 0.5;
    this.sunLight.shadow.camera.far = 70;
    const d = 16;
    Object.assign(this.sunLight.shadow.camera, { left: -d, right: d, top: d, bottom: -d });
    this.sunLight.shadow.bias = -0.0004;
    this.scene.add(this.sunLight);

    this.fillLight = new THREE.DirectionalLight(0x7dd3fc, 0.75);
    this.fillLight.position.set(16, 12, -10);
    this.scene.add(this.fillLight);

    this.lanternLight = new THREE.PointLight(0xf59e0b, 3.8, 16, 1.4);
    this.lanternLight.position.set(-0.57, 2.82, 3.4);
    this.lanternLight.castShadow = true;
    this.lanternLight.shadow.bias = -0.001;
    this.scene.add(this.lanternLight);

    this.pierLantern2Light = new THREE.PointLight(0xf59e0b, 3.0, 16, 1.4);
    this.pierLantern2Light.position.set(-2.45, 2.72, -1.28);
    this.scene.add(this.pierLantern2Light);

    this.playerLight = new THREE.DirectionalLight(0xffedd5, 0.65);
    this.playerLight.position.set(-3.5, 3.5, 5.0);
    this.scene.add(this.playerLight);
  }

  // -------------------------------------------------------------
  // Environment: distant coast and sandy bottom
  // -------------------------------------------------------------
  private setupEnvironment(): void {
    const sand = new THREE.Mesh(
      new THREE.PlaneGeometry(120, 120, 16, 16),
      new THREE.MeshStandardMaterial({ color: 0x98754b, roughness: 0.95, metalness: 0.05 }),
    );
    sand.rotation.x = -Math.PI / 2;
    sand.position.y = -2.6;
    sand.receiveShadow = true;
    this.worldGroup.add(sand);

    const shore = new THREE.Group();
    const hillMat = new THREE.MeshStandardMaterial({
      color: 0x2e5c38,
      roughness: 0.88,
      flatShading: true,
    });
    const cliffMat = new THREE.MeshStandardMaterial({
      color: 0x5a554c,
      roughness: 0.92,
      flatShading: true,
    });

    const hill1 = new THREE.Mesh(new THREE.ConeGeometry(9, 6.5, 6), hillMat);
    hill1.position.set(-16, 0.8, -14);
    hill1.rotation.y = 0.5;
    hill1.receiveShadow = true;
    shore.add(hill1);

    const hill2 = new THREE.Mesh(new THREE.ConeGeometry(7, 4.8, 6), hillMat);
    hill2.position.set(-9, 0.2, -18);
    hill2.rotation.y = 1.2;
    shore.add(hill2);

    const quay = new THREE.Mesh(new THREE.BoxGeometry(8, 2.4, 4.5), cliffMat);
    quay.position.set(-9.5, 0.2, -7.0);
    quay.castShadow = true;
    quay.receiveShadow = true;
    shore.add(quay);

    for (let i = 0; i < 6; i++) {
      const rock = new THREE.Mesh(
        new THREE.DodecahedronGeometry(0.45 + (i % 3) * 0.25, 0),
        cliffMat,
      );
      const a = (i / 6) * Math.PI * 0.8 - 0.2;
      rock.position.set(-7.5 + Math.cos(a) * 1.6, -0.15, -5.2 + Math.sin(a) * 1.4);
      rock.rotation.set(i * 0.7, i * 1.1, i * 0.4);
      rock.castShadow = true;
      rock.receiveShadow = true;
      shore.add(rock);
    }

    // Small detached rock islet on the left holding the chest
    const rockIsland = new THREE.Group();
    rockIsland.position.set(-4.5, 0, -0.4);

    const rockMat = new THREE.MeshStandardMaterial({
      color: 0x5a554e,
      roughness: 0.92,
      metalness: 0.04,
      flatShading: true,
    });

    const mainRock = new THREE.Mesh(new THREE.CylinderGeometry(0.85, 1.45, 0.85, 7), rockMat);
    mainRock.position.set(0, 0.28, 0);
    mainRock.rotation.y = 0.35;
    mainRock.castShadow = true;
    mainRock.receiveShadow = true;
    rockIsland.add(mainRock);

    const b1 = new THREE.Mesh(new THREE.DodecahedronGeometry(0.55, 0), rockMat);
    b1.position.set(0.48, 0.16, 0.32);
    b1.rotation.set(0.3, 0.7, 0.2);
    b1.castShadow = true;
    b1.receiveShadow = true;
    rockIsland.add(b1);

    const b2 = new THREE.Mesh(new THREE.DodecahedronGeometry(0.5, 0), rockMat);
    b2.position.set(-0.45, 0.14, -0.35);
    b2.rotation.set(0.8, 0.2, 0.5);
    b2.castShadow = true;
    b2.receiveShadow = true;
    rockIsland.add(b2);

    const b3 = new THREE.Mesh(new THREE.DodecahedronGeometry(0.42, 0), rockMat);
    b3.position.set(-0.35, 0.1, 0.45);
    b3.castShadow = true;
    b3.receiveShadow = true;
    rockIsland.add(b3);

    shore.add(rockIsland);
    this.worldGroup.add(shore);
  }

  // -------------------------------------------------------------
  // Ocean with dynamic swell, normal computation, live foam and spray
  // -------------------------------------------------------------
  private setupWater(): void {
    this.waterGeo = new THREE.PlaneGeometry(120, 120, 75, 75);
    this.waterGeo.rotateX(-Math.PI / 2);
    this.baseWaterPositions = new Float32Array(this.waterGeo.attributes['position'].array);
    const atmo = ATMOSPHERE_3D[this.currentAtmosphere];

    this.waterMesh = new THREE.Mesh(
      this.waterGeo,
      new THREE.MeshStandardMaterial({
        color: atmo.waterColor,
        roughness: atmo.waterRoughness,
        metalness: atmo.waterMetalness,
        transparent: true,
        opacity: 0.88,
        flatShading: false,
      }),
    );
    this.waterMesh.receiveShadow = true;
    this.worldGroup.add(this.waterMesh);
  }

  private updateWater(t: number): void {
    const pos = this.waterGeo.attributes['position'];
    const arr = pos.array as Float32Array;
    if (!this.baseWaterPositions) return;

    for (let i = 0; i < pos.count; i++) {
      const i3 = i * 3;
      const x = this.baseWaterPositions[i3];
      const z = this.baseWaterPositions[i3 + 2];
      const calm = Math.min(1, Math.max(0.18, (Math.hypot(x + 1.2, z - 1.5) - 2.0) / 4.0));

      // Dynamic swell rolling naturally toward the dock and coast
      const w1 = Math.sin(x * 0.42 + z * 0.24 + t * 1.6) * 0.13;
      const w2 = Math.cos(z * 0.48 - x * 0.22 + t * 1.25) * 0.09;
      const w3 = Math.sin((x + z) * 0.75 - t * 2.1) * 0.035;
      const combined = w1 + w2 + w3;

      // Gerstner wave crest peaking: sharper crests catching sun glints
      const peaked = combined > 0 ? Math.pow(combined / 0.255, 0.88) * 0.255 : combined;
      arr[i3 + 1] = peaked * calm;
    }
    pos.needsUpdate = true;
    this.waterGeo.computeVertexNormals();
  }

  // -------------------------------------------------------------
  // Dock and nautical lanterns
  // -------------------------------------------------------------
  private setupPier(): void {
    const woodMat = new THREE.MeshStandardMaterial({
      color: 0xb45309,
      roughness: 0.76,
      metalness: 0.05,
    });
    const darkWoodMat = new THREE.MeshStandardMaterial({
      color: 0x5a2d0c,
      roughness: 0.82,
      metalness: 0.08,
    });
    const ironMat = new THREE.MeshStandardMaterial({
      color: 0x1e293b,
      roughness: 0.45,
      metalness: 0.75,
    });

    const pierWidth = 2.8;
    const pierLength = 13.0;
    const pierHeight = 0.54;

    const shadowAll = (obj: THREE.Object3D): void => {
      obj.traverse(c => {
        if (c instanceof THREE.Mesh) {
          c.castShadow = true;
          c.receiveShadow = true;
        }
      });
    };

    for (const bx of [-1.2, 1.2]) {
      const beam = new THREE.Mesh(new THREE.BoxGeometry(0.22, 0.28, pierLength), darkWoodMat);
      beam.position.set(bx - 1.2, pierHeight - 0.18, -1.8 + pierLength / 2);
      shadowAll(beam);
      this.pierGroup.add(beam);
    }

    const numPlanks = 62;
    const plankLength = pierWidth + 0.18;
    const plankWidth = pierLength / numPlanks - 0.015;
    for (let i = 0; i < numPlanks; i++) {
      const plank = new THREE.Mesh(
        new THREE.BoxGeometry(plankLength, 0.08 + Math.sin(i * 1.7) * 0.008, plankWidth),
        woodMat,
      );
      plank.position.set(
        -1.2 + Math.sin(i * 3.1) * 0.02,
        pierHeight,
        -1.8 + i * (plankWidth + 0.015),
      );
      plank.rotation.y = Math.sin(i * 5.3) * 0.012;
      shadowAll(plank);
      this.pierGroup.add(plank);
    }

    const zCoords = [-1.6, 0.2, 2.0, 3.8, 5.6, 7.4, 9.2, 11.0];
    const postHeight = 0.74; // Taller posts, matching the reference photo
    const collarY = pierHeight + 0.58; // Mooring rope tie height

    for (const sx of [-2.45, 0.05]) {
      for (let i = 0; i < zCoords.length; i++) {
        const z = zCoords[i];
        const piling = new THREE.Mesh(new THREE.CylinderGeometry(0.12, 0.14, 3.4, 8), darkWoodMat);
        piling.position.set(sx, -0.9, z);
        shadowAll(piling);
        this.pierGroup.add(piling);

        // Taller post cap (0.74m above the dock planks)
        const cap = new THREE.Mesh(
          new THREE.CylinderGeometry(0.125, 0.125, postHeight, 8),
          darkWoodMat,
        );
        cap.position.set(sx, pierHeight + postHeight / 2, z);
        cap.castShadow = true;
        this.pierGroup.add(cap);

        // Wooden base ring over the dock planks
        const woodBaseRing = new THREE.Mesh(
          new THREE.TorusGeometry(0.155, 0.045, 8, 16),
          darkWoodMat,
        );
        woodBaseRing.rotation.x = Math.PI / 2;
        woodBaseRing.position.set(sx, pierHeight + 0.06, z);
        woodBaseRing.castShadow = true;
        woodBaseRing.receiveShadow = true;
        this.pierGroup.add(woodBaseRing);

        // Nautical rope ring with raised braid hugging the post
        const ropeCollar = createRopeCollarMesh(0.138, 0.038);
        ropeCollar.rotation.x = Math.PI / 2;
        ropeCollar.position.set(sx, collarY, z);
        this.pierGroup.add(ropeCollar);

        // Hanging rope length with a deep U sag and spiral strands
        if (i < zCoords.length - 1) {
          const nextZ = zCoords[i + 1];
          const span = nextZ - z;
          const sag = Math.min(0.36, span * 0.2);
          const p0 = new THREE.Vector3(sx, collarY, z);
          const p1 = new THREE.Vector3(sx, collarY, nextZ);

          const c1 = new THREE.Vector3(sx, collarY - sag * 1.35, z + span * 0.28);
          const c2 = new THREE.Vector3(sx, collarY - sag * 1.35, nextZ - span * 0.28);

          const curve = new THREE.CubicBezierCurve3(p0, c1, c2, p1);
          const curveLen = curve.getLength();
          const ropeTube = createRopeTubeMesh(curve, curveLen, 0.034);
          this.pierGroup.add(ropeTube);
        }
      }
    }

    const createNauticalLantern = (cfg: {
      x: number;
      z: number;
      poleH: number;
      lampH: number;
      rotY?: number;
    }): { glassMat: THREE.MeshStandardMaterial; lightPos: THREE.Vector3 } => {
      const g = new THREE.Group();
      const pole = new THREE.Mesh(
        new THREE.CylinderGeometry(0.065, 0.08, cfg.poleH, 8),
        darkWoodMat,
      );
      pole.position.set(0, pierHeight + cfg.poleH / 2, 0);
      pole.castShadow = true;
      pole.receiveShadow = true;
      g.add(pole);

      const armLength = 0.32;
      const arm = new THREE.Mesh(new THREE.BoxGeometry(armLength, 0.05, 0.05), ironMat);
      arm.position.set(armLength / 2, pierHeight + cfg.poleH - 0.06, 0);
      g.add(arm);

      const lampX = armLength;
      const lanternCenterY = pierHeight + cfg.lampH;

      const roof = new THREE.Mesh(new THREE.ConeGeometry(0.16, 0.11, 8), ironMat);
      roof.position.set(lampX, lanternCenterY + 0.14, 0);
      roof.castShadow = true;
      g.add(roof);

      const glassMat = new THREE.MeshStandardMaterial({
        color: 0xffedd5,
        emissive: 0xf59e0b,
        emissiveIntensity: 2.2,
        roughness: 0.1,
        metalness: 0.05,
        transparent: true,
        opacity: 0.94,
      });
      const glass = new THREE.Mesh(new THREE.CylinderGeometry(0.11, 0.09, 0.23, 8), glassMat);
      glass.position.set(lampX, lanternCenterY, 0);
      g.add(glass);

      const coreFlame = new THREE.Mesh(
        new THREE.SphereGeometry(0.055, 8, 8),
        new THREE.MeshBasicMaterial({ color: 0xffffff }),
      );
      coreFlame.position.set(lampX, lanternCenterY, 0);
      g.add(coreFlame);

      g.position.set(cfg.x, 0, cfg.z);
      g.rotation.y = cfg.rotY ?? 0;
      this.pierGroup.add(g);

      const offset = new THREE.Vector3(lampX, lanternCenterY, 0).applyAxisAngle(
        new THREE.Vector3(0, 1, 0),
        cfg.rotY ?? 0,
      );
      const lightPos = new THREE.Vector3(cfg.x + offset.x, offset.y, cfg.z + offset.z);

      return { glassMat, lightPos };
    };

    // The 2 lanterns at the far end of the dock (rear left and right corners)
    const rearLanternLeft = createNauticalLantern({
      x: -2.45,
      z: -1.6,
      poleH: 2.3,
      lampH: 2.15,
      rotY: 0,
    });
    this.lanternGlassMat2 = rearLanternLeft.glassMat;
    if (this.pierLantern2Light) {
      this.pierLantern2Light.position.copy(rearLanternLeft.lightPos);
      this.pierLantern2Light.visible = true;
      this.pierLantern2Light.intensity = this.basePierLantern2Intensity;
    }

    const rearLanternRight = createNauticalLantern({
      x: 0.05,
      z: -1.6,
      poleH: 2.3,
      lampH: 2.15,
      rotY: Math.PI,
    });
    this.lanternGlassMat1 = rearLanternRight.glassMat;
    if (this.lanternLight) {
      this.lanternLight.position.copy(rearLanternRight.lightPos);
      this.lanternLight.visible = true;
      this.lanternLight.intensity = this.baseLanternIntensity;
    }

    void this.loadPierProps();
  }

  private async loadPierProps(): Promise<void> {
    const props = new THREE.Group();
    let dungeonColormap: THREE.Texture | null = null;
    try {
      dungeonColormap = await new THREE.TextureLoader().loadAsync(
        'assets/harbor/dungeon/colormap.png',
      );
      dungeonColormap.colorSpace = THREE.SRGBColorSpace;
      dungeonColormap.flipY = false;
    } catch {
      dungeonColormap = null;
    }

    try {
      const chestGltf = await this.gltfLoader.loadAsync('assets/harbor/dungeon/chest.glb');
      if (!this.running) return;
      const ch = chestGltf.scene;
      ch.scale.setScalar(0.75);
      // Chest perched atop the rock islet in the water to the left
      ch.position.set(-4.5, 0.7, -0.4);
      ch.rotation.y = 0.65;
      ch.traverse(c => {
        if (c instanceof THREE.Mesh && c.material) {
          const material = c.material as THREE.Material | THREE.Material[];
          const m = Array.isArray(material) ? material[0] : material;
          if (m instanceof THREE.MeshStandardMaterial) {
            if (dungeonColormap) m.map = dungeonColormap;
            m.roughness = 0.55;
            m.metalness = 0.2;
            m.needsUpdate = true;
          }
        }
      });
      props.add(ch);
    } catch (err) {
      this.logger.warn('[Harbor3D] Chest load failed', err);
    }

    this.pierGroup.add(props);
  }

  // -------------------------------------------------------------
  // Boat and mooring ropes
  // -------------------------------------------------------------
  private async setupBoat(): Promise<void> {
    try {
      let colormap: THREE.Texture | null = null;
      try {
        colormap = await new THREE.TextureLoader().loadAsync(
          'assets/harbor/vehiculos/Textures/colormap.png',
        );
        colormap.colorSpace = THREE.SRGBColorSpace;
        colormap.flipY = false;
      } catch {
        colormap = null;
      }

      let gltf;
      try {
        gltf = await this.gltfLoader.loadAsync('assets/harbor/vehiculos/ship-large.glb');
      } catch {
        gltf = await this.gltfLoader.loadAsync('assets/harbor/vehiculos/Ship-veh.glb');
      }

      if (!this.running) return;
      const ship = gltf.scene;

      const bbox = new THREE.Box3().setFromObject(ship);
      const size = bbox.getSize(new THREE.Vector3());
      const scale = 8.6 / (Math.max(size.x, size.z) || 1);
      ship.scale.setScalar(scale);
      const center = bbox.getCenter(new THREE.Vector3());
      ship.position.set(-center.x * scale, -0.18, -center.z * scale);

      ship.traverse(child => {
        if (child instanceof THREE.Mesh) {
          child.castShadow = true;
          child.receiveShadow = true;
          const mats = Array.isArray(child.material) ? child.material : [child.material];
          mats.forEach(m => {
            if (m && m instanceof THREE.MeshStandardMaterial) {
              if (colormap) m.map = colormap;
              m.side = THREE.DoubleSide;
              m.roughness = 0.78;
              m.metalness = 0.12;
              m.needsUpdate = true;
            }
          });
        }
      });

      const holder = new THREE.Group();
      holder.add(ship);
      this.boatGroup.add(holder);
    } catch (err) {
      this.logger.warn('[Harbor3D] Procedural boat fallback', err);
      this.setupProceduralBoat();
    }

    this.boatGroup.position.copy(this.boatBasePos);
    this.boatGroup.rotation.y = this.boatHeading;
  }

  private setupProceduralBoat(): void {
    const hullMat = new THREE.MeshStandardMaterial({ color: 0x5c3310, roughness: 0.75 });
    const hull = new THREE.Mesh(new THREE.ConeGeometry(2.2, 7.8, 8), hullMat);
    hull.rotation.z = Math.PI / 2;
    this.boatGroup.add(hull);
  }

  // -------------------------------------------------------------
  // Initial character
  // -------------------------------------------------------------
  private async setupPlayer(): Promise<void> {
    try {
      const generalAnims = await this.avatarAnimations.loadClips();
      if (!this.running) return;

      const effectiveConfig = this.avatarModular.read() ?? sanitizeModularConfig(null);
      try {
        this.customAvatarBuild = await this.avatarModular.buildAvatar(effectiveConfig);
        this.currentAvatarConfig = structuredClone(effectiveConfig);
        this.playerMesh = this.customAvatarBuild.group;
        if (this.customAvatarBuild.groundPet) {
          this.groundPet = this.customAvatarBuild.groundPet;
          this.scene.add(this.groundPet);
        }
      } catch (buildErr) {
        this.logger.warn('[Harbor3D] Modular build fallback', buildErr);
        const gltf = await this.gltfLoader.loadAsync('assets/harbor/world/characters/Knight.glb');
        this.playerMesh = gltf.scene;
      }

      // Normalizes height to AVATAR_TARGET_HEIGHT (1.6m) regardless of whether
      // it is a modular build (base scaled to 0.32) or a raw fallback model (scale 1.0)
      const baseHeight = this.customAvatarBuild
        ? this.CANONICAL_BASE_HEIGHT
        : this.FALLBACK_MODEL_HEIGHT;
      const scaleFactor = this.AVATAR_TARGET_HEIGHT / baseHeight;
      this.playerMesh.scale.setScalar(scaleFactor);

      if (this.groundPet) {
        this.groundPet.scale.setScalar(scaleFactor);
        this.groundPet.position.set(-0.95 + 0.38 * scaleFactor, 0.58, 1.4 + 0.18 * scaleFactor);
        this.groundPet.rotation.y =
          Math.atan2(this.camera.position.x - -0.95, this.camera.position.z - 1.4) - 0.35;
      }

      this.playerMesh.position.set(-0.95, 0.58, 1.4);

      const toCamX = this.camera.position.x - this.playerMesh.position.x;
      const toCamZ = this.camera.position.z - this.playerMesh.position.z;
      this.basePlayerRotY = Math.atan2(toCamX, toCamZ);
      this.playerMesh.rotation.y = this.basePlayerRotY;

      this.applyPlayerShadows();

      this.playerGroup.add(this.playerMesh);

      const animTarget = this.customAvatarBuild?.body ?? this.playerMesh;
      this.playerMixer = new THREE.AnimationMixer(animTarget);
      const idle = THREE.AnimationClip.findByName(generalAnims, 'Idle_A') ?? generalAnims[0];
      if (idle) this.playerMixer.clipAction(idle).play();
      this.playerDance = new AvatarDancePlayback(
        this.playerMixer,
        idle ? this.playerMixer.clipAction(idle) : null,
      );
    } catch (err) {
      this.logger.warn('[Harbor3D] Player fallback', err);
    }

    this.playerCollider = new THREE.Mesh(
      new THREE.CylinderGeometry(0.65, 0.65, 1.9, 16),
      new THREE.MeshBasicMaterial({ transparent: true, opacity: 0, depthWrite: false }),
    );
    this.playerCollider.position.set(-0.95, 0.58 + 0.95, 1.4);
    this.scene.add(this.playerCollider);
  }

  // -------------------------------------------------------------
  // Sea life (dolphin and whale)
  // -------------------------------------------------------------
  private async setupMarineLife(): Promise<void> {
    try {
      const gltfDolphin = await this.gltfLoader.loadAsync('assets/harbor/sea/Dolphin.glb');
      if (!this.running) return;
      this.dolphinMesh = gltfDolphin.scene;
      this.dolphinMesh.scale.setScalar(0.72);
      this.dolphinMesh.traverse(c => {
        if (c instanceof THREE.Mesh) {
          c.castShadow = true;
          c.receiveShadow = true;
        }
      });
      if (gltfDolphin.animations?.length) {
        this.dolphinMixer = new THREE.AnimationMixer(this.dolphinMesh);
        const clip =
          gltfDolphin.animations.find(a => /swim|jump/i.test(a.name)) ?? gltfDolphin.animations[0];
        if (clip) this.dolphinMixer.clipAction(clip).play();
      }
      this.wildlifeGroup.add(this.dolphinMesh);
    } catch {
      // Optional when unavailable
    }

    try {
      const gltfWhale = await this.gltfLoader.loadAsync('assets/harbor/sea/Whale.glb');
      if (!this.running) return;
      this.whaleMesh = gltfWhale.scene;
      this.whaleMesh.scale.setScalar(2.1);
      this.whaleMesh.traverse(c => {
        if (c instanceof THREE.Mesh) {
          c.castShadow = true;
          c.receiveShadow = true;
        }
      });
      if (gltfWhale.animations?.length) {
        this.whaleMixer = new THREE.AnimationMixer(this.whaleMesh);
        const clip =
          gltfWhale.animations.find(a => /swim|idle/i.test(a.name)) ?? gltfWhale.animations[0];
        if (clip) this.whaleMixer.clipAction(clip).play();
      }

      const spoutGroup = new THREE.Group();
      spoutGroup.position.set(0, 0.95, 0.85);
      spoutGroup.visible = false;
      const spoutGeom = new THREE.DodecahedronGeometry(0.12, 0);
      const spoutMat = new THREE.MeshBasicMaterial({
        color: 0xffffff,
        transparent: true,
        opacity: 0.85,
      });
      const particles: THREE.Mesh[] = [];
      for (let i = 0; i < 18; i++) {
        const p = new THREE.Mesh(spoutGeom, spoutMat.clone());
        spoutGroup.add(p);
        particles.push(p);
      }
      this.whaleMesh.add(spoutGroup);
      this.whaleMesh.userData['spoutGroup'] = spoutGroup;
      this.whaleMesh.userData['spoutParticles'] = particles;

      this.wildlifeGroup.add(this.whaleMesh);
    } catch {
      // Optional when unavailable
    }
  }

  private triggerSplash(x: number, z: number, scale = 1.0): void {
    const geo = new THREE.TorusGeometry(0.35 * scale, 0.08 * scale, 6, 16);
    geo.rotateX(Math.PI / 2);
    const mat = new THREE.MeshBasicMaterial({ color: 0xffffff, transparent: true, opacity: 0.85 });
    const splash = new THREE.Mesh(geo, mat);
    splash.position.set(x, 0.04, z);
    this.scene.add(splash);
    this.splashes.push({ mesh: splash, startTime: this.clock.getElapsedTime(), duration: 0.8 });
  }

  private updateMarineLife(dt: number, time: number): void {
    if (this.dolphinMesh) {
      const cycleLength = 8.2;
      const tNorm = (time % cycleLength) / cycleLength;
      const route = { startX: 1.5, endX: 4.8, startZ: -8.5, endZ: -14.5, peak: 2.3 };

      if (tNorm >= 0.1 && tNorm <= 0.54) {
        this.dolphinMesh.visible = true;
        const progress = (tNorm - 0.1) / 0.44;
        const curX = route.startX + (route.endX - route.startX) * progress;
        const curZ = route.startZ + (route.endZ - route.startZ) * progress;
        const depthBase = -2.6;
        const peakY = route.peak;
        const parabolaA = (peakY - depthBase) * 4.0;
        const curY = peakY - parabolaA * Math.pow(progress - 0.5, 2);

        this.dolphinMesh.position.set(curX, curY, curZ);
        const headingAngle = Math.atan2(route.endX - route.startX, route.endZ - route.startZ);
        const pitchAngle = -Math.cos(progress * Math.PI) * 0.8;
        this.dolphinMesh.rotation.set(pitchAngle, headingAngle, 0, 'YXZ');

        if (progress > 0.15 && progress < 0.2 && !this.dolphinMesh.userData['splashedBreach']) {
          this.triggerSplash(curX, curZ, 1.3);
          this.dolphinMesh.userData['splashedBreach'] = true;
        }
        if (progress > 0.82 && progress < 0.87 && !this.dolphinMesh.userData['splashedDive']) {
          this.triggerSplash(curX, curZ, 1.4);
          this.dolphinMesh.userData['splashedDive'] = true;
        }
        if (progress < 0.1) {
          this.dolphinMesh.userData['splashedBreach'] = false;
          this.dolphinMesh.userData['splashedDive'] = false;
        }
      } else {
        this.dolphinMesh.visible = false;
      }
      if (this.dolphinMixer) this.dolphinMixer.update(dt);
    }

    if (this.whaleMesh) {
      const whalePeriod = 16.0;
      const wCycle = (time % whalePeriod) / whalePeriod;
      const spoutGroup = this.whaleMesh.userData['spoutGroup'] as THREE.Group | undefined;
      const spoutParticles = (this.whaleMesh.userData['spoutParticles'] ?? []) as THREE.Mesh[];

      if (wCycle >= 0.18 && wCycle <= 0.65) {
        this.whaleMesh.visible = true;
        const wProg = (wCycle - 0.18) / 0.47;
        let wY: number;
        if (wProg < 0.25) {
          const p = wProg / 0.25;
          wY = -2.4 + p * 2.5;
          this.whaleMesh.rotation.x = -(1 - p) * 0.18;
          if (spoutGroup) spoutGroup.visible = false;
        } else if (wProg < 0.7) {
          wY = 0.12 + Math.sin(time * 0.8) * 0.09;
          this.whaleMesh.rotation.x = 0;
          if (spoutGroup) {
            spoutGroup.visible = true;
            const spoutTime = (wProg - 0.25) / 0.45;
            for (let i = 0; i < spoutParticles.length; i++) {
              const pMesh = spoutParticles[i];
              const pOffset = i / spoutParticles.length;
              const pLife = (spoutTime * 3.5 + pOffset) % 1.0;
              const py = pLife * 4.6;
              const spread = Math.sin(pLife * Math.PI) * (0.28 + (i % 3) * 0.2);
              const angle = (i / spoutParticles.length) * Math.PI * 2;
              pMesh.position.set(Math.cos(angle) * spread, py, Math.sin(angle) * spread);
              pMesh.scale.setScalar((1.0 - pLife * 0.4) * (0.8 + (i % 2) * 0.4));
              const mat = pMesh.material as THREE.MeshBasicMaterial;
              mat.opacity = Math.sin(pLife * Math.PI) * 0.75;
            }
          }
        } else {
          const p = (wProg - 0.7) / 0.3;
          wY = 0.12 - p * 2.5;
          this.whaleMesh.rotation.x = p * 0.25;
          if (spoutGroup) spoutGroup.visible = false;
        }
        this.whaleMesh.position.set(28.5, wY, -13.0);
      } else {
        this.whaleMesh.visible = false;
      }
      if (this.whaleMixer) this.whaleMixer.update(dt);
    }

    for (let i = this.splashes.length - 1; i >= 0; i--) {
      const s = this.splashes[i];
      const age = time - s.startTime;
      if (age > s.duration) {
        this.scene.remove(s.mesh);
        s.mesh.geometry.dispose();
        (s.mesh.material as THREE.Material).dispose();
        this.splashes.splice(i, 1);
      } else {
        const p = age / s.duration;
        s.mesh.scale.setScalar(1.0 + p * 1.8);
        (s.mesh.material as THREE.MeshBasicMaterial).opacity = (1 - p) * 0.85;
      }
    }
  }

  // -------------------------------------------------------------
  // Seagulls
  // -------------------------------------------------------------
  private setupSeagulls(): void {
    const bodyMat = new THREE.MeshStandardMaterial({
      color: 0xf8fafc,
      roughness: 0.7,
      flatShading: true,
    });
    const beakMat = new THREE.MeshStandardMaterial({
      color: 0xf59e0b,
      roughness: 0.5,
      flatShading: true,
    });
    const tipMat = new THREE.MeshStandardMaterial({
      color: 0x1e293b,
      roughness: 0.8,
      flatShading: true,
    });

    const createGull = (): { group: THREE.Group; wingL: THREE.Group; wingR: THREE.Group } => {
      const group = new THREE.Group();
      const body = new THREE.Mesh(new THREE.ConeGeometry(0.14, 0.75, 4), bodyMat);
      body.geometry.rotateX(-Math.PI / 2);
      body.castShadow = true;
      group.add(body);

      const beak = new THREE.Mesh(new THREE.ConeGeometry(0.05, 0.25, 4), beakMat);
      beak.geometry.rotateX(-Math.PI / 2);
      beak.position.set(0, 0.02, 0.46);
      group.add(beak);

      const wing = (side: number): THREE.Group => {
        const w = new THREE.Group();
        w.position.set(0.1 * side, 0.04, 0.04);
        const blade = new THREE.Mesh(new THREE.BoxGeometry(0.68, 0.02, 0.24), bodyMat);
        blade.position.x = 0.34 * side;
        const tip = new THREE.Mesh(new THREE.BoxGeometry(0.18, 0.022, 0.16), tipMat);
        tip.position.x = 0.76 * side;
        w.add(blade, tip);
        group.add(w);
        return w;
      };

      return { group, wingL: wing(-1), wingR: wing(1) };
    };

    const configs = [
      { cx: 2, cz: -6, r: 12, alt: 7.5, speed: 0.22, angle: 0.0, phase: 0.0 },
      { cx: -5, cz: -10, r: 15, alt: 9.2, speed: 0.18, angle: 2.1, phase: 1.2 },
      { cx: 8, cz: 4, r: 10, alt: 8.0, speed: 0.25, angle: 4.2, phase: 2.5 },
    ];

    this.seagulls = configs.map(cfg => {
      const g = createGull();
      this.wildlifeGroup.add(g.group);
      return { ...g, ...cfg };
    });
  }

  private updateSeagulls(dt: number, time: number): void {
    for (const g of this.seagulls) {
      g.angle += g.speed * dt;
      g.group.position.set(
        g.cx + Math.cos(g.angle) * g.r,
        g.alt + Math.sin(time * 1.5 + g.phase) * 0.35,
        g.cz + Math.sin(g.angle) * g.r,
      );
      g.group.rotation.y = -g.angle + Math.PI / 2;
      const flap = Math.sin(time * 3.8 + g.phase) * 0.45;
      g.wingL.rotation.z = flap;
      g.wingR.rotation.z = -flap;
    }
  }

  // -------------------------------------------------------------
  // Pointer events and 360-degree spin
  // -------------------------------------------------------------
  private setupListeners(): void {
    let isPointerDown = false;
    let lastPointerX = 0;
    let isDraggingAvatar = false;

    const onDown = (e: PointerEvent): void => {
      isPointerDown = true;
      lastPointerX = e.clientX;
      isDraggingAvatar = false;
    };

    const onMove = (e: PointerEvent): void => {
      const rect = this.canvas.getBoundingClientRect();
      this.mouseVector.set(
        ((e.clientX - rect.left) / rect.width) * 2 - 1,
        -(((e.clientY - rect.top) / rect.height) * 2 - 1),
      );

      if (isPointerDown && this.isEditMode) {
        const dx = e.clientX - lastPointerX;
        if (Math.abs(dx) > 1) isDraggingAvatar = true;
        if (isDraggingAvatar && this.playerMesh) {
          this.playerMesh.rotation.y += dx * 0.012;
          lastPointerX = e.clientX;
          this.canvas.style.cursor = 'grabbing';
          return;
        }
      }

      const was = this.isHoveringPlayer;
      this.isHoveringPlayer =
        !this.isEditMode && Boolean(this.callbacks?.onPlayerClick) && this.checkPlayerHover();
      if (was !== this.isHoveringPlayer) {
        this.canvas.style.cursor = this.isHoveringPlayer
          ? 'pointer'
          : this.isEditMode
            ? 'grab'
            : 'default';
      }
    };

    const onUp = (): void => {
      isPointerDown = false;
      isDraggingAvatar = false;
      if (this.isEditMode) this.canvas.style.cursor = 'grab';
    };

    const onLeave = (): void => {
      isPointerDown = false;
      isDraggingAvatar = false;
      this.isHoveringPlayer = false;
      this.canvas.style.cursor = 'default';
    };

    const onClick = (): void => {
      if (this.isHoveringPlayer && !this.isEditMode && this.callbacks?.onPlayerClick) {
        this.callbacks.onPlayerClick();
      }
    };

    const onResize = (): void => this.resize();

    this.canvas.addEventListener('pointerdown', onDown);
    this.canvas.addEventListener('pointermove', onMove);
    window.addEventListener('pointerup', onUp);
    this.canvas.addEventListener('pointerleave', onLeave);
    this.canvas.addEventListener('click', onClick);
    window.addEventListener('resize', onResize);

    this.disposers.push(() => {
      this.canvas.removeEventListener('pointerdown', onDown);
      this.canvas.removeEventListener('pointermove', onMove);
      window.removeEventListener('pointerup', onUp);
      this.canvas.removeEventListener('pointerleave', onLeave);
      this.canvas.removeEventListener('click', onClick);
      window.removeEventListener('resize', onResize);
    });
  }

  private checkPlayerHover(): boolean {
    if (!this.playerCollider) return false;
    this.raycaster.setFromCamera(this.mouseVector, this.camera);
    const intersects = this.raycaster.intersectObject(this.playerCollider, false);
    return intersects.length > 0;
  }

  resize(): void {
    if (!this.canvas || !this.renderer || !this.camera) return;
    const w = this.canvas.clientWidth;
    const h = this.canvas.clientHeight;
    if (!w || !h) return;

    this.renderer.setSize(w, h, false);
    this.updateCameraProjection();
    if (this.cloudSky) this.cloudSky.resize();
  }

  // -------------------------------------------------------------
  // Main render loop
  // -------------------------------------------------------------
  private animate = (): void => {
    if (!this.running) return;
    this.animId = requestAnimationFrame(this.animate);

    if (document.hidden || !this.canvas.offsetParent) return;

    const dt = Math.min(0.1, this.clock.getDelta());
    const time = this.clock.getElapsedTime();

    // Cinematic camera smoothing and framing interpolation
    const camLerp = 1 - Math.exp(-6 * dt);
    this.camera.position.lerp(this.targetCamPos, camLerp);
    this.curCamLook.lerp(this.targetCamLook, camLerp);
    this.camera.lookAt(this.curCamLook);

    if (Math.abs(this.camera.fov - this.targetCamFov) > 0.05) {
      this.camera.fov += (this.targetCamFov - this.camera.fov) * camLerp;
      this.camera.updateProjectionMatrix();
    }

    // Ocean and boat
    this.updateAtmosphereForLocalTime();
    this.updateWater(time);

    this.boatGroup.position.set(
      this.boatBasePos.x,
      this.boatBasePos.y + Math.sin(time * 1.5) * 0.045 + Math.sin(time * 2.8) * 0.015,
      this.boatBasePos.z,
    );
    this.boatGroup.rotation.z = Math.sin(time * 1.15 + 0.4) * 0.028;
    this.boatGroup.rotation.x = Math.sin(time * 0.85) * 0.018;

    // Subtle organic flicker of the dock lantern
    if (this.pierLantern2Light) {
      this.pierLantern2Light.intensity =
        this.basePierLantern2Intensity +
        Math.sin(time * 9.5 + 1.2) * 0.12 +
        Math.cos(time * 19.3) * 0.06;
    }

    // Rig and cosmetics animation
    if (this.playerDance) {
      this.playerDance.update(dt, !this.reducedMotion);
      if (!this.playerDance.playing && this.danceState() === 'playing') this.danceState.set('idle');
    } else if (this.playerMixer) this.playerMixer.update(dt);
    if (this.customAvatarBuild?.tick) this.customAvatarBuild.tick(time, dt);

    // Wildlife
    this.updateSeagulls(dt, time);
    this.updateMarineLife(dt, time);

    this.renderer.render(this.scene, this.camera);
  };

  destroy(): void {
    this.stopAvatarDance();
    this.playerDance = null;
    this.running = false;
    if (this.animId) cancelAnimationFrame(this.animId);

    for (const d of this.disposers) d();
    this.disposers = [];

    if (this.cloudSky) {
      this.cloudSky.destroy();
      this.cloudSky = null;
    }

    if (this.customAvatarBuild) {
      this.customAvatarBuild.detach();
      this.customAvatarBuild = null;
    }
    if (this.groundPet) {
      this.scene.remove(this.groundPet);
      this.groundPet = null;
    }

    this.splashes.forEach(s => {
      this.scene.remove(s.mesh);
      s.mesh.geometry.dispose();
      (s.mesh.material as THREE.Material).dispose();
    });
    this.splashes = [];

    const disposeMaterial = (mat: THREE.Material): void => {
      for (const value of Object.values(mat)) {
        if (value instanceof THREE.Texture) {
          value.dispose();
        }
      }
      mat.dispose();
    };

    this.scene?.traverse(obj => {
      if (!(obj instanceof THREE.Mesh) && !(obj instanceof THREE.Line)) return;
      const geometry = obj.geometry as THREE.BufferGeometry;
      geometry.dispose();
      const material = obj.material as THREE.Material | THREE.Material[];
      if (Array.isArray(material)) {
        material.forEach(m => disposeMaterial(m));
      } else {
        disposeMaterial(material);
      }
    });

    releaseRenderer(this.renderer);
  }
}
