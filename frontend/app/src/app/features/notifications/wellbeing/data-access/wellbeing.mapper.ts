import type {
  Wellbeing,
  WellbeingAttendance,
  WellbeingComponent,
  WellbeingComponentDetail,
  WellbeingComparison,
  WellbeingDto,
  WellbeingEvolution,
  WellbeingFeedback,
  WellbeingFeedbackAction,
  WellbeingPillarBalance,
  WellbeingQuality,
  WellbeingState,
  WellbeingWeeklySummary,
} from './wellbeing.models';

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function asRecord(value: unknown): Record<string, unknown> {
  return isRecord(value) ? value : {};
}

function asArray(value: unknown): readonly unknown[] {
  return Array.isArray(value) ? (value as unknown[]) : [];
}

function numberOrNull(value: unknown): number | null {
  if (typeof value === 'number' && Number.isFinite(value)) {
    return value;
  }
  if (typeof value === 'string' && value.trim() !== '') {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : null;
  }
  return null;
}

function integerOrNull(value: unknown): number | null {
  const parsed = numberOrNull(value);
  return parsed === null ? null : Math.trunc(parsed);
}

function stringOrNull(value: unknown): string | null {
  return typeof value === 'string' && value.trim() !== '' ? value.trim() : null;
}

function stateOf(value: unknown): WellbeingState | null {
  const normalized = stringOrNull(value)?.toLowerCase();
  return normalized === 'triste' || normalized === 'neutro' || normalized === 'feliz'
    ? normalized
    : null;
}

function qualityOf(value: unknown): WellbeingQuality | null {
  const normalized = stringOrNull(value)?.toLowerCase();
  return normalized === 'baja' || normalized === 'media' || normalized === 'alta'
    ? normalized
    : null;
}

function toDetail(value: unknown): WellbeingComponentDetail {
  const detail = asRecord(value);
  return {
    passed: integerOrNull(detail['superados']),
    available: integerOrNull(detail['disponibles']),
    optionalAvailable: integerOrNull(detail['opcionalesDisponibles']),
    percentile: integerOrNull(detail['percentil']),
    recentXp: integerOrNull(detail['xpReciente']),
    courseMedian: integerOrNull(detail['medianaCurso']),
    totalXp: integerOrNull(detail['xpTotal']),
    lives: integerOrNull(detail['vidas']),
    maxLives: integerOrNull(detail['vidasMaximas']),
    activeWeeks: integerOrNull(detail['semanasActivas']),
    windowWeeks: integerOrNull(detail['semanasVentana']),
    currentStreak: integerOrNull(detail['rachaSemanas']),
    evaluations: integerOrNull(detail['evaluaciones']),
    quality: qualityOf(detail['calidad']),
    livesNote: numberOrNull(detail['notaVidas']),
    constancyNote: numberOrNull(detail['notaConstancia']),
  };
}

function toComponent(value: unknown): WellbeingComponent | null {
  const component = asRecord(value);
  const key = stringOrNull(component['clave']);
  if (!key) {
    return null;
  }
  return {
    key,
    weight: numberOrNull(component['peso']) ?? 0,
    note: numberOrNull(component['nota']),
    contribution: numberOrNull(component['aporte']),
    excluded: component['excluido'] === true,
    detail: toDetail(component['detalle']),
  };
}

function toAction(value: unknown): WellbeingFeedbackAction | null {
  const action = asRecord(value);
  const type = stringOrNull(action['tipo']);
  const label = stringOrNull(action['etiqueta']);
  return type && label ? { type, label } : null;
}

function toComparison(value: unknown): WellbeingComparison | null {
  const comparison = asRecord(value);
  const rawValue = numberOrNull(comparison['valor']);
  if (rawValue === null) {
    return null;
  }
  return {
    value: rawValue,
    unit: stringOrNull(comparison['unidad']),
    reference: stringOrNull(comparison['referencia']),
  };
}

function toFeedback(value: unknown): WellbeingFeedback | null {
  const item = asRecord(value);
  const text = stringOrNull(item['texto']);
  if (!text) {
    return null;
  }
  return {
    metric: stringOrNull(item['metrica']) ?? '',
    title: stringOrNull(item['titulo']),
    text,
    action: toAction(item['accion']),
    comparison: toComparison(item['comparacion']),
  };
}

function toAttendance(value: unknown): WellbeingAttendance | null {
  const attendance = asRecord(value);
  const present = integerOrNull(attendance['presentes']);
  const total = integerOrNull(attendance['total']);
  const percentage = numberOrNull(attendance['porcentaje']);
  if (present === null || total === null || percentage === null) {
    return null;
  }
  return { present, total, percentage };
}

function toWeeklySummary(value: unknown): WellbeingWeeklySummary | null {
  if (!isRecord(value)) {
    return null;
  }
  return {
    xpEarned: integerOrNull(value['xpGanado']),
    activities: integerOrNull(value['actividades']),
    attendance: toAttendance(value['asistencia']),
    scoreVariation: integerOrNull(value['variacionPuntaje']),
  };
}

function toEvolution(value: unknown): WellbeingEvolution | null {
  if (!isRecord(value)) {
    return null;
  }
  const days = asArray(value['dias'])
    .map(point => {
      const item = asRecord(point);
      const date = stringOrNull(item['fecha']);
      const score = integerOrNull(item['puntaje']);
      if (!date || score === null) {
        return null;
      }
      return { date, score, state: stateOf(item['estado']) };
    })
    .filter((point): point is NonNullable<typeof point> => point !== null);
  if (days.length === 0) {
    return null;
  }
  return {
    days,
    variation: integerOrNull(value['variacion']),
    variationPercentage: numberOrNull(value['variacionPorcentual']),
  };
}

function toPillarBalance(value: unknown): WellbeingPillarBalance | null {
  if (!isRecord(value)) {
    return null;
  }
  const average = numberOrNull(value['promedio']);
  if (average === null) {
    return null;
  }
  return {
    average,
    objective: integerOrNull(value['objetivo']),
    aboveObjective: integerOrNull(value['sobreObjetivo']),
    total: integerOrNull(value['total']),
  };
}

/**
 * Maps the raw wire payload into the domain model. The endpoint is allowed to omit the
 * extended blocks until the backend contract lands, so every block is nullable.
 */
export function toWellbeing(value: unknown): Wellbeing {
  const dto = asRecord(value) as WellbeingDto;
  const components = asArray(dto.componentes)
    .map(toComponent)
    .filter((component): component is WellbeingComponent => component !== null);
  const strengths = asArray(dto.loQueEstaBien)
    .map(toFeedback)
    .filter((item): item is WellbeingFeedback => item !== null);
  const improvements = asArray(dto.aMejorar)
    .map(toFeedback)
    .filter((item): item is WellbeingFeedback => item !== null);

  return {
    courseId: stringOrNull(dto.cursoId) ?? '',
    score: integerOrNull(dto.puntajeGeneral),
    state: stateOf(dto.estado),
    pointsToNextState: integerOrNull(dto.faltaParaSiguienteEstado),
    components,
    weakest: stringOrNull(dto.componenteFlojo),
    strengths,
    improvements,
    calculatedAt: stringOrNull(dto.calculadoEn),
    reason: stringOrNull(dto.motivo),
    weeklySummary: toWeeklySummary(dto.resumenSemanal),
    evolution: toEvolution(dto.evolucion),
    pillarBalance: toPillarBalance(dto.balancePilares),
  };
}
