import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AssistantKeyItem } from '../../data-access/assistant-key.models';
import {
  ConnectionKeyRow,
  aiKeysState,
  ConnectionsAiKeysCardComponent,
  keyBadge,
} from './connections-ai-keys-card.component';

const STORED: AssistantKeyItem = {
  provider: 'openai',
  maskedKey: 'sk-···4f2a',
  status: 'ACTIVE',
  priority: 1,
  lastFailureReason: null,
  lastFailureAt: null,
  consentVersion: 'v1',
  createdAt: '2026-10-03T12:00:00Z',
  rotatedAt: null,
  lastUsedAt: '2026-11-01T12:00:00Z',
};

describe('ConnectionsAiKeysCardComponent', () => {
  let fixture: ComponentFixture<ConnectionsAiKeysCardComponent>;
  let host: HTMLElement;

  function create(inputs: {
    keys?: readonly ConnectionKeyRow[];
    description?: string;
    actionLabel?: string;
    state?: 'ready' | 'loading' | 'error';
  }): void {
    TestBed.configureTestingModule({
      imports: [ConnectionsAiKeysCardComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ConnectionsAiKeysCardComponent);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  afterEach(() => fixture?.destroy());

  it('lists each key with its mask, the day it was added and a badge for its health', () => {
    create({
      keys: [
        {
          provider: 'openai',
          label: 'OpenAI',
          mask: 'sk-···4f2a',
          addedOn: '2026-10-03T12:00:00Z',
          badge: keyBadge(STORED),
        },
      ],
      actionLabel: 'Administrar claves',
    });
    const text = host.textContent ?? '';
    expect(text).toContain('Claves de IA');
    expect(text).toContain('OpenAI');
    expect(text).toContain('sk-···4f2a · agregada el');
    expect(text).toContain('Activa');
  });

  it('shows the explanation instead of a list when there are no keys', () => {
    create({
      keys: [],
      description: 'Todavía no guardaste ninguna key.',
      actionLabel: 'Agregar clave',
    });
    expect(host.querySelector('ul')).toBeNull();
    expect(host.textContent).toContain('Todavía no guardaste ninguna key.');
  });

  it('asks the page to open the management screen from the button', () => {
    create({ keys: [], description: '-', actionLabel: 'Agregar clave' });
    let opened = 0;
    fixture.componentInstance.manage.subscribe(() => opened++);
    const button = Array.from(host.querySelectorAll('button')).find(item =>
      item.textContent?.includes('Agregar clave'),
    );
    button?.click();
    expect(opened).toBe(1);
  });

  it('does not say there are no keys while they load, and offers no action yet', () => {
    create({
      keys: [],
      description: 'Todavía no guardaste ninguna key.',
      actionLabel: 'Agregar clave',
      state: 'loading',
    });
    expect(host.textContent).not.toContain('Todavía no guardaste ninguna key.');
    expect(host.textContent).not.toContain('Agregar clave');
    expect(host.querySelector('generic-spinner')).not.toBeNull();
  });

  it('shows the failure with a retry instead of an empty list when the keys fail to load', () => {
    create({
      keys: [],
      description: 'Todavía no guardaste ninguna key.',
      actionLabel: 'Agregar clave',
      state: 'error',
    });
    let retried = 0;
    fixture.componentInstance.retry.subscribe(() => retried++);
    expect(host.textContent).not.toContain('Todavía no guardaste ninguna key.');
    expect(host.textContent).not.toContain('Agregar clave');
    expect(host.querySelector('[role="alert"], generic-callout')).not.toBeNull();
    const button = Array.from(host.querySelectorAll('button')).find(item =>
      item.textContent?.includes('Reintentar'),
    );
    button?.click();
    expect(retried).toBe(1);
  });

  it('only a finished load counts as ready', () => {
    expect(aiKeysState('ready')).toBe('ready');
    expect(aiKeysState('loading')).toBe('loading');
    expect(aiKeysState('error')).toBe('error');
  });

  it('marks a working key that was never used as unused and a failing one as such', () => {
    expect(keyBadge({ ...STORED, lastUsedAt: null })).toEqual({
      tone: 'neutral',
      key: 'profile.connections.unused',
    });
    expect(keyBadge(STORED).tone).toBe('success');
    expect(keyBadge({ ...STORED, status: 'FAILING' }).tone).toBe('gold');
    expect(keyBadge({ ...STORED, status: 'SUSPENDED' }).tone).toBe('danger');
  });
});
