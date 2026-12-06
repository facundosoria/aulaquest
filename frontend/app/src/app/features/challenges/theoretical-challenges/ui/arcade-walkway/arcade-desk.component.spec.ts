import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ArcadeDeskComponent } from './arcade-desk.component';

describe('ArcadeDeskComponent', () => {
  let fixture: ComponentFixture<ArcadeDeskComponent>;

  beforeEach(() => {
    fixture = TestBed.createComponent(ArcadeDeskComponent);
  });

  it('draws the gap label over the desk only when the machine answers a blank', () => {
    const host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    expect(host.querySelector('.gap-tag')).toBeNull();

    fixture.componentRef.setInput('gapLabel', 'Espacio 1');
    fixture.detectChanges();
    expect(host.querySelector('.gap-tag')?.textContent).toContain('Espacio 1');
  });
});
