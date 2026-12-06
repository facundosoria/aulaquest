import * as THREE from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { buildLavaScenery } from './lava-scenery';

const footprint = Array.from({ length: 21 }, (_, i) => ({ x: i * 2 - 20, z: 0 }));

describe('volcanic landscape', () => {
  afterEach(() => vi.restoreAllMocks());

  it('keeps every terrace wall ascending even when its summit is below zero', () => {
    const scenery = buildLavaScenery({
      cx: 0,
      cz: 0,
      radius: 24,
      tileSize: 2,
      footprint,
      land: footprint,
    });
    let negativeSummits = 0;
    for (const terrace of scenery.group.getObjectByName('lava-terraces')!.children) {
      const positions = (terrace as THREE.Mesh).geometry.getAttribute('position');
      // Six vertices per segment join consecutive rings, including the planar summit cap.
      const segments = 32;
      if (positions.getY(5 * segments * 6) < 0) negativeSummits++;
      for (let band = 0; band < 6; band++) {
        for (let segment = 0; segment < segments; segment++) {
          const start = (band * segments + segment) * 6;
          expect(positions.getY(start + 2)).toBeGreaterThanOrEqual(positions.getY(start));
        }
      }
    }
    expect(negativeSummits).toBeGreaterThan(0);
    scenery.dispose();
  });

  it('animates particles without rewriting static vertex or instance buffers', () => {
    const scenery = buildLavaScenery({
      cx: 0,
      cz: 0,
      radius: 24,
      tileSize: 2,
      footprint,
      land: footprint,
    });
    const smoke = scenery.group.getObjectByName('lava-fumaroles') as THREE.InstancedMesh;
    const embers = scenery.group.getObjectByName('lava-ash-and-embers') as THREE.Points;
    const positions = embers.geometry.getAttribute('position') as THREE.BufferAttribute;
    const before = positions.array.slice();
    const emberVersion = positions.version;
    const smokeVersion = smoke.instanceMatrix.version;
    scenery.update(1, false);
    scenery.update(2, false);
    expect(positions.version).toBe(emberVersion);
    expect(positions.array).toEqual(before);
    expect(smoke.instanceMatrix.version).toBe(smokeVersion);
    expect(scenery.surface.uniforms['uTime'].value).toBe(3);
    for (const material of [smoke.material, embers.material] as THREE.Material[]) {
      const shader = {
        uniforms: {},
        vertexShader: '#include <begin_vertex>',
        fragmentShader: '',
      } as Parameters<THREE.Material['onBeforeCompile']>[0];
      material.onBeforeCompile(shader, {} as THREE.WebGLRenderer);
      expect(shader.uniforms['uTime']).toBe(scenery.surface.uniforms['uTime']);
      expect(shader.vertexShader).toContain('vec3 transformed');
      expect(shader.vertexShader).toContain('uTime *');
      expect(shader.vertexShader).not.toContain('#include <begin_vertex>');
    }
    expect(smoke.geometry.getAttribute('aEmitter').count).toBe(smoke.count);
    expect(embers.geometry.getAttribute('aEmber').count).toBe(positions.count);
    scenery.dispose();
  });

  it.each([8, 45, 90])(
    'keeps cliffs clear of translated, branching terrain at radius %s',
    radius => {
      const points = footprint.flatMap(p => [
        { x: p.x + 52, z: -28 },
        { x: 52, z: p.x - 28 },
      ]);
      const scenery = buildLavaScenery({
        cx: 52,
        cz: -28,
        radius,
        tileSize: 2,
        footprint: points,
        land: points,
      });
      scenery.group.updateMatrixWorld(true);
      const terraces = scenery.group.getObjectByName('lava-terraces')!;
      expect(terraces.children.length).toBeGreaterThan(0);
      for (const terrace of terraces.children) {
        const center = terrace.getWorldPosition(new THREE.Vector3());
        const geometry = (terrace as THREE.Mesh<THREE.BufferGeometry>).geometry;
        const vertices = geometry.getAttribute('position');
        let horizontalRadius = 0;
        for (let i = 0; i < vertices.count; i++)
          horizontalRadius = Math.max(
            horizontalRadius,
            Math.hypot(vertices.getX(i), vertices.getZ(i)),
          );
        for (const point of points) {
          expect(Math.hypot(point.x - center.x, point.z - center.z)).toBeGreaterThan(
            horizontalRadius + 1.1,
          );
        }
      }
      const foundation = scenery.group.getObjectByName('lava-foundations')!;
      expect(new THREE.Box3().setFromObject(foundation).max.y).toBeLessThan(0);
      scenery.dispose();
    },
  );

  it('creates deterministic scenery without changing caller-owned terrain points', () => {
    const options = { cx: 0, cz: 0, radius: 24, tileSize: 2, footprint, land: footprint };
    const snapshot = structuredClone(footprint);
    const first = buildLavaScenery(options);
    const second = buildLavaScenery(options);
    const firstTerraces = first.group.getObjectByName('lava-terraces')!;
    const secondTerraces = second.group.getObjectByName('lava-terraces')!;
    expect(firstTerraces.children.length).toBe(secondTerraces.children.length);
    firstTerraces.children.forEach((object, i) => {
      const a = object as THREE.Mesh;
      const b = secondTerraces.children[i] as THREE.Mesh;
      expect(a.position.toArray()).toEqual(b.position.toArray());
      expect(a.geometry.getAttribute('position').array).toEqual(
        b.geometry.getAttribute('position').array,
      );
    });
    expect(footprint).toEqual(snapshot);
    first.dispose();
    second.dispose();
  });

  it('keeps scenery cosmetic: raycasts cannot select the sky, cliffs, creatures or particles', () => {
    const scenery = buildLavaScenery({
      cx: 0,
      cz: 0,
      radius: 24,
      tileSize: 2,
      footprint,
      land: footprint,
    });
    scenery.group.updateMatrixWorld(true);
    const ray = new THREE.Raycaster(new THREE.Vector3(0, 30, 0), new THREE.Vector3(0, -1, 0));
    expect(ray.intersectObject(scenery.group, true)).toEqual([]);
    expect(scenery.group.getObjectByName('lava-details')!.children.length).toBeLessThanOrEqual(3);
    scenery.dispose();
  });

  it('releases every reachable geometry, material and instance buffer once', () => {
    const scenery = buildLavaScenery({
      cx: 0,
      cz: 0,
      radius: 24,
      tileSize: 2,
      footprint,
      land: footprint,
    });
    const resources = new Set<
      THREE.BufferGeometry | THREE.Material | THREE.InstancedMesh | THREE.PointLight
    >([scenery.glow]);
    scenery.group.traverse(object => {
      if (object instanceof THREE.Mesh || object instanceof THREE.Points) {
        resources.add(object.geometry as THREE.BufferGeometry);
        const materials = object.material as THREE.Material | THREE.Material[];
        (Array.isArray(materials) ? materials : [materials]).forEach(material =>
          resources.add(material),
        );
      }
      if (object instanceof THREE.InstancedMesh) resources.add(object);
    });
    const releases = [...resources].map(resource => vi.spyOn(resource, 'dispose'));
    scenery.dispose();
    scenery.dispose();
    releases.forEach(release => expect(release).toHaveBeenCalledOnce());
  });

  it('does not share animation state or owned resources between worlds', () => {
    const options = { cx: 0, cz: 0, radius: 24, tileSize: 2, footprint, land: footprint };
    const first = buildLavaScenery(options);
    const second = buildLavaScenery(options);
    const release = vi.spyOn(second.surface, 'dispose');
    first.update(1, false);
    expect(second.surface.uniforms['uTime'].value).toBe(0);
    first.dispose();
    expect(release).not.toHaveBeenCalled();
    second.update(2, false);
    expect(second.surface.uniforms['uTime'].value).toBe(2);
    second.dispose();
  });

  it('freezes particle uploads for reduced motion and rejects invalid frame deltas', () => {
    const scenery = buildLavaScenery({
      cx: 0,
      cz: 0,
      radius: 24,
      tileSize: 2,
      footprint,
      land: footprint,
    });
    const smoke = scenery.group.getObjectByName('lava-fumaroles') as THREE.InstancedMesh;
    const embers = scenery.group.getObjectByName('lava-ash-and-embers') as THREE.Points;
    scenery.update(1, false);
    const smokeVersion = smoke.instanceMatrix.version;
    const positions = embers.geometry.getAttribute('position') as THREE.BufferAttribute;
    const emberVersion = positions.version;
    const snapshot = positions.array.slice();
    scenery.update(5, true);
    for (const dt of [-1, 0, NaN, Infinity]) scenery.update(dt, false);
    expect(smoke.instanceMatrix.version).toBe(smokeVersion);
    expect(positions.version).toBe(emberVersion);
    expect(positions.array).toEqual(snapshot);
    scenery.update(0.5, false);
    expect(scenery.surface.uniforms['uTime'].value).toBe(1.5);
    scenery.dispose();
  });

  it('releases already-owned GPU resources if terrain construction fails', () => {
    const failure = new Error('terrain allocation failed');
    const normals = THREE.BufferGeometry.prototype.computeVertexNormals;
    const geometryDispose = vi.spyOn(THREE.BufferGeometry.prototype, 'dispose');
    const materialDispose = vi.spyOn(THREE.Material.prototype, 'dispose');
    vi.spyOn(THREE.BufferGeometry.prototype, 'computeVertexNormals').mockImplementation(function (
      this: THREE.BufferGeometry,
    ): void {
      if (this.getAttribute('color')) throw failure;
      normals.call(this);
    });
    expect(() =>
      buildLavaScenery({ cx: 0, cz: 0, radius: 24, tileSize: 2, footprint, land: footprint }),
    ).toThrow(failure);
    expect(geometryDispose).toHaveBeenCalled();
    expect(materialDispose).toHaveBeenCalled();
    expect(new Set(materialDispose.mock.contexts).size).toBe(materialDispose.mock.calls.length);
  });

  it('exposes enough camera depth to retain the sky from the edge of a large map', () => {
    const scenery = buildLavaScenery({
      cx: 0,
      cz: 0,
      radius: 90,
      tileSize: 2,
      footprint: [],
      land: [],
    });
    const sky = scenery.group.getObjectByName('lava-sky') as THREE.Mesh<THREE.SphereGeometry>;
    const requiredDepth = sky.geometry.parameters.radius + 90;
    expect((scenery as unknown as { cameraFar: number }).cameraFar).toBeGreaterThan(requiredDepth);
    scenery.dispose();
  });
  it('builds a surrounding landscape with real height differences without covering the route', () => {
    const scenery = buildLavaScenery({
      cx: 0,
      cz: 0,
      radius: 24,
      tileSize: 2,
      footprint,
      land: footprint,
    });
    const mesas = scenery.group.getObjectByName('lava-terraces')!;
    expect(mesas.children.length).toBeGreaterThan(10);
    for (const mesa of mesas.children) {
      const bounds = new THREE.Box3().setFromObject(mesa);
      for (const point of footprint) {
        expect(bounds.containsPoint(new THREE.Vector3(point.x, 0.5, point.z))).toBe(false);
      }
    }
    expect(scenery.group.getObjectByName('lava-falls')!.children.length).toBeGreaterThan(3);
    expect(scenery.group.getObjectByName('lava-volcanoes')!.children.length).toBeGreaterThan(2);
    expect(scenery.group.getObjectByName('lava-sky')).toBeDefined();
    expect(new THREE.Box3().setFromObject(scenery.group).min.y).toBeLessThan(-5);
    scenery.dispose();
  });

  it('pauses animated lava and particles under reduced motion and ignores updates after disposal', () => {
    const scenery = buildLavaScenery({
      cx: 15,
      cz: -8,
      radius: 20,
      tileSize: 2,
      footprint: [],
      land: [],
    });
    scenery.update(1, false);
    const material = scenery.surface;
    const time = material.uniforms['uTime'].value as number;
    scenery.update(4, true);
    expect(material.uniforms['uTime'].value).toBe(time);
    const release = vi.spyOn(material, 'dispose');
    const scene = new THREE.Scene();
    scene.add(scenery.group);
    scenery.dispose();
    scenery.dispose();
    expect(release).toHaveBeenCalledOnce();
    expect(scene.children).toHaveLength(0);
    scenery.update(10, false);
    expect(material.uniforms['uTime'].value).toBe(time);
  });
});
