import { TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { ProviderTokensComponent } from './provider-tokens.component';

describe('ProviderTokensComponent', () => {
  it('providerTokens_twoProviders_showsOneRowEachWithItsTokensAndABarAgainstTheBusiest', () => {
    // GIVEN
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(ProviderTokensComponent);
    fixture.componentRef.setInput('providers', [
      { providerKey: 'anthropic', calls: 12, tokensIn: 9000, tokensOut: 3000, tokens: 12000 },
      { providerKey: 'openai', calls: 4, tokensIn: 700, tokensOut: 300, tokens: 1000 },
    ]);

    // WHEN
    fixture.detectChanges();

    // THEN
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('h2')?.textContent?.trim()).toBe('Tokens por proveedor');
    expect(host.querySelector('app-help-hint')).not.toBeNull();
    const rows = [...host.querySelectorAll('.row:not(.head)')].map(row => row.textContent ?? '');
    expect(rows[0]).toContain('anthropic');
    expect(rows[0]).toContain('12.000');
    expect(rows[1]).toContain('openai');
    // The busiest provider fills its bar; the other one is 1000 of 12000.
    const fills = [...host.querySelectorAll<HTMLElement>('.fill')].map(
      fill => fill.style.inlineSize,
    );
    expect(fills).toEqual(['100%', '8%']);
  });
});
