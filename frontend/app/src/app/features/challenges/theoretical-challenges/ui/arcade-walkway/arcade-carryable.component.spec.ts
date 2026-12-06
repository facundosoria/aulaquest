import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ArcadeCarryableComponent } from './arcade-carryable.component';

describe('ArcadeCarryableComponent', () => {
  let fixture: ComponentFixture<ArcadeCarryableComponent>;

  beforeEach(() => {
    fixture = TestBed.createComponent(ArcadeCarryableComponent);
    fixture.componentRef.setInput('kind', 'pedestal');
    fixture.componentRef.setInput('letter', 'B');
    fixture.componentRef.setInput('occupant', 'agua');
    fixture.componentRef.setInput('image', "url('crate.png')");
    fixture.componentRef.setInput('skinned', true);
  });

  it('keeps the pedestal label and its carried item as separate art layers', () => {
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.hole-sign')?.textContent).toBe('B');
    expect(host.querySelector('.crate.on-pedestal .crate-word')?.textContent).toBe('agua');
    expect(host.querySelector('.crate.on-pedestal')?.classList.contains('skinned')).toBe(true);
    expect(host.querySelector<HTMLElement>('.crate.on-pedestal')!.style.backgroundImage).toBe(
      'url("crate.png")',
    );

    fixture.componentRef.setInput('occupant', null);
    fixture.detectChanges();
    expect(host.querySelector('.crate.on-pedestal')).toBeNull();
  });
});
