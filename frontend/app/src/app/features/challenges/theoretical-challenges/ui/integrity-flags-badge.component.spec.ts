import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { IntegrityFlagsBadgeComponent } from './integrity-flags-badge.component';

describe('IntegrityFlagsBadgeComponent', () => {
  let fixture: ComponentFixture<IntegrityFlagsBadgeComponent>;
  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [IntegrityFlagsBadgeComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(IntegrityFlagsBadgeComponent);
  });
  it('shows the count when alerts exist and hides when empty', () => {
    fixture.componentRef.setInput('count', 3);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('3 alertas');
    fixture.componentRef.setInput('count', 0);
    fixture.detectChanges();
    expect(root.textContent?.trim()).toBe('');
  });
});
