import * as THREE from 'three';

const NO_SYMBOLS: readonly THREE.Object3D[] = [];
const TRANSITION_SECONDS = 0.24;

/**
 * Selected-interaction preview, independent of the movement click effect.
 * A model's visible bounds determine the anchor; its GLB origin may lie outside the building.
 * Selection requests can change every frame. Finish hiding the outgoing marker before moving it,
 * and restore borrowed symbol transforms on release instead of modifying shared asset materials.
 */
export class InteractionMarker {
  readonly group = new THREE.Group();
  private target: THREE.Object3D | null = null;
  private requestedTarget: THREE.Object3D | null = null;
  private requestedSymbols: readonly THREE.Object3D[] = NO_SYMBOLS;
  private progress = 0;
  private lastTime: number | null = null;
  private readonly anchor = new THREE.Vector3();
  private readonly position = new THREE.Vector3();
  private symbols: readonly THREE.Object3D[] = NO_SYMBOLS;
  private readonly symbolState = new Map<
    THREE.Object3D,
    { visible: boolean; scale: THREE.Vector3 }
  >();

  constructor(scene: THREE.Scene) {
    this.group.name = 'world-interaction-marker';
    const outline = new THREE.Mesh(
      new THREE.ConeGeometry(0.21, 0.45, 4),
      new THREE.MeshBasicMaterial({
        color: 0x172033,
        transparent: true,
        depthTest: false,
        depthWrite: false,
        fog: false,
      }),
    );
    const arrow = new THREE.Mesh(
      new THREE.ConeGeometry(0.16, 0.34, 4),
      new THREE.MeshBasicMaterial({
        color: 0xffd23f,
        transparent: true,
        depthTest: false,
        depthWrite: false,
        fog: false,
      }),
    );
    outline.rotation.x = arrow.rotation.x = Math.PI;
    outline.renderOrder = 1000;
    arrow.renderOrder = 1001;
    this.group.add(outline, arrow);
    this.group.visible = false;
    scene.add(this.group);
  }

  /** Request a destination. With reduced motion, apply the same final state immediately. */
  setTarget(
    target: THREE.Object3D | null,
    symbols: readonly THREE.Object3D[] = NO_SYMBOLS,
    animate = false,
  ): void {
    const nextSymbols = target ? symbols : NO_SYMBOLS;
    this.requestedTarget = target;
    this.requestedSymbols = nextSymbols;
    if (!animate) {
      this.activate(target, nextSymbols);
      this.progress = target ? 1 : 0;
      this.lastTime = null;
      this.render(0, false);
    } else if (!this.target && target) {
      this.activate(target, nextSymbols);
      this.progress = 0;
      this.lastTime = null;
      this.render(0, true);
    }
  }

  update(t: number, animate: boolean): void {
    const selected = this.target === this.requestedTarget && this.symbols === this.requestedSymbols;
    if (!animate) {
      this.activate(this.requestedTarget, this.requestedSymbols);
      this.progress = this.target ? 1 : 0;
    } else {
      // Use the world's monotonic clock, not a fresh zero on each proximity notification.
      const delta = this.lastTime === null ? 0 : Math.max(0, t - this.lastTime);
      this.progress = THREE.MathUtils.clamp(
        this.progress + ((selected ? 1 : -1) * delta) / TRANSITION_SECONDS,
        0,
        1,
      );
      if (!selected && this.progress === 0) {
        this.activate(this.requestedTarget, this.requestedSymbols);
      }
    }
    this.lastTime = t;
    this.render(t, animate);
  }

  private activate(target: THREE.Object3D | null, symbols: readonly THREE.Object3D[]): void {
    if (target === this.target && symbols === this.symbols) return;
    // Symbols belong to the scene, not this marker. Restore their exact visibility and scale.
    for (const [symbol, state] of this.symbolState) {
      symbol.visible = state.visible;
      symbol.scale.copy(state.scale);
    }
    this.symbolState.clear();
    this.target = target;
    this.symbols = symbols;
    this.anchor.set(0, 0, 0);
    if (!target) return;
    for (const symbol of symbols) {
      this.symbolState.set(symbol, { visible: symbol.visible, scale: symbol.scale.clone() });
    }
    target.updateWorldMatrix(true, true);
    const bounds = new THREE.Box3().setFromObject(target, true);
    if (!bounds.isEmpty()) {
      bounds.getCenter(this.anchor);
      this.anchor.y = bounds.max.y;
      // Store a local anchor so moving, rotating or scaling the target keeps the arrow attached.
      target.worldToLocal(this.anchor);
    }
  }

  private render(t: number, animate: boolean): void {
    this.group.visible = false;
    if (!this.target) return;
    for (let parent: THREE.Object3D | null = this.target; parent; parent = parent.parent)
      if (!parent.visible) return;

    // Two halves keep the original symbol and the triangle from occupying the same space.
    const symbolScale = 1 - THREE.MathUtils.smoothstep(this.progress, 0, 0.5);
    const arrowScale = THREE.MathUtils.smoothstep(this.progress, 0.5, 1);
    for (const [symbol, state] of this.symbolState) {
      symbol.visible = state.visible && symbolScale > 0;
      symbol.scale.copy(state.scale).multiplyScalar(symbolScale);
    }
    this.target.localToWorld(this.position.copy(this.anchor));
    this.group.position.copy(this.position);
    this.group.position.y += 0.45 + (animate ? Math.sin(t * 3) * 0.06 : 0);
    this.group.scale.setScalar(arrowScale);
    for (const child of this.group.children) {
      if (child instanceof THREE.Mesh)
        (child.material as THREE.MeshBasicMaterial).opacity = arrowScale;
    }
    this.group.visible = arrowScale > 0;
  }

  dispose(): void {
    this.setTarget(null);
    this.group.removeFromParent();
    this.group.traverse(o => {
      if (o instanceof THREE.Mesh) {
        (o.geometry as THREE.BufferGeometry).dispose();
        (o.material as THREE.Material).dispose();
      }
    });
    this.group.clear();
  }
}
