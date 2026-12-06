import type * as Three from 'three';

import { createFlyingOwl, enhancePetMaterial, ProceduralAnimTick } from './help-mascot.scene';

interface StubMaterial {
  name: string;
  color: { hex: number; setHex(value: number): void };
  emissive: { hex: number; setHex(value: number): void };
  emissiveIntensity: number;
  roughness: number;
  metalness: number;
  transparent: boolean;
  opacity: number;
  needsUpdate: boolean;
  side?: number;
  clone(): StubMaterial;
}

function makeStubMaterial(color = 0x000000, roughness = 0.5, metalness = 0.1): StubMaterial {
  const mat: StubMaterial = {
    name: '',
    color: {
      hex: color,
      setHex(value: number): void {
        this.hex = value;
      },
    },
    emissive: {
      hex: 0x000000,
      setHex(value: number): void {
        this.hex = value;
      },
    },
    emissiveIntensity: 0,
    roughness,
    metalness,
    transparent: false,
    opacity: 1,
    needsUpdate: false,
    clone(): StubMaterial {
      const copy = makeStubMaterial(mat.color.hex, mat.roughness, mat.metalness);
      copy.name = mat.name;
      copy.emissive.hex = mat.emissive.hex;
      copy.emissiveIntensity = mat.emissiveIntensity;
      copy.transparent = mat.transparent;
      copy.opacity = mat.opacity;
      return copy;
    },
  };
  return mat;
}

interface StubNode {
  name: string;
  isMesh?: boolean;
  material?: StubMaterial | StubMaterial[];
  children: StubNode[];
  userData: Record<string, unknown>;
  position: { x: number; y: number; z: number; set(x: number, y: number, z: number): void };
  rotation: { x: number; y: number; z: number };
  scale: { x: number; y: number; z: number; set(x: number, y: number, z: number): void };
  add(child: StubNode): void;
  traverse(cb: (node: StubNode) => void): void;
}

function makeStubNode(isMesh = false, material?: StubMaterial): StubNode {
  const node: StubNode = {
    name: '',
    isMesh,
    material,
    children: [],
    userData: {},
    position: {
      x: 0,
      y: 0,
      z: 0,
      set(x: number, y: number, z: number): void {
        this.x = x;
        this.y = y;
        this.z = z;
      },
    },
    rotation: { x: 0, y: 0, z: 0 },
    scale: {
      x: 1,
      y: 1,
      z: 1,
      set(x: number, y: number, z: number): void {
        this.x = x;
        this.y = y;
        this.z = z;
      },
    },
    add(child: StubNode): void {
      this.children.push(child);
    },
    traverse(cb: (n: StubNode) => void): void {
      cb(this);
      for (const child of this.children) child.traverse(cb);
    },
  };
  return node;
}

/** Lightweight Three stub so unit tests run without bundling WebGL / three.js into jsdom. */
function fakeThree(): typeof Three {
  class Group implements StubNode {
    name = '';
    children: StubNode[] = [];
    userData: Record<string, unknown> = {};
    position = makeStubNode().position;
    rotation = makeStubNode().rotation;
    scale = makeStubNode().scale;
    add(child: StubNode): void {
      this.children.push(child);
    }
    traverse(cb: (n: StubNode) => void): void {
      cb(this);
      for (const child of this.children) child.traverse(cb);
    }
  }
  class Mesh extends Group {
    isMesh = true;
    material: StubMaterial;
    constructor(_geo: unknown, mat: StubMaterial) {
      super();
      this.material = mat;
    }
  }
  class MeshStandardMaterial {
    constructor(opts: { color?: number; roughness?: number; metalness?: number } = {}) {
      return makeStubMaterial(opts.color ?? 0, opts.roughness ?? 0.5, opts.metalness ?? 0.1);
    }
  }
  class MeshBasicMaterial {
    constructor(opts: { color?: number } = {}) {
      return makeStubMaterial(opts.color ?? 0);
    }
  }
  class DummyGeometry {}
  class Shape {
    moveTo(): void {
      return undefined;
    }
    lineTo(): void {
      return undefined;
    }
    quadraticCurveTo(): void {
      return undefined;
    }
    closePath(): void {
      return undefined;
    }
  }
  return {
    Group,
    Mesh,
    MeshStandardMaterial,
    MeshBasicMaterial,
    SphereGeometry: DummyGeometry,
    ConeGeometry: DummyGeometry,
    CircleGeometry: DummyGeometry,
    ShapeGeometry: DummyGeometry,
    Shape,
    DoubleSide: 2,
  } as unknown as typeof Three;
}

describe('help mascot scene helpers', () => {
  describe('createFlyingOwl', () => {
    it('builds the procedural owl with an updateAnim hook that respects flapBoost and lookFixed', () => {
      const owl = createFlyingOwl(fakeThree());
      const tick = owl.userData['updateAnim'] as ProceduralAnimTick | undefined;

      expect(owl.name).toBe('pet_owl');
      expect(typeof tick).toBe('function');

      owl.userData['flapBoost'] = 1.9;
      owl.userData['lookFixed'] = 0.5;
      tick!(1.2, 0.05);

      expect(owl.userData['lookTarget']).toBe(0.5);
    });
  });

  describe('enhancePetMaterial', () => {
    it('paints robot variant A in blue and variant B in red without mutating the source material', () => {
      const source = makeStubMaterial(0x000000);
      source.name = 'Robot_Main';
      const meshA = makeStubNode(true, source);
      const meshB = makeStubNode(true, source);

      enhancePetMaterial('robot', meshA as unknown as Three.Object3D, 'A');
      enhancePetMaterial('robot', meshB as unknown as Three.Object3D, 'B');

      expect(source.color.hex).toBe(0x000000);
      expect((meshA.material as StubMaterial).color.hex).toBe(0x3b82f6);
      expect((meshB.material as StubMaterial).color.hex).toBe(0xef4444);
    });

    it('makes ghost primary material translucent so MaterialFade can fade it', () => {
      const mat = makeStubMaterial(0x000000);
      mat.name = 'Ghost_Primary';
      const mesh = makeStubNode(true, mat);

      enhancePetMaterial('ghost', mesh as unknown as Three.Object3D);

      const enhanced = mesh.material as StubMaterial;
      expect(enhanced.transparent).toBe(true);
      expect(enhanced.opacity).toBeCloseTo(0.9);
    });
  });
});
