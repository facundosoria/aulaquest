import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ArcadeBridgeComponent } from './arcade-bridge.component';

describe('ArcadeBridgeComponent', () => {
  let fixture: ComponentFixture<ArcadeBridgeComponent>;

  beforeEach(() => {
    fixture = TestBed.createComponent(ArcadeBridgeComponent);
    fixture.componentRef.setInput('gapNumber', 2);
    fixture.componentRef.setInput('hasPit', true);
    fixture.componentRef.setInput('plankLabel', 'respuesta');
  });

  it('draws an answered span over water and retains the gap number', () => {
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('.pit .sea')).not.toBeNull();
    expect(host.querySelector('.hole.filled .plank-word')?.textContent).toContain('respuesta');
    expect(host.querySelector('.hole-sign')?.textContent).toContain('2');

    fixture.componentRef.setInput('plankLabel', null);
    fixture.detectChanges();
    expect(host.querySelector('.hole.filled')).toBeNull();
  });
});
