import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ArcadeSealsComponent } from './arcade-seals.component';

describe('ArcadeSealsComponent', () => {
  let fixture: ComponentFixture<ArcadeSealsComponent>;

  beforeEach(() => {
    fixture = TestBed.createComponent(ArcadeSealsComponent);
    fixture.componentRef.setInput('seals', [
      { itemVersionId: 1, lit: true, image: null, imageWidth: '15px' },
      { itemVersionId: 2, lit: false, image: 'flag.png', imageWidth: '15px' },
    ]);
  });

  it('keeps answer state visible as dots or as dimmed scene-art flags', () => {
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const seals = host.querySelectorAll('.seal');
    expect(seals.length).toBe(2);
    expect(seals[0].classList.contains('lit')).toBe(true);
    expect(seals[0].classList.contains('picture')).toBe(false);
    expect(seals[1].classList.contains('picture')).toBe(true);
    expect(seals[1].querySelector('img')?.getAttribute('src')).toBe('flag.png');
    expect(seals[1].querySelector('img')?.getAttribute('style')).toContain('15px');
  });
});
