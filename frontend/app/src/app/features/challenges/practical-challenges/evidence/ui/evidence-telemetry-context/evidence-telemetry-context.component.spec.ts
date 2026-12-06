import { ComponentFixture, TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { I18nParams } from '../../../../../../core/i18n/i18n.models';
import { FakeI18nPort } from '../../../../../../core/i18n/i18n-testing';
import { RegionalFormatService } from '../../../../../../core/format';
import en from '../../../../../../../assets/i18n/en.json';
import es from '../../../../../../../assets/i18n/es.json';
import {
  EvidenceTelemetry,
  EvidenceTelemetryReference,
} from '../../data-access/evidence-telemetry.models';
import { EvidenceTelemetryContextComponent } from './evidence-telemetry-context.component';

const at = '2026-10-01T10:00:00Z';
const ref: EvidenceTelemetryReference = {
  source: 'EVENTS',
  sourceId: '11111111-1111-4111-8111-111111111111',
  serverTs: at,
  eventType: 'HEARTBEAT',
  stream: 'SERVER',
  origin: 'SERVER',
  storedConfidence: 'ATTESTED',
};
const range = { fromTs: at, toTs: '2026-10-01T11:00:00Z' };

/** Reads the real dictionaries so the compact summary is exercised as shipped. */
class BilingualI18n extends FakeI18nPort {
  override t(key: string, params?: I18nParams): string {
    const value = key
      .split('.')
      .reduce<unknown>(
        (node, part) =>
          typeof node === 'object' && node !== null
            ? (node as Record<string, unknown>)[part]
            : undefined,
        this.lang() === 'en' ? en : es,
      );
    return typeof value === 'string'
      ? value.replace(/{{\s*(\w+)\s*}}/g, (_match, name: string) => String(params?.[name] ?? ''))
      : key;
  }
  override has(key: string): boolean {
    return this.t(key) !== key;
  }
}

const data: EvidenceTelemetry = {
  projectionVersion: '1',
  groupCatalogVersion: '1',
  generatedAt: at,
  snapshotAt: at,
  requestedRange: range,
  appliedRange: range,
  evidencePeriod: range,
  bucketSeconds: 60,
  buckets: [],
  series: [],
  freshness: [
    { source: 'SERVER', latestRecordedAt: at, observedAt: at, mutable: true },
    { source: 'APP', latestRecordedAt: null, observedAt: at, mutable: true },
  ],
  lanes: [
    {
      sessionId: 's1',
      currentLifecycle: 'ACTIVE',
      currentLiveness: 'ONLINE',
      metadataClosedAt: null,
      historyComplete: false,
    },
  ],
  mayReceiveLateEvents: true,
  clockEpisodes: [
    {
      sessionId: 's1',
      firstSampleAt: at,
      lastSampleAt: at,
      visibleFromTs: at,
      visibleToTs: at,
      continuesBefore: true,
      continuesAfter: false,
      affectedBatchCount: 1,
      minSkewMs: -6000,
      maxSkewMs: -6000,
      maxAbsoluteSkewSeconds: 6,
      thresholdMs: 5000,
      joinWindowSeconds: 60,
      firstBatchId: 'b1',
      lastBatchId: 'b1',
      boundaryStatus: 'OBSERVED',
      firstEvent: ref,
      lastEvent: null,
    },
  ],
  markers: [
    {
      markerType: 'SEQ_GAP',
      sessionId: 's1',
      atTs: null,
      toTs: null,
      precision: 'SEQUENCE_ONLY',
      sourceId: null,
      recoveryState: 'UNEXPLAINED',
      reasonCode: 'IO_ERROR',
      before: ref,
      after: null,
      fromSeq: 2,
      toSeq: 3,
      payloadErased: true,
      reportedPendingCount: null,
    },
  ],
  spans: [
    {
      ...range,
      sessionId: 's1',
      axis: 'CAPTURE',
      component: 'IDE',
      state: 'UNKNOWN',
      sourceEventId: null,
      precision: 'UNKNOWN',
      contextBefore: ref,
      contextAfter: null,
    },
  ],
};

describe('EvidenceTelemetryContextComponent', () => {
  let fixture: ComponentFixture<EvidenceTelemetryContextComponent>;
  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [EvidenceTelemetryContextComponent],
      providers: [{ provide: I18nPort, useValue: new BilingualI18n() }],
    });
    fixture = TestBed.createComponent(EvidenceTelemetryContextComponent);
    fixture.componentRef.setInput('data', data);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture.destroy();
    TestBed.resetTestingModule();
  });

  it('renders the compact record summary without leaking translation keys', () => {
    const text = root().textContent ?? '';
    for (const expected of [
      'Sesiones registradas',
      'Observado por el servidor',
      'Hay períodos sin información suficiente.',
      '1 diferencias de reloj registradas',
      'Los períodos sin información no prueban inactividad',
      'Última actualización',
      'Todavía pueden llegar registros',
    ]) {
      expect(text).toContain(expected);
    }
    expect(text).not.toContain('evidencePanel.');
  });

  it('derives sessions, recorded sources and incomplete context without inventing data', () => {
    const component = fixture.componentInstance;
    expect(component.sessionCount()).toBe(1);
    expect(component.recordedSources().map(source => source.source)).toEqual(['SERVER']);
    expect(component.emptySourceCount()).toBe(1);
    expect(component.sourceNames()).toBe(component.value('source', 'SERVER'));
    expect(component.contexts().length).toBe(1);
    expect(component.unknownSpans().length).toBe(1);
    expect(component.hasIncompleteHistory()).toBe(true);
  });

  it('reports no sources and no gaps when the projection has none', () => {
    fixture.componentRef.setInput('data', {
      ...data,
      freshness: [{ source: 'APP', latestRecordedAt: null, observedAt: at, mutable: true }],
      markers: [],
      spans: [],
      clockEpisodes: [],
      lanes: [],
    });
    fixture.detectChanges();
    const text = root().textContent ?? '';
    expect(text).toContain('Sin registros con fecha disponible');
    expect(text).toContain('Sin interrupciones registradas');
    expect(text).toContain('Sin diferencias registradas');
    expect(fixture.componentInstance.hasIncompleteHistory()).toBe(false);
    expect(fixture.componentInstance.sessionCount()).toBe(0);
  });

  it('localizes structured metadata and survives unknown codes and timestamps', () => {
    const component = fixture.componentInstance;
    const regionalFormat = TestBed.inject(RegionalFormatService);
    expect(component.time(null)).toBe('Tiempo no establecido');
    expect(component.time('malformed')).toBe('Tiempo no establecido');
    expect(component.time(at)).toBe(regionalFormat.dateTime(at));
    expect(component.precision('OBSERVED')).toBe('Transición observada');
    expect(component.precision('SEQUENCE_ONLY')).toContain('Solo secuencia');
    expect(component.precision('not-a-code')).toBe('Precisión no establecida');
    expect(component.markerName('HEARTBEAT_GAP')).toBe('Faltan señales periódicas');
    expect(component.markerName('SEQ_GAP')).toBe('Hueco de secuencia');
    expect(component.markerName('CAPTURE_RESUMED')).not.toContain('CAPTURE_RESUMED');
    expect(component.axis('LIVENESS')).toBe('Conexión');
    expect(component.axis('future')).toBe('Dimensión desconocida');
    expect(component.state('OFFLINE')).toBe('Sin conexión');
    expect(component.state('future')).toBe('Desconocido');
    expect(component.sessionName('s1')).toBe('Sesión 1');
    expect(component.sessionName('absent')).toBe('absent');
    expect(component.value('component', 'IDE')).toBe('Editor');
    expect(component.value('component', 'not-a-code')).toBe('Componente no clasificado');
    expect(component.referenceLabel(null)).toBe('');
    expect(component.referenceLabel(ref)).not.toContain('evidencePanel.');
    expect(component.number(1234)).toBe(regionalFormat.number(1234));
  });

  it('emits only validated EVENTS references and bounds client-reported pending counts', () => {
    const component = fixture.componentInstance;
    const emit = vi.spyOn(component.referenceSelected, 'emit');
    expect(component.canNavigate(ref)).toBe(true);
    for (const invalid of [null, { ...ref, source: 'BATCHES' }, { ...ref, sourceId: '../x' }]) {
      expect(component.canNavigate(invalid)).toBe(false);
      component.openReference(invalid);
    }
    expect(emit).not.toHaveBeenCalled();
    component.openReference(ref);
    expect(emit).toHaveBeenCalledWith(ref.sourceId);
    for (const value of [0, 999999999]) expect(component.validPendingCount(value)).toBe(true);
    for (const value of [null, -1, 1.5, 1000000000, Number.NaN])
      expect(component.validPendingCount(value)).toBe(false);
  });

  it('updates English labels without inventing missing context', () => {
    TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();
    const text = root().textContent ?? '';
    expect(text).toContain('Recorded sessions');
    expect(text).toContain('Some periods have insufficient information.');
    expect(text).toContain('Records may still arrive');
    expect(text).not.toContain('Todavía pueden llegar registros');
    expect(text).not.toContain('evidencePanel.');
  });
});
