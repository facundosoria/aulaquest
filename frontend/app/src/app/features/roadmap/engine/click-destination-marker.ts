import * as THREE from 'three';
import { mergeGeometries } from 'three/examples/jsm/utils/BufferGeometryUtils.js';

const LIFETIME = 0.7;

/** Cross-sections keep the arrowhead sharp while giving the long face enough segments to bend. */
function arrowRibbon(): THREE.BufferGeometry {
  const sections = [
    [0.1, 0.002],
    [0.15, 0.033],
    [0.2, 0.066],
    [0.25, 0.1],
    [0.3, 0.133],
    [0.35, 0.167],
    [0.38, 0.19],
    [0.381, 0.065],
    [0.43, 0.065],
    [0.48, 0.065],
    [0.53, 0.065],
    [0.58, 0.065],
    [0.63, 0.065],
    [0.68, 0.065],
  ];
  const vertices: number[] = [];
  type Point = [number, number, number];
  const quad = (a: Point, b: Point, c: Point, d: Point): void => {
    vertices.push(...a, ...b, ...c, ...c, ...b, ...d);
  };
  const geometry = new THREE.BufferGeometry();
  const halfThickness = 0.009;
  for (let material = 0; material < 2; material++) {
    const start = vertices.length / 3;
    for (let i = 1; i < sections.length; i++) {
      const [z0, w0] = sections[i - 1],
        [z1, w1] = sections[i];
      const h = halfThickness;
      if (material === 0) {
        quad([-w0, h, z0], [-w1, h, z1], [w0, h, z0], [w1, h, z1]);
        quad([-w0, -h, z0], [w0, -h, z0], [-w1, -h, z1], [w1, -h, z1]);
      } else {
        quad([-w0, -h, z0], [-w1, -h, z1], [-w0, h, z0], [-w1, h, z1]);
        quad([w0, -h, z0], [w0, h, z0], [w1, -h, z1], [w1, h, z1]);
      }
    }
    if (material === 1) {
      const [front, frontWidth] = sections[0],
        [back, backWidth] = sections[sections.length - 1];
      const h = halfThickness;
      quad(
        [-frontWidth, -h, front],
        [-frontWidth, h, front],
        [frontWidth, -h, front],
        [frontWidth, h, front],
      );
      quad(
        [-backWidth, -h, back],
        [backWidth, -h, back],
        [-backWidth, h, back],
        [backWidth, h, back],
      );
    }
    geometry.addGroup(start, vertices.length / 3 - start, material);
  }
  geometry.setAttribute('position', new THREE.Float32BufferAttribute(vertices, 3));
  geometry.computeVertexNormals();
  return geometry;
}

/** Curved ribbons curl down into a movement click; one reusable mesh and two draw calls. */
export class ClickDestinationMarker {
  readonly mesh: THREE.Mesh<THREE.BufferGeometry, THREE.MeshStandardMaterial[]>;
  private readonly destination: THREE.Mesh<THREE.BufferGeometry, THREE.MeshBasicMaterial[]>;
  private readonly positions: THREE.Float32BufferAttribute;
  private readonly base: Float32Array;
  private readonly directions: Float32Array;
  private readonly normals: THREE.Float32BufferAttribute;
  private readonly baseNormals: Float32Array;
  private started = 0;
  private active = false;
  private disposed = false;

  constructor(
    scene: THREE.Scene,
    private readonly ground: (x: number, z: number) => number,
  ) {
    const arrowGeometry = arrowRibbon();
    const source = arrowGeometry.getAttribute('position'),
      normal = arrowGeometry.getAttribute('normal');
    const vertices: number[] = [],
      normals: number[] = [],
      directions: number[] = [];
    const geometry = new THREE.BufferGeometry();
    // Batch the bright ribbon faces and their darker thin edges into two draw calls.
    for (let material = 0; material < 2; material++) {
      const start = vertices.length / 3;
      for (let arrow = 0; arrow < 4; arrow++) {
        const a = (arrow * Math.PI) / 2,
          cos = Math.cos(a),
          sin = Math.sin(a);
        for (const group of arrowGeometry.groups.filter(g => g.materialIndex === material)) {
          for (let i = group.start; i < group.start + group.count; i++) {
            vertices.push(
              source.getX(i) * cos - source.getZ(i) * sin,
              source.getY(i),
              source.getX(i) * sin + source.getZ(i) * cos,
            );
            normals.push(
              normal.getX(i) * cos - normal.getZ(i) * sin,
              normal.getY(i),
              normal.getX(i) * sin + normal.getZ(i) * cos,
            );
            directions.push(-sin, cos);
          }
        }
      }
      geometry.addGroup(start, vertices.length / 3 - start, material);
    }
    arrowGeometry.dispose();
    this.base = new Float32Array(vertices);
    this.directions = new Float32Array(directions);
    this.baseNormals = new Float32Array(normals);
    this.positions = new THREE.Float32BufferAttribute(this.base.slice(), 3);
    this.normals = new THREE.Float32BufferAttribute(this.baseNormals.slice(), 3);
    geometry.setAttribute('position', this.positions);
    geometry.setAttribute('normal', this.normals);
    const materials = [0xff3030, 0x8e101e].map(
      (color, i) =>
        new THREE.MeshStandardMaterial({
          color,
          emissive: color,
          emissiveIntensity: i ? 0.25 : 0.9,
          roughness: 0.65,
          toneMapped: false,
          transparent: true,
          depthWrite: false,
          polygonOffset: true,
          polygonOffsetFactor: -2,
          polygonOffsetUnits: -2,
        }),
    );
    this.mesh = new THREE.Mesh(geometry, materials);
    this.mesh.name = 'world-click-marker';
    this.mesh.renderOrder = 45;
    this.mesh.visible = false;
    const outline = new THREE.RingGeometry(0.29, 0.4, 32).rotateX(-Math.PI / 2);
    const fill = new THREE.RingGeometry(0.315, 0.375, 32).rotateX(-Math.PI / 2);
    const ring = mergeGeometries([outline, fill], true);
    outline.dispose();
    fill.dispose();
    this.destination = new THREE.Mesh(
      ring,
      [0x431114, 0xff4545].map(
        color =>
          new THREE.MeshBasicMaterial({
            color,
            transparent: true,
            depthWrite: false,
            toneMapped: false,
            polygonOffset: true,
            polygonOffsetFactor: -2,
            polygonOffsetUnits: -2,
          }),
      ),
    );
    this.destination.name = 'world-click-destination';
    this.destination.renderOrder = 44;
    this.mesh.add(this.destination);
    scene.add(this.mesh);
  }

  show(x: number, z: number, t: number): void {
    this.started = t;
    this.active = true;
    this.mesh.position.set(x, 0, z);
    this.mesh.visible = true;
    this.mesh.material.forEach(m => {
      m.opacity = 1;
    });
    this.destination.visible = true;
    this.destination.material.forEach(m => {
      m.opacity = 1;
    });
    const ring = this.destination.geometry.getAttribute('position');
    for (let i = 0; i < ring.count; i++)
      ring.setY(i, this.ground(x + ring.getX(i), z + ring.getZ(i)) + 0.055);
    ring.needsUpdate = true;
    this.destination.geometry.computeBoundingSphere();
    this.paint(0);
  }

  update(t: number, animate: boolean): void {
    if (!this.active) return;
    const elapsed = Math.max(0, t - this.started);
    if (elapsed >= LIFETIME) {
      this.active = false;
      this.mesh.visible = false;
      this.destination.visible = false;
      return;
    }
    const progress = elapsed / LIFETIME;
    if (animate) this.paint(1 - Math.pow(1 - progress, 3));
    const opacity = animate ? 1 - Math.max(0, progress - 0.5) * 2 : 1;
    this.mesh.material.forEach(m => {
      m.opacity = opacity;
    });
    this.destination.material.forEach(m => {
      m.opacity = opacity;
    });
  }

  private paint(inward: number): void {
    const radius = 0.95 - 0.57 * inward,
      height = 0.72 - 0.32 * inward;
    const bend = 1.1 + 0.4 * inward,
      tip = 0.45 - 0.43 * inward;
    for (let i = 0; i < this.positions.count; i++) {
      const dx = this.directions[i * 2],
        dz = this.directions[i * 2 + 1];
      const across = this.base[i * 3] * dz - this.base[i * 3 + 2] * dx;
      const along = this.base[i * 3] * dx + this.base[i * 3 + 2] * dz;
      const angle = bend * Math.max(0, Math.min(1, (along - 0.1) / 0.58));
      const sin = Math.sin(angle),
        cos = Math.cos(angle);
      const radial = tip + radius * (1 - cos);
      const x = across * dz + radial * dx,
        z = -across * dx + radial * dz;
      const y =
        this.base[i * 3 + 1] +
        height * sin +
        this.ground(this.mesh.position.x + x, this.mesh.position.z + z) +
        0.045;
      this.positions.setXYZ(i, x, y, z);
      // Transform the normals with the changing arc, so highlights follow the bend too.
      const nx = this.baseNormals[i * 3],
        ny = this.baseNormals[i * 3 + 1],
        nz = this.baseNormals[i * 3 + 2];
      const acrossNormal = nx * dz - nz * dx;
      const radialNormal =
        (nx * dx + nz * dz - (ny * height * bend * cos) / 0.58) /
        Math.max(0.02, (radius * bend * sin) / 0.58);
      const length = Math.hypot(acrossNormal, ny, radialNormal);
      this.normals.setXYZ(
        i,
        (acrossNormal * dz + radialNormal * dx) / length,
        ny / length,
        (-acrossNormal * dx + radialNormal * dz) / length,
      );
    }
    this.positions.needsUpdate = true;
    this.normals.needsUpdate = true;
    this.mesh.geometry.computeBoundingSphere();
  }

  dispose(): void {
    if (this.disposed) return;
    this.disposed = true;
    this.active = false;
    this.mesh.removeFromParent();
    this.mesh.geometry.dispose();
    this.mesh.material.forEach(m => m.dispose());
    this.destination.geometry.dispose();
    this.destination.material.forEach(m => m.dispose());
  }
}
