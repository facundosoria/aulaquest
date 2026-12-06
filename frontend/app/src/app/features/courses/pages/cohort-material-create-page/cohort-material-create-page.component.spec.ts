import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { CourseContentService } from '../../data-access/course-content.service';
import { CohortMaterialCreatePageComponent } from './cohort-material-create-page.component';

describe('CohortMaterialCreatePageComponent', () => {
  let fixture: ComponentFixture<CohortMaterialCreatePageComponent>;
  let component: CohortMaterialCreatePageComponent;
  let contentService: {
    publish: ReturnType<typeof vi.fn>;
  };
  let router: {
    navigateByUrl: ReturnType<typeof vi.fn>;
  };

  beforeEach(async () => {
    contentService = {
      publish: vi.fn().mockReturnValue(of({ id: 'content-1', title: 'Doc' })),
    };
    router = {
      navigateByUrl: vi.fn().mockResolvedValue(true),
    };

    await TestBed.configureTestingModule({
      imports: [CohortMaterialCreatePageComponent],
      providers: [
        provideSpanishI18n(),
        { provide: CourseContentService, useValue: contentService },
        { provide: Router, useValue: router },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(CohortMaterialCreatePageComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('cohortId', 'cohort-123');
    fixture.detectChanges();
  });

  it('renders title, subtitle and editor', () => {
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('header h1')?.textContent?.trim()).toBeTruthy();
    expect(host.querySelector('header p')?.textContent?.trim()).toBeTruthy();
    expect(host.querySelector('app-section-resources-editor')).not.toBeNull();
  });

  it('disables Volver while the material is being uploaded', () => {
    contentService.publish.mockReturnValue(new Subject());
    const back = (): HTMLButtonElement =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('footer button')!;
    expect(back().disabled).toBe(false);

    component.publishFile(new File(['content'], 'syllabus.pdf', { type: 'application/pdf' }));
    fixture.detectChanges();

    expect(back().disabled).toBe(true);
  });

  it('does not navigate when the upload ends after the person already left', () => {
    const upload = new Subject<unknown>();
    contentService.publish.mockReturnValue(upload);
    component.publishFile(new File(['content'], 'syllabus.pdf', { type: 'application/pdf' }));

    fixture.destroy();
    // The upload is a chain (create, send the bytes, confirm): leaving must not cut it off, or the
    // material stays created and never confirmed.
    expect(upload.observed).toBe(true);
    upload.next({ id: 'content-1' });
    upload.complete();

    expect(router.navigateByUrl).not.toHaveBeenCalled();
  });

  it('tells the person with a toast when the upload fails after they already left', () => {
    const upload = new Subject<unknown>();
    contentService.publish.mockReturnValue(upload);
    const toast = vi.spyOn(TestBed.inject(ToastService), 'error');
    component.publishFile(new File(['content'], 'syllabus.pdf', { type: 'application/pdf' }));

    fixture.destroy();
    upload.error(new Error('upload failed'));

    expect(toast).toHaveBeenCalledTimes(1);
    expect(router.navigateByUrl).not.toHaveBeenCalled();
  });

  it('publishes a file directly delegating to CourseContentService', () => {
    const file = new File(['content'], 'syllabus.pdf', { type: 'application/pdf' });
    component.publishFile(file);

    expect(contentService.publish).toHaveBeenCalledWith('cohort-123', {
      type: 'FILE',
      title: 'syllabus.pdf',
      file,
    });
    expect(router.navigateByUrl).toHaveBeenCalledWith('/courses/cohort-123/general');
  });

  it('publishes external content delegating validation to backend service', () => {
    component.publishExternal({
      type: 'LINK',
      title: '  Documentación oficial  ',
      externalUrl: 'https://angular.dev',
    });

    expect(contentService.publish).toHaveBeenCalledWith('cohort-123', {
      type: 'LINK',
      title: 'Documentación oficial',
      url: 'https://angular.dev',
    });
  });

  it('publishes a YouTube link as an external video', () => {
    component.publishExternal({
      type: 'LINK',
      title: 'Clase de punteros',
      externalUrl: 'https://youtu.be/dQw4w9WgXcQ',
    });

    expect(contentService.publish).toHaveBeenCalledWith('cohort-123', {
      type: 'VIDEO_EXTERNAL',
      title: 'Clase de punteros',
      url: 'https://youtu.be/dQw4w9WgXcQ',
    });
  });

  it('blocks a YouTube page that is not a video', () => {
    component.publishExternal({
      type: 'LINK',
      title: 'Página principal',
      externalUrl: 'https://www.youtube.com',
    });

    expect(contentService.publish).not.toHaveBeenCalled();
    expect(component.requestError()).toContain('Pegá el enlace de un video');
  });

  it('navigates back to safe returnUrl when specified', () => {
    fixture.componentRef.setInput('returnUrl', '/roadmap/play/c-123');
    fixture.detectChanges();

    component.goBack();
    expect(router.navigateByUrl).toHaveBeenCalledWith('/roadmap/play/c-123');
  });

  it('displays error callout when service fails', () => {
    contentService.publish.mockReturnValue(throwError(() => ({ status: 403 })));

    component.publishExternal({
      type: 'LINK',
      title: 'Guía',
      externalUrl: 'https://guia.com',
    });
    fixture.detectChanges();

    expect(component.requestError()).toBeTruthy();
    const host = fixture.nativeElement as HTMLElement;
    const callout = host.querySelector('generic-callout[tone="danger"]');
    expect(callout).not.toBeNull();
  });

  describe('in a section («Añadir contenido» of a section)', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('sectionId', 'section-7');
      fixture.componentRef.setInput('returnUrl', '/courses/cohort-123/general/sections/section-7');
      fixture.detectChanges();
    });

    it('publishes the material in the section and goes back to it', () => {
      const file = new File(['content'], 'guia.pdf', { type: 'application/pdf' });
      component.publishFile(file);

      expect(contentService.publish).toHaveBeenCalledWith(
        'cohort-123',
        { type: 'FILE', title: 'guia.pdf', file },
        'section-7',
      );
      expect(router.navigateByUrl).toHaveBeenCalledWith(
        '/courses/cohort-123/general/sections/section-7',
      );
    });

    it('does not show the roadmap draft notice unless a node draft waits for it', () => {
      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('generic-callout[tone="info"]')).toBeNull();

      fixture.componentRef.setInput('nodeDraft', true);
      fixture.detectChanges();

      expect(host.querySelector('generic-callout[tone="info"]')).not.toBeNull();
    });
  });
});
