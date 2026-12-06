import { ComponentFixture, TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { InvitationPhotoComponent } from './invitation-photo.component';

interface PickerInternals {
  onSelected(files: File[]): void;
  cancel(): void;
  remove(): void;
}

describe('InvitationPhotoComponent', () => {
  let fixture: ComponentFixture<InvitationPhotoComponent>;

  const picker = (): PickerInternals => fixture.componentInstance as unknown as PickerInternals;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const png = (): File => new File(['x'], 'ana.png', { type: 'image/png' });

  // The crop dialog measures its frame; jsdom has no ResizeObserver.
  beforeEach(() => {
    vi.stubGlobal(
      'ResizeObserver',
      class {
        observe(): void {
          // The frame width is not needed here.
        }
        unobserve(): void {
          // Nothing was observed.
        }
        disconnect(): void {
          // Nothing was observed.
        }
      },
    );
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(InvitationPhotoComponent);
    fixture.componentRef.setInput('name', 'Ana Paz');
    fixture.componentRef.setInput('keyPrefix', 'auth.staffInvitation');
    fixture.detectChanges();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('refuses a file that is not JPG, PNG or WebP without opening the crop', () => {
    const rejected = vi.fn();
    fixture.componentInstance.photoRejected.subscribe(rejected);

    picker().onSelected([new File(['x'], 'doc.pdf', { type: 'application/pdf' })]);
    fixture.detectChanges();

    expect(rejected).toHaveBeenCalledTimes(1);
    expect(host().querySelector('app-image-crop-dialog')).toBeNull();
    expect(host().textContent).toContain('Elegí una imagen JPG, PNG o WebP');
  });

  it('refuses a file heavier than 5 MB', () => {
    const big = png();
    Object.defineProperty(big, 'size', { value: 6 * 1024 * 1024 });

    picker().onSelected([big]);
    fixture.detectChanges();

    expect(host().querySelector('app-image-crop-dialog')).toBeNull();
    expect(host().textContent).toContain('no puede pesar más de 5 MB');
  });

  it('opens the crop for a valid file and only emits the adjusted photo', () => {
    const applied = vi.fn();
    fixture.componentInstance.photoApplied.subscribe(applied);

    picker().onSelected([png()]);
    fixture.detectChanges();

    expect(host().querySelector('app-image-crop-dialog')).not.toBeNull();
    expect(applied).not.toHaveBeenCalled();
  });

  it('cancelling the crop closes it and keeps the picker as it was', () => {
    picker().onSelected([png()]);
    fixture.detectChanges();

    picker().cancel();
    fixture.detectChanges();

    expect(host().querySelector('app-image-crop-dialog')).toBeNull();
  });

  it('keeps the crop open while it uploads and when the upload fails, and closes it when done', () => {
    picker().onSelected([png()]);
    fixture.componentRef.setInput('uploading', true);
    fixture.detectChanges();
    expect(host().querySelector('app-image-crop-dialog')).not.toBeNull();

    fixture.componentRef.setInput('uploadError', 'No pudimos subir la foto');
    fixture.componentRef.setInput('uploading', false);
    fixture.detectChanges();
    expect(host().querySelector('app-image-crop-dialog')).not.toBeNull();

    fixture.componentRef.setInput('uploadError', null);
    fixture.componentRef.setInput('uploading', true);
    fixture.detectChanges();
    fixture.componentRef.setInput('uploading', false);
    fixture.detectChanges();
    expect(host().querySelector('app-image-crop-dialog')).toBeNull();
  });

  it('offers to remove the photo only when there is one, and says so when there is none', () => {
    expect(host().textContent).toContain('creamos tu cuenta igual');
    expect(host().textContent).not.toContain('Quitar');

    fixture.componentRef.setInput('hasPhoto', true);
    fixture.detectChanges();

    expect(host().textContent).not.toContain('creamos tu cuenta igual');
    expect(host().textContent).toContain('Quitar');
  });
});
