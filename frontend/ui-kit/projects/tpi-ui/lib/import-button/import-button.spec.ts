import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { LINE_ICONS } from '../icon/icon-data';
import { AppearanceService } from '../theme/appearance.service';
import { GenericImportButton } from './import-button';

describe('GenericImportButton', () => {
  // AppearanceService.set() persists the choice and marks the document; undo it so no later test inherits it.
  afterEach(() => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-appearance');
  });

  it('forwards picker configuration and emits selected files', () => {
    const fixture = TestBed.createComponent(GenericImportButton);
    fixture.componentRef.setInput('accept', '.csv');
    fixture.componentRef.setInput('multiple', true);
    fixture.detectChanges();
    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    expect(input.accept).toBe('.csv');
    expect(input.multiple).toBe(true);
    const selected: File[][] = [];
    fixture.componentInstance.filesSelected.subscribe(files => selected.push(files));
    const file = new File(['id,name'], 'items.csv', { type: 'text/csv' });
    Object.defineProperty(input, 'files', { value: [file], configurable: true });
    fixture.componentInstance.onChange({ target: input } as unknown as Event);
    expect(selected).toEqual([[file]]);
    expect(input.value).toBe('');
  });

  it('opens the hidden native picker', () => {
    const fixture = TestBed.createComponent(GenericImportButton);
    fixture.detectChanges();
    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    const click = vi.spyOn(input, 'click');
    fixture.componentInstance.openPicker();
    expect(click).toHaveBeenCalledOnce();
  });

  it('draws the upload icon as an outline in every appearance', () => {
    for (const mode of ['arcade', 'sober'] as const) {
      TestBed.inject(AppearanceService).set(mode);
      const fixture = TestBed.createComponent(GenericImportButton);
      fixture.detectChanges();
      const icon = fixture.nativeElement.querySelector('label generic-icon') as HTMLElement;
      expect(icon).toBeTruthy();
      const paths = [...icon.querySelectorAll('.line-set svg path')].map(path =>
        path.getAttribute('d'),
      );
      expect(paths).toEqual(LINE_ICONS.upload.map(([, attrs]) => attrs['d']));
    }
  });

  it('renders a custom icon and none when icon is null', () => {
    const fixture = TestBed.createComponent(GenericImportButton);
    fixture.componentRef.setInput('icon', 'download');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('label generic-icon')).toBeTruthy();
    fixture.componentRef.setInput('icon', null);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('label generic-icon')).toBeNull();
  });
});
