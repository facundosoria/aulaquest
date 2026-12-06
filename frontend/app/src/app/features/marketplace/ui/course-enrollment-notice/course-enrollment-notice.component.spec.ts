import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { CourseEnrollmentNoticeComponent } from './course-enrollment-notice.component';

describe('CourseEnrollmentNoticeComponent (US-1036 · Task #1041)', () => {
  let fixture: ComponentFixture<CourseEnrollmentNoticeComponent>;
  let component: CourseEnrollmentNoticeComponent;

  const getHost = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CourseEnrollmentNoticeComponent],
      providers: [provideSpanishI18n(), provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CourseEnrollmentNoticeComponent);
    component = fixture.componentInstance;
  });

  describe('Scenario: Student is not enrolled (CA2)', () => {
    it('should render the default "not-enrolled" title and message in Spanish', () => {
      fixture.componentRef.setInput('status', 'not-enrolled');
      fixture.detectChanges();

      const element = getHost();
      const title =
        element.querySelector('.callout-title')?.textContent?.trim() ?? element.textContent;
      expect(title).toContain('No estás cursando esta materia');

      const text = element.querySelector('.notice-description')?.textContent?.trim();
      expect(text).toContain(
        'La tienda está reservada exclusivamente para estudiantes matriculados en este curso',
      );
    });

    it('should configure assertive aria-live and alert role for accessibility', () => {
      fixture.componentRef.setInput('status', 'not-enrolled');
      fixture.detectChanges();

      const alertEl = getHost().querySelector('[role="alert"]');
      expect(alertEl).not.toBeNull();
      expect(alertEl?.getAttribute('aria-live')).toBe('assertive');
    });

    it('should include the course name when provided', () => {
      fixture.componentRef.setInput('status', 'not-enrolled');
      fixture.componentRef.setInput('courseName', 'Programación IV');
      fixture.detectChanges();

      const text = getHost().querySelector('.notice-description')?.textContent?.trim();
      expect(text).toContain('No estás cursando la materia "Programación IV"');
    });

    it('should not show a retry button by default when not-enrolled', () => {
      fixture.componentRef.setInput('status', 'not-enrolled');
      fixture.detectChanges();

      const button = getHost().querySelector('.notice-actions generic-button');
      expect(button).toBeNull();
    });
  });

  describe('Scenario: Service unavailable or timed out (CA3)', () => {
    it('should render the verification unavailable title and retry prompt', () => {
      fixture.componentRef.setInput('status', 'verification-unavailable');
      fixture.detectChanges();

      const element = getHost();
      expect(element.textContent).toContain('No se pudo verificar tu matrícula');
      expect(element.textContent).toContain('El servicio de Cursos no respondió a tiempo');

      const button = element.querySelector('.notice-actions generic-button');
      expect(button).not.toBeNull();
      expect(button?.textContent?.trim()).toContain('Reintentar verificación');
    });

    it('should emit retry output when the retry button is clicked', () => {
      fixture.componentRef.setInput('status', 'verification-unavailable');
      fixture.detectChanges();

      const retrySpy = vi.fn();
      component.retry.subscribe(retrySpy);

      const host = getHost();
      const button =
        host.querySelector<HTMLElement>('.notice-actions generic-button button') ??
        host.querySelector<HTMLElement>('.notice-actions generic-button');
      button?.click();

      expect(retrySpy).toHaveBeenCalledTimes(1);
    });

    it('should render optional detail if supplied', () => {
      fixture.componentRef.setInput('status', 'verification-unavailable');
      fixture.componentRef.setInput('detail', 'Timeout after 3000ms');
      fixture.detectChanges();

      const detailEl = getHost().querySelector('.notice-detail');
      expect(detailEl?.textContent?.trim()).toBe('Timeout after 3000ms');
    });
  });

  describe('Custom title and message overrides', () => {
    it('should allow custom title and message overrides', () => {
      fixture.componentRef.setInput('status', 'not-enrolled');
      fixture.componentRef.setInput('title', 'Acceso Restringido');
      fixture.componentRef.setInput('message', 'Mensaje personalizado');
      fixture.detectChanges();

      const element = getHost();
      expect(element.textContent).toContain('Acceso Restringido');
      expect(element.textContent).toContain('Mensaje personalizado');
    });
  });
});
