/**
 * Motion of the help mascot as pure logic: no `three`, no DOM, no WebGL.
 *
 * `MascotMotion` is a small state machine. The renderer asks it for a {@link MascotPose} every
 * frame and applies that pose to the 3D model. Keeping the motion here makes it testable in a
 * plain unit test, with an injected clock and random source.
 */

/** Animation roles a pet model may offer as clips (resolved by name in `help-mascot.clips.ts`). */
export type ClipRole = 'idle' | 'greet' | 'hop' | 'air' | 'land' | 'cheer' | 'sig' | 'fidget';

/** A clip the renderer should play once, for at most `cap` seconds, if the model has it. */
export interface ClipRequest {
  readonly role: Exclude<ClipRole, 'idle'>;
  readonly cap: number;
}

/** How a pet moves around: flying pets float, ground pets stand. */
export type PetType = 'fly' | 'ground';

/** Whole-body gestures a pet can do from time to time. `clip` plays a clip of the model. */
export type SignatureName = 'clip' | 'peck' | 'scan' | 'look' | 'swoop' | 'fade';

/**
 * How a pet celebrates the last step. Each pet has its own, so they do not all do the same:
 * `spin` turns around in the air, `flip` does a backflip, `roll` a barrel roll, `loop` a
 * loop-the-loop in the air, `hooray` one big jump of joy, `dance` a little dance and `clip` lets
 * the model's own celebration clip move it (an animal that gallops and leaps on its legs).
 */
export type CheerName = 'spin' | 'flip' | 'roll' | 'loop' | 'hooray' | 'dance' | 'clip';

/** 2D offset in scene units, relative to where the mascot rests. */
export interface Offset {
  readonly x: number;
  readonly y: number;
}

/** Everything the renderer needs to draw one frame. */
export interface MascotPose {
  /** False while the mascot has not entered yet, or has already left. */
  readonly visible: boolean;
  readonly x: number;
  readonly y: number;
  /** Uniform scale (1 at rest, around 0 while appearing or leaving). */
  readonly scale: number;
  readonly squashX: number;
  readonly squashY: number;
  readonly yaw: number;
  readonly pitch: number;
  readonly roll: number;
  /** Opacity multiplier for translucent materials (1 = untouched). */
  readonly fade: number;
  /** Speed multiplier for rotors and saucers. */
  readonly spin: number;
  /** Wing flap amplitude multiplier (procedural owl). */
  readonly flap: number;
  /** Head yaw the mascot should look at, or `null` to look around by itself. */
  readonly look: number | null;
}

/** Personality of one pet: how it rests, which gesture it repeats and how it "talks". */
export interface Persona {
  /** Vertical bob: [amplitude, frequency]. */
  readonly bob: readonly [number, number];
  /** Sideways turn: [amplitude, frequency]. */
  readonly yaw: readonly [number, number];
  /** Rocking: [amplitude, frequency]. */
  readonly roll: readonly [number, number];
  readonly sig: {
    readonly name: SignatureName;
    /** Whole-body gesture used when the model has no clip for `clip`. */
    readonly fallback?: SignatureName;
    readonly dur: number;
    /** Seconds between gestures: [min, max]. */
    readonly every: readonly [number, number];
  };
  /** Head nod while talking: [amplitude, frequency]. */
  readonly talk: readonly [number, number];
  /**
   * How far the body turns towards the pop at rest, in radians (default 0.32). 0 looks straight
   * at the student.
   */
  readonly face?: number;
  /**
   * What it does when the step changes: `jump` (default), the jump of the body, or `clip`, the
   * model's own jump clip, which moves its legs too (a four-legged animal), with no body jump.
   */
  readonly hop?: 'jump' | 'clip';
  /** Seconds between two glances around: [min, max] (default 2.2 to 4.2). */
  readonly glanceEvery?: readonly [number, number];
  /** Seconds a glance takes to turn (default 0.35). A standing animal turns slowly on its legs. */
  readonly glanceTurn?: number;
}

const FLY: Persona = {
  bob: [0.045, 2.0],
  yaw: [0.2, 0.8],
  roll: [0.06, 1.4],
  sig: { name: 'clip', fallback: 'swoop', dur: 0.8, every: [5, 8] },
  talk: [0.04, 6],
};

const GROUND: Persona = {
  bob: [0.02, 2.2],
  yaw: [0.16, 0.7],
  roll: [0.04, 1.2],
  sig: { name: 'clip', fallback: 'peck', dur: 0.8, every: [5, 8] },
  talk: [0.06, 8],
};

/** Pets with a personality of their own. Any other pet uses the flying or ground default. */
const PERSONAS: Readonly<Record<string, Persona>> = {
  chicken: {
    bob: [0.03, 2.0],
    yaw: [0.2, 0.7],
    roll: [0.05, 3.0],
    sig: { name: 'peck', dur: 0.8, every: [3.5, 6] },
    talk: [0.09, 11],
  },
  drone: {
    bob: [0.02, 4.2],
    yaw: [0.15, 0.9],
    roll: [0.08, 1.3],
    sig: { name: 'scan', dur: 1.1, every: [5, 8] },
    talk: [0.04, 9],
  },
  owl: {
    bob: [0.04, 1.8],
    yaw: [0.18, 0.7],
    roll: [0.03, 1.1],
    sig: { name: 'look', dur: 1.6, every: [4, 7] },
    talk: [0.05, 7.5],
  },
  bat: {
    bob: [0.05, 3.4],
    yaw: [0.3, 1.1],
    roll: [0.12, 2.2],
    sig: { name: 'swoop', dur: 0.8, every: [4, 6] },
    // Slow nod: a faster one looks nervous on a bat.
    talk: [0.03, 4],
  },
  ghost: {
    bob: [0.05, 1.6],
    yaw: [0.2, 0.6],
    roll: [0.04, 0.9],
    sig: { name: 'fade', dur: 1.4, every: [6, 9] },
    talk: [0.05, 7.5],
  },
  ovni: {
    bob: [0.035, 1.5],
    yaw: [0.12, 0.6],
    roll: [0.09, 1.1],
    sig: { name: 'scan', dur: 1.1, every: [5, 8] },
    talk: [0.03, 5],
  },
  // A calm animal facing the student: it rests on its own idle clip (legs and all), glances
  // around now and then, lowers its head or eats with its own clips, and jumps on its legs when
  // the step changes. The body adds no fast motion of its own: on still legs it looks like hopping.
  fox: {
    bob: [0.02, 2.4],
    yaw: [0.3, 0.8],
    roll: [0.05, 1.3],
    sig: { name: 'clip', fallback: 'peck', dur: 1.2, every: [7, 12] },
    talk: [0.08, 8],
    face: 0,
    hop: 'clip',
    glanceEvery: [3, 6],
    glanceTurn: 1.1,
  },
};

/** Celebration of each pet; any other pet loops in the air if it flies, or jumps for joy if not. */
const CHEERS: Readonly<Record<string, CheerName>> = {
  drone: 'roll',
  bat: 'flip',
  ninja: 'flip',
  demon_walk: 'flip',
  dragon: 'loop',
  demon: 'loop',
  alpaking: 'loop',
  robot: 'dance',
  robot_v2: 'dance',
  zombie: 'dance',
  fox: 'clip',
  cactoro: 'hooray',
  penguin: 'hooray',
  snowman: 'hooray',
  chicken: 'hooray',
  yeti: 'hooray',
  alien: 'spin',
  owl: 'spin',
  ghost: 'spin',
  ovni: 'spin',
};

/**
 * How a pet celebrates.
 * @param kind value of the avatar's `pet` field
 * @param type flying or ground, to pick the default
 */
export function cheerOf(kind: string, type: PetType): CheerName {
  return CHEERS[kind] ?? (type === 'fly' ? 'loop' : 'hooray');
}

/**
 * Personality of a pet.
 * @param kind value of the avatar's `pet` field
 * @param type flying or ground, to pick the default
 * @returns its own persona, or the default of its type
 */
function personaOf(kind: string, type: PetType): Persona {
  return PERSONAS[kind] ?? (type === 'fly' ? FLY : GROUND);
}

/** Duration in seconds of each effect. */
const DURATION = { appear: 0.65, exit: 0.3, hop: 0.8, cheer: 1.0, land: 0.45 } as const;
/**
 * Phases of a jump, in seconds: crouch (anticipation), time in the air, and the landing wobble.
 * A game character never jumps from a standstill: it first gathers itself.
 */
const HOP = { crouch: 0.1, air: 0.34 } as const;
const CHEER = { crouch: 0.12, air: 0.5 } as const;
/** The jump of joy gathers itself longer and flies higher than the other celebrations. */
const HOORAY = { crouch: 0.18, air: 0.5 } as const;
const EXIT_WINDUP = 0.07;
/** Heights of the jumps, in scene units: small, the mascot has little room around it. */
const HOP_HEIGHT = 0.1;
const CHEER_HEIGHT = 0.15;
/**
 * Half the height of a fitted pet, in scene units. A ground pet squashes from its feet, not from
 * its middle: the body is lowered by what the squash takes from the bottom, so it stays planted.
 */
const FOOT = 0.5;
/** Seconds between two glances around, and how long the head takes to turn. */
/** Longest a second rest clip may play (a fox's head-low rest lasts 4 s). */
const FIDGET_CAP = 4;
/** Longest a signature clip may play (a fox eats for 2.5 s). */
const SIG_CAP = 2.6;

const GLANCE = { every: [2.2, 4.2], turn: 0.35, reach: 1.6 } as const;

const clamp = (value: number, min: number, max: number): number =>
  Math.max(min, Math.min(max, value));

const easeOutBack = (k: number): number => {
  const c1 = 1.70158;
  const c3 = c1 + 1;
  return 1 + c3 * Math.pow(k - 1, 3) + c1 * Math.pow(k - 1, 2);
};
const easeOutCubic = (k: number): number => 1 - Math.pow(1 - k, 3);
const easeInCubic = (k: number): number => k * k * k;
const easeInOut = (k: number): number => (k < 0.5 ? 2 * k * k : 1 - Math.pow(-2 * k + 2, 2) / 2);
const smooth = (k: number): number => k * k * (3 - 2 * k);
/** Height of a ballistic jump at progress `k` (0 on the ground, 1 at the top). */
const arc = (k: number): number => 4 * k * (1 - k);
/**
 * Damped wobble after an impact: 1 at `t = 0`, then it rings and settles to 0, like a spring.
 * @param t seconds since the impact
 * @param frequency rings per second
 * @param decay how fast it settles
 */
const wobble = (t: number, frequency: number, decay: number): number =>
  Math.exp(-decay * t) * Math.cos(2 * Math.PI * frequency * t);

/** What a still, fully visible mascot looks like. */
const REST: MascotPose = {
  visible: true,
  x: 0,
  y: 0,
  scale: 1,
  squashX: 1,
  squashY: 1,
  yaw: 0,
  pitch: 0,
  roll: 0,
  fade: 1,
  spin: 1,
  flap: 1,
  look: null,
};

export interface MotionOptions {
  /** Value of the avatar's `pet` field. */
  readonly kind: string;
  readonly type: PetType;
  /** Source of randomness, injectable so tests are deterministic. */
  readonly random?: () => number;
  /** `prefers-reduced-motion`: when true nothing flies, jumps or turns. */
  readonly reducedMotion?: () => boolean;
}

interface ActiveSignature {
  readonly t0: number;
  readonly dir: 1 | -1;
  readonly name: SignatureName;
  readonly dur: number;
}

export class MascotMotion {
  private readonly persona: Persona;
  private readonly cheerStyle: CheerName;
  private readonly random: () => number;
  private readonly reduced: () => boolean;

  private hidden = true;
  private leftScene = false;
  private appear: { readonly t0: number; readonly from: Offset } | null = null;
  private exit: { readonly t0: number; readonly to: Offset } | null = null;
  private hopAt: number | null = null;
  /** Phase of the running hop whose clip was asked for: 0 crouch, 1 in the air, 2 landed. */
  private hopPhase = 0;
  private cheerAt: number | null = null;
  /** Phase of a jump of joy whose clip was asked for: 0 crouch, 1 in the air, 2 landed. */
  private cheerPhase = 0;
  /** When the mascot touched down after its entrance: it squashes and settles. */
  private landAt: number | null = null;
  /** Head turn while looking around: from where to where, since when, and the next one. */
  private glance = { from: 0, to: 0, t0: 0, next: 0 };
  /**
   * Side the mascot looks to: towards the pop, away from the info button it came from. 1 is the
   * right of the screen, -1 the left.
   */
  private facing: 1 | -1 = -1;
  private talk: { readonly t0: number; readonly t1: number } | null = null;
  private signature: ActiveSignature | null = null;
  private signatureNext = 0;
  private roles: ReadonlySet<ClipRole> = new Set();
  private requests: ClipRequest[] = [];

  constructor(private readonly options: MotionOptions) {
    this.persona = personaOf(options.kind, options.type);
    this.cheerStyle = cheerOf(options.kind, options.type);
    this.random = options.random ?? Math.random;
    this.reduced = options.reducedMotion ?? ((): boolean => false);
  }

  /** The mascot has gone (its exit finished): the stage can hide itself. */
  get gone(): boolean {
    return this.leftScene;
  }

  /** Tells the motion which clip roles the loaded model has, so gestures can fall back. */
  setClipRoles(roles: ReadonlySet<ClipRole>): void {
    this.roles = roles;
  }

  /** Clips the renderer should play now. Reading them empties the list. */
  takeClipRequests(): ClipRequest[] {
    const taken = this.requests;
    this.requests = [];
    return taken;
  }

  /** Appears flying from `from` (the info button) and greets. */
  enter(time: number, from: Offset): void {
    this.hidden = false;
    this.leftScene = false;
    this.exit = null;
    this.signature = null;
    this.signatureNext = 0;
    this.landAt = null;
    this.glance = { from: 0, to: 0, t0: time, next: time + DURATION.appear + 0.6 };
    // The mascot stands between the button and the pop: with the button on its left, the pop
    // is on its right, so it looks right; and the other way round.
    this.facing = from.x < 0 ? 1 : -1;
    if (this.reduced()) {
      this.appear = null;
      return;
    }
    this.appear = { t0: time, from };
    this.requests.push({ role: 'greet', cap: 1.8 });
  }

  /** Leaves flying towards `to`. Once finished, {@link gone} is true. */
  leave(time: number, to: Offset): void {
    if (this.hidden) {
      this.leftScene = true;
      return;
    }
    this.appear = null;
    this.signature = null;
    if (this.reduced()) {
      this.hidden = true;
      this.leftScene = true;
      return;
    }
    this.exit = { t0: time, to };
  }

  hop(time: number): void {
    if (this.hidden || this.reduced()) return;
    this.hopAt = time;
    this.hopPhase = 0;
    // A whole jump clip (legs and landing included) plays to its end; a short one is cut.
    this.requests.push({ role: 'hop', cap: this.persona.hop === 'clip' ? 1.4 : 0.9 });
  }

  cheer(time: number): void {
    if (this.hidden || this.reduced()) return;
    this.cheerAt = time;
    this.cheerPhase = 0;
    // A jump of joy plays its clip once it lands; any other celebration plays it right away.
    if (this.cheerStyle !== 'hooray') this.requests.push({ role: 'cheer', cap: 1.5 });
  }

  /**
   * The student clicked it: it jumps. Ignored while it is already jumping, celebrating, entering
   * or leaving, so repeated clicks do not restart a jump in mid-air.
   */
  poke(time: number): void {
    if (this.appear || this.exit || this.hopAt !== null || this.cheerAt !== null) return;
    this.hop(time);
  }

  /** "Talks" for `seconds`: a soft nod. */
  speak(time: number, seconds: number): void {
    if (this.hidden || this.reduced()) return;
    this.talk = { t0: time, t1: time + clamp(seconds, 0.5, 3) };
  }

  /**
   * The pose at `time` (seconds, monotonic).
   * @param time current time in seconds
   * @returns what the renderer has to draw
   */
  update(time: number): MascotPose {
    if (this.reduced()) {
      return { ...REST, visible: !this.hidden };
    }

    const kind = this.options.kind;
    const P = this.persona;
    let x = 0;
    let y = 0;
    let scale = this.hidden ? 0.0001 : 1;
    let squashX = 1;
    let squashY = 1;
    let yaw = 0;
    let pitch = 0;
    let roll = 0;
    let fade = 1;
    let spin = 1;
    let flap = 1;
    let look: number | null = null;

    const flies = this.options.type === 'fly';
    // Squash and stretch: `stretch` > 1 makes the body taller and thinner, < 1 shorter and wider.
    // The volume is kept: the width changes by the inverse square root.
    let stretch = 1;

    // Rest. A ground pet stands on the floor and breathes; a flying pet hovers to the beat of its
    // wings (up fast, down slow) and drifts in a lazy figure eight, leaning into where it goes.
    yaw += this.facing * (P.face ?? 0.32) + this.glanceAt(time);
    if (flies) {
      const beat = time * P.bob[1];
      y += P.bob[0] * (Math.sin(beat) + 0.3 * Math.sin(2 * beat + 0.6));
      const drift = time * P.yaw[1] * 0.45;
      x += Math.sin(drift) * 0.03;
      y += Math.sin(2 * drift) * 0.012;
      // Banking: the roll follows the sideways speed (the derivative of the drift).
      roll += -Math.cos(drift) * P.roll[0] * 1.6 + Math.sin(time * P.roll[1]) * P.roll[0] * 0.4;
      // It noses down a little while it climbs on a wing beat, and up while it sinks.
      pitch += -Math.cos(beat) * P.bob[0] * 0.8;
    } else {
      const breath = Math.sin(time * P.bob[1] * 1.2);
      stretch *= 1 + 0.025 * breath;
      // Weight shifting from one foot to the other.
      roll += Math.sin(time * P.roll[1] * 0.5) * P.roll[0] * 0.7;
    }

    if (kind === 'drone') {
      x += (Math.sin(time * 23) + Math.sin(time * 37) * 0.5) * 0.0035;
      y += (Math.sin(time * 29) + Math.sin(time * 43) * 0.5) * 0.0028;
      pitch += Math.sin(time * 19) * 0.015;
    } else if (kind === 'ghost') {
      x += (Math.sin(time * 0.5) + Math.sin(time * 1.3 + 1.7) * 0.5) * 0.035;
    } else if (kind === 'bat') {
      x += Math.sin(time * 1.1) * 0.025;
    }

    // Signature gesture: only when nothing else is going on.
    if (!this.signature && this.signatureNext === 0 && !this.hidden) {
      this.signatureNext = time + this.between(P.sig.every);
    }
    if (!this.signature && !this.hidden && this.signatureNext !== 0 && time >= this.signatureNext) {
      if (this.isQuiet()) this.startSignature(time);
      else this.signatureNext = time + 0.5;
    }
    if (this.signature) {
      const sig = this.signature;
      const k = (time - sig.t0) / sig.dur;
      if (k >= 1) {
        this.signature = null;
      } else {
        const d = sig.dir;
        const wave = Math.sin(Math.PI * k);
        switch (sig.name) {
          case 'clip':
            yaw += wave * 0.1 * d;
            break;
          case 'peck':
            pitch += Math.abs(Math.sin(2 * Math.PI * k)) * 0.42;
            y -= Math.abs(Math.sin(2 * Math.PI * k)) * 0.025;
            break;
          case 'scan':
            yaw += Math.sin(2 * Math.PI * k) * 0.7 * d;
            roll += Math.sin(2 * Math.PI * k) * 0.18 * d;
            break;
          case 'look':
            look = wave * 0.85 * d;
            yaw += wave * 0.12 * d;
            break;
          case 'swoop':
            y -= wave * 0.08;
            x += wave * 0.035 * d;
            roll += wave * 0.4 * d;
            break;
          case 'fade':
            fade = 1 - 0.75 * wave;
            y -= wave * 0.03;
            break;
        }
      }
    }

    // The bat is a soft flyer: it never squashes or stretches. Other flyers do it less than
    // the ground pets, which carry their weight on their feet.
    const elastic = kind === 'bat' ? 0 : flies ? 0.5 : 1;

    // Entrance: pops out of the button and flies in along an arc, spinning once, stretched by
    // its speed. On arrival it touches down: a squash that rings and settles.
    if (this.appear) {
      const k = (time - this.appear.t0) / DURATION.appear;
      if (k >= 1) {
        this.landAt = this.appear.t0 + DURATION.appear;
        this.appear = null;
      } else {
        const t = clamp(k, 0, 1);
        const travel = easeOutCubic(t);
        const rest = 1 - travel;
        x += this.appear.from.x * rest;
        y += this.appear.from.y * rest + Math.sin(Math.PI * travel) * 0.18;
        // The size pops faster than the flight, with an overshoot.
        scale = Math.max(easeOutBack(clamp(t * 1.4, 0, 1)), 0.0001);
        yaw += rest * Math.PI * 2;
        roll += Math.sin(Math.PI * travel) * (this.appear.from.x > 0 ? -0.35 : 0.35);
        stretch *= 1 + 0.22 * elastic * (1 - t) * (1 - t);
      }
    }
    if (this.landAt !== null) {
      const t = time - this.landAt;
      if (t >= DURATION.land) {
        this.landAt = null;
      } else {
        stretch *= 1 - 0.16 * elastic * wobble(t, 3.2, 7);
      }
    }

    // Hop when the step changes: it crouches, takes off stretched, is round at the top, falls
    // stretched again and lands with a squash that settles like a spring.
    if (this.hopAt !== null) {
      const t = time - this.hopAt;
      if (t >= DURATION.hop) {
        this.hopAt = null;
      } else if (kind === 'bat') {
        // The bat just rises softly on its wings.
        const s = Math.sin(Math.PI * clamp(t / (HOP.crouch + HOP.air), 0, 1));
        y += s * HOP_HEIGHT * 0.9;
        roll += s * 0.12;
      } else if (P.hop === 'clip' && this.roles.has('hop')) {
        // Its own jump clip moves it, legs and all: a body jump on top would look stiff.
      } else {
        const jump = this.jump(t, HOP, HOP_HEIGHT, elastic);
        y += jump.y;
        stretch *= jump.stretch;
        pitch += jump.lean;
        const s = jump.air;
        // A model with a split jump plays each part when the body reaches it.
        if (this.hopPhase === 0 && t >= HOP.crouch) {
          this.hopPhase = 1;
          if (this.roles.has('air')) this.requests.push({ role: 'air', cap: HOP.air + 0.05 });
        }
        if (this.hopPhase === 1 && t >= HOP.crouch + HOP.air) {
          this.hopPhase = 2;
          if (this.roles.has('land')) this.requests.push({ role: 'land', cap: 0.35 });
        }
        if (kind === 'chicken') roll += Math.sin(4 * Math.PI * s) * 0.16;
        else if (kind === 'drone') pitch -= arc(s) * 0.25;
        else if (kind === 'owl') flap = Math.max(flap, 1 + 1.8 * arc(s) + (t < HOP.crouch ? 1 : 0));
        else if (kind === 'ghost') stretch *= 1 + 0.08 * arc(s);
      }
    }

    // Cheer on the last step: a bigger crouch, a high jump with a full turn, a hard landing.
    if (this.cheerAt !== null) {
      const t = time - this.cheerAt;
      const k = clamp((t - CHEER.crouch) / CHEER.air, 0, 1);
      if (t >= DURATION.cheer) {
        this.cheerAt = null;
      } else {
        if (this.cheerStyle === 'hooray') this.cheerClips(t);
        const c = this.cheerMove(t, k, elastic);
        x += c.x;
        y += c.y;
        yaw += c.yaw;
        pitch += c.pitch;
        roll += c.roll;
        stretch *= c.stretch;
        if (kind === 'drone') spin = Math.max(spin, 4);
        else if (kind === 'ovni') spin = Math.max(spin, 5);
        else if (kind === 'owl') flap = Math.max(flap, 2.6);
        else if (kind === 'ghost') fade *= 0.6 + 0.4 * Math.abs(Math.cos(6 * Math.PI * k));
      }
    }

    // Talking.
    if (this.talk) {
      if (time >= this.talk.t1) {
        this.talk = null;
      } else {
        const envelope = Math.min((time - this.talk.t0) / 0.15, (this.talk.t1 - time) / 0.2, 1);
        const e = clamp(envelope, 0, 1);
        // Each "syllable" is a little bounce of the body, in time with the nod.
        stretch *= 1 + 0.05 * elastic * e * Math.abs(Math.sin(time * P.talk[1] * 0.5));
        pitch += P.talk[0] * e * Math.sin(time * P.talk[1]);
        if (kind === 'drone') spin = Math.max(spin, 1 + 1.5 * e);
        // Towards the text: the side it is facing.
        if (kind === 'owl') look = -this.facing * 0.55 * e;
      }
    }

    // Exit: a quick wind-up (it crouches), then it shoots back to the button, stretched by the
    // speed, spinning and shrinking.
    if (this.exit) {
      const t = time - this.exit.t0;
      if (t < EXIT_WINDUP) {
        stretch *= 1 - 0.14 * elastic * smooth(t / EXIT_WINDUP);
      } else {
        const k = clamp((t - EXIT_WINDUP) / (DURATION.exit - EXIT_WINDUP), 0, 1);
        const e = easeInCubic(k);
        x += this.exit.to.x * e;
        y += this.exit.to.y * e;
        scale = Math.max(1 - e, 0.0001);
        yaw += k * Math.PI * 1.5;
        stretch *= 1 + 0.3 * elastic * Math.sin(Math.PI * k);
      }
      if (t >= DURATION.exit) {
        this.exit = null;
        this.hidden = true;
        this.leftScene = true;
      }
    }

    if (stretch !== 1) {
      squashY *= stretch;
      squashX *= 1 / Math.sqrt(stretch);
      // Planted: what the squash takes from the bottom of a standing pet is taken from its height,
      // so its feet stay on the floor instead of floating up.
      if (!flies) y -= (1 - stretch) * FOOT * scale;
    }

    return {
      visible: !this.hidden,
      x,
      y,
      scale,
      squashX,
      squashY,
      yaw,
      pitch,
      roll,
      fade,
      spin,
      flap,
      look,
    };
  }

  /** Nothing else is going on, so a signature gesture will not clash with another effect. */
  private isQuiet(): boolean {
    return (
      !this.appear &&
      !this.exit &&
      this.hopAt === null &&
      this.cheerAt === null &&
      !this.talk &&
      !this.signature &&
      !this.hidden
    );
  }

  private startSignature(time: number): void {
    const P = this.persona;
    const dir: 1 | -1 = this.random() < 0.5 ? -1 : 1;
    let name = P.sig.name;
    let dur = P.sig.dur;
    if (name === 'clip') {
      if (this.roles.has('fidget') && this.random() < 0.5) {
        // Half the time it shifts into its second rest pose instead (a fox lowers its head).
        // Played whole: a rest clip cut before its end snaps back to the idle pose.
        this.requests.push({ role: 'fidget', cap: FIDGET_CAP });
        dur = Math.max(dur, FIDGET_CAP);
      } else if (this.roles.has('sig')) {
        this.requests.push({ role: 'sig', cap: SIG_CAP });
        // The model's clip does the gesture: the body only accompanies it for about as long.
        dur = Math.max(dur, 1.2);
      } else {
        name = P.sig.fallback ?? 'swoop';
      }
    }
    this.signature = { t0: time, dir, name, dur };
    this.signatureNext = time + dur + this.between(P.sig.every);
  }

  private between(range: readonly [number, number]): number {
    return range[0] + this.random() * (range[1] - range[0]);
  }

  /**
   * One jump at `t` seconds since it started: crouch, flight and landing.
   * @param phases how long it crouches and how long it stays in the air
   * @param height top of the jump, in scene units
   * @param elastic how much the body squashes and stretches (0 = rigid)
   * @returns the height, the stretch, the lean of the body and the progress in the air (0 to 1)
   */
  private jump(
    t: number,
    phases: { readonly crouch: number; readonly air: number },
    height: number,
    elastic: number,
  ): { y: number; stretch: number; lean: number; air: number } {
    if (t < phases.crouch) {
      // Anticipation: it gathers itself, lower and wider, leaning forward.
      const c = smooth(t / phases.crouch);
      return { y: 0, stretch: 1 - 0.18 * elastic * c, lean: 0.08 * c, air: 0 };
    }
    const p = (t - phases.crouch) / phases.air;
    if (p < 1) {
      // Stretched while it goes fast (take-off and fall), round at the top where it slows down.
      return {
        y: height * arc(p),
        stretch: 1 + 0.16 * elastic * Math.abs(1 - 2 * p),
        lean: -0.1 * (1 - 2 * p),
        air: p,
      };
    }
    // Landing: the impact squashes it, then it rings back to its shape.
    const impact = wobble(t - phases.crouch - phases.air, 3.5, 8);
    return { y: 0, stretch: 1 - 0.2 * elastic * impact, lean: 0.05 * impact, air: 0 };
  }

  /**
   * Clips of a jump of joy, each when the body reaches its phase: the air and landing parts of
   * the pet's jump, then its celebration (a "yes!") once it is back on the floor.
   */
  private cheerClips(t: number): void {
    if (this.cheerPhase === 0 && t >= HOORAY.crouch) {
      this.cheerPhase = 1;
      if (this.roles.has('air')) this.requests.push({ role: 'air', cap: HOORAY.air + 0.05 });
      else if (this.roles.has('hop')) this.requests.push({ role: 'hop', cap: 0.9 });
    }
    if (this.cheerPhase === 1 && t >= HOORAY.crouch + HOORAY.air) {
      this.cheerPhase = 2;
      if (this.roles.has('land')) this.requests.push({ role: 'land', cap: 0.3 });
      this.requests.push({ role: 'cheer', cap: 1.5 });
    }
  }

  /**
   * The celebration of this pet at `t` seconds since it started.
   * @param k progress of the main move (0 to 1), after the crouch
   * @param elastic how much the body squashes and stretches (0 = rigid)
   */
  private cheerMove(
    t: number,
    k: number,
    elastic: number,
  ): { x: number; y: number; yaw: number; pitch: number; roll: number; stretch: number } {
    const move = { x: 0, y: 0, yaw: 0, pitch: 0, roll: 0, stretch: 1 };
    const turn = easeInOut(k) * Math.PI * 2;
    switch (this.cheerStyle) {
      case 'spin':
      case 'flip':
      case 'roll': {
        const jump = this.jump(t, CHEER, CHEER_HEIGHT, elastic);
        move.y = jump.y;
        move.stretch = jump.stretch;
        if (this.cheerStyle === 'spin') move.yaw = this.options.kind === 'ovni' ? turn * 2 : turn;
        else if (this.cheerStyle === 'flip') move.pitch = turn;
        else move.roll = turn;
        break;
      }
      case 'loop': {
        // A loop-the-loop: it climbs, goes over the top upside down and comes back where it was.
        if (t < CHEER.crouch) {
          move.y = -0.03 * smooth(t / CHEER.crouch);
        } else {
          const angle = easeInOut(clamp((t - CHEER.crouch) / 0.7, 0, 1)) * Math.PI * 2;
          move.x = Math.sin(angle) * 0.12;
          move.y = (1 - Math.cos(angle)) * 0.12;
          move.pitch = angle;
          move.stretch = 1 + 0.12 * elastic * Math.sin(angle / 2);
        }
        break;
      }
      case 'hooray': {
        // One big jump of joy: a deep crouch, a high leap leaning back at the top, and a landing
        // with weight. The pet's own jump clips follow it (see `cheerClips`).
        const jump = this.jump(t, HOORAY, CHEER_HEIGHT * 1.3, elastic);
        move.y = jump.y;
        move.stretch = jump.stretch;
        move.pitch = jump.air > 0 ? -0.18 * arc(jump.air) : jump.lean;
        break;
      }
      case 'dance': {
        // Side to side to the beat, with little bounces and a sway of the shoulders.
        const envelope = Math.sin(Math.PI * clamp(t / DURATION.cheer, 0, 1));
        move.x = Math.sin(2 * Math.PI * 2 * t) * 0.045 * envelope;
        move.roll = Math.sin(2 * Math.PI * 2 * t) * 0.25 * envelope;
        move.yaw = Math.sin(2 * Math.PI * t) * 0.35 * envelope;
        move.y = Math.abs(Math.sin(2 * Math.PI * 4 * t)) * 0.03 * envelope;
        move.stretch = 1 + 0.07 * elastic * Math.abs(Math.sin(2 * Math.PI * 4 * t)) * envelope;
        break;
      }
      case 'clip':
        // Its own celebration clip moves it; the body stays where it is.
        break;
    }
    return move;
  }

  /**
   * Head turn while looking around: every few seconds it glances to one side, holds it and moves
   * on, like a game character, instead of swaying all the time.
   */
  private glanceAt(time: number): number {
    const g = this.glance;
    const turned = (at: number): number =>
      g.from +
      (g.to - g.from) * smooth(clamp((at - g.t0) / (this.persona.glanceTurn ?? GLANCE.turn), 0, 1));
    if (!this.hidden && !this.appear && time >= g.next) {
      this.glance = {
        from: turned(time),
        to: (this.random() * 2 - 1) * this.persona.yaw[0] * GLANCE.reach,
        t0: time,
        next: time + this.between(this.persona.glanceEvery ?? GLANCE.every),
      };
      return this.glance.from;
    }
    return turned(time);
  }
}
