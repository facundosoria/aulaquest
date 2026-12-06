import { GenericWidgetLayout } from '../widget/widget.models';
import { GenericWidgetPickerOption } from '../widget-picker/widget-picker';

/** Dashboard role determining the default widget set (`LAYOUT.md`). */
export type GenericHomeRole = 'student' | 'professor';

/** Stable widget ids for the Aula Quest "Mi resumen" Bento board (`LAYOUT.md`). */
export type GenericHomeWidgetId =
  | 'challenges'
  | 'surveys'
  | 'backpack'
  | 'calendar'
  | 'grades'
  | 'attendance'
  | 'today-class'
  | 'to-grade'
  | 'at-risk'
  | 'to-resolve';

/** One widget entry on the "Mi resumen" Bento board (`LAYOUT.md`). */
export interface GenericHomeLayoutItem {
  /** Stable widget id. */
  readonly id: GenericHomeWidgetId;
  /** Active Bento footprint on the 4-column grid. */
  readonly layout: GenericWidgetLayout;
  /** Allowed Bento footprints for this widget (`2x2` is restricted to `calendar`). */
  readonly allowedLayouts: readonly GenericWidgetLayout[];
}

/**
 * Default "Mi resumen" layout for the **Student** home (`LAYOUT.md`):
 *
 * ```
 * ┌─────────────┬─────────────┐
 * │ Desafíos 2×1│             │
 * ├──────┬──────┤ Calendario  │
 * │Encues│Mochi.│    2×2      │
 * ├──────┴──────┼─────────────┤
 * │ Calific. 2×1│ Asist. 2×1  │
 * └─────────────┴─────────────┘
 * ```
 */
export const DEFAULT_STUDENT_HOME_LAYOUT: readonly GenericHomeLayoutItem[] = [
  { id: 'challenges', layout: '2x1', allowedLayouts: ['2x1', '1x1', '1x2'] },
  { id: 'calendar', layout: '2x2', allowedLayouts: ['2x2', '1x1'] },
  { id: 'surveys', layout: '1x1', allowedLayouts: ['1x1'] },
  { id: 'backpack', layout: '1x1', allowedLayouts: ['1x1'] },
  { id: 'grades', layout: '2x1', allowedLayouts: ['2x1', '1x1'] },
  { id: 'attendance', layout: '2x1', allowedLayouts: ['2x1', '1x1', '4x1'] },
];

/**
 * Default "Mi resumen" layout for the **Professor** home (`LAYOUT.md`):
 *
 * ```
 * ┌─────────────┬─────────────┐
 * │ Clase hoy2×1│             │
 * ├─────────────┤ Calendario  │
 * │ Corregir 2×1│    2×2      │
 * ├─────────────┼─────────────┤
 * │ Riesgo 2×1  │ Resolver 2×1│
 * └─────────────┴─────────────┘
 * ```
 */
export const DEFAULT_PROFESSOR_HOME_LAYOUT: readonly GenericHomeLayoutItem[] = [
  { id: 'today-class', layout: '2x1', allowedLayouts: ['2x1'] },
  { id: 'calendar', layout: '2x2', allowedLayouts: ['2x2', '1x1'] },
  { id: 'to-grade', layout: '2x1', allowedLayouts: ['2x1', '1x1'] },
  { id: 'at-risk', layout: '2x1', allowedLayouts: ['2x1', '1x1'] },
  { id: 'to-resolve', layout: '2x1', allowedLayouts: ['2x1', '1x1'] },
];

/** Picker options for the Student "Agregar widgets" drawer (`API_WIDGETS.md`). */
export const STUDENT_WIDGET_PICKER_OPTIONS: readonly GenericWidgetPickerOption[] = [
  {
    id: 'challenges',
    title: 'Desafíos',
    description: 'Próximos cierres ordenados por urgencia.',
    sizes: ['2x1', '1x1', '1x2'],
  },
  {
    id: 'surveys',
    title: 'Encuestas',
    description: 'Encuestas pendientes de responder.',
    sizes: ['1x1'],
  },
  {
    id: 'backpack',
    title: 'Mochila',
    description: 'Acceso rápido a tus ítems por materia.',
    sizes: ['1x1'],
  },
  {
    id: 'calendar',
    title: 'Calendario',
    description: 'Clases, cierres de desafíos y encuestas.',
    sizes: ['2x2', '1x1'],
  },
  {
    id: 'grades',
    title: 'Calificaciones',
    description: 'Últimas notas y promedio por materia.',
    sizes: ['2x1', '1x1'],
  },
  {
    id: 'attendance',
    title: 'Asistencia',
    description: 'Porcentaje por materia y alertas de regularidad.',
    sizes: ['2x1', '1x1', '4x1'],
  },
];

/** Picker options for the Professor "Agregar widgets" drawer (`API_WIDGETS.md`). */
export const PROFESSOR_WIDGET_PICKER_OPTIONS: readonly GenericWidgetPickerOption[] = [
  {
    id: 'today-class',
    title: 'Clase de hoy',
    description: 'Selector de materia, presentes y QR en pantalla completa.',
    sizes: ['2x1'],
  },
  {
    id: 'to-grade',
    title: 'Para corregir',
    description: 'Entregas pendientes con alerta de corrección IA.',
    sizes: ['2x1', '1x1'],
  },
  {
    id: 'calendar',
    title: 'Calendario',
    description: 'Clases, cierres y fechas de corrección IA.',
    sizes: ['2x2', '1x1'],
  },
  {
    id: 'at-risk',
    title: 'Alumnos en riesgo',
    description: 'Riesgo alto/medio, vidas y asistencia bajo el mínimo.',
    sizes: ['2x1', '1x1'],
  },
  {
    id: 'to-resolve',
    title: 'Por resolver',
    description: 'Apelaciones anónimas y solicitudes de inscripción.',
    sizes: ['2x1', '1x1'],
  },
];

/** Returns a fresh copy of the default "Mi resumen" layout for the given role. */
export function defaultHomeLayoutFor(role: GenericHomeRole): GenericHomeLayoutItem[] {
  const source = role === 'professor' ? DEFAULT_PROFESSOR_HOME_LAYOUT : DEFAULT_STUDENT_HOME_LAYOUT;
  return source.map(item => ({ ...item }));
}
