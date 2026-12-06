import { Directive, HostListener, inject } from '@angular/core';
import { AudioService } from '../engine/audio.service';

/** One click sound for controls throughout the worlds, including projected menus and the avatar HUD. */
@Directive({ selector: '[appWorldUiSound]' })
export class WorldUiSoundDirective {
  private readonly audio = inject(AudioService);

  @HostListener('click', ['$event'])
  onClick(event: MouseEvent): void {
    if (!(event.target instanceof Element)) return;
    const control = event.target.closest<HTMLElement>(
      'button, a[href], [role="radio"], [role="tab"], input[type="radio"], input[type="checkbox"]',
    );
    if (
      !control ||
      control.matches(':disabled, [aria-disabled="true"]') ||
      control.closest('[aria-disabled="true"]')
    )
      return;
    if (control.closest('[data-world-sound="save"]')) this.audio.playConfirm();
    else this.audio.playClick();
  }
}
