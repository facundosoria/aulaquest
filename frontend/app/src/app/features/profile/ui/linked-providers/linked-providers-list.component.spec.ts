import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GitLinkProvider } from '../../../onboarding/data-access/git-link.service';
import { LinkedProvidersListComponent } from './linked-providers-list.component';

describe('LinkedProvidersListComponent', () => {
  let fixture: ComponentFixture<LinkedProvidersListComponent>;
  let host: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [LinkedProvidersListComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(LinkedProvidersListComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  function row(label: string): HTMLElement {
    const item = Array.from(host.querySelectorAll('li')).find(li =>
      li.textContent?.includes(label),
    );
    if (!item) throw new Error(`missing row ${label}`);
    return item;
  }

  function render(inputs: Record<string, unknown>): void {
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  }

  it('shows a spinner while the links are being read', () => {
    render({ links: null });

    expect(host.querySelector('generic-spinner')).not.toBeNull();
    expect(host.querySelector('.provider-list')).toBeNull();
  });

  it('says the list could not be read and asks for a retry, without any row', () => {
    let retries = 0;
    fixture.componentInstance.retry.subscribe(() => retries++);
    render({ links: [], loadFailed: true });

    expect(host.textContent).toContain('No pudimos consultar tus proveedores vinculados');
    expect(host.querySelector('.provider-list')).toBeNull();

    host.querySelector<HTMLElement>('generic-callout button')?.click();
    expect(retries).toBe(1);
  });

  it('asks to link a free provider and to unlink a linked one, without doing either itself', () => {
    const linkRequests: GitLinkProvider[] = [];
    const unlinkRequests: GitLinkProvider[] = [];
    fixture.componentInstance.linkRequested.subscribe(provider => linkRequests.push(provider));
    fixture.componentInstance.unlinkRequested.subscribe(provider => unlinkRequests.push(provider));
    render({ links: [{ provider: 'GITLAB', username: 'ada-gl', linkedAt: '2026-01-01' }] });

    row('GitHub').querySelector('button')?.click();
    row('GitLab').querySelector('button')?.click();

    expect(row('GitLab').textContent).toContain('ada-gl');
    expect(linkRequests).toEqual(['GITHUB']);
    expect(unlinkRequests).toEqual(['GITLAB']);
  });

  it('disables every button while a provider is busy', () => {
    render({ links: [], busyProvider: 'GITHUB' });

    const buttons = Array.from(host.querySelectorAll<HTMLButtonElement>('li button'));
    expect(buttons).toHaveLength(3);
    expect(buttons.every(button => button.disabled)).toBe(true);
  });

  it('draws its own card with a title only when framed', () => {
    render({ links: [] });
    expect(host.querySelector('generic-card h2')?.textContent).toContain('Proveedores');

    render({ framed: false });
    expect(host.querySelector('generic-card')).toBeNull();
    expect(host.querySelector('.provider-list')).not.toBeNull();
  });
});
