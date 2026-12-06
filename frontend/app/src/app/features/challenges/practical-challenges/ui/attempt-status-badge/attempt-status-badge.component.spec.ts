import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { By } from '@angular/platform-browser';

import { GenericBadge } from '@2026-p4-fe/ui';

import { AttemptStatus } from '../../data-access/practical-challenges.models';
import { AttemptStatusBadgeComponent } from './attempt-status-badge.component';

describe('AttemptStatusBadgeComponent', () => {
  let fixture: ComponentFixture<AttemptStatusBadgeComponent>;

  const nativeText = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';
  const badge = (): GenericBadge =>
    fixture.debugElement.query(By.directive(GenericBadge)).componentInstance as GenericBadge;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AttemptStatusBadgeComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AttemptStatusBadgeComponent);
  });

  it('renders the started label', () => {
    fixture.componentRef.setInput('status', AttemptStatus.Started);
    fixture.detectChanges();

    expect(nativeText()).toContain('En curso');
    expect(badge().tone()).toBe('neutral');
    expect(badge().appearance()).toBe('outline');
    expect(badge().size()).toBe('sm');
  });

  it('renders the submitted label', () => {
    fixture.componentRef.setInput('status', AttemptStatus.Submitted);
    fixture.detectChanges();

    expect(nativeText()).toContain('Entregado');
    expect(badge().tone()).toBe('success');
    expect(badge().appearance()).toBe('outline');
    expect(badge().size()).toBe('sm');
  });
});
