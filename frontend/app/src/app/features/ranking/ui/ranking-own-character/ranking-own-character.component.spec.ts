import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { AvatarModularService } from '../../../harbor/data-access/avatar-modular.service';
import { RankingOwnCharacterComponent } from './ranking-own-character.component';

@Component({
  imports: [RankingOwnCharacterComponent],
  template: `
    <app-ranking-own-character [height]="120">
      <span class="fallback">AN</span>
    </app-ranking-own-character>
  `,
})
class HostComponent {}

describe('RankingOwnCharacterComponent', () => {
  it('keeps the photo or initials without WebGL, and never asks for the character', async () => {
    const load = vi.fn();
    TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [{ provide: AvatarModularService, useValue: { load, read: (): null => null } }],
    });
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('.fallback')?.textContent).toBe('AN');
    expect(el.querySelector('canvas.character.ready')).toBeNull();
    expect(el.querySelector('canvas')?.getAttribute('aria-hidden')).toBe('true');
    expect(load).not.toHaveBeenCalled();
  });
});
