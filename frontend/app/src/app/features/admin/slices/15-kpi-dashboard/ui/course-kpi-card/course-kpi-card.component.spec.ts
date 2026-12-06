import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { CsatKpi } from '../../data-access/csat-kpi.models';
import { KpiExportRequest } from '../../data-access/kpi-dashboard.service';
import { KpiExportMenuComponent } from '../kpi-export-menu/kpi-export-menu.component';
import { CourseKpiCardComponent } from './course-kpi-card.component';

const COURSE_ID = 'CURS-2W2';

const VISIBLE_KPI: CsatKpi = {
  courseId: COURSE_ID,
  distribution: { '1': 1, '2': 2, '3': 3, '4': 4, '5': 5 },
  responses: 120,
  abstentions: 15,
  satisfiedPct: 81.2,
  detractorPct: 6.4,
  insufficientSample: false,
  availableAfterCourseClose: false,
};

const HIDDEN_KPI: CsatKpi = {
  ...VISIBLE_KPI,
  distribution: {},
  responses: 3,
  abstentions: null,
  satisfiedPct: null,
  detractorPct: null,
  insufficientSample: true,
};

describe('CourseKpiCardComponent', () => {
  let fixture: ComponentFixture<CourseKpiCardComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CourseKpiCardComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(CourseKpiCardComponent);
    fixture.componentRef.setInput('kpi', VISIBLE_KPI);
    fixture.componentRef.setInput('courseName', 'Programación I');
    fixture.detectChanges();
  });

  it('is built on a single GenericCard', () => {
    expect(host().querySelectorAll('generic-card').length).toBe(1);
    expect(host().querySelector('generic-card .kpi-list')).not.toBeNull();
  });

  it('titles the card with the course name and never with its id', () => {
    expect(title()).toBe('Programación I');
    expect(host().textContent).not.toContain(COURSE_ID);
  });

  it('keeps the id off the screen while the course name is not known yet', () => {
    fixture.componentRef.setInput('courseName', '');
    fixture.detectChanges();

    expect(title()).toBe('Curso sin nombre');
    expect(host().textContent).not.toContain(COURSE_ID);
  });

  it('lists the four KPIs as label, value and hint text', () => {
    expect(
      items().map(item => [text(item, 'dt'), text(item, '.kpi-value'), text(item, '.kpi-hint')]),
    ).toEqual([
      ['Satisfacción (4-5)', '81.2 %', 'Sobre respuestas emitidas'],
      ['Detractores (1-2)', '6.4 %', 'Sobre respuestas emitidas'],
      ['Respuestas', '120', 'Sin abstención'],
      ['Abstenciones', '15', 'Se informan aparte'],
    ]);
    expect(host().querySelector('.kpi-notice')).toBeNull();
  });

  it('gives every KPI the same structure', () => {
    expect(items().length).toBe(4);
    for (const item of items()) {
      expect(item.querySelectorAll('dt').length).toBe(1);
      expect(item.querySelectorAll('dd.kpi-value').length).toBe(1);
      expect(item.querySelectorAll('dd.kpi-hint').length).toBe(1);
    }
  });

  it('shows a dash for every value the backend hides', () => {
    fixture.componentRef.setInput('kpi', HIDDEN_KPI);
    fixture.detectChanges();

    expect(items().map(item => text(item, '.kpi-value'))).toEqual(['–', '–', '3', '–']);
  });

  it('states in text that the sample is insufficient', () => {
    fixture.componentRef.setInput('kpi', HIDDEN_KPI);
    fixture.detectChanges();

    expect(text(host(), '.kpi-notice')).toContain('Muestra insuficiente');
  });

  it('states in text that the values wait for the course to close', () => {
    fixture.componentRef.setInput('kpi', {
      ...HIDDEN_KPI,
      insufficientSample: false,
      availableAfterCourseClose: true,
    });
    fixture.detectChanges();

    expect(text(host(), '.kpi-notice')).toContain('Disponible al cierre del curso');
  });

  describe('notice from the status of the KPI', () => {
    it('states the insufficient sample from the status alone, without the flag', () => {
      fixture.componentRef.setInput('kpi', {
        ...HIDDEN_KPI,
        insufficientSample: false,
        status: 'INSUFFICIENT_SAMPLE',
      });
      fixture.detectChanges();

      expect(text(host(), '.kpi-notice')).toContain('Muestra insuficiente');
    });

    it('states the wait for the close from the status alone, without the flag', () => {
      fixture.componentRef.setInput('kpi', {
        ...HIDDEN_KPI,
        insufficientSample: false,
        status: 'AVAILABLE_AFTER_COURSE_CLOSE',
      });
      fixture.detectChanges();

      expect(text(host(), '.kpi-notice')).toContain('Disponible al cierre del curso');
    });

    it('follows the status when a flag says otherwise', () => {
      fixture.componentRef.setInput('kpi', {
        ...HIDDEN_KPI,
        status: 'AVAILABLE_AFTER_COURSE_CLOSE',
      });
      fixture.detectChanges();

      expect(host().querySelectorAll('.kpi-notice').length).toBe(1);
      expect(text(host(), '.kpi-notice')).toContain('Disponible al cierre del curso');
      expect(host().textContent).not.toContain('Muestra insuficiente');
    });

    it('shows dashes and hides the notice when the KPI has no data (NO_DATA status)', () => {
      fixture.componentRef.setInput('kpi', {
        ...HIDDEN_KPI,
        status: 'NO_DATA',
        responses: 0,
        insufficientSample: false,
      });
      fixture.detectChanges();

      expect(items().map(item => text(item, '.kpi-value'))).toEqual(['–', '–', '0', '–']);
      expect(host().querySelector('.kpi-notice')).toBeNull();
    });

    it('lists NPS and participation when present in the KPI', () => {
      fixture.componentRef.setInput('kpi', {
        ...VISIBLE_KPI,
        nps: {
          score: 32.3,
          promotersPct: 48.4,
          passivesPct: 32.3,
          detractorsPct: 19.4,
          responses: 31,
          distribution: { '1': 0, '10': 7 },
        },
        participation: {
          eligible: 40,
          submissions: 31,
          ratePct: 77.5,
        },
      });
      fixture.detectChanges();

      expect(items().length).toBe(6);
      expect(
        items().map(item => [text(item, 'dt'), text(item, '.kpi-value'), text(item, '.kpi-hint')]),
      ).toEqual([
        ['Satisfacción (4-5)', '81.2 %', 'Sobre respuestas emitidas'],
        ['Detractores (1-2)', '6.4 %', 'Sobre respuestas emitidas'],
        ['Respuestas', '120', 'Sin abstención'],
        ['Abstenciones', '15', 'Se informan aparte'],
        ['Net Promoter Score (NPS)', '32.3', 'Escala de -100 a 100'],
        ['Participación', '77.5 %', 'Envíos sobre alumnos habilitados'],
      ]);
    });
  });

  describe('KPI download (HU22)', () => {
    const menu = (): HTMLElement | null => host().querySelector<HTMLElement>('app-kpi-export-menu');

    it('offers the download menu of its course', () => {
      expect(menu()).not.toBeNull();
      expect(menu()?.textContent).toContain('Descargar');
      expect(host().querySelector('app-course-csv-button')).toBeNull();
    });

    it('asks for its own course in the format picked, without any period', () => {
      // GIVEN
      const requests: KpiExportRequest[] = [];
      fixture.componentInstance.download.subscribe(request => requests.push(request));

      // WHEN the menu of the card asks for the PDF
      fixture.debugElement
        .query(debug => debug.name === 'app-kpi-export-menu')
        .injector.get(KpiExportMenuComponent)
        .pick({ id: 'PDF', label: 'PDF' });

      // THEN the request names this course and that format only
      expect(requests).toEqual([{ courseId: COURSE_ID, format: 'PDF' }]);
    });

    it('blocks the menu while another download runs', () => {
      const requests: KpiExportRequest[] = [];
      fixture.componentInstance.download.subscribe(request => requests.push(request));
      fixture.componentRef.setInput('disabled', true);
      fixture.detectChanges();

      fixture.debugElement
        .query(debug => debug.name === 'app-kpi-export-menu')
        .injector.get(KpiExportMenuComponent)
        .pick({ id: 'CSV', label: 'CSV' });

      expect(requests).toEqual([]);
    });

    it('says in text that the download is in progress', () => {
      fixture.componentRef.setInput('downloading', true);
      fixture.detectChanges();

      expect(menu()?.textContent).toContain('Descargando…');
    });
  });

  describe('in English', () => {
    beforeEach(async () => {
      TestBed.resetTestingModule();
      await TestBed.configureTestingModule({
        imports: [CourseKpiCardComponent],
        providers: [provideEnglishI18n()],
      }).compileComponents();

      fixture = TestBed.createComponent(CourseKpiCardComponent);
      fixture.componentRef.setInput('kpi', HIDDEN_KPI);
      fixture.detectChanges();
    });

    it('translates the title fallback, the KPIs, the notice and the download menu', () => {
      expect(title()).toBe('Unnamed course');
      expect(items().map(item => [text(item, 'dt'), text(item, '.kpi-hint')])).toEqual([
        ['Satisfaction (4-5)', 'Of the answers given'],
        ['Detractors (1-2)', 'Of the answers given'],
        ['Responses', 'Without abstentions'],
        ['Abstentions', 'Reported separately'],
      ]);
      expect(text(host(), '.kpi-notice')).toBe('Insufficient sample: percentages are not shown.');
      expect(host().querySelector('app-kpi-export-menu')?.textContent).toContain('Download');
    });

    it('translates the notice of a course whose values wait for the close', () => {
      fixture.componentRef.setInput('kpi', {
        ...HIDDEN_KPI,
        insufficientSample: false,
        availableAfterCourseClose: true,
      });
      fixture.detectChanges();

      expect(text(host(), '.kpi-notice')).toBe(
        'Available when the course closes: percentages are enabled once the course closes.',
      );
    });

    it('translates NPS and participation when present in the KPI', () => {
      fixture.componentRef.setInput('kpi', {
        ...VISIBLE_KPI,
        nps: {
          score: 32.3,
          promotersPct: 48.4,
          passivesPct: 32.3,
          detractorsPct: 19.4,
          responses: 31,
          distribution: { '1': 0, '10': 7 },
        },
        participation: {
          eligible: 40,
          submissions: 31,
          ratePct: 77.5,
        },
      });
      fixture.detectChanges();

      expect(
        items()
          .slice(4)
          .map(item => [text(item, 'dt'), text(item, '.kpi-hint')]),
      ).toEqual([
        ['Net Promoter Score (NPS)', 'Scale from -100 to 100'],
        ['Participation', 'Submissions over eligible students'],
      ]);
    });
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function items(): HTMLElement[] {
    return Array.from(host().querySelectorAll<HTMLElement>('.kpi-item'));
  }

  function title(): string {
    return text(host(), 'generic-title');
  }

  function text(root: HTMLElement, selector: string): string {
    return root.querySelector(selector)?.textContent?.trim() ?? '';
  }
});
