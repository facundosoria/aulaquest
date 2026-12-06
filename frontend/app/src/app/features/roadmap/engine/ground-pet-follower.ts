import * as THREE from 'three';

interface TrailPoint {
  x: number;
  z: number;
}

/** A ground companion walks the player's actual trail, including turns onto stairs. */
export class GroundPetFollower {
  private pet: THREE.Group | null = null;
  private previousPlayer: TrailPoint | null = null;
  private trail: TrailPoint[] = [];
  private remaining = 0;
  private idleTime = 0;
  private wanderAnchor: TrailPoint | null = null;
  private wanderGoal: TrailPoint | null = null;
  private wanderReturning = false;
  private wanderWait = 0;

  constructor(
    private readonly distance: number,
    private readonly walkingSpeed: number,
    private readonly heightAt: (x: number, z: number) => number,
    private readonly canStand: (x: number, z: number) => boolean,
  ) {}

  reset(): void {
    this.pet = null;
    this.previousPlayer = null;
    this.trail = [];
    this.remaining = 0;
    this.idleTime = 0;
    this.wanderAnchor = null;
    this.wanderGoal = null;
    this.wanderReturning = false;
    this.wanderWait = 0;
  }

  update(pet: THREE.Group, player: THREE.Group, delta: number): boolean {
    const x = player.position.x,
      z = player.position.z;
    const last = this.previousPlayer;
    const moved = last ? Math.hypot(x - last.x, z - last.z) : 0;
    const dt = Math.max(0, Math.min(delta, 0.1));
    // A long leash never triggers relocation: only an actual discontinuity in the player's path.
    if (
      pet !== this.pet ||
      !last ||
      moved > Math.max(this.walkingSpeed * 0.3, this.walkingSpeed * dt * 2)
    ) {
      this.spawn(pet, player);
      return false;
    }
    if (moved > 1e-6) {
      // Retrace the validated excursion before rejoining the player's stairs/road trail.
      if (this.wanderAnchor) {
        this.trail.unshift(this.wanderAnchor);
        this.remaining += Math.hypot(
          pet.position.x - this.wanderAnchor.x,
          pet.position.z - this.wanderAnchor.z,
        );
      }
      this.wanderAnchor = null;
      this.wanderGoal = null;
      this.wanderReturning = false;
      this.wanderWait = 0;
      this.idleTime = 0;
      this.trail.push({ x, z });
      this.remaining += moved;
      this.previousPlayer = { x, z };
    }

    const playerSpeed = dt > 0 ? moved / dt : 0;
    const excess = Math.max(0, this.remaining - this.distance);
    let budget = Math.min(excess, (Math.max(this.walkingSpeed, playerSpeed) + excess * 2) * dt);
    const beforeX = pet.position.x,
      beforeZ = pet.position.z;
    while (budget > 1e-6 && this.trail.length) {
      const next = this.trail[0];
      const dx = next.x - pet.position.x,
        dz = next.z - pet.position.z;
      const length = Math.hypot(dx, dz);
      if (length < 1e-6) {
        this.trail.shift();
        continue;
      }
      const step = Math.min(budget, length);
      pet.position.x += (dx / length) * step;
      pet.position.z += (dz / length) * step;
      this.remaining = Math.max(0, this.remaining - step);
      budget -= step;
      if (step >= length - 1e-6) this.trail.shift();
    }
    if (moved <= 1e-6 && this.remaining <= this.distance + 1e-5) {
      this.idleTime += dt;
      if (this.idleTime >= 0.8) this.wander(pet, player, dt);
    }
    pet.position.y = this.heightAt(pet.position.x, pet.position.z);
    const dx = pet.position.x - beforeX,
      dz = pet.position.z - beforeZ;
    const walking = Math.hypot(dx, dz) > 1e-5;
    if (walking) {
      const yaw = Math.atan2(dx, dz);
      const turn = Math.atan2(Math.sin(yaw - pet.rotation.y), Math.cos(yaw - pet.rotation.y));
      pet.rotation.y += turn * (1 - Math.exp(-8 * dt));
    }
    pet.rotation.x = 0;
    pet.rotation.z = 0;
    return walking;
  }

  /** Short, leisurely excursions stay on the same safe landing and outside personal space. */
  private wander(pet: THREE.Group, player: THREE.Group, dt: number): void {
    this.wanderWait = Math.max(0, this.wanderWait - dt);
    if (this.wanderWait > 0) return;
    if (!this.wanderGoal) {
      const anchor = { x: pet.position.x, z: pet.position.z };
      const level = this.heightAt(anchor.x, anchor.z);
      for (let attempt = 0; attempt < 12; attempt++) {
        const angle = Math.random() * Math.PI * 2 + (attempt * Math.PI) / 6;
        const radius = this.distance * (1.1 + Math.random() * 0.7);
        const goal = {
          x: player.position.x + Math.sin(angle) * radius,
          z: player.position.z + Math.cos(angle) * radius,
        };
        const samples = Math.max(
          1,
          Math.ceil(Math.hypot(goal.x - anchor.x, goal.z - anchor.z) / (this.distance * 0.12)),
        );
        let safe = true;
        for (let i = 1; i <= samples; i++) {
          const x = anchor.x + ((goal.x - anchor.x) * i) / samples;
          const z = anchor.z + ((goal.z - anchor.z) * i) / samples;
          if (
            !this.canStand(x, z) ||
            Math.abs(this.heightAt(x, z) - level) > 0.05 ||
            Math.hypot(x - player.position.x, z - player.position.z) < this.distance * 0.65
          ) {
            safe = false;
            break;
          }
        }
        if (safe) {
          this.wanderAnchor = anchor;
          this.wanderGoal = goal;
          this.wanderReturning = false;
          break;
        }
      }
      if (!this.wanderGoal) {
        this.wanderWait = 1;
        return;
      }
    }
    const target = this.wanderReturning ? this.wanderAnchor! : this.wanderGoal;
    const dx = target.x - pet.position.x,
      dz = target.z - pet.position.z;
    const distance = Math.hypot(dx, dz);
    if (distance < 1e-5) {
      if (this.wanderReturning) {
        this.wanderAnchor = null;
        this.wanderGoal = null;
      } else this.wanderReturning = true;
      this.wanderWait = 1 + Math.random() * 1.5;
      return;
    }
    const step = Math.min(distance, this.walkingSpeed * 0.18 * dt);
    pet.position.x += (dx / distance) * step;
    pet.position.z += (dz / distance) * step;
  }

  private spawn(pet: THREE.Group, player: THREE.Group): void {
    this.reset();
    this.pet = pet;
    const x = player.position.x,
      z = player.position.z;
    const height = this.heightAt(x, z);
    pet.position.set(x, height, z);
    // Spawn on the same landing, checking the short connecting segment as well as its endpoint.
    for (let i = 0; i < 12; i++) {
      const angle = player.rotation.y + Math.PI + (i * Math.PI) / 6;
      const px = x + Math.sin(angle) * this.distance;
      const pz = z + Math.cos(angle) * this.distance;
      let safe = true;
      for (let sample = 1; sample <= 6; sample++) {
        const sx = x + ((px - x) * sample) / 6,
          sz = z + ((pz - z) * sample) / 6;
        if (!this.canStand(sx, sz) || Math.abs(this.heightAt(sx, sz) - height) > 0.05) {
          safe = false;
          break;
        }
      }
      if (safe) {
        pet.position.set(px, height, pz);
        break;
      }
    }
    this.previousPlayer = { x, z };
    this.trail = [{ x, z }];
    this.remaining = Math.hypot(pet.position.x - x, pet.position.z - z);
  }
}
