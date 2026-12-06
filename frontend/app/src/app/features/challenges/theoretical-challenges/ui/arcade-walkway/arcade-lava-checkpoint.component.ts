import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';

@Component({
  selector: 'div[arcadeLavaCheckpoint]',
  template: `
    <div class="checkpoint" [class.active]="active()" [class.activating]="activating()">
      <span class="volcano"></span>
      <span class="eruption"></span>
      <span class="ember ember-one"></span>
      <span class="ember ember-two"></span>
      <span class="ember ember-three"></span>
    </div>
  `,
  styleUrl: './arcade-lava-checkpoint.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeLavaCheckpointComponent {
  readonly active = input(false);
  protected readonly activating = signal(false);
  private initialized = false;
  private played = false;
  private timer: ReturnType<typeof setTimeout> | undefined;

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.timer));
    effect(() => {
      const active = this.active();
      if (!this.initialized) {
        this.initialized = true;
        this.played = active;
        return;
      }
      if (!active || this.played) return;
      this.played = true;
      this.activating.set(true);
      this.timer = setTimeout(() => this.activating.set(false), 1200);
    });
  }
}
