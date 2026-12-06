import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { elementOf, textOf } from '../../../../testing/dom.testing';
import { SafeResource } from '../../../../core/http';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { TermsOfServiceDocument } from '../../../../core/models/auth.model';
import { TermsService } from '../../data-access/terms.service';
import { TermsAcceptanceComponent } from './terms-acceptance.component';

interface FakeResource<T> {
  value: () => T | undefined;
  isLoading: () => boolean;
  error: () => unknown;
  reload: () => boolean;
}

const DOC: TermsOfServiceDocument = {
  versionCode: 'v2',
  effectiveFrom: '2026-01-01T00:00:00Z',
  enforcementDate: null,
  changeSummary: 'Resumen de cambios de la v2.',
  sections: {
    STUDENT: 'Texto completo para estudiantes.',
    PROFESSOR: 'Texto completo para profesores.',
    GESTOR: 'Texto completo para gestores.',
    ADMIN: 'Texto completo para administradores.',
  },
  upcoming: null,
};

function fakeResource(state: {
  value?: TermsOfServiceDocument;
  isLoading?: boolean;
  error?: unknown;
}): FakeResource<TermsOfServiceDocument> {
  return {
    value: () => state.value,
    isLoading: () => state.isLoading ?? false,
    error: () => state.error,
    reload: vi.fn(() => true),
  };
}

async function createFixture(
  resource: FakeResource<TermsOfServiceDocument>,
): Promise<ComponentFixture<TermsAcceptanceComponent>> {
  await TestBed.configureTestingModule({
    imports: [TermsAcceptanceComponent],
    providers: [
      provideFakeI18n(),
      {
        provide: TermsService,
        useValue: {
          currentTermsResource: (): SafeResource<TermsOfServiceDocument> =>
            resource as unknown as SafeResource<TermsOfServiceDocument>,
        },
      },
    ],
  }).compileComponents();
  const fixture = TestBed.createComponent(TermsAcceptanceComponent);
  fixture.componentRef.setInput('role', 'STUDENT');
  return fixture;
}

/** The inline "Terms and Conditions" link of the acceptance sentence. */
function termsLink(fixture: ComponentFixture<TermsAcceptanceComponent>): HTMLButtonElement | null {
  return elementOf(fixture).querySelector<HTMLButtonElement>('.terms-link button');
}

describe('TermsAcceptanceComponent', () => {
  it('shows a spinner while the current version is loading', async () => {
    const fixture = await createFixture(fakeResource({ isLoading: true }));
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('generic-spinner')).toBeTruthy();
    expect(elementOf(fixture).querySelector('generic-checkbox')).toBeFalsy();
  });

  it('shows an inline error when the current version fails to load', async () => {
    const fixture = await createFixture(fakeResource({ error: new Error('boom') }));
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('generic-callout')).toBeTruthy();
    expect(elementOf(fixture).querySelector('generic-checkbox')).toBeFalsy();
  });

  it('reads the current version again from its error', async () => {
    const resource = fakeResource({ error: new Error('boom') });
    const fixture = await createFixture(resource);
    let resolved: string | null | undefined = 'untouched';
    fixture.componentInstance.versionResolved.subscribe(value => (resolved = value));
    fixture.detectChanges();
    expect(resolved).toBeNull();

    elementOf(fixture).querySelector<HTMLButtonElement>('generic-callout button')?.click();
    expect(resource.reload).toHaveBeenCalledOnce();
  });

  it('keeps the full text out of the page until the terms are opened, and never shows the change summary at registration', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    fixture.detectChanges();
    expect(textOf(fixture)).not.toContain('Resumen de cambios de la v2.');
    expect(textOf(fixture)).not.toContain('Texto completo para estudiantes.');
    expect(elementOf(fixture).querySelector('generic-drawer')).toBeNull();
  });

  it('opens a drawer with the section matching the role from the "Terms and Conditions" link', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    fixture.detectChanges();
    termsLink(fixture)?.click();
    fixture.detectChanges();
    const drawer = elementOf(fixture).querySelector('generic-drawer');
    expect(drawer).toBeTruthy();
    expect(drawer?.textContent).toContain('Texto completo para estudiantes.');
    expect(drawer?.textContent).not.toContain('Texto completo para profesores.');
  });

  it('reads the section of the role it is given', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    fixture.componentRef.setInput('role', 'PROFESSOR');
    fixture.detectChanges();
    termsLink(fixture)?.click();
    fixture.detectChanges();
    const drawer = elementOf(fixture).querySelector('generic-drawer');
    expect(drawer?.textContent).toContain('Texto completo para profesores.');
    expect(drawer?.textContent).not.toContain('Texto completo para estudiantes.');
  });

  it('puts the link inside the acceptance sentence, next to the checkbox', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    fixture.detectChanges();
    const row = elementOf(fixture).querySelector('.accept-row');
    expect(row?.querySelector('generic-checkbox')).toBeTruthy();
    expect(row?.textContent).toContain('termsAcceptance.acceptPrefix');
    expect(row?.textContent).toContain('termsAcceptance.linkLabel');
  });

  it('names the drawer after the current version', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    fixture.detectChanges();
    termsLink(fixture)?.click();
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('generic-drawer')?.textContent).toContain(
      'termsAcceptance.drawerVersion',
    );
  });

  it('closes the drawer from its close button', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    fixture.detectChanges();
    termsLink(fixture)?.click();
    fixture.detectChanges();
    const close = [...elementOf(fixture).querySelectorAll('generic-drawer .actions button')].find(
      button => button.textContent?.includes('termsAcceptance.close'),
    ) as HTMLButtonElement | undefined;
    close?.click();
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('generic-drawer')).toBeNull();
  });

  it('emits the resolved versionCode once the document loads', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    let resolved: string | null | undefined;
    fixture.componentInstance.versionResolved.subscribe(value => (resolved = value));
    fixture.detectChanges();
    expect(resolved).toBe('v2');
  });

  it('emits null while there is no document to accept', async () => {
    const fixture = await createFixture(fakeResource({ isLoading: true }));
    let resolved: string | null | undefined = 'untouched';
    fixture.componentInstance.versionResolved.subscribe(value => (resolved = value));
    fixture.detectChanges();
    expect(resolved).toBeNull();
  });

  it('keeps the last resolved versionCode while a later reload (e.g. a language switch) is in flight', async () => {
    const state: { value?: TermsOfServiceDocument; isLoading?: boolean } = { value: DOC };
    const fixture = await createFixture(fakeResource(state));
    let resolved: string | null | undefined;
    fixture.componentInstance.versionResolved.subscribe(value => (resolved = value));
    fixture.detectChanges();
    expect(resolved).toBe('v2');

    state.value = undefined;
    state.isLoading = true;
    fixture.detectChanges();
    expect(resolved).toBe('v2');
  });

  it('keeps the change summary out of the drawer, at registration too', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    fixture.detectChanges();
    termsLink(fixture)?.click();
    fixture.detectChanges();
    const root = elementOf(fixture);
    expect(root.querySelector('.change-summary')).toBeNull();
    expect(root.querySelector('generic-drawer .change-summary')).toBeNull();
  });

  it('ends the drawer with an Accept button that closes it and ticks the checkbox', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    fixture.detectChanges();
    expect(fixture.componentInstance.checked()).toBe(false);
    termsLink(fixture)?.click();
    fixture.detectChanges();

    const accept = Array.from(
      elementOf(fixture).querySelectorAll<HTMLButtonElement>('generic-drawer .actions button'),
    ).find(button => button.textContent?.includes('termsAcceptance.accept'));
    expect(accept).toBeTruthy();
    accept?.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.checked()).toBe(true);
    expect(elementOf(fixture).querySelector('generic-drawer')).toBeNull();
  });

  it('re-acceptance: the version and what changed as plain text, no checkbox and no box', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    fixture.componentRef.setInput('showCheckbox', false);
    fixture.detectChanges();
    const root = elementOf(fixture);
    expect(root.querySelector('generic-checkbox')).toBeFalsy();
    expect(root.querySelector('.accept-row')).toBeNull();
    const current = root.querySelector('.current-terms');
    expect(root.querySelector('generic-list-item')).toBeNull();
    expect(current?.textContent).toContain('termsAcceptance.currentLabel');
    expect(current?.querySelector('generic-badge')?.textContent).toContain('v2');
    expect(current?.textContent).toContain('Resumen de cambios de la v2.');

    expect(current?.querySelector('button')).toBeNull();
    fixture.componentInstance.open();
    fixture.detectChanges();
    const drawer = root.querySelector('generic-drawer');
    expect(drawer?.textContent).toContain('Texto completo para estudiantes.');
    expect(drawer?.querySelector('.change-summary')).toBeNull();
    expect(drawer?.textContent).not.toContain('termsAcceptance.accept');
  });

  it('shows the validation error under the sentence', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    fixture.componentRef.setInput('error', 'Tenés que aceptar.');
    fixture.detectChanges();
    expect(elementOf(fixture).querySelector('.accept-error')?.textContent).toContain(
      'Tenés que aceptar.',
    );
  });

  it('emits checkboxBlur when focus leaves the checkbox, so the host can mark it touched', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    fixture.detectChanges();
    let blurs = 0;
    fixture.componentInstance.checkboxBlur.subscribe(() => blurs++);
    elementOf(fixture)
      .querySelector('generic-checkbox')
      ?.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    expect(blurs).toBe(1);
  });

  it('toggles the checked model directly, the way register-page wires the checkbox', async () => {
    const fixture = await createFixture(fakeResource({ value: DOC }));
    fixture.detectChanges();
    expect(fixture.componentInstance.checked()).toBe(false);
    fixture.componentInstance.checked.set(true);
    expect(fixture.componentInstance.checked()).toBe(true);
  });
});
