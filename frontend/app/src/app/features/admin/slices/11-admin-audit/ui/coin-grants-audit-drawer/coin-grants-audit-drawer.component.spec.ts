import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import type { CoinGrantEntryDto } from '../../data-access/coin-grants-audit.models';
import { CoinGrantsAuditDrawerComponent } from './coin-grants-audit-drawer.component';

const entry = (overrides: Partial<CoinGrantEntryDto> = {}): CoinGrantEntryDto => ({
  ledgerEntryId: 'e1',
  grantId: 'g1',
  courseId: 'c1',
  studentId: 's1',
  operation: 'CREDIT',
  amount: 50,
  concept: 'CLASS_PARTICIPATION',
  conceptLabel: 'Participación en clase',
  reason: null,
  requestedBy: 'p1',
  requestedByRole: 'PROFESSOR',
  createdDatetime: '2026-11-07T14:00:00Z',
  voided: false,
  voidedDatetime: null,
  voidedBy: null,
  voidEntryId: null,
  ...overrides,
});

/** The drawer through its protected API. */
interface DrawerApi {
  reason(): string;
  context(): { label: string; value: unknown }[];
}

describe('CoinGrantsAuditDrawerComponent', () => {
  let fixture: ComponentFixture<CoinGrantsAuditDrawerComponent>;
  const api = (): DrawerApi => fixture.componentInstance as unknown as DrawerApi;
  const body = (): string => document.body.textContent ?? '';

  async function render(value: CoinGrantEntryDto, canVoid = true): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [CoinGrantsAuditDrawerComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(CoinGrantsAuditDrawerComponent);
    fixture.componentRef.setInput('entry', value);
    fixture.componentRef.setInput(
      'names',
      new Map([
        ['s1', 'Pérez, Ana'],
        ['p1', 'Docente, Luis'],
        ['a1', 'Admin, Eva'],
      ]),
    );
    fixture.componentRef.setInput('courseName', 'Programación IV');
    fixture.componentRef.setInput('canVoid', canVoid);
    await fixture.whenStable();
  }

  afterEach(() => fixture?.destroy());

  it('reads the concept as the reason, and the written text with "Otro motivo"', async () => {
    await render(entry());
    expect(api().reason()).toBe('Participación en clase');
    fixture.componentRef.setInput(
      'entry',
      entry({ concept: 'OTHER', conceptLabel: 'Otro motivo', reason: '  Premio especial ' }),
    );
    expect(api().reason()).toBe('Premio especial');
  });

  it('names who made it, with their role, the student and the course', async () => {
    await render(entry());
    const values = api()
      .context()
      .map(item => item.value);
    expect(values).toContain('Docente, Luis (admin.backoffice.audit.coinGrants.roles.PROFESSOR)');
    expect(values).toContain('Pérez, Ana');
    expect(values).toContain('Programación IV');
    expect(values).toContain('+50');
  });

  const voidButton = (): HTMLButtonElement | null =>
    [...document.body.querySelectorAll('generic-button')]
      .find(
        element => element.textContent?.trim() === 'admin.backoffice.audit.coinGrants.detail.void',
      )
      ?.querySelector('button') ?? null;

  it('offers "Anular" and hands the written reason, trimmed, to the host', async () => {
    await render(entry());
    const asked: { reason: string }[] = [];
    fixture.componentInstance.voidRequested.subscribe(value => asked.push(value));
    const textarea = document.body.querySelector<HTMLTextAreaElement>('generic-textarea textarea')!;
    textarea.value = '  Error de carga ';
    textarea.dispatchEvent(new Event('input'));
    voidButton()?.click();
    expect(asked).toEqual([{ reason: 'Error de carga' }]);
    expect(body()).toContain('admin.backoffice.audit.coinGrants.detail.voidHint');
  });

  it('turns "Anular" off while it is sent, and tells why the last one failed', async () => {
    await render(entry());
    fixture.componentRef.setInput('voiding', true);
    fixture.componentRef.setInput('voidFailure', 'insufficientBalance');
    await fixture.whenStable();
    expect(body()).toContain('admin.backoffice.audit.coinGrants.detail.voiding');
    expect(body()).toContain('admin.backoffice.audit.coinGrants.void.errors.insufficientBalance');
  });

  it('hides "Anular" when the policy does not let void', async () => {
    await render(entry(), false);
    expect(voidButton()).toBeNull();
    expect(body()).not.toContain('admin.backoffice.audit.coinGrants.detail.voidHint');
  });

  it('marks a voided entry and says when and who, without the button', async () => {
    await render(entry({ voided: true, voidedDatetime: '2026-11-08T10:00:00Z', voidedBy: 'a1' }));
    expect(body()).toContain('admin.backoffice.audit.coinGrants.status.voided');
    expect(body()).toContain('admin.backoffice.audit.coinGrants.detail.voidedOn');
    expect(voidButton()).toBeNull();
  });

  it('shows under the date what was written when it was voided', async () => {
    await render(entry({ voided: true, voidedDatetime: '2026-11-08T10:00:00Z', voidedBy: 'a1' }));
    expect(body()).toContain('admin.backoffice.audit.coinGrants.detail.voidReasonTitle');
    fixture.componentRef.setInput('recordedVoidReasonLoading', true);
    await fixture.whenStable();
    expect(body()).toContain('admin.backoffice.audit.coinGrants.detail.voidReasonLoading');

    fixture.componentRef.setInput('recordedVoidReasonLoading', false);
    fixture.componentRef.setInput('recordedVoidReason', 'Se cargó dos veces');
    await fixture.whenStable();
    expect(body()).toContain('Se cargó dos veces');

    fixture.componentRef.setInput('recordedVoidReasonFailed', true);
    await fixture.whenStable();
    expect(body()).toContain('admin.backoffice.audit.coinGrants.detail.voidReasonUnavailable');
  });

  it('shows no void reason for an entry in force', async () => {
    await render(entry());
    expect(body()).not.toContain('admin.backoffice.audit.coinGrants.detail.voidReasonTitle');
  });
});
