import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ArcadeChoiceDoorComponent } from './arcade-choice-door.component';

describe('ArcadeChoiceDoorComponent', () => {
  let fixture: ComponentFixture<ArcadeChoiceDoorComponent>;

  beforeEach(() => {
    fixture = TestBed.createComponent(ArcadeChoiceDoorComponent);
    fixture.componentRef.setInput('letter', 'B');
    fixture.componentRef.setInput('gapLabel', 'Espacio 2');
  });

  it('keeps the option plaque and the first gap label inside the door drawing', () => {
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('.door-sign')?.textContent).toContain('B');
    expect(host.querySelector('.gap-tag')?.textContent).toContain('Espacio 2');

    fixture.componentRef.setInput('gapLabel', null);
    fixture.detectChanges();
    expect(host.querySelector('.gap-tag')).toBeNull();
  });

  it('draws no letter sign when nobody picks the chest by hand (autopilot)', () => {
    fixture.componentRef.setInput('letter', null);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('.door-sign')).toBeNull();
  });

  it('shows lunar dust instead of coins only while a space checkpoint activates', () => {
    fixture.componentRef.setInput('space', true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.lunar-dust')).toBeNull();
    fixture.componentRef.setInput('gold', true);
    fixture.detectChanges();
    expect(host.querySelectorAll('.dust-particle').length).toBeGreaterThan(0);
    expect(host.querySelector('.coin')).toBeNull();
    fixture.componentRef.setInput('gold', false);
    fixture.detectChanges();
    expect(host.querySelector('.lunar-dust')).toBeNull();
  });

  it('shows petals instead of coins for the meadow checkpoint activation', () => {
    fixture.componentRef.setInput('gold', true);
    fixture.componentRef.setInput('meadow', true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.petals')).not.toBeNull();
    expect(host.querySelector('.coin')).toBeNull();
  });

  it('shows sparks instead of coins only when a pirate checkpoint activates', () => {
    fixture.componentRef.setInput('pirate', true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.pirate-sparks')).toBeNull();
    fixture.componentRef.setInput('gold', true);
    fixture.detectChanges();
    expect(host.querySelectorAll('.pirate-spark').length).toBeGreaterThan(0);
    expect(host.querySelector('.coin')).toBeNull();
    fixture.componentRef.setInput('gold', false);
    fixture.detectChanges();
    expect(host.querySelector('.pirate-sparks')).toBeNull();
  });

  it('keeps the existing coin effect in other scenes', () => {
    fixture.componentRef.setInput('gold', true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.coin')).not.toBeNull();
    expect(host.querySelector('.petals')).toBeNull();
  });

  it('shows ghosts without coins when the cemetery checkpoint activates', () => {
    fixture.componentRef.setInput('cemetery', true);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.ghost')).toBeNull();
    fixture.componentRef.setInput('gold', true);
    fixture.detectChanges();
    expect(host.querySelectorAll('.ghost').length).toBe(2);
    expect(host.querySelector('.coin')).toBeNull();
  });

  it('does not show coins for the desert checkpoint activation', () => {
    fixture.componentRef.setInput('gold', true);
    fixture.componentRef.setInput('desert', true);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.coin')).toBeNull();
  });
});
