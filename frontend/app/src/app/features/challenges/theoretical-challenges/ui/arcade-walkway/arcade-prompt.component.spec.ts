import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ArcadePromptComponent } from './arcade-prompt.component';

describe('ArcadePromptComponent', () => {
  let fixture: ComponentFixture<ArcadePromptComponent>;

  beforeEach(() => {
    fixture = TestBed.createComponent(ArcadePromptComponent);
    fixture.componentRef.setInput('label', 'Subir');
  });

  it('renders the controller-provided interaction hint on the positioned host', () => {
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent?.trim()).toBe('Subir');
    expect(host.tagName).toBe('DIV');
  });
});
