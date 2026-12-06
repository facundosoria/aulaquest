import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { LanguageCatalogNoticeComponent } from './language-catalog-notice.component';

describe('LanguageCatalogNoticeComponent', () => {
  let fixture: ComponentFixture<LanguageCatalogNoticeComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [LanguageCatalogNoticeComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(LanguageCatalogNoticeComponent);
    fixture.componentRef.setInput('availableCount', 1);
  });

  it('shows the loading state and no retry', () => {
    fixture.componentRef.setInput('state', 'loading');
    fixture.detectChanges();
    expect(host().querySelector('generic-spinner')).not.toBeNull();
    expect(host().querySelector('generic-button')).toBeNull();
  });

  it('shows an explicit error and emits retry', () => {
    const retries: unknown[] = [];
    fixture.componentInstance.retry.subscribe(() => retries.push(1));
    fixture.componentRef.setInput('state', 'error');
    fixture.detectChanges();
    expect(host().querySelector('generic-callout')).not.toBeNull();
    host().querySelector<HTMLButtonElement>('generic-button button')?.click();
    expect(retries.length).toBe(1);
  });

  it('reports an empty ready catalog', () => {
    fixture.componentRef.setInput('state', 'ready');
    fixture.componentRef.setInput('availableCount', 0);
    fixture.detectChanges();
    expect(host().querySelector('generic-callout')).not.toBeNull();
  });

  it('lists unavailable languages with their reason when there is one', () => {
    fixture.componentRef.setInput('state', 'ready');
    fixture.componentRef.setInput('unavailable', [
      { code: 'CSHARP', name: 'C#', reason: 'No toolchain' },
      { code: 'TYPESCRIPT', name: 'TypeScript', reason: null },
    ]);
    fixture.detectChanges();
    const items = Array.from<HTMLElement>(host().querySelectorAll('li')).map(item =>
      item.textContent?.trim(),
    );
    expect(items.length).toBe(2);
    expect(items[0]).toBe('C#: no disponible (No toolchain)');
    expect(items[1]).toBe('TypeScript: no disponible');
    expect(text()).not.toContain('languageCatalog.');
  });
});
