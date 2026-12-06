import { ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AssistantKeyItem } from '../../data-access/assistant-key.models';
import { AssistantKeyProviderComponent } from './assistant-key-provider.component';

function storedKey(overrides: Partial<AssistantKeyItem> = {}): AssistantKeyItem {
  return {
    provider: 'openai',
    maskedKey: 'sk-...7890',
    status: 'ACTIVE',
    priority: 1,
    lastFailureReason: null,
    lastFailureAt: null,
    consentVersion: 'byok-v1',
    createdAt: '2026-11-01T10:00:00Z',
    rotatedAt: null,
    lastUsedAt: null,
    ...overrides,
  };
}

describe('AssistantKeyProviderComponent', () => {
  let fixture: ComponentFixture<AssistantKeyProviderComponent>;
  let host: HTMLElement;

  function create(inputs: Record<string, unknown> = {}): void {
    TestBed.configureTestingModule({
      imports: [AssistantKeyProviderComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AssistantKeyProviderComponent);
    fixture.componentRef.setInput('provider', 'openai');
    fixture.componentRef.setInput('label', 'OpenAI');
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  const button = (): HTMLButtonElement => host.querySelector<HTMLButtonElement>('button')!;

  it('without a key: says Sin conectar, the method and offers Conectar', () => {
    create();

    expect(host.querySelector('h3')?.textContent).toContain('OpenAI');
    expect(host.textContent).toContain('Sin conectar');
    expect(host.textContent).toContain('Key de API');
    expect(button().textContent).toContain('Conectar');
    expect(button().getAttribute('aria-label')).toBe('Conectar OpenAI');
  });

  it('with a key: says Conectado, shows only the mask and offers Administrar', () => {
    create({ storedKey: storedKey() });

    expect(host.textContent).toContain('Conectado');
    expect(host.textContent).toContain('sk-...7890');
    expect(button().textContent).toContain('Administrar');
    expect(button().getAttribute('aria-label')).toBe('Administrar OpenAI');
  });

  it('the ChatGPT method is signing in, not a key', () => {
    create({ provider: 'chatgpt-codex', label: 'ChatGPT (Codex)', method: 'account' });

    expect(host.textContent).toContain('Iniciar sesión');
    expect(host.textContent).not.toContain('Key de API');
  });

  it('says in words when the key is failing or suspended, not only by color', () => {
    create({ storedKey: storedKey({ status: 'FAILING' }) });
    expect(host.textContent).toContain('Con fallas');

    fixture.componentRef.setInput('storedKey', storedKey({ status: 'SUSPENDED' }));
    fixture.detectChanges();
    expect(host.textContent).toContain('Suspendida');
  });

  it('shows primary or backup only when asked to', () => {
    create({ storedKey: storedKey({ priority: 2 }) });
    expect(host.textContent).not.toContain('Respaldo');

    fixture.componentRef.setInput('showPriority', true);
    fixture.detectChanges();
    expect(host.textContent).toContain('Respaldo');
  });

  it('says how many courses use it', () => {
    create({ courseCount: 2 });
    expect(host.textContent).toContain('La usan 2 cursos');

    fixture.componentRef.setInput('courseCount', 1);
    fixture.detectChanges();
    expect(host.textContent).toContain('La usa 1 curso');

    fixture.componentRef.setInput('courseCount', 0);
    fixture.detectChanges();
    expect(host.textContent).toContain('No la usa ningún curso ahora');
  });

  it('the button opens the drawer and is disabled while busy', () => {
    create();
    const opened = vi.fn<() => void>();
    fixture.componentInstance.open.subscribe(() => opened());

    button().click();
    expect(opened).toHaveBeenCalledTimes(1);

    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();
    expect(button().disabled).toBe(true);
  });

  it('draws as a row in the list view', () => {
    create({ layout: 'row' });

    expect(host.querySelector('.provider.row')).not.toBeNull();
  });
});
