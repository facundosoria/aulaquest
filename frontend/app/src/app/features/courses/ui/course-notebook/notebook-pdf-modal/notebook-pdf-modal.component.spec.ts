import { WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { SummaryPlan } from '../../../data-access/notebook.models';
import { NotebookPdfModalComponent, pdfCost } from './notebook-pdf-modal.component';

/** The protected form signals the spec drives. */
interface ModalForm {
  name: WritableSignal<string>;
  fontSize: WritableSignal<'normal' | 'large'>;
}

const mockPlan: SummaryPlan = {
  title: 'Microservicios con Kafka',
  goal: 'Repasar parcial 1',
  level: 'intermediate',
  sections: [
    {
      id: 'sec-1',
      title: 'Qué es un microservicio',
      focus: 'Definición',
      depth: 'normal',
      examples: true,
      uncovered: false,
    },
    {
      id: 'sec-2',
      title: 'Eventos Kafka',
      focus: 'Tópicos y colas',
      depth: 'deep',
      examples: true,
      uncovered: false,
    },
  ],
  emphasis: ['Kafka'],
  exclude: ['Docker'],
  version: 2,
};

const PDF_INFO = { enabled: true, maxPages: 6, technicalMaxPages: 100, pagesPerInteraction: 2 };

describe('pdfCost', () => {
  it('charges one interaction every two pages, at least one', () => {
    expect(pdfCost(1, 2)).toBe(1);
    expect(pdfCost(3, 2)).toBe(2);
    expect(pdfCost(4, 2)).toBe(2);
    expect(pdfCost(0, 2)).toBe(1);
  });
});

describe('NotebookPdfModalComponent', () => {
  let fixture: ComponentFixture<NotebookPdfModalComponent>;
  let component: NotebookPdfModalComponent;

  const text = (): string => document.body.textContent ?? '';
  const submitButton = (): HTMLButtonElement | null =>
    Array.from(document.querySelectorAll<HTMLElement>('generic-button'))
      .find(b => b.textContent?.includes('Crear PDF'))
      ?.querySelector('button') ?? null;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [NotebookPdfModalComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(NotebookPdfModalComponent);
    component = fixture.componentInstance;
  });

  const form = (): ModalForm => component as unknown as ModalForm;

  function open(inputs: Record<string, unknown> = {}): void {
    fixture.componentRef.setInput('plan', mockPlan);
    fixture.componentRef.setInput('version', 2);
    fixture.componentRef.setInput('selectedSourcesCount', 4);
    fixture.componentRef.setInput('pdf', PDF_INFO);
    fixture.componentRef.setInput('remainingInteractions', 20);
    fixture.componentRef.setInput('totalInteractions', 40);
    fixture.componentRef.setInput('ownFilesUsed', 3);
    fixture.componentRef.setInput('maxFiles', 8);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
  }

  it('starts from the plan title and shows what it costs and the room it takes', () => {
    open();
    expect(text()).toContain('Microservicios con Kafka');
    expect(text()).toContain('Va a usar 2 interacciones (te quedan 20 de 40).');
    expect(text()).toContain('Ocupa 1 de tus 8 archivos (te quedan 4).');
    expect(submitButton()?.disabled).toBe(false);
  });

  it('says why it cannot be created when the files are used up', () => {
    open({ ownFilesUsed: 8 });
    expect(submitButton()?.disabled).toBe(true);
    expect(text()).toContain('Ya usaste tus 8 archivos');
  });

  it('with the own key there is no course limit of pages nor interactions', () => {
    open({ studentKey: true, remainingInteractions: 0 });
    expect(text()).toContain('Con tu key: el consumo corre por tu cuenta.');
    expect(submitButton()?.disabled).toBe(false);
  });

  it('emits the request as the contract takes it', () => {
    open({ labels: [{ id: 'l1', name: 'Parcial', color: null }] });
    let submitted: unknown = null;
    component.submitPdf.subscribe(value => (submitted = value));
    submitButton()?.click();
    expect(submitted).toEqual({
      name: 'Microservicios con Kafka',
      pages: 3,
      pageSize: 'a4',
      fontSize: 'normal',
      cover: true,
      toc: true,
      sourcesList: true,
    });
  });

  it('tells the failure the page passes', () => {
    open({ failure: 'courses.notebook.pdfModal.errors.pages', failureMax: 6 });
    expect(text()).toContain('Se pueden pedir hasta 6 hojas.');
  });

  it('keeps what the student chose when the plan changes while it is open', () => {
    open();
    form().name.set('Mi resumen');
    form().fontSize.set('large');
    fixture.componentRef.setInput('plan', { ...mockPlan, title: 'Otro título' });
    fixture.detectChanges();

    let submitted: { name?: string; fontSize?: string } | null = null;
    component.submitPdf.subscribe(value => (submitted = value));
    submitButton()?.click();
    expect(submitted).toMatchObject({ name: 'Mi resumen', fontSize: 'large' });
  });

  it('starts again from the plan when it is opened again', () => {
    open();
    form().name.set('Mi resumen');
    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    expect(form().name()).toBe('Microservicios con Kafka');
  });
});
