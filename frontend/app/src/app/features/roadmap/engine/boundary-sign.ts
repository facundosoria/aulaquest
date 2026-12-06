import * as THREE from 'three';

import type { NodeBoundary } from '../data-access/roadmap/roadmap.models';

/** Width and height of the board, in world units (a hex tile is about 2 wide). */
const BOARD_WIDTH = 1.15;
const BOARD_HEIGHT = 0.62;
const BOARD_DEPTH = 0.08;
/** Height of the board's centre above the ground. */
const BOARD_Y = 1.05;
const POST_HEIGHT = 1.4;

// ui-review: colors of a 3D mesh and of the canvas painted on it (in-game scenery, not UI theme
// tokens): Three.js and the 2D canvas take literal colors and cannot read CSS variables.
const WOOD = 0x8b5a2b;
const WOOD_DARK = 0x5c3a1a;
/** Board face: parchment for the start, a warm gold for the end of the unit. */
const FACE: Record<NodeBoundary, string> = { start: '#f4e4c1', end: '#f7d774' };
const INK = '#3b2412';

/** What a start or end sign shows and the node of the route it stands next to. */
export interface BoundarySignSpec {
  /** Name of the start or end node, painted on the board. */
  readonly label: string;
  /** Node the sign is tied to: the first of the route for the start, the last for the end. */
  readonly anchorId?: string;
}

/**
 * Wooden sign of the start or the end of a unit (HU-64): a post with a board that carries the
 * node's name. It is built from primitives, so it looks the same in every biome and needs no model.
 * The text is the name the teacher gave the start or end node, never another node's.
 */
export class BoundarySign {
  readonly group = new THREE.Group();
  private readonly disposables: { dispose(): void }[] = [];

  constructor(
    readonly boundary: NodeBoundary,
    label: string,
  ) {
    this.group.name = `world-boundary-sign-${boundary}`;
    const wood = this.track(new THREE.MeshStandardMaterial({ color: WOOD, roughness: 0.85 }));
    const woodDark = this.track(
      new THREE.MeshStandardMaterial({ color: WOOD_DARK, roughness: 0.9 }),
    );

    // Two posts just outside the board's edges, like a road sign: a single post in the middle
    // would cross the painted name on one of its faces.
    const postGeometry = this.track(new THREE.CylinderGeometry(0.05, 0.06, POST_HEIGHT, 8));
    const posts = [-1, 1].map(side => {
      const post = new THREE.Mesh(postGeometry, woodDark);
      post.position.set(side * (BOARD_WIDTH / 2 + 0.03), POST_HEIGHT / 2, 0);
      return post;
    });

    const board = new THREE.Mesh(
      this.track(new THREE.BoxGeometry(BOARD_WIDTH, BOARD_HEIGHT, BOARD_DEPTH)),
      wood,
    );
    board.position.y = BOARD_Y;

    this.group.add(...posts, board);
    const face = this.faceMaterial(label);
    if (face) {
      const plane = this.track(new THREE.PlaneGeometry(BOARD_WIDTH * 0.92, BOARD_HEIGHT * 0.86));
      // The same face on both sides, so the name reads from wherever the student comes.
      const front = new THREE.Mesh(plane, face);
      front.position.set(0, BOARD_Y, BOARD_DEPTH / 2 + 0.002);
      const back = new THREE.Mesh(plane, face);
      back.position.set(0, BOARD_Y, -BOARD_DEPTH / 2 - 0.002);
      back.rotation.y = Math.PI;
      this.group.add(front, back);
    }
    this.group.traverse(object => {
      if ((object as THREE.Mesh).isMesh) {
        object.castShadow = true;
        object.receiveShadow = true;
      }
    });
  }

  /** Frees the geometry, materials and texture of the sign; the caller removes it from the scene. */
  dispose(): void {
    this.group.removeFromParent();
    for (const item of this.disposables) item.dispose();
    this.disposables.length = 0;
  }

  /** The board's face with the name painted on it; null where there is no 2D canvas (tests). */
  private faceMaterial(label: string): THREE.MeshStandardMaterial | null {
    const canvas = typeof document === 'undefined' ? null : document.createElement('canvas');
    const ctx = canvas?.getContext('2d') ?? null;
    if (!canvas || !ctx) return null;
    canvas.width = 512;
    canvas.height = 276;
    ctx.fillStyle = FACE[this.boundary];
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    ctx.fillStyle = INK;
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    const text = label.trim();
    let size = 72;
    ctx.font = `bold ${size}px sans-serif`;
    // Shrink long names until they fit the board instead of cutting them.
    while (size > 28 && ctx.measureText(text).width > canvas.width * 0.88) {
      size -= 4;
      ctx.font = `bold ${size}px sans-serif`;
    }
    ctx.fillText(text, canvas.width / 2, canvas.height / 2, canvas.width * 0.92);
    const texture = this.track(new THREE.CanvasTexture(canvas));
    texture.colorSpace = THREE.SRGBColorSpace;
    texture.anisotropy = 4;
    return this.track(new THREE.MeshStandardMaterial({ map: texture, roughness: 0.8 }));
  }

  private track<T extends { dispose(): void }>(item: T): T {
    this.disposables.push(item);
    return item;
  }
}
