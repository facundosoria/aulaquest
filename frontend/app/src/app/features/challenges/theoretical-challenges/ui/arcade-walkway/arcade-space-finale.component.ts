import {
  ChangeDetectionStrategy,
  Component,
  InjectionToken,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';

import { ArcadeActorComponent } from './arcade-actor.component';
import {
  ASTRONAUT_BODY_HEIGHT,
  ROCKET_BODY_HEIGHT,
  SPACE_PIXEL_ART,
  SpacePixelSprite,
  spaceSpriteStyle,
} from './space-rocket-sprites';
import {
  SPACE_ROCKET_ART,
  SPACE_ROCKET_DURATION_MS,
  SPACE_ROCKET_SOURCES,
  rocketAnimationFrame,
  rocketEase,
  rocketGeometry,
  rocketPose,
  rocketTrail,
} from './space-rocket';

export interface SpaceRocketClock {
  request(callback: FrameRequestCallback): number;
  cancel(id: number): void;
}
export const SPACE_ROCKET_CLOCK = new InjectionToken<SpaceRocketClock>('Space rocket clock', {
  providedIn: 'root',
  factory: (): SpaceRocketClock => ({
    request: (callback): number => requestAnimationFrame(callback),
    cancel: (id): void => cancelAnimationFrame(id),
  }),
});

@Component({
  selector: 'app-arcade-space-finale',
  imports: [ArcadeActorComponent],
  templateUrl: './arcade-space-finale.component.html',
  styleUrl: './arcade-space-finale.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { 'aria-hidden': 'true' },
})
export class ArcadeSpaceFinaleComponent {
  private readonly clock = inject(SPACE_ROCKET_CLOCK);
  readonly active = input(false);
  readonly submitted = input(false);
  readonly sceneWidth = input(960);
  readonly sceneHeight = input(540);
  readonly floorPercent = input(17.5);
  readonly anchorScreenX = input(720);
  readonly petOffset = input(0);
  readonly petSize = input(100);
  readonly ground = input(0);
  readonly sprite = input.required<Record<string, string>>();
  readonly finished = output<void>();
  readonly elapsed = signal(0);
  readonly art = SPACE_ROCKET_ART;
  readonly preloadSources = SPACE_ROCKET_SOURCES;
  readonly geometry = computed(() =>
    rocketGeometry(
      this.sceneWidth(),
      this.sceneHeight(),
      this.floorPercent(),
      this.anchorScreenX(),
      this.petSize(),
    ),
  );
  readonly scale = computed(() => this.geometry().scale);
  readonly pose = computed(() => rocketPose(this.elapsed(), this.geometry()));
  readonly vehicleTransform = computed(
    () => `translate3d(${this.pose().x}px, ${-this.pose().y}px, 0) rotate(${this.pose().angle}deg)`,
  );
  readonly rocketSource = `${SPACE_PIXEL_ART}/rocket-closed.png`;
  readonly rocketOpenSource = `${SPACE_PIXEL_ART}/rocket-open.png`;
  readonly rocketStyle = computed(() =>
    spaceSpriteStyle('rocket-closed', ROCKET_BODY_HEIGHT, this.scale(), this.geometry().baseY),
  );
  readonly hatchOpen = computed(
    () => rocketEase(this.elapsed(), 350, 530) * (1 - rocketEase(this.elapsed(), 1660, 1820)),
  );
  readonly frontStyle = computed(() => {
    const style = spaceSpriteStyle('rocket-closed', ROCKET_BODY_HEIGHT, this.scale());
    return { ...style, left: `${this.geometry().baseX + parseFloat(style['left'])}px` };
  });
  readonly boarding = computed(() => rocketEase(this.elapsed(), 1350, 1660));
  readonly petVisible = computed(() => this.elapsed() < 1660);
  readonly astronautVisible = computed(() => this.elapsed() < 1300);
  private readonly astronautPose = computed<SpacePixelSprite>(() => {
    const time = this.elapsed();
    if (time < 350 || time >= 1050) return 'astronaut-idle';
    const step = Math.floor((time - 350) / 110) % 4;
    return step === 0 ? 'astronaut-walk' : step === 2 ? 'astronaut-walk-alt' : 'astronaut-idle';
  });
  readonly astronautSource = computed(() => `${SPACE_PIXEL_ART}/${this.astronautPose()}.png`);
  readonly astronautStyle = computed(() =>
    spaceSpriteStyle(this.astronautPose(), ASTRONAUT_BODY_HEIGHT, this.scale()),
  );
  readonly astronautTransform = computed(() => {
    const g = this.geometry();
    const time = this.elapsed();
    const walk = rocketEase(time, 350, 1050);
    const enter = rocketEase(time, 1050, 1300);
    const x = g.baseX - 128 * g.scale + 96 * g.scale * walk + 32 * g.scale * enter;
    const y = 51 * g.scale * enter + Math.sin(enter * Math.PI) * 10 * g.scale;
    return `translate3d(${x}px, ${-y}px, 0) scale(${1 - enter * 0.25})`;
  });
  readonly astronautOpacity = computed(() => 1 - rocketEase(this.elapsed(), 1230, 1300));
  readonly petX = computed(
    () => this.petOffset() + (this.geometry().baseX - this.petOffset()) * this.boarding(),
  );
  readonly petY = computed(
    () =>
      51 * this.scale() * this.boarding() +
      Math.sin(this.boarding() * Math.PI) * this.petSize() * 0.25,
  );
  readonly petTransform = computed(() => {
    const fit = Math.min(1, (112 * this.scale()) / Math.max(1, this.petSize()));
    const size = 1 + (fit - 1) * this.boarding();
    return `translate3d(${this.petX() - this.petSize() / 2}px, ${-this.petY()}px, 0) scale(${size})`;
  });
  readonly petOpacity = computed(() => 1 - rocketEase(this.elapsed(), 1600, 1660));
  readonly flameSource = computed(
    () => this.art + '/' + rocketAnimationFrame('engine_flame', this.elapsed() - 2000),
  );
  readonly smokeSource = computed(
    () => this.art + '/' + rocketAnimationFrame('launch_smoke', this.elapsed() - 2000),
  );
  readonly smokeOpacity = computed(() => 1 - rocketEase(this.elapsed(), 2440, 2660));
  readonly particles = computed(() =>
    this.active() ? rocketTrail(this.elapsed(), this.geometry()) : [],
  );

  constructor() {
    effect(onCleanup => {
      const active = this.active();
      let frame: number | null = null;
      let cancelled = false;
      onCleanup(() => {
        cancelled = true;
        if (frame !== null) this.clock.cancel(frame);
      });
      untracked(() => this.elapsed.set(0));
      if (!active) return;
      let startedAt: number | null = null;
      const render = (now: number): void => {
        if (cancelled) return;
        startedAt ??= now;
        this.elapsed.set(Math.min(SPACE_ROCKET_DURATION_MS, Math.max(0, now - startedAt)));
        if (this.elapsed() >= SPACE_ROCKET_DURATION_MS) {
          frame = null;
          this.finished.emit();
        } else frame = this.clock.request(render);
      };
      frame = this.clock.request(render);
    });
  }
}
