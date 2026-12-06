import { ClipRole, MascotMotion, PetType, cheerOf } from './help-mascot.pose';

/** A motion with a fixed random source, so every run is the same. */
function motionOf(
  kind: string,
  type: PetType,
  options: { reduced?: boolean; random?: number } = {},
): MascotMotion {
  return new MascotMotion({
    kind,
    type,
    random: () => options.random ?? 0,
    reducedMotion: () => options.reduced ?? false,
  });
}

/** Enters and lets the entrance finish, so effects are tested from a settled mascot. */
function settled(kind: string, type: PetType, random = 0): MascotMotion {
  const motion = motionOf(kind, type, { random });
  motion.enter(0, { x: 0, y: 0 });
  motion.update(0.7);
  motion.takeClipRequests();
  return motion;
}

describe('MascotMotion', () => {
  describe('entrance and exit', () => {
    it('starts hidden', () => {
      const motion = motionOf('fox', 'ground');

      expect(motion.update(0).visible).toBe(false);
      expect(motion.gone).toBe(false);
    });

    it('grows from nothing to full size and flies in from the button', () => {
      const motion = motionOf('fox', 'ground');
      motion.enter(0, { x: 1, y: -0.5 });

      const start = motion.update(0);
      const middle = motion.update(0.2);
      const end = motion.update(0.7);

      expect(start.visible).toBe(true);
      expect(start.scale).toBeLessThan(0.01);
      expect(middle.scale).toBeGreaterThan(0.1);
      expect(middle.x).toBeGreaterThan(0.1);
      expect(end.scale).toBe(1);
      expect(Math.abs(end.x)).toBeLessThan(0.01);
    });

    it('greets once it has entered', () => {
      const motion = motionOf('fox', 'ground');

      motion.enter(0, { x: 0, y: 0 });

      expect(motion.takeClipRequests()).toEqual([{ role: 'greet', cap: 1.8 }]);
      expect(motion.takeClipRequests()).toEqual([]);
    });

    it('flies back to the button and is gone when it arrives', () => {
      const motion = settled('fox', 'ground');
      motion.leave(1, { x: -1, y: 0.4 });

      const midway = motion.update(1.14);
      const end = motion.update(1.4);

      expect(midway.scale).toBeLessThan(1);
      expect(midway.x).toBeLessThan(0);
      expect(end.visible).toBe(false);
      expect(motion.gone).toBe(true);
    });

    it('looks towards the pop: right when the button is on its left, left when it is on its right', () => {
      const buttonOnTheLeft = motionOf('cactoro', 'ground');
      const buttonOnTheRight = motionOf('cactoro', 'ground');
      buttonOnTheLeft.enter(0, { x: -1, y: 0 });
      buttonOnTheRight.enter(0, { x: 1, y: 0 });

      expect(buttonOnTheLeft.update(0.7).yaw).toBeGreaterThan(0.2);
      expect(buttonOnTheRight.update(0.7).yaw).toBeLessThan(-0.2);
    });

    it('a ground pet stands on the floor: it breathes but does not float', () => {
      const motion = settled('cactoro', 'ground');

      // Before its first gesture (a peck at 5.7 s with this random source), it only breathes.
      const heights = [2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5].map(time => motion.update(time).y);

      expect(Math.max(...heights.map(Math.abs))).toBeLessThan(0.02);
    });

    it('is gone at once when it leaves without having entered', () => {
      const motion = motionOf('fox', 'ground');

      motion.leave(0, { x: 0, y: 0 });

      expect(motion.gone).toBe(true);
    });

    it('can come back after leaving', () => {
      const motion = settled('fox', 'ground');
      motion.leave(1, { x: 0, y: 0 });
      motion.update(1.4);

      motion.enter(2, { x: 0, y: 0 });

      expect(motion.gone).toBe(false);
      expect(motion.update(2.7).visible).toBe(true);
    });
  });

  describe('reactions', () => {
    it('hops: rises above where it was resting and asks for the jump clip', () => {
      const withHop = settled('cactoro', 'ground');
      const without = settled('cactoro', 'ground');
      withHop.hop(1);

      const hopping = withHop.update(1 + 0.225);
      const resting = without.update(1 + 0.225);

      expect(hopping.y - resting.y).toBeGreaterThan(0.08);
      expect(withHop.takeClipRequests()).toEqual([{ role: 'hop', cap: 0.9 }]);
    });

    it('crouches before it jumps and squashes when it lands, like a game character', () => {
      const motion = settled('cactoro', 'ground');
      motion.hop(1);

      const crouching = motion.update(1.06);
      const landing = motion.update(1.47);

      expect(crouching.squashY).toBeLessThan(0.95);
      expect(landing.squashY).toBeLessThan(0.95);
    });

    it('plays the air and landing clips of a split jump when the body reaches each part', () => {
      const motion = settled('cactoro', 'ground');
      motion.setClipRoles(new Set<ClipRole>(['idle', 'air', 'land']));
      motion.hop(1);
      motion.takeClipRequests();

      motion.update(1.15);
      const inTheAir = motion.takeClipRequests();
      motion.update(1.47);
      const touchingDown = motion.takeClipRequests();

      expect(inTheAir.map(request => request.role)).toEqual(['air']);
      expect(touchingDown.map(request => request.role)).toEqual(['land']);
    });

    it('the fox jumps with its own clip, legs and all, and the body adds no jump', () => {
      const fox = settled('fox', 'ground');
      const rest = settled('fox', 'ground');
      fox.setClipRoles(new Set<ClipRole>(['idle', 'hop']));
      rest.setClipRoles(new Set<ClipRole>(['idle', 'hop']));
      fox.hop(1);

      const jumping = fox.update(1.3);
      const still = rest.update(1.3);

      // The whole clip plays: it lands and goes back to rest by itself.
      expect(fox.takeClipRequests()).toEqual([{ role: 'hop', cap: 1.4 }]);
      expect(jumping.y).toBe(still.y);
      expect(jumping.squashY).toBe(still.squashY);
    });

    it('jumps when the student clicks it, but a click in mid-air does not restart the jump', () => {
      const clicked = settled('cactoro', 'ground');
      const jumpedOnce = settled('cactoro', 'ground');
      clicked.poke(1);
      jumpedOnce.hop(1);

      clicked.poke(1.2); // still in the air
      const a = clicked.update(1.3);
      const b = jumpedOnce.update(1.3);

      expect(a.y).toBe(b.y);
      expect(clicked.takeClipRequests()).toEqual([{ role: 'hop', cap: 0.9 }]);
    });

    it('ignores a click while it is entering, leaving or celebrating', () => {
      const entering = motionOf('cactoro', 'ground');
      entering.enter(0, { x: 0, y: 0 });
      entering.takeClipRequests();
      entering.poke(0.2);

      const celebrating = settled('robot', 'ground');
      celebrating.cheer(1);
      celebrating.takeClipRequests();
      celebrating.poke(1.2);

      const leaving = settled('cactoro', 'ground');
      leaving.leave(1, { x: 0, y: 0 });
      leaving.poke(1.05);

      expect(entering.takeClipRequests()).toEqual([]);
      expect(celebrating.takeClipRequests()).toEqual([]);
      expect(leaving.takeClipRequests()).toEqual([]);
    });

    it('the bat rises softly: it does not squash or stretch', () => {
      const bat = settled('bat', 'fly');
      const fox = settled('fox', 'ground');
      bat.hop(1);
      fox.hop(1);

      const batPose = bat.update(1.1);
      const foxPose = fox.update(1.1);

      expect(batPose.squashY).toBe(1);
      expect(foxPose.squashY).not.toBe(1);
    });

    it('each pet cheers its own way: the drone does a barrel roll, the bat a backflip', () => {
      const drone = settled('drone', 'fly');
      const bat = settled('bat', 'fly');
      const droneRest = settled('drone', 'fly');
      const batRest = settled('bat', 'fly');
      drone.cheer(1);
      bat.cheer(1);

      const at = 1 + 0.45;
      const rollTurn = drone.update(at).roll - droneRest.update(at).roll;
      const pitchTurn = bat.update(at).pitch - batRest.update(at).pitch;

      expect(rollTurn).toBeGreaterThan(Math.PI * 0.9);
      expect(pitchTurn).toBeGreaterThan(Math.PI * 0.9);
      expect(drone.update(at).spin).toBeGreaterThan(1);
    });

    it('each pet has its own celebration, not the same turn for all', () => {
      expect(cheerOf('cactoro', 'ground')).toBe('hooray');
      expect(cheerOf('robot', 'ground')).toBe('dance');
      expect(cheerOf('fox', 'ground')).toBe('clip');
      expect(cheerOf('dragon', 'fly')).toBe('loop');
      expect(cheerOf('ninja', 'ground')).toBe('flip');
      expect(cheerOf('ghost', 'fly')).toBe('spin');
      // A pet with no celebration of its own jumps for joy, or loops if it flies.
      expect(cheerOf('somebody', 'ground')).toBe('hooray');
      expect(cheerOf('somebody', 'fly')).toBe('loop');
    });

    it('a jump of joy says "yes!" once it lands, not while it is in the air', () => {
      const motion = settled('cactoro', 'ground');
      motion.setClipRoles(new Set<ClipRole>(['idle', 'air', 'land', 'cheer']));

      motion.cheer(1);
      const atStart = motion.takeClipRequests();
      motion.update(1.25);
      const inTheAir = motion.takeClipRequests();
      motion.update(1.7);
      const landed = motion.takeClipRequests();

      expect(atStart).toEqual([]);
      expect(inTheAir.map(request => request.role)).toEqual(['air']);
      expect(landed.map(request => request.role)).toEqual(['land', 'cheer']);
    });

    it('the fox at rest moves smoothly, with no quick nods of its whole body', () => {
      const fox = settled('fox', 'ground');
      fox.setClipRoles(new Set<ClipRole>(['idle', 'sig', 'fidget']));
      // From when the landing of its entrance is over.
      let previous = fox.update(1.2);
      let biggestStep = 0;
      for (let time = 1.2 + 1 / 60; time < 15; time += 1 / 60) {
        const pose = fox.update(time);
        if (fox.takeClipRequests().length > 0) break;
        biggestStep = Math.max(
          biggestStep,
          Math.abs(pose.pitch - previous.pitch),
          Math.abs(pose.yaw - previous.yaw),
          Math.abs(pose.y - previous.y),
        );
        previous = pose;
      }

      // About a degree per frame at most: the old nods and quick turns moved it two to four times as much.
      expect(biggestStep).toBeLessThan(0.015);
    });

    it('the fox rests calmly: its clips play whole and come several seconds apart', () => {
      const fox = settled('fox', 'ground', 0.9);
      fox.setClipRoles(new Set<ClipRole>(['idle', 'sig', 'fidget']));
      const times: number[] = [];
      const requests: { role: string; cap: number }[] = [];
      for (let time = 0.7; time < 40; time += 1 / 30) {
        fox.update(time);
        const asked = fox.takeClipRequests();
        if (asked.length > 0) times.push(time);
        requests.push(...asked);
      }

      expect(requests.length).toBeGreaterThan(0);
      for (const request of requests) {
        // Eating lasts 2.5 s and the head-low rest 4 s: neither is cut before its end.
        expect(request.cap).toBeGreaterThanOrEqual(request.role === 'fidget' ? 4 : 2.5);
      }
      for (let i = 1; i < times.length; i++) {
        expect(times[i] - times[i - 1]).toBeGreaterThanOrEqual(7);
      }
    });

    it('asks for the cheer clip', () => {
      const motion = settled('fox', 'ground');

      motion.cheer(1);

      expect(motion.takeClipRequests()).toEqual([{ role: 'cheer', cap: 1.5 }]);
    });

    it('nods while it talks and stops afterwards', () => {
      const talking = settled('fox', 'ground');
      const quiet = settled('fox', 'ground');
      talking.speak(1, 1);

      const during = talking.update(1.5).pitch - quiet.update(1.5).pitch;
      const after = talking.update(2.5).pitch - quiet.update(2.5).pitch;

      expect(Math.abs(during)).toBeGreaterThan(0.001);
      expect(after).toBe(0);
    });

    it('the owl looks towards the text while it talks', () => {
      const owl = settled('owl', 'fly');

      owl.speak(1, 1);

      expect(owl.update(1.5).look).toBeGreaterThan(0.3);
      expect(owl.update(2.5).look).toBeNull();
    });
  });

  describe('signature gesture', () => {
    it('does its own gesture from time to time when nothing else is going on', () => {
      // The ghost fades in and out; random 0 makes the first gesture come as soon as allowed.
      const ghost = settled('ghost', 'fly');

      const before = ghost.update(0.9).fade;
      ghost.update(6.8); // the gesture was due at 6.7 and starts here
      const during = ghost.update(6.8 + 0.7).fade; // half way through its 1.4 s

      expect(before).toBe(1);
      expect(during).toBeLessThan(0.6);
    });

    it('uses the clip of the model when it has one, and a body gesture when it has not', () => {
      const withClip = settled('cactoro', 'ground');
      const noClip = settled('cactoro', 'ground');
      withClip.setClipRoles(new Set<ClipRole>(['idle', 'sig']));
      noClip.setClipRoles(new Set<ClipRole>(['idle']));

      // With random 0 its first gesture is due 5 s after it settled (at 5.7 s).
      withClip.update(5.8);
      noClip.update(5.8);

      expect(withClip.takeClipRequests()).toEqual([{ role: 'sig', cap: 2.6 }]);
      expect(noClip.takeClipRequests()).toEqual([]);
      // Without a clip the ground pet pecks: its head goes down.
      expect(noClip.update(6.0).pitch).toBeGreaterThan(0.1);
    });

    it('waits for a quiet moment: it does not start in the middle of a hop', () => {
      const motion = settled('ghost', 'fly');
      motion.update(0.8);
      motion.hop(6.9);

      // The gesture was due at ~6.8 but the hop is running: it is postponed.
      const pose = motion.update(7.0);

      expect(pose.fade).toBe(1);
    });
  });

  describe('reduced motion', () => {
    it('shows the mascot still, with no flights, jumps or turns', () => {
      const motion = motionOf('drone', 'fly', { reduced: true });

      motion.enter(0, { x: 5, y: 5 });
      const pose = motion.update(0.1);

      expect(pose.visible).toBe(true);
      expect(pose.scale).toBe(1);
      expect([pose.x, pose.y, pose.yaw, pose.pitch, pose.roll]).toEqual([0, 0, 0, 0, 0]);
      expect(motion.takeClipRequests()).toEqual([]);
    });

    it('ignores hop, cheer and talk', () => {
      const motion = motionOf('drone', 'fly', { reduced: true });
      motion.enter(0, { x: 0, y: 0 });

      motion.hop(1);
      motion.cheer(1);
      motion.speak(1, 2);

      expect(motion.takeClipRequests()).toEqual([]);
      expect(motion.update(1.2).y).toBe(0);
    });

    it('leaves at once', () => {
      const motion = motionOf('drone', 'fly', { reduced: true });
      motion.enter(0, { x: 0, y: 0 });

      motion.leave(1, { x: 3, y: 3 });

      expect(motion.gone).toBe(true);
      expect(motion.update(1).visible).toBe(false);
    });
  });
});
