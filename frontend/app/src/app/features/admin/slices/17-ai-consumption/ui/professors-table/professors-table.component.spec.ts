import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { UserConsumption } from '../../data-access/ai-consumption.models';
import {
  COURSE_UUID,
  MOCK_PROFESSOR,
  PROFESSOR_UUID,
} from '../../data-access/ai-consumption-users.fixture';
import { UsersSort } from '../../data-access/users-sort';
import { ProfessorsTableComponent } from './professors-table.component';

const CHEAP_PROFESSOR: UserConsumption = {
  ...MOCK_PROFESSOR,
  userId: 'b2c3d4e5-0000-4000-8000-000000000002',
  consumedUsd: '0.5000',
  calls: 1_250,
  tokens: 12_345,
};

describe('ProfessorsTableComponent', () => {
  let fixture: ComponentFixture<ProfessorsTableComponent>;
  let component: ProfessorsTableComponent;

  /** Builds the table with two professors; the first render is left to the test. */
  async function setUp(
    names: [string, string][] = [],
    courseNames: [string, string][] = [[COURSE_UUID, 'Programación IV']],
  ): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [ProfessorsTableComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ProfessorsTableComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('professors', [MOCK_PROFESSOR, CHEAP_PROFESSOR]);
    fixture.componentRef.setInput('userNames', new Map(names));
    fixture.componentRef.setInput('courseNames', new Map(courseNames));
  }

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const headers = (): string[] =>
    Array.from(host().querySelectorAll('th')).map(th => (th.textContent ?? '').trim());
  const firstColumn = (): string[] =>
    Array.from(host().querySelectorAll('tbody tr td:first-child')).map(td =>
      (td.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );

  it('render_professorsOfAPage_showsCostCallsAndTokensWithoutAllocationColumns', async () => {
    // GIVEN
    await setUp([[PROFESSOR_UUID, 'Luis Gómez']]);

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(headers()).toEqual(['Profesor', 'Curso', 'Costo', 'Llamadas', 'Tokens', 'Detalle']);
    const row = component.rows()[1];
    expect(row['course']).toBe('Programación IV');
    expect(row['costLabel']).toBe('US$ 0,50');
    expect(row['callsLabel']).toBe('1.250');
    expect(row['tokensLabel']).toBe('12.345');
  });

  it('render_namesNotResolved_showsSinNombreTextsAndNeverAnId', async () => {
    // GIVEN: the second professor and every course have no resolved name
    await setUp([[PROFESSOR_UUID, 'Luis Gómez']], []);

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(component.rows()[0]['professor']).toBe('Luis Gómez');
    expect(component.rows()[1]['professor']).toBe('Profesor sin nombre');
    expect(component.rows()[1]['unnamed']).toBe(true);
    expect(component.rows()[0]['course']).toBe('Curso sin nombre');
    const shown = (host().textContent ?? '') + host().innerHTML;
    expect(shown).not.toContain('a1b2c3d4');
    expect(shown).not.toContain('b2c3d4e5');
    expect(host().querySelector('[title]')).toBeNull();
  });

  it('columns_everyDataColumn_hasASortArrowButNotTheAction', async () => {
    // GIVEN: the order the page hands, highest cost first
    await setUp([[PROFESSOR_UUID, 'Luis Gómez']]);

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(firstColumn()[0]).toContain('Luis Gómez');
    expect(firstColumn()[1]).toContain('Profesor sin nombre');
    const sortable = component.columns().map(column => [column.key, !!column.sortable]);
    expect(sortable).toEqual([
      ['professor', true],
      ['course', true],
      ['cost', true],
      ['calls', true],
      ['tokens', true],
      ['detail', false],
    ]);
  });

  it('sortChange_adminClicksTheCostHeader_reportsTheConsumedColumnAscending', async () => {
    // GIVEN
    await setUp([[PROFESSOR_UUID, 'Luis Gómez']]);
    fixture.detectChanges();
    const sorts: UsersSort[] = [];
    component.sortChange.subscribe(sort => sorts.push(sort));
    const cost = Array.from(host().querySelectorAll<HTMLButtonElement>('th button')).find(button =>
      button.textContent?.includes('Costo'),
    )!;

    // WHEN
    cost.click();

    // THEN: the page sorts every professor row with it, the cheapest first
    expect(sorts).toEqual([{ key: 'consumed', direction: 'asc' }]);
  });

  it('onDetailClick_detailButtonOfARow_emitsThatProfessorId', async () => {
    // GIVEN
    await setUp([[PROFESSOR_UUID, 'Luis Gómez']]);
    fixture.detectChanges();
    const requested: string[] = [];
    component.detailRequested.subscribe(id => requested.push(id));
    const button = host().querySelector<HTMLButtonElement>(
      'button[aria-label="Ver detalle de Luis Gómez"]',
    );

    // WHEN
    button!.click();

    // THEN
    expect(requested).toEqual([PROFESSOR_UUID]);
  });

  it('render_anyPage_namesTheTableForAssistiveTechnology', async () => {
    // GIVEN
    await setUp();

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(host().querySelector('caption')?.textContent?.trim()).toBe(
      'Consumo de IA de cada profesor por curso, del mayor costo al menor',
    );
  });
});
