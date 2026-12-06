import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { MarkdownViewerComponent } from './markdown-viewer.component';

const mermaidMock = vi.hoisted(() => ({
  loaded: vi.fn(),
  initialize: vi.fn(),
  render: vi.fn(),
}));

vi.mock('mermaid', () => {
  mermaidMock.loaded();
  return { default: { initialize: mermaidMock.initialize, render: mermaidMock.render } };
});

const DIAGRAM = ['```mermaid', 'graph TD; A-->B', '```'].join('\n');

describe('MarkdownViewerComponent', () => {
  let fixture: ComponentFixture<MarkdownViewerComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const setSource = (source: string): void => {
    fixture.componentRef.setInput('source', source);
    fixture.detectChanges();
  };

  beforeEach(() => {
    mermaidMock.loaded.mockClear();
    mermaidMock.initialize.mockReset();
    mermaidMock.render.mockReset();
    mermaidMock.render.mockImplementation((_id: string, text: string) =>
      Promise.resolve({ svg: `<svg><text>${text}</text></svg>` }),
    );
    TestBed.configureTestingModule({
      imports: [MarkdownViewerComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(MarkdownViewerComponent);
  });

  it('renders markdown and keeps line breaks', () => {
    setSource('# Title\n\nline one\nline two');

    expect(host().querySelector('h1')?.textContent).toBe('Title');
    expect(host().querySelector('br')).not.toBeNull();
  });

  it('does not import mermaid when there is no diagram', async () => {
    setSource('plain **text**');
    await fixture.whenStable();
    await Promise.resolve();

    expect(mermaidMock.loaded).not.toHaveBeenCalled();
    expect(mermaidMock.render).not.toHaveBeenCalled();
  });

  it('renders the SVG from the mermaid diagram with an ordinal name', async () => {
    setSource(`before\n\n${DIAGRAM}\n\nafter`);

    await vi.waitFor(() => expect(host().querySelector('figure svg')).not.toBeNull());

    const figure = host().querySelector('figure.md-diagram')!;
    expect(figure.getAttribute('aria-label')).toBe('Diagrama 1');
    expect(mermaidMock.initialize).toHaveBeenCalledWith(
      expect.objectContaining({ startOnLoad: false, securityLevel: 'strict' }),
    );
    expect(host().textContent).toContain('before');
    expect(host().textContent).toContain('after');
  });

  it('does not hide the SVG from assistive technology with an image role', async () => {
    setSource(DIAGRAM);

    await vi.waitFor(() => expect(host().querySelector('figure svg')).not.toBeNull());

    expect(host().querySelector('figure.md-diagram')?.getAttribute('role')).toBeNull();
  });

  it('exposes the title and description the author wrote with accTitle and accDescr', async () => {
    mermaidMock.render.mockResolvedValue({
      svg:
        '<svg role="graphics-document document"><title id="t1">Capas</title>' +
        '<desc id="d1">El controller usa al service y el service al repository.</desc>' +
        '<text>ok</text></svg>',
    });
    setSource(DIAGRAM);

    await vi.waitFor(() => expect(host().querySelector('figure svg')).not.toBeNull());

    const figure = host().querySelector('figure.md-diagram')!;
    expect(figure.getAttribute('role')).toBeNull();
    expect(figure.hasAttribute('aria-label')).toBe(false);
    const title = host().querySelector(`#${figure.getAttribute('aria-labelledby')}`);
    const description = host().querySelector(`#${figure.getAttribute('aria-describedby')}`);
    expect(title?.textContent).toBe('Capas');
    expect(description?.textContent).toContain('El controller usa al service');
  });

  it('keeps the ordinal name when the diagram has no title of its own', async () => {
    mermaidMock.render.mockResolvedValue({ svg: '<svg><title> </title><text>ok</text></svg>' });
    setSource(DIAGRAM);

    await vi.waitFor(() => expect(host().querySelector('figure svg')).not.toBeNull());

    const figure = host().querySelector('figure.md-diagram')!;
    expect(figure.getAttribute('aria-label')).toBe('Diagrama 1');
    expect(figure.hasAttribute('aria-labelledby')).toBe(false);
  });

  it('sanitizes the SVG returned by mermaid', async () => {
    mermaidMock.render.mockResolvedValue({
      svg: '<svg><script>alert(1)</script><text onclick="alert(2)">ok</text></svg>',
    });
    setSource(DIAGRAM);

    await vi.waitFor(() => expect(host().querySelector('figure svg')).not.toBeNull());

    expect(host().querySelector('figure script')).toBeNull();
    expect(host().innerHTML).not.toContain('onclick');
  });

  it('falls back to the source and a message when a diagram fails', async () => {
    mermaidMock.render.mockRejectedValue(new Error('Parse error'));
    setSource(`${DIAGRAM}\n\nstill here`);

    await vi.waitFor(() =>
      expect(host().querySelector('figure.md-diagram pre')?.textContent).toBe('graph TD; A-->B'),
    );

    expect(host().textContent).toContain('No se pudo mostrar el diagrama.');
    expect(host().textContent).toContain('still here');
  });

  it('discards a stale render when the source changes meanwhile', async () => {
    let resolveStale: (value: { svg: string }) => void = () => undefined;
    mermaidMock.render.mockImplementationOnce(
      () =>
        new Promise<{ svg: string }>(resolve => {
          resolveStale = resolve;
        }),
    );
    setSource(DIAGRAM);
    await vi.waitFor(() => expect(mermaidMock.render).toHaveBeenCalledTimes(1));

    setSource(['```mermaid', 'graph TD; X-->Y', '```'].join('\n'));
    await vi.waitFor(() =>
      expect(host().querySelector('figure svg text')?.textContent).toBe('graph TD; X-->Y'),
    );

    resolveStale({ svg: '<svg><text>stale</text></svg>' });
    await Promise.resolve();
    await Promise.resolve();

    expect(host().textContent).not.toContain('stale');
    expect(host().querySelector('figure svg text')?.textContent).toBe('graph TD; X-->Y');
  });
});
