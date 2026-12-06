import { Provider } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { FakeI18nPort, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { I18nParams } from '../../../../../../core/i18n/i18n.models';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { HistoryVersionView } from '../../data-access/parameter-history.model';
import { ParameterHistoryPanelComponent } from './parameter-history-panel.component';

/** Resolves the version counter per active language, like the real dictionaries do. */
class BilingualI18nPort extends FakeI18nPort {
  private static readonly texts: Record<string, Record<string, string>> = {
    es: {
      'admin.backoffice.parameters.history.versionsOne': '1 versión',
      'admin.backoffice.parameters.history.versionsOther': '{{ count }} versiones',
    },
    en: {
      'admin.backoffice.parameters.history.versionsOne': '1 version',
      'admin.backoffice.parameters.history.versionsOther': '{{ count }} versions',
    },
  };

  override t(key: string, params?: I18nParams): string {
    const template = BilingualI18nPort.texts[this.lang()][key] ?? key;
    return Object.entries(params ?? {}).reduce(
      (text, [name, value]) => text.replace(`{{ ${name} }}`, String(value)),
      template,
    );
  }
}

describe('ParameterHistoryPanelComponent', () => {
  let fixture: ComponentFixture<ParameterHistoryPanelComponent>;
  let host: HTMLElement;
  let closedCount: number;
  let retryCount: number;

  const version = (number: number): HistoryVersionView => ({
    version: number,
    value: 100 + number,
    previousValue: number > 1 ? 100 + number - 1 : null,
    reason: `Motivo ${number}`,
    changedBy: 'user-1',
    changedAt: '2026-10-01T10:00:00Z',
    author: { displayName: 'Ana Admin', tooltip: 'user-1' },
  });

  async function create(
    providers: Provider[] = [provideSpanishI18n(), provideSystemSettingsTesting()],
  ): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [ParameterHistoryPanelComponent],
      providers,
    }).compileComponents();
    fixture = TestBed.createComponent(ParameterHistoryPanelComponent);
    fixture.componentRef.setInput('parameterKey', 'PAR-01');
    fixture.componentRef.setInput('versions', [version(2), version(1)]);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;

    closedCount = 0;
    retryCount = 0;
    fixture.componentInstance.closed.subscribe(() => closedCount++);
    fixture.componentInstance.retry.subscribe(() => retryCount++);
  }

  function setInputs(inputs: Record<string, unknown>): void {
    Object.entries(inputs).forEach(([name, value]) => fixture.componentRef.setInput(name, value));
    fixture.detectChanges();
  }

  function title(): string {
    return host.querySelector('.tpi-drawer-head h2')?.textContent?.trim() ?? '';
  }

  function subtitle(): string {
    return host.querySelector('.tpi-drawer-head p')?.textContent?.trim() ?? '';
  }

  function buttonWithText(text: string): HTMLButtonElement {
    const button = Array.from(host.querySelectorAll('button')).find(
      candidate => candidate.textContent?.trim() === text,
    );
    expect(button).toBeDefined();
    return button!;
  }

  it('renders a drawer titled with the parameter key when it has no name, and the versions listed', async () => {
    await create();

    expect(host.querySelector('[role="dialog"]')).not.toBeNull();
    expect(title()).toBe('Historial de «PAR-01»');
    expect(host.querySelectorAll('app-parameter-history-list generic-badge').length).toBe(2);
  });

  it('titles the drawer with the name the catalog declares, never with a technical key', async () => {
    await create();
    setInputs({
      parameterKey: 't08.coin_grants.max_amount',
      parameterName: 'Tope de monedas por ajuste',
    });

    expect(title()).toBe('Historial de «Tope de monedas por ajuste»');
  });

  it('counts the versions in the subtitle', async () => {
    await create();

    expect(subtitle()).toBe('2 versiones');
  });

  it('uses the singular for exactly one version', async () => {
    await create();

    setInputs({ versions: [version(1)] });

    expect(subtitle()).toBe('1 versión');
  });

  it('follows a language change without new inputs', async () => {
    const port = new BilingualI18nPort();
    await create([{ provide: I18nPort, useValue: port }]);
    expect(subtitle()).toBe('2 versiones');

    await port.setLang('en');
    fixture.detectChanges();

    expect(subtitle()).toBe('2 versions');
  });

  it('explains an empty history with an empty state, not an info callout', async () => {
    await create();

    setInputs({ versions: [] });

    const empty = host.querySelector('generic-empty-state');
    expect(empty?.textContent).toContain('Sin historial');
    expect(empty?.textContent).toContain('PAR-01');
    expect(host.querySelector('generic-callout')).toBeNull();
  });

  describe('while the history loads', () => {
    beforeEach(async () => {
      await create();
      setInputs({ versions: [], loading: true });
    });

    it('shows the skeleton and no version counter', () => {
      expect(host.querySelector('generic-skeleton')).not.toBeNull();
      expect(subtitle()).toBe('');
      expect(host.querySelector('app-parameter-history-list')).toBeNull();
    });
  });

  describe('when the history fails to load', () => {
    beforeEach(async () => {
      await create();
      setInputs({ versions: [], error: 'Sin conexión' });
    });

    it('shows the error without a version counter', () => {
      expect(host.textContent).toContain('Sin conexión');
      expect(subtitle()).toBe('');
      expect(host.querySelector('app-parameter-history-list')).toBeNull();
    });

    it('asks to load the history again from the retry button', () => {
      buttonWithText('Reintentar').click();

      expect(retryCount).toBe(1);
    });
  });

  describe('when the parameter has no history', () => {
    beforeEach(async () => {
      await create();
      setInputs({ versions: [] });
    });

    it('explains that nothing was recorded for the parameter', () => {
      expect(host.textContent).toContain('Sin historial');
      expect(host.textContent).toContain('No se registran cambios históricos adicionales');
      expect(host.textContent).toContain('PAR-01');
      expect(host.querySelector('app-parameter-history-list')).toBeNull();
    });
  });

  it('emits closed when the admin uses the X', async () => {
    await create();

    host.querySelector<HTMLButtonElement>('button[aria-label="Cerrar historial"]')?.click();

    expect(closedCount).toBe(1);
  });

  it('emits closed on Esc', async () => {
    await create();

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(closedCount).toBe(1);
  });

  it('emits closed on the backdrop', async () => {
    await create();

    host.querySelector<HTMLElement>('generic-drawer .backdrop')?.click();

    expect(closedCount).toBe(1);
  });
});
