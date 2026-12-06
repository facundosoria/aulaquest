import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { CredentialFunds } from '../../data-access/ai-consumption.models';
import { KeyFundsRequest, KeyFundsTableComponent } from './key-funds-table.component';

const GROQ_B: CredentialFunds = {
  credentialId: 'b',
  providerKey: 'openai-compatible',
  displayName: 'Groq B',
  scope: 'GLOBAL',
  courseCohortId: null,
  fundedUsd: '10.0000',
  consumedUsd: '2.5000',
  remainingUsd: '7.5000',
  since: '2026-10-02T10:00:00Z',
  lastMovement: { kind: 'TOP_UP', amountUsd: '10.0000', by: 'u', at: '2026-10-02T10:00:00Z' },
};

const GROQ_A: CredentialFunds = {
  ...GROQ_B,
  credentialId: 'a',
  displayName: 'Groq A',
  scope: 'COURSE',
  courseCohortId: 'c-1',
  remainingUsd: '-1.0000',
  lastMovement: null,
};

const ANTHROPIC: CredentialFunds = { ...GROQ_B, credentialId: 'z', providerKey: 'anthropic' };

describe('KeyFundsTableComponent', () => {
  let fixture: ComponentFixture<KeyFundsTableComponent>;

  function render(items: CredentialFunds[], editable = true): HTMLElement {
    TestBed.configureTestingModule({
      imports: [KeyFundsTableComponent],
      providers: [provideSpanishI18n(), provideSystemSettingsTesting()],
    });
    fixture = TestBed.createComponent(KeyFundsTableComponent);
    fixture.componentRef.setInput('items', items);
    fixture.componentRef.setInput('editable', editable);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => fixture.destroy());

  it('readOnly_offersNoBalanceActions', () => {
    render([GROQ_A], false);

    expect(fixture.componentInstance.menuItems()).toEqual([]);
  });

  it('keys_beyondTheFirstPage_areListedOnTheNextOne', () => {
    const many = Array.from({ length: 22 }, (_, n) => ({
      ...GROQ_A,
      credentialId: `k${String(n).padStart(2, '0')}`,
      displayName: `Key ${String(n).padStart(2, '0')}`,
    }));
    const host = render(many.slice(0, 20));
    fixture.componentRef.setInput('total', many.length);
    fixture.detectChanges();

    expect(host.querySelectorAll('.row:not(.head)').length).toBe(20);
    expect(host.textContent).not.toContain('Key 21');
    expect(host.textContent?.replace(/\s+/g, ' ')).toMatch(/Mostrando 1–20 de 22 keys/);

    const requested: number[] = [];
    fixture.componentInstance.pageChange.subscribe(page => requested.push(page));
    host.querySelector<HTMLButtonElement>('button[aria-label*="siguiente"]')?.click();
    fixture.detectChanges();
    expect(requested).toEqual([1]);

    fixture.componentRef.setInput('items', many.slice(20));
    fixture.componentRef.setInput('page', 1);
    fixture.detectChanges();

    expect(host.querySelectorAll('.row:not(.head)').length).toBe(2);
    expect(host.textContent).toContain('Key 21');
  });

  it('rows_keepTheServerOrdering', () => {
    render([GROQ_B, ANTHROPIC, GROQ_A]);

    expect(fixture.componentInstance.rows().map(row => row.id)).toEqual(['b', 'z', 'a']);
  });

  it('row_showsScopeAmountsAndTheLastLoad', () => {
    const host = render([GROQ_B]);
    const text = host.textContent?.replace(/\s+/g, ' ') ?? '';

    expect(text).toContain('Groq B');
    expect(text).toContain('De la organización');
    expect(text).toMatch(/US\$\s?7,50/);
    expect(text).toContain('25');
    expect(text).toMatch(/Recarga de US\$\s?10,00/);
    expect(text).toContain('02/10/2026 07:00');
  });

  it('row_showsWhatTheKeySpentInThePeriod_orZeroWhenLlmServiceSendsNothing', () => {
    render([{ ...GROQ_B, periodSpentUsd: '1.2500' }, ANTHROPIC]);

    const rows = fixture.componentInstance.rows();
    expect(rows.find(row => row.id === 'b')?.periodSpent).toMatch(/US\$\s?1,25/);
    expect(rows.find(row => row.id === 'z')?.periodSpent).toMatch(/US\$\s?0,00/);
  });

  it('row_spentAndNeverLoaded_isRedAndSaysSo', () => {
    const host = render([GROQ_A]);

    expect(host.querySelector('.amount.spent')).not.toBeNull();
    expect(host.textContent).toContain('Sin cargar');
    expect(host.textContent).toContain('Curso');
  });

  it('rowActions_areAMenuPerKey_andAskForThatLoadOnThatKey', () => {
    const host = render([GROQ_B]);
    const asked: KeyFundsRequest[] = [];
    fixture.componentInstance.loadRequest.subscribe(request => asked.push(request));

    expect(host.querySelectorAll('generic-dropdown').length).toBe(1);
    expect(fixture.componentInstance.menuItems().map(action => action.id)).toEqual([
      'TOP_UP',
      'SET',
    ]);
    fixture.componentInstance.pick('b', 'SET');

    expect(asked).toEqual([{ credential: GROQ_B, kind: 'SET' }]);
  });

  it('pick_topUpOrCorrect_asksForThatLoadOnThatKey', () => {
    render([GROQ_B, GROQ_A]);
    const asked: KeyFundsRequest[] = [];
    fixture.componentInstance.loadRequest.subscribe(request => asked.push(request));

    fixture.componentInstance.pick('a', 'TOP_UP');
    fixture.componentInstance.pick('b', 'SET');
    fixture.componentInstance.pick('b', 'other');
    fixture.componentInstance.pick('missing', 'SET');

    expect(asked).toEqual([
      { credential: GROQ_A, kind: 'TOP_UP' },
      { credential: GROQ_B, kind: 'SET' },
    ]);
  });

  it('columnTitle_clicked_ordersTheKeysAndFlipsOnTheSecondClick', () => {
    const host = render([GROQ_B, ANTHROPIC, GROQ_A]);
    const title = (): HTMLButtonElement =>
      Array.from(host.querySelectorAll<HTMLButtonElement>('app-sort-header button')).find(button =>
        button.textContent?.includes('Restante'),
      )!;

    const sorts: string[] = [];
    fixture.componentInstance.sortChange.subscribe(sort => sorts.push(sort));
    title().click();
    fixture.componentRef.setInput('sort', 'remaining-asc');
    title().click();
    expect(sorts).toEqual(['remaining-asc', 'remaining-desc']);
  });

  it('menu_offersAgregarAndCorregir', () => {
    render([GROQ_B]);

    expect(fixture.componentInstance.menuItems().map(item => item.label)).toEqual([
      'Agregar saldo',
      'Corregir saldo',
    ]);
  });
});
