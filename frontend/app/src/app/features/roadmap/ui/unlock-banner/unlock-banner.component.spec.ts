import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { UnlockBannerComponent } from './unlock-banner.component';

describe('UnlockBannerComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  function render(
    values: Partial<{
      kind: 'unit' | 'node';
      name: string;
      unitName: string | null;
      x: number | null;
      y: number | null;
    }> = {},
  ): { fixture: ComponentFixture<UnlockBannerComponent>; el: HTMLElement } {
    const fixture = TestBed.createComponent(UnlockBannerComponent);
    fixture.componentRef.setInput('kind', values.kind ?? 'node');
    fixture.componentRef.setInput('name', values.name ?? 'Lectura 1');
    fixture.componentRef.setInput(
      'unitName',
      values.unitName === undefined ? 'Unidad 2' : values.unitName,
    );
    fixture.componentRef.setInput('x', values.x === undefined ? 120 : values.x);
    fixture.componentRef.setInput('y', values.y === undefined ? 240 : values.y);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('announces a node with its name and its unit in a live region', () => {
    const { el } = render();
    const region = el.querySelector('.unlock-copy');
    expect(region?.getAttribute('role')).toBe('status');
    expect(region?.getAttribute('aria-live')).toBe('polite');
    expect(region?.textContent).toContain('Nodo desbloqueado');
    expect(region?.textContent).toContain('Lectura 1');
    expect(region?.textContent).toContain('Unidad 2');
  });

  it('announces a unit with the course it belongs to', () => {
    const { el } = render({ kind: 'unit', name: 'Unidad 3', unitName: 'Programación IV' });
    const region = el.querySelector('.unlock-copy');
    expect(region?.textContent).toContain('Unidad desbloqueada');
    expect(region?.textContent).toContain('Unidad 3');
    expect(region?.textContent).toContain('Programación IV');
  });

  it('keeps the meaning in text, not only in the decorative mark', () => {
    const { el } = render();
    const mark = el.querySelector('.unlock-mark');
    expect(mark?.getAttribute('aria-hidden')).toBe('true');
  });

  it('anchors the sign over its target and centres it without a screen point', () => {
    const anchored = render({ x: 120, y: 240 });
    expect(anchored.el.querySelector<HTMLElement>('.unlock-banner')?.style.left).toBe('120px');
    expect(anchored.el.querySelector<HTMLElement>('.unlock-banner')?.style.top).toBe('240px');

    const centred = render({ x: null, y: null });
    expect(centred.el.querySelector('.unlock-banner')?.classList).toContain(
      'unlock-banner-centred',
    );
  });

  it('emits closed when the student clicks the close button', () => {
    const { fixture, el } = render();
    const spy = vi.fn();
    fixture.componentInstance.closed.subscribe(spy);
    el.querySelector<HTMLElement>('.unlock-close')!.click();
    expect(spy).toHaveBeenCalledOnce();
  });
});
