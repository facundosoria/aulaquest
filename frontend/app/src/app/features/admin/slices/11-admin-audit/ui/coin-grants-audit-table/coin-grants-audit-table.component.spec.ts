import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideFakeI18n } from '../../../../../../core/i18n/i18n-testing';
import type { CoinGrantEntryDto } from '../../data-access/coin-grants-audit.models';
import { CoinGrantsAuditTableComponent } from './coin-grants-audit-table.component';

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

const NAMES = new Map([
  ['s1', 'Pérez, Ana'],
  ['p1', 'Docente, Luis'],
]);

describe('CoinGrantsAuditTableComponent', () => {
  let fixture: ComponentFixture<CoinGrantsAuditTableComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  async function render(
    entries: CoinGrantEntryDto[],
    view: 'list' | 'cards' = 'list',
  ): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [CoinGrantsAuditTableComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(CoinGrantsAuditTableComponent);
    fixture.componentRef.setInput('entries', entries);
    fixture.componentRef.setInput('names', NAMES);
    fixture.componentRef.setInput('view', view);
    await fixture.whenStable();
  }

  it('shows when, who, the type, the student and the signed amount, never an id', async () => {
    await render([entry(), entry({ ledgerEntryId: 'e2', operation: 'DEBIT', amount: -10 })]);
    const text = host().textContent ?? '';
    expect(text).toContain('Pérez, Ana');
    expect(text).toContain('Docente, Luis');
    expect(text).toContain('+50');
    expect(text).toContain('−10');
    expect(text).toContain('admin.backoffice.audit.coinGrants.operation.credit');
    expect(text).toContain('admin.backoffice.audit.coinGrants.operation.debit');
    expect(text).not.toContain('s1');
    expect(text).not.toContain('p1');
  });

  it('marks a voided entry instead of hiding it', async () => {
    await render([entry({ voided: true })]);
    expect(host().textContent).toContain('admin.backoffice.audit.coinGrants.status.voided');
    expect(host().querySelector('.voided')).not.toBeNull();
  });

  it('names a person it cannot read yet as unnamed, never by id', async () => {
    await render([entry({ studentId: 'unknown' })]);
    expect(host().textContent).toContain('admin.backoffice.audit.coinGrants.people.unnamed');
    expect(host().textContent).not.toContain('unknown');
  });

  it('opens the detail of a card', async () => {
    await render([entry()], 'cards');
    const opened: string[] = [];
    fixture.componentInstance.detailRequested.subscribe(id => opened.push(id));
    host().querySelector<HTMLButtonElement>('.table-actions button')?.click();
    expect(opened).toEqual(['e1']);
  });

  it('opens the detail from the menu of a row', async () => {
    await render([entry()]);
    const opened: string[] = [];
    fixture.componentInstance.detailRequested.subscribe(id => opened.push(id));
    fixture.componentInstance.openDetail('e1');
    expect(opened).toEqual(['e1']);
  });

  it('says so when there is nothing', async () => {
    await render([]);
    expect(host().textContent).toContain('admin.backoffice.audit.coinGrants.table.emptyTitle');
  });
});
