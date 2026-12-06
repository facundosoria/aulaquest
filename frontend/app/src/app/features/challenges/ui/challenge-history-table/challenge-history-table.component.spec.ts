import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  ChallengeHistoryRow,
  ChallengeHistoryTableComponent,
} from './challenge-history-table.component';

describe('ChallengeHistoryTableComponent', () => {
  let fixture: ComponentFixture<ChallengeHistoryTableComponent>;
  const versions: ChallengeHistoryRow[] = [
    {
      id: 'latest',
      version: 'v1.2',
      date: '30/09/2026',
      author: 'Ana Torres',
      summary: 'Se agregaron casos de prueba.',
      current: true,
    },
    {
      id: 'initial',
      version: 'v1.0',
      date: '01/09/2026',
      author: 'Luis Gómez',
      summary: 'Creación inicial.',
      current: false,
    },
  ];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChallengeHistoryTableComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ChallengeHistoryTableComponent);
    fixture.componentRef.setInput('versions', versions);
    fixture.detectChanges();
  });

  it('renders every column and distinguishes the current version with text', () => {
    const element = fixture.nativeElement as HTMLElement;
    expect(Array.from(element.querySelectorAll('th'), cell => cell.textContent?.trim())).toEqual([
      'Versión',
      'Fecha',
      'Responsable',
      'Cambio',
      'Acción',
    ]);
    const rows = element.querySelectorAll('tbody tr');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('Actual');
    expect(rows[0].textContent).toContain('Ana Torres');
    expect(rows[0].textContent).toContain('30/09/2026');
    expect(rows[1].textContent).not.toContain('Actual');
  });

  it('emits the selected version from an accessible native button', () => {
    let selected: string | undefined;
    fixture.componentInstance.detail.subscribe(id => {
      selected = id;
    });
    const element = fixture.nativeElement as HTMLElement;
    element.querySelector<HTMLButtonElement>('button[aria-label="Ver detalle de v1.0"]')?.click();
    expect(selected).toBe('initial');
  });

  it('updates the current badge when another challenge supplies different versions', () => {
    fixture.componentRef.setInput('versions', [{ ...versions[1], current: true }]);
    fixture.detectChanges();
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelectorAll('tbody tr').length).toBe(1);
    expect(element.textContent).toContain('v1.0');
    expect(element.textContent).toContain('Actual');
    expect(element.textContent).not.toContain('v1.2');
  });
});
