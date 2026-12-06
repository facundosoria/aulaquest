import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AttentionGroup } from '../../data-access/organization-attention';
import { PlatformOrganization } from '../../data-access/platform-organizations.models';
import { OrganizationAttentionListComponent } from './organization-attention-list.component';

function organization(slug: string): PlatformOrganization {
  return {
    id: `id-${slug}`,
    slug,
    name: `Org ${slug}`,
    status: 'ACTIVE',
    createdAt: '2026-10-28T22:42:00Z',
    updatedAt: '2026-11-05T20:05:00Z',
    initialAdminInvitationId: null,
    initialAdminInvitation: null,
  };
}

const GROUPS: readonly AttentionGroup[] = [
  { kind: 'incompleteBranding', organizations: [organization('a'), organization('b')] },
];

describe('OrganizationAttentionListComponent', () => {
  let fixture: ComponentFixture<OrganizationAttentionListComponent>;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [OrganizationAttentionListComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(OrganizationAttentionListComponent);
    fixture.componentRef.setInput('groups', GROUPS);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;
  });

  const toggle = (): HTMLButtonElement =>
    host.querySelector<HTMLButtonElement>('generic-disclosure button[aria-expanded]')!;

  it('is a collapsed disclosure named "Para revisar" with the total as its counter', () => {
    expect(host.querySelector('generic-disclosure')).not.toBeNull();
    expect(host.textContent).toContain('Para revisar');
    expect(host.querySelector('.tpi-count')?.textContent?.trim()).toBe('2');
    expect(toggle().getAttribute('aria-expanded')).toBe('false');
  });

  it('puts the warning sign on the disclosure title and not on each group', () => {
    const disclosure = host.querySelector('generic-disclosure')!;

    expect(disclosure.querySelectorAll('generic-status-icon').length).toBe(1);
  });

  it('lists the organizations missing branding once it is opened', () => {
    toggle().click();
    fixture.detectChanges();

    const names = Array.from(host.querySelectorAll('.row .name')).map(item =>
      item.textContent?.trim(),
    );
    expect(names).toEqual(['Org a', 'Org b']);
  });

  it('keeps the hint of each group but no heading with its name', () => {
    toggle().click();
    fixture.detectChanges();

    expect(host.querySelectorAll('.group .hint').length).toBe(1);
    expect(host.querySelector('.group h3')).toBeNull();
    // The group still has an accessible name for screen readers.
    const labels = Array.from(host.querySelectorAll('.group')).map(group =>
      group.getAttribute('aria-label'),
    );
    expect(labels.every(label => !!label)).toBe(true);
  });
});
