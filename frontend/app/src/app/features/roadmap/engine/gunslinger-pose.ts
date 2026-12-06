import * as THREE from 'three';

const rigPart = (character: THREE.Group, name: string): THREE.Object3D | undefined =>
  character.getObjectByName(name) ?? character.getObjectByName(name.replaceAll('.', ''));

/** Validate before allocating any duel resources or changing either character. */
export function assertGunslingerRig(character: THREE.Group): void {
  for (const [name, childName] of [
    ['upperarm.l', 'lowerarm.l'],
    ['lowerarm.l', 'wrist.l'],
    ['upperarm.r', 'lowerarm.r'],
    ['lowerarm.r', 'wrist.r'],
  ]) {
    const bone = rigPart(character, name);
    const child = rigPart(character, childName);
    if (!(bone instanceof THREE.Bone) || !(child instanceof THREE.Bone) || !bone.parent)
      throw new Error(`Incomplete gunslinger rig: ${name}/${childName}`);
  }
  if (!rigPart(character, 'handslot.r')) throw new Error('Incomplete gunslinger rig: handslot.r');
}

/** Poses the native Character V2 rig without hiding, replacing or reparenting any body parts. */
export function poseNativeGunslinger(
  character: THREE.Group,
  gun: THREE.Object3D,
  gunScale: number,
): { tip: THREE.Object3D; rest: THREE.Quaternion; updateAim(): void } {
  assertGunslingerRig(character);
  // GLTFLoader removes dots when sanitizing animation-track node names.
  const part = (name: string): THREE.Object3D | undefined => rigPart(character, name);
  const aim = (name: string, childName: string, direction: THREE.Vector3): void => {
    const bone = part(name) as THREE.Bone | undefined;
    const child = part(childName) as THREE.Bone | undefined;
    if (!bone?.isBone || !child?.isBone || !bone.parent) {
      throw new Error(`Incomplete gunslinger rig: ${name}/${childName}`);
    }
    character.updateMatrixWorld(true);
    const from = child
      .getWorldPosition(new THREE.Vector3())
      .sub(bone.getWorldPosition(new THREE.Vector3()))
      .normalize();
    const to = direction
      .normalize()
      .applyQuaternion(character.getWorldQuaternion(new THREE.Quaternion()));
    const rotation = new THREE.Quaternion().setFromUnitVectors(from, to);
    const world = rotation.multiply(bone.getWorldQuaternion(new THREE.Quaternion()));
    bone.quaternion.copy(
      bone.parent.getWorldQuaternion(new THREE.Quaternion()).invert().multiply(world),
    );
    character.updateMatrixWorld(true);
  };

  const poseArms = (): void => {
    aim('upperarm.l', 'lowerarm.l', new THREE.Vector3(0.38, -1, 0.04));
    aim('lowerarm.l', 'wrist.l', new THREE.Vector3(0.25, -1, 0.06));
    aim('upperarm.r', 'lowerarm.r', new THREE.Vector3(0, 0, 1));
    aim('lowerarm.r', 'wrist.r', new THREE.Vector3(0, 0, 1));
  };
  poseArms();
  const arms = ['upperarm.l', 'lowerarm.l', 'upperarm.r', 'lowerarm.r'].map(name => {
    const bone = part(name)!;
    return { bone, pose: bone.quaternion.clone() };
  });

  const hand = part('handslot.r');
  if (!hand) throw new Error('Incomplete gunslinger rig: handslot.r');

  // These pirate weapons are authored along +X, not the character's +Z.
  gun.position.set(0, 0, 0);
  gun.rotation.set(0, 0, 0);
  gun.scale.setScalar(1);
  gun.updateMatrixWorld(true);
  const bounds = new THREE.Box3().setFromObject(gun);
  const tip = new THREE.Object3D();
  tip.name = 'gunslinger-muzzle';
  tip.position.set(
    bounds.max.x,
    bounds.max.y - (bounds.max.y - bounds.min.y) * 0.2,
    (bounds.min.z + bounds.max.z) / 2,
  );
  gun.add(tip);

  hand.add(gun);
  gun.scale.setScalar(gunScale);
  const barrelRotation = new THREE.Quaternion().setFromAxisAngle(
    new THREE.Vector3(0, 1, 0),
    -Math.PI / 2,
  );
  const world = new THREE.Quaternion();
  const handRotation = new THREE.Quaternion();
  const updateAim = (): void => {
    // Arm pose is constant; only the barrel compensates for animated torso movement.
    arms.forEach(({ bone, pose }) => bone.quaternion.copy(pose));
    character.updateMatrixWorld(true);
    character.getWorldQuaternion(world).multiply(barrelRotation);
    gun.quaternion.copy(hand.getWorldQuaternion(handRotation).invert().multiply(world));
    gun.updateMatrixWorld(true);
  };
  updateAim();
  return { tip, rest: gun.quaternion.clone(), updateAim };
}
