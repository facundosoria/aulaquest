import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ResourceWizardComponent } from './resource-wizard.component';
import { effectiveTextView } from './resource-wizard.text-view';

type MatchListener = (event: MediaQueryListEvent) => void;

/** Stands the window in a wide or narrow width, and returns the listener of its width changes. */
function mockWindow(wide: boolean): { listener: () => MatchListener | undefined } {
  let listener: MatchListener | undefined;
  vi.stubGlobal(
    'matchMedia',
    () =>
      ({
        matches: wide,
        media: '(min-width: 901px)',
        addEventListener: (_type: string, callback: MatchListener) => (listener = callback),
        removeEventListener: () => undefined,
      }) as unknown as MediaQueryList,
  );
  return { listener: () => listener };
}

describe('effectiveTextView', () => {
  it('shows the source and the preview side by side by default on wide windows', () => {
    expect(effectiveTextView(null, true)).toBe('split');
  });

  it('shows the source alone by default on narrow windows', () => {
    expect(effectiveTextView(null, false)).toBe('code');
  });

  it('keeps the view the teacher picked on wide windows', () => {
    expect(effectiveTextView('code', true)).toBe('code');
    expect(effectiveTextView('preview', true)).toBe('preview');
  });

  it('does not show side by side on narrow windows, even when it was picked before', () => {
    expect(effectiveTextView('split', false)).toBe('code');
    expect(effectiveTextView('preview', false)).toBe('preview');
  });
});

describe('ResourceWizardComponent text view', () => {
  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  async function createWithText(
    format: 'markdown' | 'html' = 'markdown',
  ): Promise<ComponentFixture<ResourceWizardComponent>> {
    await TestBed.configureTestingModule({
      imports: [ResourceWizardComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(ResourceWizardComponent);
    fixture.detectChanges();
    const state = fixture.componentInstance.state;
    state.pickKind('text');
    state.patch(
      format === 'markdown'
        ? { textFormat: 'markdown', markdown: '# Título\n\nTexto' }
        : { textFormat: 'html', html: '<h1>Unidad</h1>' },
    );
    fixture.detectChanges();
    return fixture;
  }

  function viewData(fixture: ComponentFixture<ResourceWizardComponent>): string | null {
    return (
      fixture.debugElement.query(By.css('.text-editor')).nativeElement as HTMLElement
    ).getAttribute('data-view');
  }

  function viewButton(
    fixture: ComponentFixture<ResourceWizardComponent>,
    label: string,
  ): HTMLButtonElement | undefined {
    return fixture.debugElement
      .queryAll(By.css('.text-switches generic-segmented button'))
      .find(item => (item.nativeElement as HTMLElement).textContent?.trim() === label)
      ?.nativeElement as HTMLButtonElement | undefined;
  }

  function pick(fixture: ComponentFixture<ResourceWizardComponent>, label: string): void {
    viewButton(fixture, label)?.click();
    fixture.detectChanges();
  }

  it('shows the source and the preview side by side on a wide window', async () => {
    mockWindow(true);
    const fixture = await createWithText();

    expect(viewData(fixture)).toBe('split');
    expect(fixture.debugElement.query(By.css('.text-editor generic-textarea'))).not.toBeNull();
    expect(fixture.debugElement.query(By.css('.preview'))).not.toBeNull();
  });

  it('shows the source alone on a narrow window, and offers side by side disabled', async () => {
    mockWindow(false);
    const fixture = await createWithText();

    expect(viewData(fixture)).toBe('code');
    expect(fixture.debugElement.query(By.css('.preview'))).toBeNull();
    expect(viewButton(fixture, 'resourceWizard.text.viewSplit')?.disabled).toBe(true);
    expect(viewButton(fixture, 'resourceWizard.text.viewCode')?.disabled).toBe(false);
  });

  it('switches to the preview alone and back to the source alone', async () => {
    mockWindow(true);
    const fixture = await createWithText();

    pick(fixture, 'resourceWizard.text.viewPreview');
    expect(viewData(fixture)).toBe('preview');
    expect(fixture.debugElement.query(By.css('.text-editor generic-textarea'))).toBeNull();
    expect(fixture.debugElement.query(By.css('.preview'))).not.toBeNull();

    pick(fixture, 'resourceWizard.text.viewCode');
    expect(viewData(fixture)).toBe('code');
    expect(fixture.debugElement.query(By.css('.preview'))).toBeNull();
    expect(fixture.debugElement.query(By.css('.text-editor generic-textarea'))).not.toBeNull();
  });

  it('renders both panes in the split view, with the HTML frame when the text is HTML', async () => {
    mockWindow(true);
    const fixture = await createWithText('html');

    pick(fixture, 'resourceWizard.text.viewSplit');
    expect(viewData(fixture)).toBe('split');
    expect(fixture.debugElement.query(By.css('.text-editor generic-textarea'))).not.toBeNull();
    expect(fixture.debugElement.query(By.css('.preview-box app-html-page-frame'))).not.toBeNull();
  });

  it('does not switch to the split view on a narrow window when it is clicked', async () => {
    mockWindow(false);
    const fixture = await createWithText();

    pick(fixture, 'resourceWizard.text.viewSplit');
    expect(viewData(fixture)).toBe('code');
  });

  it('moves to the split view when the window grows, and back when it narrows', async () => {
    const window = mockWindow(false);
    const fixture = await createWithText();
    expect(viewData(fixture)).toBe('code');

    window.listener()?.({ matches: true } as MediaQueryListEvent);
    fixture.detectChanges();
    expect(viewData(fixture)).toBe('split');

    window.listener()?.({ matches: false } as MediaQueryListEvent);
    fixture.detectChanges();
    expect(viewData(fixture)).toBe('code');
  });
});
