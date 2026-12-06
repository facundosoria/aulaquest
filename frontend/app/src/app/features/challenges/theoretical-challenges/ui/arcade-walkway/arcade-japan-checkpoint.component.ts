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
  selector: 'div[arcadeJapanCheckpoint]',
  template: `
    <div class="shrine" [class.active]="active()" [class.activating]="activating()">
      <span class="sigil"></span>
      <span class="ring"></span>
      <span class="torii"></span>
      <span class="gong"></span>
      <span class="spirit"></span>
    </div>
  `,
  styleUrl: './arcade-japan-checkpoint.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeJapanCheckpointComponent {
  readonly active = input(false);
  protected readonly activating = signal(false);
  private initialized = false;
  private played = false;
  private timer: ReturnType<typeof setTimeout> | undefined;
  private audio: HTMLAudioElement | undefined;

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      clearTimeout(this.timer);
      this.audio?.pause();
    });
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
      this.timer = setTimeout(() => this.activating.set(false), 1300);
      if (typeof Audio !== 'undefined') {
        this.audio = new Audio('assets/theoretical-challenges/arcade/cemetery/ferryman/bell.wav');
        this.audio.volume = 0.25;
        void this.audio.play().catch(() => {
          /* Browser autoplay policy can prevent the sound. */
        });
      }
    });
  }
}
