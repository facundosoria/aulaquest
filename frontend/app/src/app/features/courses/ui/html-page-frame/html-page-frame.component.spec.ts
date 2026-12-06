import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { renderHtmlPage } from '../../data-access/html-page';
import { HtmlPageFrameComponent } from './html-page-frame.component';

describe('HtmlPageFrameComponent', () => {
  let fixture: ComponentFixture<HtmlPageFrameComponent>;

  beforeEach(() => {
    fixture = TestBed.createComponent(HtmlPageFrameComponent);
    fixture.componentRef.setInput(
      'document',
      renderHtmlPage('<p style="color: red">Hola</p><script>1</script>', 'Clase 1'),
    );
    fixture.componentRef.setInput('label', 'Clase 1');
    fixture.detectChanges();
  });

  const frame = (): HTMLIFrameElement =>
    (fixture.nativeElement as HTMLElement).querySelector<HTMLIFrameElement>('iframe')!;

  it('shows the page in a sandbox where no script can run', () => {
    const sandbox = frame().getAttribute('sandbox')?.split(/\s+/) ?? [];
    expect(sandbox).not.toContain('allow-scripts');
    expect(sandbox).toContain('allow-popups');
    expect(frame().getAttribute('title')).toBe('Clase 1');
  });

  it('keeps the styles of the page and leaves its scripts out', () => {
    const srcdoc = frame().getAttribute('srcdoc') ?? '';
    expect(srcdoc).toContain('style="color: red"');
    expect(srcdoc).not.toContain('<script>1');
  });

  it('draws the frame as a box unless the screen asks for the bare page', () => {
    expect(frame().classList.contains('frame-bare')).toBe(false);

    fixture.componentRef.setInput('bare', true);
    fixture.detectChanges();

    expect(frame().classList.contains('frame-bare')).toBe(true);
  });
});
