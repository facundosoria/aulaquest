import { ComponentFixture, TestBed } from '@angular/core/testing';
import { it } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { I18nPort } from '../../../../../../core/i18n';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ANTHROPIC_CARD, GROQ_CARD, ONNX_CARD } from '../../data-access/llm-provider.fixture';
import {
  ProviderCard,
  ProviderModel,
  ProviderTestState,
} from '../../data-access/llm-provider.models';
import { LlmProviderDetailDrawerComponent } from './llm-provider-detail-drawer.component';

describe('LlmProviderDetailDrawerComponent', () => {
  let fixture: ComponentFixture<LlmProviderDetailDrawerComponent>;

  function render(
    card: ProviderCard,
    extra: Record<string, unknown> = {},
    settings: Parameters<typeof provideSystemSettingsTesting>[0] = {},
  ): HTMLElement {
    TestBed.configureTestingModule({
      imports: [LlmProviderDetailDrawerComponent],
      providers: [provideSpanishI18n(), provideSystemSettingsTesting(settings)],
    });
    fixture = TestBed.createComponent(LlmProviderDetailDrawerComponent);
    fixture.componentRef.setInput('card', card);
    fixture.componentRef.setInput('protocolName', 'OpenAI compatible');
    fixture.componentRef.setInput('destination', 'api.groq.com');
    fixture.componentRef.setInput('needsKey', true);
    for (const [name, value] of Object.entries(extra)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => fixture?.destroy());

  const text = (host: HTMLElement): string => host.textContent?.replace(/\s+/g, ' ') ?? '';
  const valueOf = (host: HTMLElement, label: string): string | undefined => {
    const term = Array.from(host.querySelectorAll('dt')).find(
      dt => dt.textContent?.trim() === label,
    );
    return term?.nextElementSibling?.textContent?.replace(/\s+/g, ' ').trim();
  };

  describe('consumption', () => {
    const FUNDS = {
      fundedUsd: '20.0000',
      consumedUsd: '7.5000',
      remainingUsd: '12.5000',
      since: '2026-10-01T10:00:00Z',
      lastMovement: { kind: 'SET', amountUsd: '20.0000', by: 'u-1', at: '2026-10-01T10:00:00Z' },
    } as const;

    it('anOwnKeyOpensWithWhatItSpentAndWhatIsLeft', () => {
      const host = render({ ...GROQ_CARD, funds: FUNDS }, { spent: 'US$ 7,50' });

      expect(text(host)).toContain('Consumo');
      expect(text(host)).toContain('de US$ 20,00');
      expect(text(host)).toContain('Gastado este mes');
      expect(text(host)).toContain('US$ 7,50');
      expect(text(host)).toContain('Saldo aproximado');
      expect(
        host.querySelector('generic-progress [role="progressbar"]')?.getAttribute('aria-valuenow'),
      ).toBe('38');
    });

    it('theExplanationOfTheSectionLivesInItsInfoButton', () => {
      const host = render({ ...GROQ_CARD, funds: FUNDS }, { spent: 'US$ 7,50' });

      expect(text(host)).not.toContain('Solo lo ves vos');
      expect(host.querySelector('.consumption app-help-hint')).not.toBeNull();
    });

    it('aKeyThatIsNotMineHasNoConsumptionBlock', () => {
      const host = render(GROQ_CARD);

      expect(host.querySelector('.consumption')).toBeNull();
    });
  });

  describe('dialog', () => {
    it('isADialogNamedAfterTheProvider', () => {
      const host = render(GROQ_CARD);
      const dialog = host.querySelector('[role="dialog"]');

      expect(dialog).not.toBeNull();
      expect(text(host)).toContain('Groq');
      expect(text(host)).toContain('Detalle del proveedor');
      const labelledBy = dialog?.getAttribute('aria-labelledby');
      const name = labelledBy
        ? host.querySelector(`#${labelledBy}`)?.textContent
        : dialog?.getAttribute('aria-label');
      expect(name).toContain('Groq');
    });

    it('emitsClosedFromItsCloseButton', () => {
      const host = render(GROQ_CARD);
      let closed = 0;
      fixture.componentInstance.closed.subscribe(() => closed++);
      const label = TestBed.inject(I18nPort).t('admin.llm.common.close');

      host.querySelector<HTMLElement>(`[role="dialog"] button[aria-label="${label}"]`)?.click();

      expect(closed).toBe(1);
    });

    it('emitsClosedWithEscape', () => {
      const host = render(GROQ_CARD);
      let closed = 0;
      fixture.componentInstance.closed.subscribe(() => closed++);

      const dialog = host.querySelector<HTMLElement>('[role="dialog"]')!;
      dialog.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

      expect(closed).toBeGreaterThanOrEqual(1);
    });
  });

  describe('facts', () => {
    it('showsTheProtocolTheDestinationTheBaseUrlAndTheMaskedKey', () => {
      const host = render(GROQ_CARD);

      expect(valueOf(host, 'Protocolo')).toBe('OpenAI compatible');
      expect(valueOf(host, 'Destino')).toBe('api.groq.com');
      expect(valueOf(host, 'URL base')).toBe('https://api.groq.com/openai/v1');
      expect(valueOf(host, 'Clave')).toBe('gsk_••••a91F');
      expect(valueOf(host, 'Última actualización de la clave')).toBe('Rotada el 02/10/2026');
    });

    it('neverShowsTheCredentialsOrTheQueryOfTheBaseUrl', () => {
      const host = render({
        ...GROQ_CARD,
        configuration: { baseUrl: 'https://user:secret@llm.example.com/v1?key=abc#frag' },
      });

      expect(valueOf(host, 'URL base')).toBe('https://llm.example.com/v1');
      expect(text(host)).not.toContain('secret');
      expect(text(host)).not.toContain('key=abc');
    });

    it('saysWhenTheKeyWasLoadedIfItWasNeverRotated', () => {
      const host = render(ANTHROPIC_CARD);

      expect(valueOf(host, 'Última actualización de la clave')).toBe('Cargada el 03/09/2026');
    });

    it('formatsTheKeyDateWithTheSystemPattern', () => {
      const host = render(ANTHROPIC_CARD, {}, { dateTimeFormat: 'yyyy-MM-dd HH:mm' });

      expect(valueOf(host, 'Última actualización de la clave')).toBe('Cargada el 2026-09-03');
    });

    it('leavesTheKeyDateEmptyInsteadOfBreakingWhenTheDateIsMissing', () => {
      const host = render({ ...ANTHROPIC_CARD, createdAt: '' });

      expect(text(host)).toContain('Anthropic');
      expect(valueOf(host, 'Última actualización de la clave')).not.toContain('Cargada el');
    });

    it('aBuiltInProviderSaysItNeedsNoKey_andHasNoKeyDate', () => {
      const host = render({ ...ONNX_CARD, mask: '' }, { needsKey: false });

      expect(valueOf(host, 'Clave')).toBe('No necesita clave');
      expect(text(host)).not.toContain('Última actualización de la clave');
    });
  });

  describe('status', () => {
    it('showsTheStateLlmServiceReports', () => {
      const host = render({ ...GROQ_CARD, state: 'DISABLED' });

      expect(text(host)).toContain('Deshabilitado');
    });

    it('showsAStateItDoesNotKnowAsNeutral_neverAsActive', () => {
      const host = render({ ...GROQ_CARD, state: 'DEGRADED' });

      expect(text(host)).toContain('Estado: DEGRADED');
      expect(text(host)).not.toContain('Activo');
    });

    it.each<[string, ProviderTestState, string]>([
      ['ok', { status: 'ok', latencyMs: 250 }, 'Última prueba: OK · 250 ms'],
      ['error', { status: 'error', message: 'No responde' }, 'Última prueba: No responde'],
      ['running', { status: 'running' }, 'Probando…'],
    ])('showsTheLastTestBesideTheState_%s', (_case, test, expected) => {
      const host = render(GROQ_CARD, { test });

      expect(text(host)).toContain('Activo');
      expect(text(host)).toContain(expected);
    });

    it('announcesTheTestFromTheDrawer', () => {
      const host = render(GROQ_CARD);

      expect(host.querySelector('.status')?.getAttribute('aria-live')).toBe('polite');
    });
  });

  describe('limits', () => {
    const rows = (host: HTMLElement): HTMLElement[] =>
      Array.from(host.querySelectorAll('[aria-labelledby="provider-detail-limits"] li'));
    const withLimits = (limits: Partial<ProviderModel>): ProviderCard => ({
      ...GROQ_CARD,
      models: [
        {
          id: 'd1',
          modelId: 'deepseek-v4.1-flash',
          kind: 'chat',
          ...limits,
        },
      ],
    });

    it('showsProviderLimitsWithTextAndNoButton', () => {
      const host = render(withLimits({ limitsCertified: true, limitsSource: 'PROVIDER' }), {
        canManageLimits: true,
      });

      expect(rows(host)[0].textContent).toContain('Límites del proveedor ✓');
      expect(rows(host)[0].querySelector('generic-button')).toBeNull();
    });

    it('showsManualLimitsAndOffersToRemoveThem', () => {
      const host = render(withLimits({ limitsCertified: true, limitsSource: 'MANUAL' }), {
        canManageLimits: true,
      });
      const emitted: string[] = [];
      fixture.componentInstance.clearLimits.subscribe(model => emitted.push(model.id));

      expect(rows(host)[0].textContent).toContain('Cargados a mano por un admin');
      rows(host)[0].querySelector<HTMLElement>('generic-button button')?.click();

      expect(emitted).toEqual(['d1']);
    });

    it('withoutLimitsSaysItCannotCalibrateAndOffersToLoadThem', () => {
      const host = render(withLimits({}), { canManageLimits: true });
      const emitted: string[] = [];
      fixture.componentInstance.loadLimits.subscribe(model => emitted.push(model.id));

      expect(rows(host)[0].textContent).toContain('Sin límites certificados');
      expect(rows(host)[0].querySelector('generic-icon')).not.toBeNull();
      rows(host)[0].querySelector<HTMLElement>('generic-button button')?.click();

      expect(emitted).toEqual(['d1']);
    });

    it('aNonAdminSeesTheStateButNoButtons', () => {
      const host = render(withLimits({}));

      expect(rows(host)[0].textContent).toContain('Sin límites certificados');
      expect(rows(host)[0].querySelector('generic-button')).toBeNull();
    });
  });

  describe('models', () => {
    const models = (host: HTMLElement): (string | undefined)[][] =>
      Array.from(host.querySelectorAll('[aria-labelledby="provider-detail-models"] li')).map(
        item => [
          item.querySelector('.mono')?.textContent?.trim(),
          item.querySelector('generic-badge')?.textContent?.trim(),
        ],
      );

    it('listsTheRegisteredModelsWithTheirType', () => {
      const host = render(GROQ_CARD);

      expect(models(host)).toEqual([
        ['llama-3.3-70b-versatile', 'Chat'],
        ['meta-llama/llama-guard-4-12b', 'Chat'],
      ]);
    });

    it('groupsDuplicateModelIdsAndKeepsDistinctTypes', () => {
      const host = render({
        ...GROQ_CARD,
        models: [
          { id: '1', modelId: 'same', kind: 'chat' },
          { id: '2', modelId: 'same', kind: 'embedding' },
          { id: '3', modelId: 'same', kind: 'chat' },
        ],
      });
      const items = host.querySelectorAll('[aria-labelledby="provider-detail-models"] li');
      expect(items.length).toBe(1);
      expect(items[0].textContent).toContain('Chat');
      expect(items[0].textContent).toContain('Embeddings');
    });

    it('namesEmbeddingModels', () => {
      const host = render(ONNX_CARD, { needsKey: false });

      expect(models(host)).toEqual([['all-MiniLM-L6-v2', 'Embeddings']]);
    });

    it('showsATypeItDoesNotKnowAsItComes_notAsChat', () => {
      const host = render({
        ...GROQ_CARD,
        models: [{ id: 'd9', modelId: 'whisper-1', kind: 'audio' as never }],
      });

      expect(models(host)).toEqual([['whisper-1', 'audio']]);
    });

    it('saysWhenItHasNoModels', () => {
      const host = render({ ...ANTHROPIC_CARD, models: [] });

      expect(text(host)).toContain('Todavía no tiene modelos registrados.');
    });
  });

  describe('usage', () => {
    it('listsEveryFunctionThatUsesTheProvider_markingTheCourseOnes', () => {
      const host = render({
        ...GROQ_CARD,
        usage: [GROQ_CARD.usage[0], { ...GROQ_CARD.usage[1], courseCohortId: 'c-1' }],
      });

      expect(text(host)).toContain('Tutor · Principal');
      expect(text(host)).toContain('llama-3.3-70b-versatile');
      expect(text(host)).toContain('(en un curso)');
    });

    it('listsTwoIdenticalUsagesWithoutBreaking', () => {
      const host = render({ ...GROQ_CARD, usage: [GROQ_CARD.usage[0], GROQ_CARD.usage[0]] });

      expect(host.querySelectorAll('[aria-labelledby="provider-detail-usage"] li').length).toBe(2);
    });

    it('saysWhenNoFunctionUsesIt', () => {
      const host = render(ANTHROPIC_CARD);

      expect(text(host)).toContain('Ninguna función usa este proveedor.');
    });
  });
});
