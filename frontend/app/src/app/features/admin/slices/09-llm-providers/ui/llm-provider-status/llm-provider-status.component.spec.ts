import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ProviderTestState } from '../../data-access/llm-provider.models';
import { LlmProviderStatusComponent } from './llm-provider-status.component';

describe('LlmProviderStatusComponent', () => {
  let fixture: ComponentFixture<LlmProviderStatusComponent>;

  function render(inputs: Record<string, unknown>): HTMLElement {
    TestBed.configureTestingModule({
      imports: [LlmProviderStatusComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(LlmProviderStatusComponent);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => fixture?.destroy());

  const badges = (host: HTMLElement): string[] =>
    Array.from(host.querySelectorAll('generic-badge')).map(badge =>
      (badge.textContent ?? '').trim(),
    );

  it('compactLeavesOutTheStateOfAnActiveProvider', () => {
    const host = render({ state: 'ACTIVE', compact: true });

    expect(badges(host)).toEqual([]);
  });

  it('compactShowsTheStateWhenItIsNotActive', () => {
    const host = render({ state: 'DISABLED', compact: true });

    expect(badges(host)).toEqual(['Deshabilitado']);
  });

  it('compactKeepsTheStateOfADisabledProviderBesideTheTest', () => {
    const host = render({
      state: 'DISABLED',
      compact: true,
      test: { status: 'ok', latencyMs: 80 } satisfies ProviderTestState,
    });

    expect(badges(host)).toEqual(['Deshabilitado', 'OK · 80 ms']);
  });

  it('compactShowsOnlyTheTestOfAnActiveProvider', () => {
    const host = render({
      state: 'ACTIVE',
      compact: true,
      test: { status: 'ok', latencyMs: 80 } satisfies ProviderTestState,
    });

    expect(badges(host)).toEqual(['OK · 80 ms']);
  });

  it('theFullVersionShowsTheStateAndTheTestNamedAsSuch', () => {
    const host = render({
      state: 'DISABLED',
      test: { status: 'error', message: 'No responde' } satisfies ProviderTestState,
    });

    expect(badges(host)).toEqual(['Deshabilitado', 'Última prueba: No responde']);
  });

  it('showsARunningTestAsTextNextToAHiddenSpinner', () => {
    const host = render({ state: 'ACTIVE', compact: true, test: { status: 'running' } });

    expect(host.textContent).toContain('Probando…');
    expect(host.querySelector('generic-spinner')?.getAttribute('aria-hidden')).toBe('true');
    expect(host.querySelector('generic-spinner')?.hasAttribute('label')).toBe(false);
  });

  it('announcesOnlyWhenItIsTheLiveCopy', () => {
    const host = render({ state: 'ACTIVE', live: false });
    expect(host.querySelector('.status')?.getAttribute('aria-live')).toBeNull();

    fixture.componentRef.setInput('live', true);
    fixture.detectChanges();
    expect(host.querySelector('.status')?.getAttribute('aria-live')).toBe('polite');
  });
});
