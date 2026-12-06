import { OverlayContainer } from '@angular/cdk/overlay';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { it } from 'vitest';

import { GenericProgress } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ANTHROPIC_CARD, GROQ_CARD, ONNX_CARD } from '../../data-access/llm-provider.fixture';
import { KeyFunds } from '../../../17-ai-consumption/data-access/ai-consumption.models';
import { ProviderCard, ProviderTestState } from '../../data-access/llm-provider.models';

const FUNDS: KeyFunds = {
  fundedUsd: '20.0000',
  consumedUsd: '7.5000',
  remainingUsd: '12.5000',
  since: '2026-10-01T10:00:00Z',
  lastMovement: { kind: 'SET', amountUsd: '20.0000', by: 'u-1', at: '2026-10-01T10:00:00Z' },
};
import { LlmProviderCardComponent, ProviderCardAction } from './llm-provider-card.component';

describe('LlmProviderCardComponent', () => {
  let fixture: ComponentFixture<LlmProviderCardComponent>;

  function render(card: ProviderCard, extra: Record<string, unknown> = {}): HTMLElement {
    TestBed.configureTestingModule({
      imports: [LlmProviderCardComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(LlmProviderCardComponent);
    fixture.componentRef.setInput('card', card);
    fixture.componentRef.setInput('protocolName', 'OpenAI compatible');
    fixture.componentRef.setInput('destination', 'api.groq.com');
    for (const [name, value] of Object.entries(extra)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => {
    fixture?.destroy();
    document.getSelection()?.removeAllRanges();
  });

  const text = (host: HTMLElement): string => host.textContent?.replace(/\s+/g, ' ') ?? '';
  const openButton = (host: HTMLElement): HTMLButtonElement =>
    host.querySelector<HTMLButtonElement>('h3 button')!;

  function actions(): ProviderCardAction[] {
    const picked: ProviderCardAction[] = [];
    fixture.componentInstance.action.subscribe(action => picked.push(action));
    return picked;
  }

  describe('content', () => {
    it('anOwnKeyLeadsWithWhatItSpentThisMonth_andShowsItsBalanceAsABar', () => {
      const host = render({ ...GROQ_CARD, funds: FUNDS }, { spent: 'US$ 7,50' });

      expect(text(host)).toContain('Gastado este mes');
      expect(text(host)).toContain('US$ 7,50');
      expect(text(host)).not.toContain('Usado por');
      const bar = fixture.debugElement.query(By.directive(GenericProgress))
        .componentInstance as GenericProgress;
      expect(bar.value()).toBe(38);
      expect(bar.tone()).toBe('primary');
    });

    it('anOwnKeyWithNoBalanceLeftTurnsItsBarAndBalanceRed', () => {
      const host = render(
        { ...GROQ_CARD, funds: { ...FUNDS, remainingUsd: '0.0000' } },
        { spent: 'US$ 20,00' },
      );

      const bar = fixture.debugElement.query(By.directive(GenericProgress))
        .componentInstance as GenericProgress;
      expect(bar.tone()).toBe('danger');
      expect(host.querySelector('.balance')?.classList.contains('spent')).toBe(true);
    });

    it('aKeyWithoutSpendingKeepsTheUsageLine', () => {
      const host = render(GROQ_CARD);

      expect(text(host)).toContain('Usado por 2 funciones');
      expect(host.querySelector('generic-progress')).toBeNull();
    });

    it('showsOnlyTheEssentials_nameProtocolDestinationAndHowManyFunctionsUseIt', () => {
      const host = render(GROQ_CARD);

      expect(text(host)).toContain('Groq');
      expect(text(host)).toContain('OpenAI compatible · api.groq.com');
      expect(text(host)).not.toContain('Activo');
      expect(text(host)).toContain('Usado por 2 funciones');
    });

    it('leavesTheKeyTheDatesAndTheUsageListForTheDetail', () => {
      const host = render(GROQ_CARD);

      expect(text(host)).not.toContain('gsk_••••a91F');
      expect(text(host)).not.toContain('Rotada el');
      expect(text(host)).not.toContain('Tutor · Principal');
      expect(host.querySelector('generic-disclosure')).toBeNull();
    });

    it('countsOneFunctionInTheSingular', () => {
      const host = render({ ...GROQ_CARD, usage: [GROQ_CARD.usage[0]] });

      expect(text(host)).toContain('Usado por 1 función');
    });

    it('saysWhenNoFunctionUsesIt', () => {
      const host = render(ANTHROPIC_CARD);

      expect(text(host)).toContain('Sin uso');
    });

    it('showsTheStateLlmServiceReports_notAlwaysActive', () => {
      const host = render({ ...GROQ_CARD, state: 'DISABLED' });

      expect(text(host)).toContain('Deshabilitado');
      expect(text(host)).not.toContain('Activo');
    });

    it('showsTheLastTestInsteadOfTheState', () => {
      const host = render(GROQ_CARD, {
        test: { status: 'ok', latencyMs: 412 } satisfies ProviderTestState,
      });
      expect(text(host)).toContain('OK · 412 ms');
      expect(text(host)).not.toContain('Activo');

      fixture.componentRef.setInput('test', { status: 'error', message: 'No responde' });
      fixture.detectChanges();
      expect(text(host)).toContain('No responde');

      fixture.componentRef.setInput('test', { status: 'running' });
      fixture.detectChanges();
      expect(text(host)).toContain('Probando…');
    });
  });

  describe('balance', () => {
    it('showsTheApproximateBalanceOfTheKeyUnderItsUsage', () => {
      const host = render({ ...GROQ_CARD, funds: FUNDS });

      expect(text(host)).toMatch(/Saldo aprox\.: US\$\s?12,50 de US\$\s?20,00/);
      expect(host.querySelector('.balance.spent')).toBeNull();
      expect(host.querySelector('.usage .balance')).not.toBeNull();
    });

    it('turnsRedOnceTheKeyIsSpent', () => {
      const host = render({ ...GROQ_CARD, funds: { ...FUNDS, remainingUsd: '-0.4000' } });

      expect(host.querySelector('.balance.spent')).not.toBeNull();
    });

    it('saysSoWhenTheKeyWasNeverLoaded', () => {
      const host = render({ ...GROQ_CARD, funds: { ...FUNDS, lastMovement: null } });

      expect(text(host)).toContain('Saldo sin cargar');
    });

    it('showsNothingWhenLlmServiceSendsNoBalance', () => {
      const host = render(GROQ_CARD);

      expect(host.querySelector('.balance')).toBeNull();
    });

    it('showsNothingForABuiltInProvider_whichCostsNothing', () => {
      const host = render({ ...ONNX_CARD, funds: FUNDS }, { needsKey: false, builtin: true });

      expect(host.querySelector('.balance')).toBeNull();
    });

    it('offersAddingAndCorrectingTheBalanceInTheMenu', () => {
      render({ ...GROQ_CARD, funds: FUNDS });

      const items = fixture.componentInstance.menuItems().map(item => item.label);
      expect(items).toContain('Agregar saldo');
      expect(items).toContain('Corregir saldo');
    });
  });

  describe('menu', () => {
    it('offersSeeDetailFirst', () => {
      render(GROQ_CARD);

      expect(fixture.componentInstance.menuItems()[0]).toEqual({
        id: 'detail',
        label: 'Ver detalle',
      });
    });

    it('aBuiltInProviderCanOnlyBeSeenAndTested', () => {
      render(ONNX_CARD, { needsKey: false, builtin: true });

      expect(fixture.componentInstance.menuItems().map(item => item.id)).toEqual([
        'detail',
        'test',
      ]);
    });

    it('aReadOnlyViewerCanOnlySeeTheDetail', () => {
      render({ ...GROQ_CARD, funds: FUNDS }, { editable: false, fundsEditable: false });

      expect(fixture.componentInstance.menuItems().map(item => item.id)).toEqual(['detail']);
    });

    it('aReadOnlyViewerWhoMayLoadFundsKeepsTheBalanceEntries', () => {
      render({ ...GROQ_CARD, funds: FUNDS }, { editable: false });

      expect(fixture.componentInstance.menuItems().map(item => item.id)).toEqual([
        'detail',
        'topUp',
        'correctFunds',
      ]);
    });

    it('blocksRotationWhileTheVaultIsDown', () => {
      render(GROQ_CARD, { vaultDown: true });

      const rotate = fixture.componentInstance.menuItems().find(item => item.id === 'rotate');
      expect(rotate?.disabled).toBe(true);
    });

    it('emitsTheActionPickedInItsMenu', () => {
      render(GROQ_CARD);
      const picked = actions();

      for (const item of fixture.componentInstance.menuItems()) {
        fixture.componentInstance.pick(item);
      }

      expect(picked).toEqual(['detail', 'edit', 'rotate', 'test', 'remove']);
    });

    it('pickingAnEntryInTheRenderedMenuEmitsOnlyThatAction', () => {
      const host = render(GROQ_CARD);
      const picked = actions();
      const trigger = host.querySelector<HTMLButtonElement>('generic-dropdown button');
      expect(trigger).not.toBeNull();

      trigger!.click();
      fixture.detectChanges();
      const edit = Array.from(
        TestBed.inject(OverlayContainer)
          .getContainerElement()
          .querySelectorAll<HTMLButtonElement>('[role="menuitem"]'),
      ).find(item => item.textContent?.includes('Editar'));
      expect(edit).toBeDefined();
      edit!.click();

      expect(picked).toEqual(['edit']);
    });
  });

  describe('opening the detail', () => {
    it('theProviderNameIsARealButtonThatOpensTheDetailAsADialog', () => {
      const host = render(GROQ_CARD);
      const picked = actions();
      const button = openButton(host);

      expect(button.tagName).toBe('BUTTON');
      expect(button.type).toBe('button');
      expect(button.textContent?.trim()).toBe('Groq');
      expect(button.getAttribute('aria-haspopup')).toBe('dialog');
      expect(button.getAttribute('aria-expanded')).toBe('false');

      button.click();

      expect(picked).toEqual(['detail']);
    });

    it('marksTheButtonExpandedWhileItsDetailIsOpen', () => {
      const host = render(GROQ_CARD, { detailOpen: true });

      expect(openButton(host).getAttribute('aria-expanded')).toBe('true');
    });

    it('stretchesTheButtonOverTheWholeCard_soAClickAnywhereOpensTheDetail', () => {
      const host = render(GROQ_CARD);
      const article = host.querySelector<HTMLElement>('article')!;
      // jsdom does not compute pseudo-elements, so the rule is read where it is written: in the
      // stylesheet the component ships.
      const css = Array.from(document.head.querySelectorAll('style'))
        .map(style => style.textContent ?? '')
        .find(sheet => sheet.includes('.open') && sheet.includes('::after'));
      const after = /\.open(?:\[[^\]]*\])*::after\s*\{([^}]*)\}/.exec(css ?? '')?.[1] ?? '';

      expect(getComputedStyle(article).position).toBe('relative');
      expect(after).toMatch(/position:\s*absolute/);
      expect(after).toMatch(/inset:\s*0/);
    });

    it('keepsTheMenuAndTheDestinationAboveTheButtonArea', () => {
      const host = render(GROQ_CARD);

      for (const selector of ['.side', '.meta']) {
        const style = getComputedStyle(host.querySelector<HTMLElement>(selector)!);
        expect(style.position).toBe('relative');
        expect(style.zIndex).toBe('1');
      }
    });

    it('hasNoClickHandlerOnTheCardItself', () => {
      const host = render(GROQ_CARD);
      const picked = actions();

      host.querySelector<HTMLElement>('article')!.click();
      host.querySelector<HTMLElement>('.usage')!.click();
      host.querySelector<HTMLElement>('app-llm-provider-status')!.click();

      expect(picked).toEqual([]);
    });

    function selectDestination(host: HTMLElement): void {
      const range = document.createRange();
      range.selectNodeContents(host.querySelector('.mono')!);
      document.getSelection()!.addRange(range);
    }
    const withTime = <T extends Event>(event: T, timeStamp: number | undefined): T => {
      if (timeStamp !== undefined) Object.defineProperty(event, 'timeStamp', { value: timeStamp });
      return event;
    };
    const pointerDown = (host: HTMLElement, x = 0): boolean =>
      host.dispatchEvent(new MouseEvent('pointerdown', { bubbles: true, clientX: x }));
    const pointerUp = (timeStamp: number, x = 0): boolean =>
      document.dispatchEvent(withTime(new MouseEvent('pointerup', { clientX: x }), timeStamp));
    // A mouse click has detail >= 1; element.click() and keyboard activation have detail 0.
    const mouseClick = (el: HTMLElement, timeStamp?: number): boolean =>
      el.dispatchEvent(withTime(new MouseEvent('click', { bubbles: true, detail: 1 }), timeStamp));

    it('doesNotOpenTheDetailWhenTheClickEndsATextSelection', () => {
      const host = render(GROQ_CARD);
      const picked = actions();

      // The gesture starts with nothing selected and ends with the destination selected.
      pointerDown(host);
      selectDestination(host);
      mouseClick(openButton(host));

      expect(picked).toEqual([]);
    });

    it('opensTheDetailWhenASelectionMadeBeforeTheClickIsStillThere', () => {
      // QA F1: a double click left a word selected and a button click does not clear it, so every
      // card stayed shut until the person clicked somewhere else.
      const host = render(GROQ_CARD);
      const picked = actions();
      selectDestination(host);

      pointerDown(host);
      mouseClick(openButton(host));

      expect(picked).toEqual(['detail']);
    });

    it('opensTheDetailFromTheKeyboardDespiteAnOldSelection', () => {
      const host = render(GROQ_CARD);
      const picked = actions();
      selectDestination(host);

      openButton(host).click();

      expect(picked).toEqual(['detail']);
    });

    it('opensTheDetailFromTheKeyboardAfterAPointerGestureThatNeverClickedTheName', () => {
      // Review: a drag-select on the card ends outside the name, so the gesture is never closed.
      const host = render(GROQ_CARD);
      const picked = actions();
      pointerDown(host);
      selectDestination(host);

      openButton(host).click();

      expect(picked).toEqual(['detail']);
    });

    it('doesNotOpenWhenTheClickFollowsTheGestureThatSelectedText', () => {
      const host = render(GROQ_CARD);
      const picked = actions();
      pointerDown(host);
      selectDestination(host);
      pointerUp(1000);

      mouseClick(openButton(host), 1004);

      expect(picked).toEqual([]);
    });

    it('doesNotOpenWhenTheGestureDraggedOverTheSameTextThatWasAlreadySelected', () => {
      // Review #2444: the selection after the drag equals the one before, but the pointer moved.
      const host = render(GROQ_CARD);
      const picked = actions();
      selectDestination(host);
      pointerDown(host, 0);
      pointerUp(1000, 40);

      mouseClick(openButton(host), 1004);

      expect(picked).toEqual([]);
    });

    it('opensWhenTheClickComesLongAfterAGestureThatEndedElsewhere', () => {
      // Review #2444: a gesture that ended off the name (menu, card body) leaves nothing to compare
      // a later synthetic or assistive click against. Event times, not timers, tell them apart.
      const host = render(GROQ_CARD);
      const picked = actions();
      pointerDown(host);
      pointerUp(1000);
      selectDestination(host);

      mouseClick(openButton(host), 5000);

      expect(picked).toEqual(['detail']);
    });

    it('givesFocusBackToTheProviderNameWhenItsDetailCloses', async () => {
      const host = render(GROQ_CARD, { detailOpen: true });
      document.body.focus();

      fixture.componentRef.setInput('detailOpen', false);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(openButton(host));
    });

    it('doesNotMoveFocusWhenTheDetailWasNeverOpen', async () => {
      const host = render(GROQ_CARD);

      fixture.componentRef.setInput('detailOpen', false);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).not.toBe(openButton(host));
    });

    it('letsTheDrawerAnnounceTheTestWhileTheDetailIsOpen', () => {
      const host = render(GROQ_CARD, { detailOpen: true });

      expect(host.querySelector('.status')?.getAttribute('aria-live')).toBeNull();

      fixture.componentRef.setInput('detailOpen', false);
      fixture.detectChanges();
      expect(host.querySelector('.status')?.getAttribute('aria-live')).toBe('polite');
    });
  });

  describe('layout', () => {
    // Every card shares one structure (identity and status on top, usage below), so a row of
    // cards lines up.
    it.each([
      ['used', GROQ_CARD],
      ['unused', ANTHROPIC_CARD],
    ])('placesEveryPieceInTheSameGridArea_%s', (_case, card) => {
      const host = render(card);
      const areaOf = (selector: string): string =>
        getComputedStyle(host.querySelector<HTMLElement>(selector)!).gridArea;

      expect(areaOf('.identity-row')).toBe('identity');
      expect(areaOf('.usage')).toBe('usage');
      expect(areaOf('.side')).toBe('side');
    });

    // The tab order follows the screen: the name, then the status menu on the top row.
    it('putsTheNameBeforeTheMenuInTheDomSoTheTabOrderFollowsTheScreen', () => {
      const host = render(GROQ_CARD);
      const menu = host.querySelector('generic-dropdown')!;

      const follows = openButton(host).compareDocumentPosition(menu);

      expect(follows & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    });
  });
  it('switchingToRowsClosesTheActionsMenuOverlay', () => {
    const host = render(GROQ_CARD);
    host.querySelector<HTMLButtonElement>('generic-dropdown button')!.click();
    fixture.detectChanges();
    expect(document.querySelector('[role="menu"]')).not.toBeNull();
    fixture.componentRef.setInput('layout', 'row');
    fixture.detectChanges();
    expect(document.querySelector('[role="menu"]')).toBeNull();
    expect(document.querySelector('.cdk-overlay-backdrop-showing')).toBeNull();
  });

  it('shows the usage line of the host instead of its own when it gives one', () => {
    const host = render(GROQ_CARD, { usageText: 'Se usa en 2 cursos' });

    expect(host.querySelector('.usage-line')?.textContent).toContain('Se usa en 2 cursos');
  });
});
