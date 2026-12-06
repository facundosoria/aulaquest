import * as THREE from 'three';
import { assertGunslingerRig, poseNativeGunslinger } from './gunslinger-pose';
import { WorldTextures } from './world-3d.textures';
import { disposeModelSkeletons } from './model-resources';

export interface DesertDuel {
  group: THREE.Group;
  duelistA: THREE.Group;
  duelistB: THREE.Group;
  gunA: THREE.Object3D;
  gunB: THREE.Object3D;
  readonly hits: readonly number[];
  readonly misses: number;
  update(dt: number, animate: boolean): void;
  dispose(): void;
}

/** Re-sample only the sole vertices, avoiding stale skinned bounds and expensive whole-body scans. */
function footContact(model: THREE.Group): () => number {
  model.updateMatrixWorld(true);
  const samples: { mesh: THREE.Mesh; index: number; y: number }[] = [];
  const point = new THREE.Vector3();
  const collect = (named: boolean): void =>
    model.traverse(object => {
      const mesh = object as THREE.Mesh;
      if (
        !mesh.isMesh ||
        !mesh.visible ||
        (named && !/leg|shoe|foot|boot|lower.body/i.test(mesh.name))
      )
        return;
      const position = mesh.geometry.getAttribute('position');
      if (!position) return;
      for (let index = 0; index < position.count; index++) {
        mesh.getVertexPosition(index, point).applyMatrix4(mesh.matrixWorld);
        samples.push({ mesh, index, y: point.y });
      }
    });
  collect(true);
  if (!samples.length) collect(false);
  const minimum = samples.reduce((min, sample) => Math.min(min, sample.y), Infinity);
  const sole = samples.filter(sample => sample.y <= minimum + 0.025);
  const fallback = new THREE.Vector3();
  if (!sole.length) {
    const box = new THREE.Box3().setFromObject(model, true);
    if (!box.isEmpty()) {
      box.getCenter(fallback);
      fallback.y = box.min.y;
      model.worldToLocal(fallback);
    }
  }
  return (): number => {
    let y = Infinity;
    for (const { mesh, index } of sole) {
      mesh.getVertexPosition(index, point).applyMatrix4(mesh.matrixWorld);
      y = Math.min(y, point.y);
    }
    return Number.isFinite(y) ? y : point.copy(fallback).applyMatrix4(model.matrixWorld).y;
  };
}

/** Native walking/hit clips with in-place roots; the choreography owns movement and hit detection. */
export function buildDesertDuel(
  duelistA: THREE.Group,
  duelistB: THREE.Group,
  gunA: THREE.Object3D,
  gunB: THREE.Object3D,
  gunScales: readonly number[],
  clips: readonly THREE.AnimationClip[],
  textures: WorldTextures,
  sx: number,
  cx: number,
  cz: number,
  radius: number,
  site = { x: cx - radius * 0.55, z: cz - 7 },
): DesertDuel {
  const group = new THREE.Group();
  group.name = 'desert-duel';
  const resources = new Set<{ dispose(): void }>();
  const mixers = new Map<THREE.AnimationMixer, THREE.Group>();
  let disposed = false;
  const own = <T extends { dispose(): void }>(resource: T): T => {
    resources.add(resource);
    return resource;
  };
  const dispose = (): void => {
    if (disposed) return;
    disposed = true;
    group.removeFromParent();
    mixers.forEach((root, mixer) => {
      mixer.stopAllAction();
      mixer.uncacheRoot(root);
    });
    disposeModelSkeletons([duelistA, duelistB, gunA, gunB]);
    resources.forEach(resource => resource.dispose());
    resources.clear();
    mixers.clear();
  };
  try {
    assertGunslingerRig(duelistA);
    assertGunslingerRig(duelistB);
    const groundY = -0.24;
    // Sites are chosen within the canyon's flat sand apron, whose surface is y = -0.24.
    const centerX = site.x;
    const centerZ = site.z;
    const shadowTexture = own(
      textures.canvasTexture(64, 64, ctx => {
        const gradient = ctx.createRadialGradient(32, 32, 2, 32, 32, 31);
        gradient.addColorStop(0, 'rgba(55, 42, 26, 0.4)');
        gradient.addColorStop(1, 'rgba(55, 42, 26, 0)');
        ctx.fillStyle = gradient;
        ctx.fillRect(0, 0, 64, 64);
      }),
    );
    const shadowGeometry = own(new THREE.PlaneGeometry(sx * 0.45, sx * 0.3));
    shadowGeometry.rotateX(-Math.PI / 2);
    const shadowMaterial = own(
      new THREE.MeshBasicMaterial({
        map: shadowTexture,
        transparent: true,
        depthWrite: false,
        polygonOffset: true,
        polygonOffsetFactor: -1,
        polygonOffsetUnits: -1,
      }),
    );
    const flashGeometry = own(new THREE.IcosahedronGeometry(0.055, 0));
    const flashMaterial = own(new THREE.MeshBasicMaterial({ color: 0xffde83 }));
    const actors = [duelistA, duelistB].map((model, index) => {
      model.updateMatrixWorld(true);
      const height =
        new THREE.Box3().setFromObject(model, true).getSize(new THREE.Vector3()).y || 1;
      model.scale.setScalar((sx * 0.5625) / height);
      model.position.set(centerX, 0, centerZ + (index ? 2.4 : -2.4));
      model.rotation.y = index ? Math.PI : 0;
      group.add(model);
      model.traverse(object => {
        if ((object as THREE.Mesh).isMesh) object.castShadow = object.receiveShadow = true;
      });
      const contact = footContact(model);
      const gun = index ? gunB : gunA;
      const pose = poseNativeGunslinger(model, gun, gunScales[index]);
      const mixer = new THREE.AnimationMixer(model);
      mixers.set(mixer, model);
      const walkClip = clips.find(clip => clip.name === 'Walking_A');
      const hitClip = clips.find(clip => clip.name === 'Hit_A');
      const masked = (clip: THREE.AnimationClip, filter: RegExp): THREE.AnimationClip =>
        new THREE.AnimationClip(
          clip.name,
          clip.duration,
          clip.tracks.filter(track => filter.test(track.name)).map(track => track.clone()),
        );
      const walk = walkClip
        ? mixer.clipAction(masked(walkClip, /^(hips|upperleg|lowerleg|foot|toes)/i)).play()
        : null;
      const hit = hitClip
        ? mixer.clipAction(masked(hitClip, /^(spine|chest|head)\./i)).setLoop(THREE.LoopOnce, 1)
        : null;
      const shadow = new THREE.Mesh(shadowGeometry, shadowMaterial);
      shadow.name = 'gunslinger-contact-shadow';
      shadow.raycast = (): void => undefined;
      group.add(shadow);
      const flash = new THREE.Mesh(flashGeometry, flashMaterial);
      flash.visible = false;
      group.add(flash);
      return {
        model,
        gun,
        pose,
        contact,
        mixer,
        walk,
        hit,
        shadow,
        flash,
        damageTime: 0,
        shots: 0,
        chest: model.getObjectByName('chest') ?? model,
        spine: model.getObjectByName('spine') ?? null,
        spineRest: model.getObjectByName('spine')?.quaternion.clone() ?? null,
        legs: ['l', 'r']
          .map(
            side =>
              model.getObjectByName('upperleg' + side) ?? model.getObjectByName('upperleg.' + side),
          )
          .filter((leg): leg is THREE.Object3D => !!leg)
          .map(bone => ({ bone, native: bone.quaternion.clone() })),
      };
    });
    const hits = [0, 0];
    let misses = 0;
    let elapsed = 0;
    let nextShot = 1;
    let shooter = 0;
    const tracerGeometry = own(
      new THREE.BufferGeometry().setFromPoints([new THREE.Vector3(), new THREE.Vector3()]),
    );
    const tracerMaterial = own(new THREE.LineBasicMaterial({ color: 0xf4d58a }));
    const tracer = new THREE.Line(tracerGeometry, tracerMaterial);
    tracer.visible = false;
    group.add(tracer);
    let shot: {
      shooter: number;
      origin: THREE.Vector3;
      target: THREE.Vector3;
      age: number;
    } | null = null;
    const chestAt = (index: number): THREE.Vector3 =>
      actors[index].chest.getWorldPosition(new THREE.Vector3());
    const step = (dt: number, animate: boolean): void => {
      if (animate) elapsed += dt;
      actors.forEach((actor, index) => {
        const phase = elapsed * 0.85 + index * 1.7;
        actor.model.position.x = centerX + Math.sin(phase) * sx * 0.38;
        actor.model.position.z = centerZ + (index ? 2.4 : -2.4) + Math.sin(phase * 0.7) * sx * 0.12;
        if (animate) {
          // The mixer skips unchanged tracks: remove our previous heading adjustment first.
          actor.legs.forEach(leg => leg.bone.quaternion.copy(leg.native));
          if (actor.walk) actor.walk.timeScale = 0.8;
          actor.mixer.update(dt);
          actor.legs.forEach(leg => leg.native.copy(leg.bone.quaternion));
          actor.damageTime = Math.max(0, actor.damageTime - dt);
          if (!actor.hit && actor.spine && actor.spineRest) {
            actor.spine.quaternion.copy(actor.spineRest);
            actor.spine.rotateX(Math.sin((actor.damageTime / 0.45) * Math.PI) * 0.18);
          }
        }
      });
      actors.forEach((actor, index) => {
        const rival = actors[1 - index].model.position;
        actor.model.rotation.set(
          0,
          Math.atan2(rival.x - actor.model.position.x, rival.z - actor.model.position.z),
          0,
        );
        if (actor.walk && animate) {
          const phase = elapsed * 0.85 + index * 1.7;
          const dx = Math.cos(phase) * 0.85 * sx * 0.38;
          const dz = Math.cos(phase * 0.7) * 0.595 * sx * 0.12;
          const yaw = Math.atan2(dx, dz) - actor.model.rotation.y;
          const turn = new THREE.Quaternion().setFromAxisAngle(new THREE.Vector3(0, 1, 0), yaw);
          actor.legs.forEach(leg => leg.bone.quaternion.premultiply(turn));
        }
        actor.pose.updateAim();
        actor.model.updateMatrixWorld(true);
        actor.model.position.y += groundY - actor.contact();
        actor.model.updateMatrixWorld(true);
        actor.shadow.position.set(actor.model.position.x, groundY + 0.008, actor.model.position.z);
        actor.flash.visible = false;
      });
      if (!animate) {
        shot = null;
        tracer.visible = false;
        return;
      }
      if (elapsed >= nextShot) {
        const actor = actors[shooter];
        const target = chestAt(1 - shooter);
        // Two inaccurate attempts, then a centered shot; collision still decides whether it hits.
        const error = [-0.85, 0.85, 0][actor.shots++ % 3];
        target.x += error * sx;
        shot = {
          shooter,
          origin: actor.pose.tip.getWorldPosition(new THREE.Vector3()),
          target,
          age: 0,
        };
        nextShot += shooter === 0 ? 1.6 : 2.9;
        shooter = 1 - shooter;
      }
      if (!shot) return;
      shot.age += dt;
      const actor = actors[shot.shooter];
      if (shot.age < 0.25) actor.gun.rotateZ(0.15 * (1 - shot.age / 0.25));
      actor.flash.visible = shot.age < 0.08;
      actor.pose.tip.getWorldPosition(actor.flash.position);
      const flight = 0.18;
      tracer.visible = shot.age < flight;
      if (tracer.visible) {
        const head = new THREE.Vector3().lerpVectors(shot.origin, shot.target, shot.age / flight);
        const tail = head.clone().lerp(shot.origin, 0.15);
        const positions = tracerGeometry.getAttribute('position') as THREE.BufferAttribute;
        positions.setXYZ(0, tail.x, tail.y, tail.z);
        positions.setXYZ(1, head.x, head.y, head.z);
        positions.needsUpdate = true;
        tracerGeometry.computeBoundingSphere();
      }
      if (shot.age >= flight && shot.age - dt < flight) {
        const victim = 1 - shot.shooter;
        if (shot.target.distanceTo(chestAt(victim)) <= sx * 0.17) {
          hits[victim]++;
          actors[victim].damageTime = 0.45;
          actors[victim].hit?.reset().play();
        } else misses++;
      }
      if (shot.age >= 0.3) shot = null;
    };
    step(0, false);
    // Every mesh, weapon and transient effect is cosmetic, including scene-wide picking.
    group.traverse(object => {
      object.raycast = (): void => undefined;
    });
    let paused = true;
    return {
      group,
      duelistA,
      duelistB,
      gunA,
      gunB,
      hits,
      get misses(): number {
        return misses;
      },
      update: (dt: number, animate: boolean): void => {
        if (!animate) {
          if (paused) return;
          paused = true;
          shot = null;
          tracer.visible = false;
          actors.forEach(actor => {
            actor.flash.visible = false;
            actor.pose.updateAim();
          });
          return;
        }
        paused = false;
        if (dt <= 0) return;
        // Ambient animation must never catch up a whole background-tab pause in one frame.
        let remaining = Math.min(dt, 0.1);
        while (remaining > 0.000001) {
          const delta = Math.min(remaining, 1 / 30);
          step(delta, true);
          remaining -= delta;
        }
      },
      dispose,
    };
  } catch (error) {
    dispose();
    throw error;
  }
}
