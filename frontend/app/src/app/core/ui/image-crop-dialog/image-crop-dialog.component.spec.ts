import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n, provideSpanishI18n } from '../../i18n/i18n-testing';
import { ImageCropDialogComponent } from './image-crop-dialog.component';

interface TestSignal<T> {
  (): T;
  set(value: T): void;
}

interface Geometry {
  width: number;
  height: number;
}

interface CropDialogInternals {
  apply(): Promise<void>;
  startDrag(event: PointerEvent): void;
  endDrag(event: PointerEvent): void;
  onKey(event: KeyboardEvent): void;
  natural: { set(value: { width: number; height: number }): void };
  frameWidth: { set(value: number): void };
  focusX: TestSignal<number>;
  focusY: TestSignal<number>;
  zoom: TestSignal<number>;
  exportFailed: TestSignal<boolean>;
}

describe('ImageCropDialogComponent interactions', () => {
  let fixture: ComponentFixture<ImageCropDialogComponent>;
  let component: CropDialogInternals;

  // The stubbed ResizeObserver has no unobserve, so leaving it in place breaks later specs of
  // the same worker that use the real API.
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  beforeEach(() => {
    vi.stubGlobal(
      'ResizeObserver',
      class {
        observe(): void {
          // The test controls the frame width directly.
        }
        disconnect(): void {
          // No native observer was registered by this stub.
        }
      },
    );
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:banner');
    vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
    TestBed.configureTestingModule({
      imports: [ImageCropDialogComponent],
      providers: [provideFakeI18n({})],
    });
    fixture = TestBed.createComponent(ImageCropDialogComponent);
    fixture.componentRef.setInput(
      'source',
      new File(['banner'], 'banner.png', { type: 'image/png' }),
    );
    fixture.detectChanges();
    component = fixture.componentInstance as unknown as CropDialogInternals;
    component.natural.set({ width: 1200, height: 600 });
    component.frameWidth.set(600);
  });

  it('moves the image left when ArrowLeft is pressed', () => {
    const event = { key: 'ArrowLeft', preventDefault: vi.fn() } as unknown as KeyboardEvent;

    component.onKey(event);

    expect(component.focusX()).toBeGreaterThan(0.5);
    expect(event.preventDefault).toHaveBeenCalledOnce();
  });

  it('ignores non-primary pointer buttons', () => {
    const setPointerCapture = vi.fn();
    component.startDrag({
      button: 2,
      pointerId: 1,
      currentTarget: { setPointerCapture },
    } as unknown as PointerEvent);

    expect(setPointerCapture).not.toHaveBeenCalled();
  });

  it('does not release a pointer capture that was already cancelled', () => {
    const target = {
      setPointerCapture: vi.fn(),
      hasPointerCapture: vi.fn(() => false),
      releasePointerCapture: vi.fn(),
    };
    component.startDrag({
      button: 0,
      pointerId: 1,
      clientX: 0,
      clientY: 0,
      currentTarget: target,
    } as unknown as PointerEvent);

    component.endDrag({ pointerId: 1, currentTarget: target } as unknown as PointerEvent);

    expect(target.hasPointerCapture).toHaveBeenCalledWith(1);
    expect(target.releasePointerCapture).not.toHaveBeenCalled();
  });

  it('resets crop state when another source is selected', () => {
    component.zoom.set(2);
    component.focusX.set(0.1);
    component.focusY.set(0.9);
    component.exportFailed.set(true);

    fixture.componentRef.setInput(
      'source',
      new File(['replacement'], 'replacement.png', { type: 'image/png' }),
    );
    fixture.detectChanges();

    expect(component.zoom()).toBe(1);
    expect(component.focusX()).toBe(0.5);
    expect(component.focusY()).toBe(0.5);
    expect(component.exportFailed()).toBe(false);
  });

  it('crops a square profile photo when configured for avatars', async () => {
    fixture.componentRef.setInput('aspectRatio', 1);
    fixture.componentRef.setInput('fileName', 'avatar.jpg');
    fixture.componentRef.setInput('keyPrefix', 'profile.photo');
    fixture.detectChanges();
    const crop = vi.fn(() => Promise.resolve(new Blob(['x'], { type: 'image/jpeg' })));
    (fixture.componentInstance as unknown as { crop: typeof crop }).crop = crop;
    const applied: File[] = [];
    fixture.componentInstance.applied.subscribe(file => applied.push(file));

    await component.apply();

    const geometry = (crop.mock.calls[0] as unknown as [HTMLImageElement, Geometry])[1];
    expect(geometry.height).toBe(geometry.width);
    expect(applied.map(file => file.name)).toEqual(['avatar.jpg']);
  });

  it('does not emit a finished crop after the dialog is destroyed', async () => {
    let finishCrop!: (blob: Blob | null) => void;
    const pendingCrop = new Promise<Blob | null>(resolve => (finishCrop = resolve));
    const crop = vi.fn(() => pendingCrop);
    (fixture.componentInstance as unknown as { crop: typeof crop }).crop = crop;
    let applied = 0;
    fixture.componentInstance.applied.subscribe(() => applied++);

    const applying = component.apply();
    fixture.destroy();
    finishCrop(new Blob(['banner'], { type: 'image/jpeg' }));
    await applying;

    expect(crop).toHaveBeenCalledOnce();
    expect(applied).toBe(0);
  });
});

describe('ImageCropDialogComponent error texts', () => {
  let fixture: ComponentFixture<ImageCropDialogComponent>;

  beforeEach(() => {
    vi.stubGlobal(
      'ResizeObserver',
      class {
        observe(): void {
          // The frame width does not matter for the error copy.
        }
        disconnect(): void {
          // No native observer was registered by this stub.
        }
      },
    );
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:banner');
    vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
    TestBed.configureTestingModule({
      imports: [ImageCropDialogComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ImageCropDialogComponent);
    fixture.componentRef.setInput(
      'source',
      new File(['banner'], 'banner.png', { type: 'image/png' }),
    );
    fixture.detectChanges();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  function calloutText(): string {
    return (
      (fixture.nativeElement as HTMLElement).querySelector('generic-callout')?.textContent ?? ''
    );
  }

  it('lists the accepted formats when the image cannot be loaded', () => {
    (fixture.nativeElement as HTMLElement).querySelector('img')?.dispatchEvent(new Event('error'));
    fixture.detectChanges();

    expect(calloutText()).toContain('Probá con otra en formato JPG, PNG o WebP');
  });

  it('talks about the crop, not the upload, when the crop fails in the browser', () => {
    (fixture.componentInstance as unknown as CropDialogInternals).exportFailed.set(true);
    fixture.detectChanges();

    expect(calloutText()).toContain('recorte');
    expect(calloutText()).not.toContain('No pudimos subir el banner');
  });
});

describe('ImageCropDialogComponent profile photo setup', () => {
  let fixture: ComponentFixture<ImageCropDialogComponent>;

  beforeEach(() => {
    vi.stubGlobal(
      'ResizeObserver',
      class {
        observe(): void {
          // The frame width does not matter for the setup checks.
        }
        disconnect(): void {
          // No native observer was registered by this stub.
        }
      },
    );
    vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:photo');
    vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => undefined);
    TestBed.configureTestingModule({
      imports: [ImageCropDialogComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ImageCropDialogComponent);
    fixture.componentRef.setInput(
      'source',
      new File(['photo'], 'photo.png', { type: 'image/png' }),
    );
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  function frame(): HTMLElement {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.frame')!;
  }

  it('keeps the banner look by default', () => {
    fixture.detectChanges();

    expect(frame().classList).not.toContain('round');
    expect(frame().style.maxWidth).toBe('');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Ajustar banner');
  });

  it('masks the frame as a circle and caps its width for a profile photo', () => {
    fixture.componentRef.setInput('round', true);
    fixture.componentRef.setInput('maxFrameWidth', 360);
    fixture.componentRef.setInput('aspectRatio', 1);
    fixture.detectChanges();

    expect(frame().classList).toContain('round');
    expect(frame().style.maxWidth).toBe('360px');
    expect(frame().style.aspectRatio).toBe('1 / 1');
  });

  it('reads its texts from the given key prefix', () => {
    fixture.componentRef.setInput('keyPrefix', 'profile.photo');
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Ajustar foto');
    expect(text).not.toContain('Ajustar banner');
  });
});
