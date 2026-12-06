import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { FundsBalance } from '../../data-access/ai-consumption.models';
import { FundsBalanceComponent } from './funds-balance.component';

const BALANCE: FundsBalance = {
  fundedUsd: '100.0000',
  consumedUsd: '62.2500',
  remainingUsd: '37.7500',
};

describe('FundsBalanceComponent', () => {
  let fixture: ComponentFixture<FundsBalanceComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [FundsBalanceComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(FundsBalanceComponent);
  });

  function render(balance: FundsBalance = BALANCE): void {
    fixture.componentRef.setInput('balance', balance);
    fixture.detectChanges();
  }

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const stats = (): HTMLElement[] => Array.from(element().querySelectorAll('ul.stats li'));
  const valueOf = (label: string): string | undefined =>
    stats()
      .find(li => li.querySelector('.k')?.textContent?.trim() === label)
      ?.querySelector('.v')
      ?.textContent?.trim();

  it('shows what was funded, what was consumed and what remains', () => {
    // GIVEN the total balance of the providers with usage
    // WHEN
    render();

    // THEN
    expect(stats().length).toBe(3);
    expect(valueOf('Aportado')).toBe('US$ 100,00');
    expect(valueOf('Consumido')).toBe('US$ 62,25');
    expect(valueOf('Restante')).toBe('US$ 37,75');
  });

  it('titles the block and explains where the numbers come from', () => {
    // GIVEN
    // WHEN
    render();

    // THEN
    expect(element().textContent).toContain('Saldo total de proveedores');
    expect(element().querySelector('.hint')).toBeNull();
  });

  it('titles the block with a second-level heading and keeps the amounts a list', () => {
    // GIVEN the total balance of the providers
    // WHEN the block renders
    render();

    // THEN the heading keeps the order of the page, and the list keeps its role without bullets
    const heading = element().querySelector('[role="heading"]');
    expect(heading?.textContent).toContain('Saldo total de proveedores');
    expect(heading?.getAttribute('aria-level')).toBe('2');
    expect(element().querySelector('ul.stats')?.getAttribute('role')).toBe('list');
  });

  it('keeps the sign of a negative remaining amount, which a provider can reach', () => {
    // GIVEN a balance that was overspent
    // WHEN
    render({ fundedUsd: '10.0000', consumedUsd: '12.5000', remainingUsd: '-2.5000' });

    // THEN
    expect(valueOf('Restante')).toBe('-US$ 2,50');
  });

  it('says that no funds were provided instead of a negative remaining amount', () => {
    // GIVEN providers with usage whose funded total is zero: the service subtracts the consumption
    // from zero
    // WHEN
    render({ fundedUsd: '0.0000', consumedUsd: '0.0758', remainingUsd: '-0.0758' });

    // THEN what was consumed still shows, and the remainder is not read as a deficit
    expect(valueOf('Aportado')).toBe('US$ 0,00');
    expect(valueOf('Consumido')).toBe('US$ 0,08');
    expect(valueOf('Restante')).toBe('Sin fondos aportados');
  });

  it('claims nothing about a declaration, since a declared zero and an undeclared one look the same', () => {
    // GIVEN a funded total of zero, which the admin may have declared on purpose or never declared:
    // the summary only carries the amount, so both reach the block as the same balance
    // WHEN
    render({ fundedUsd: '0.0000', consumedUsd: '2.0000', remainingUsd: '-2.0000' });

    // THEN the remainder says only that no funds were provided, and never that none were declared
    expect(valueOf('Restante')).toBe('Sin fondos aportados');
    expect(valueOf('Restante')).not.toMatch(/declar/i);
  });

  const zeroFunds: readonly { scenario: string; funded: string }[] = [
    { scenario: 'aWholeZero', funded: '0' },
    { scenario: 'twoDecimals', funded: '0.00' },
    { scenario: 'fourDecimals', funded: '0.0000' },
  ];

  for (const { scenario, funded } of zeroFunds) {
    it(`remaining_${scenario}Funded_saysNoFundsWereProvided`, () => {
      // GIVEN no funds, written the way the service or the admin may write a zero
      // WHEN
      render({ fundedUsd: funded, consumedUsd: '3.5000', remainingUsd: '-3.5000' });

      // THEN
      expect(valueOf('Restante')).toBe('Sin fondos aportados');
    });
  }

  it('names the providers with usage and no declared funds, one by one', () => {
    // GIVEN a provider that spent without ever declaring funds
    // WHEN the balance renders
    render({ ...BALANCE, undeclaredProviders: 1 });

    // THEN the block says so, in singular, without hiding the figures that are known
    expect(element().querySelector('.undeclared')?.textContent?.trim()).toBe(
      '1 proveedor con uso no tiene fondos declarados: su consumo no tiene saldo contra el que restarse.',
    );
    expect(valueOf('Consumido')).toBe('US$ 62,25');
  });

  it('counts the providers with usage and no declared funds in plural', () => {
    // GIVEN three providers that spent without declaring funds
    // WHEN the balance renders
    render({ ...BALANCE, undeclaredProviders: 3 });

    // THEN the notice counts them
    expect(element().querySelector('.undeclared')?.textContent?.trim()).toBe(
      '3 proveedores con uso no tienen fondos declarados: su consumo no tiene saldo contra el que restarse.',
    );
  });

  it('says nothing when every provider declared its funds, or when the service is older', () => {
    // GIVEN a count of zero, and a service that does not send the count at all
    // WHEN the balance renders
    render({ ...BALANCE, undeclaredProviders: 0 });
    const withZero = element().querySelector('.undeclared');
    fixture.componentRef.setInput('balance', BALANCE);
    fixture.detectChanges();

    // THEN there is no notice to explain
    expect(withZero).toBeNull();
    expect(element().querySelector('.undeclared')).toBeNull();
  });

  it('shows US$ 0,00 and not the notice when the funds were provided and are all spent', () => {
    // GIVEN funds that were provided and used up to the last cent
    // WHEN
    render({ fundedUsd: '10.0000', consumedUsd: '10.0000', remainingUsd: '0.0000' });

    // THEN
    expect(valueOf('Restante')).toBe('US$ 0,00');
  });

  it('has its help beside the heading, out of the heading itself', () => {
    // GIVEN / WHEN
    render();

    // THEN
    const button = element().querySelector<HTMLButtonElement>(
      'app-help-hint button[aria-haspopup]',
    );
    expect(button?.getAttribute('aria-label')).toBe('Ayuda: Saldo total de proveedores');
    expect(button?.closest("h1, h2, h3, [role='heading']")).toBeNull();
  });
});
