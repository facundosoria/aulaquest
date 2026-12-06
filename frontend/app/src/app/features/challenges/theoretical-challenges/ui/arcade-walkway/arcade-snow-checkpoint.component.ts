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
  selector: 'div[arcadeSnowCheckpoint]',
  template: `
    <div class="checkpoint" [class.active]="active()" [class.activating]="activating()">
      <span class="post"></span>
      <span class="lit-lantern"></span>
      <span class="lamp-light"></span>
      <span class="flake flake-one"></span>
      <span class="flake flake-two"></span>
      <span class="flake flake-three"></span>
    </div>
  `,
  styleUrl: './arcade-snow-checkpoint.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeSnowCheckpointComponent {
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
