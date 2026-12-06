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
  selector: 'div[arcadeCyberpunkCheckpoint]',
  template: `
    <div class="beacon" [class.active]="active()" [class.activating]="activating()">
      <span class="sky-beam"></span>
      <span class="energy energy-one"></span>
      <span class="energy energy-two"></span>
      <span class="ring"></span>
      <span class="spark spark-one"></span>
      <span class="spark spark-two"></span>
      <span class="spark spark-three"></span>
    </div>
  `,
  styleUrl: './arcade-cyberpunk-checkpoint.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeCyberpunkCheckpointComponent {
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
      this.timer = setTimeout(() => this.activating.set(false), 1100);
    });
  }
}
