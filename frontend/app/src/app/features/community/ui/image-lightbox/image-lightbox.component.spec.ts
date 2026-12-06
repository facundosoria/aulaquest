import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ImageLightboxComponent, LightboxImage } from './image-lightbox.component';

describe('ImageLightboxComponent', () => {
  let fixture: ComponentFixture<ImageLightboxComponent>;
  let component: ImageLightboxComponent;

  const images: LightboxImage[] = [
    { id: 'a', name: 'one.png', url: 'https://files.example/one.png', failed: false },
    { id: 'b', name: 'two.jpg', url: undefined, failed: false },
    { id: 'c', name: 'three.svg', url: undefined, failed: true },
  ];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ImageLightboxComponent],
      providers: [provideFakeI18n({})],
    }).compileComponents();

    fixture = TestBed.createComponent(ImageLightboxComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('images', images);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  it('draws the current image with its file name as alt text', () => {
    const img = host().querySelector<HTMLImageElement>('img.picture')!;
    expect(img.src).toBe('https://files.example/one.png');
    expect(img.alt).toBe('one.png');
  });

  it('moves between images with the buttons, wrapping at both ends', () => {
    component.next();
    expect(component.index()).toBe(1);
    component.next();
    component.next();
    expect(component.index()).toBe(0);
    component.previous();
    expect(component.index()).toBe(2);
  });

  it('moves with the arrow keys and ignores them with a single image', () => {
    const modal = host().querySelector('generic-modal')!;
    modal.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight' }));
    fixture.detectChanges();
    expect(component.index()).toBe(1);
    modal.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft' }));
    fixture.detectChanges();
    expect(component.index()).toBe(0);

    fixture.componentRef.setInput('images', [images[0]]);
    fixture.detectChanges();
    modal.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight' }));
    expect(component.index()).toBe(0);
    expect(host().querySelector('.nav')).toBeNull();
  });

  it('shows a loading state while the URL is pending and an error when it failed', () => {
    component.index.set(1);
    fixture.detectChanges();
    expect(host().querySelector('img.picture')).toBeNull();
    expect(host().querySelector('.loading generic-spinner')).toBeTruthy();

    component.index.set(2);
    fixture.detectChanges();
    expect(host().querySelector('generic-callout')).toBeTruthy();
  });

  it('shows an error when the browser cannot draw the image', () => {
    host().querySelector('img.picture')!.dispatchEvent(new Event('error'));
    fixture.detectChanges();
    expect(host().querySelector('img.picture')).toBeNull();
    expect(host().querySelector('generic-callout')).toBeTruthy();
  });

  it('asks to download the image on screen from the toolbar', () => {
    const spy = vi.fn();
    component.downloadRequested.subscribe(spy);
    host().querySelector<HTMLButtonElement>('.lightbox-toolbar button')!.click();
    expect(spy).toHaveBeenCalledWith('a');
  });

  it('disables the download button when the image lacks a url', () => {
    component.index.set(1);
    fixture.detectChanges();
    const downloadBtn = host().querySelector<HTMLButtonElement>('.lightbox-toolbar button')!;
    expect(downloadBtn.disabled).toBe(true);
  });
});
