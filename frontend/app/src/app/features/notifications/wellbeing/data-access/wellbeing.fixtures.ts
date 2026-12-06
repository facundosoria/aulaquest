import { HttpErrorResponse } from '@angular/common/http';

import { toWellbeing } from './wellbeing.mapper';
import type { WellbeingDto } from './wellbeing.models';

/** Course identifier shared by the fixtures. */
export const WELLBEING_COURSE_ID = '11111111-1111-1111-1111-111111111111';

/** Full Figma-like payload, including the blocks the backend is still building. */
export const WELLBEING_FIGMA_DTO: WellbeingDto = {
  cursoId: WELLBEING_COURSE_ID,
  puntajeGeneral: 84,
  estado: 'feliz',
  faltaParaSiguienteEstado: 0,
  componentes: [
    {
      clave: 'AVANCE',
      peso: 0.3,
      nota: 92,
      aporte: 27.6,
      excluido: false,
      detalle: { superados: 11, disponibles: 12, opcionalesDisponibles: 2 },
    },
    {
      clave: 'XP',
      peso: 0.3,
      nota: 78,
      aporte: 23.4,
      excluido: false,
      detalle: { percentil: 74, xpTotal: 2840 },
    },
    {
      clave: 'VIDAS_CONSTANCIA',
      peso: 0.2,
      nota: 86,
      aporte: 17.2,
      excluido: false,
      detalle: {
        vidas: 4,
        vidasMaximas: 5,
        semanasActivas: 7,
        semanasVentana: 4,
        rachaSemanas: 7,
        notaVidas: 90,
        notaConstancia: 82,
      },
    },
    {
      clave: 'IA',
      peso: 0.2,
      nota: 64,
      aporte: 12.8,
      excluido: false,
      detalle: { evaluaciones: 18, calidad: 'MEDIA' },
    },
  ],
  componenteFlojo: 'IA',
  loQueEstaBien: [
    {
      metrica: 'vidas_constancia',
      titulo: 'Tu constancia está marcando la diferencia',
      texto:
        'Completaste actividades durante 7 semanas seguidas y tu avance está en el top 15% del curso. Esa disciplina es tu mayor fortaleza.',
      comparacion: { valor: 14, unidad: 'PORCENTAJE', referencia: 'PROMEDIO_CURSO' },
    },
  ],
  aMejorar: [
    {
      metrica: 'ia',
      titulo: 'Podés sacarle más provecho al Tutor IA',
      texto:
        'Probá profundizar tus consultas con contexto y ejemplos. Esto podría mejorar tu calidad de interacción y sumar hasta 4 puntos.',
      accion: { tipo: 'ir_al_tutor', etiqueta: 'Abrir Tutor de IA' },
    },
  ],
  calculadoEn: '2026-10-20T15:12:00Z',
  motivo: null,
  resumenSemanal: {
    xpGanado: 340,
    actividades: 5,
    asistencia: { presentes: 11, total: 12, porcentaje: 92 },
    variacionPuntaje: 6,
  },
  evolucion: {
    dias: [
      { fecha: '2026-10-14', puntaje: 25, estado: 'triste' },
      { fecha: '2026-10-15', puntaje: 32, estado: 'triste' },
      { fecha: '2026-10-16', puntaje: 45, estado: 'neutro' },
      { fecha: '2026-10-17', puntaje: 50, estado: 'neutro' },
      { fecha: '2026-10-18', puntaje: 60, estado: 'neutro' },
      { fecha: '2026-10-19', puntaje: 70, estado: 'feliz' },
      { fecha: '2026-10-20', puntaje: 84, estado: 'feliz' },
    ],
    variacion: 59,
    variacionPorcentual: 236,
  },
  balancePilares: {
    promedio: 80,
    objetivo: 70,
    sobreObjetivo: 3,
    total: 4,
  },
};

/** Current backend payload, before the extended blocks land. */
export const WELLBEING_CURRENT_DTO: WellbeingDto = {
  cursoId: WELLBEING_COURSE_ID,
  puntajeGeneral: 64,
  estado: 'neutro',
  faltaParaSiguienteEstado: 8,
  componentes: [
    {
      clave: 'AVANCE',
      peso: 0.3,
      nota: 60,
      aporte: 18,
      excluido: false,
      detalle: { superados: 6, disponibles: 10 },
    },
    {
      clave: 'XP',
      peso: 0.3,
      nota: 50,
      aporte: 15,
      excluido: false,
      detalle: { percentil: 50 },
    },
    {
      clave: 'VIDAS_CONSTANCIA',
      peso: 0.2,
      nota: 75,
      aporte: 15,
      excluido: false,
      detalle: { vidas: 3, vidasMaximas: 3, semanasActivas: 2, semanasVentana: 4 },
    },
    {
      clave: 'IA',
      peso: 0.2,
      nota: 80,
      aporte: 16,
      excluido: false,
      detalle: { evaluaciones: 3 },
    },
  ],
  componenteFlojo: 'XP',
  loQueEstaBien: [
    {
      metrica: 'vidas_constancia',
      texto:
        '¡Impecable consistencia! Demostrás mucha disciplina ingresando regularmente y conservando tus vidas a salvo.',
    },
  ],
  aMejorar: [
    {
      metrica: 'xp',
      texto:
        'Tu experiencia reciente está por debajo del ritmo del curso. Intentá sumar más puntos resolviendo desafíos.',
      accion: { tipo: 'ir_a_desafios', etiqueta: 'Ver Desafíos Disponibles' },
    },
  ],
  calculadoEn: '2026-10-20T03:00:00Z',
  motivo: null,
};

/** Sad case with the AI component excluded. */
export const WELLBEING_SAD_EXCLUDED_DTO: WellbeingDto = {
  cursoId: WELLBEING_COURSE_ID,
  puntajeGeneral: 32,
  estado: 'triste',
  faltaParaSiguienteEstado: 10,
  componentes: [
    {
      clave: 'AVANCE',
      peso: 0.3,
      nota: 40,
      aporte: 12,
      excluido: false,
      detalle: { superados: 4, disponibles: 10 },
    },
    {
      clave: 'XP',
      peso: 0.3,
      nota: 20,
      aporte: 6,
      excluido: false,
      detalle: { percentil: 20 },
    },
    {
      clave: 'VIDAS_CONSTANCIA',
      peso: 0.2,
      nota: 35,
      aporte: 7,
      excluido: false,
      detalle: { vidas: 1, vidasMaximas: 3, semanasActivas: 1, semanasVentana: 4 },
    },
    {
      clave: 'IA',
      peso: 0.2,
      nota: null,
      aporte: null,
      excluido: true,
      detalle: {},
    },
  ],
  componenteFlojo: 'XP',
  loQueEstaBien: [],
  aMejorar: [
    {
      metrica: 'xp',
      texto: 'Tu experiencia reciente está por debajo del ritmo del curso.',
      accion: { tipo: 'ir_a_desafios', etiqueta: 'Ver Desafíos Disponibles' },
    },
  ],
  calculadoEn: '2026-10-20T03:00:00Z',
  motivo: null,
};

/** Response returned when there is not enough data. */
export const WELLBEING_NO_DATA_DTO: WellbeingDto = {
  cursoId: WELLBEING_COURSE_ID,
  puntajeGeneral: null,
  estado: null,
  faltaParaSiguienteEstado: null,
  componentes: [],
  componenteFlojo: null,
  loQueEstaBien: [],
  aMejorar: [],
  calculadoEn: null,
  motivo: 'SIN_DATOS_SUFICIENTES',
};

export const WELLBEING_FIGMA = toWellbeing(WELLBEING_FIGMA_DTO);
export const WELLBEING_CURRENT = toWellbeing(WELLBEING_CURRENT_DTO);
export const WELLBEING_SAD_EXCLUDED = toWellbeing(WELLBEING_SAD_EXCLUDED_DTO);
export const WELLBEING_NO_DATA = toWellbeing(WELLBEING_NO_DATA_DTO);

/** Simulated 403 from the wellbeing endpoint. */
export function wellbeingForbiddenError(): HttpErrorResponse {
  return new HttpErrorResponse({ status: 403 });
}

/** Simulated 500 from the wellbeing endpoint. */
export function wellbeingServerError(): HttpErrorResponse {
  return new HttpErrorResponse({ status: 500 });
}
