/** Wire shape returned by the wellbeing endpoint, after the case converter. */
export interface WellbeingDto {
  cursoId?: string;
  puntajeGeneral?: number | null;
  estado?: string | null;
  faltaParaSiguienteEstado?: number | null;
  componentes?: WellbeingComponentDto[] | null;
  componenteFlojo?: string | null;
  loQueEstaBien?: WellbeingFeedbackDto[] | null;
  aMejorar?: WellbeingFeedbackDto[] | null;
  calculadoEn?: string | null;
  motivo?: string | null;
  resumenSemanal?: WellbeingWeeklySummaryDto | null;
  evolucion?: WellbeingEvolutionDto | null;
  balancePilares?: WellbeingPillarBalanceDto | null;
}

/** Wire shape of one component. */
export interface WellbeingComponentDto {
  clave?: string;
  peso?: number | null;
  nota?: number | null;
  aporte?: number | null;
  excluido?: boolean | null;
  detalle?: WellbeingComponentDetailDto | null;
}

/** Variable detail block of a component. */
export interface WellbeingComponentDetailDto {
  superados?: number | null;
  disponibles?: number | null;
  opcionalesDisponibles?: number | null;
  percentil?: number | null;
  xpReciente?: number | null;
  medianaCurso?: number | null;
  xpTotal?: number | null;
  vidas?: number | null;
  vidasMaximas?: number | null;
  semanasActivas?: number | null;
  semanasVentana?: number | null;
  rachaSemanas?: number | null;
  evaluaciones?: number | null;
  calidad?: string | null;
  notaVidas?: number | null;
  notaConstancia?: number | null;
}

/** Wire shape of one praise or suggestion. */
export interface WellbeingFeedbackDto {
  metrica?: string;
  titulo?: string | null;
  texto?: string;
  accion?: WellbeingActionDto | null;
  comparacion?: WellbeingComparisonDto | null;
}

/** Wire shape of a suggested action. */
export interface WellbeingActionDto {
  tipo?: string;
  etiqueta?: string;
}

/** Wire shape of an optional comparison against the course. */
export interface WellbeingComparisonDto {
  valor?: number | null;
  unidad?: string | null;
  referencia?: string | null;
}

/** Wire shape of the weekly summary. */
export interface WellbeingWeeklySummaryDto {
  xpGanado?: number | null;
  actividades?: number | null;
  asistencia?: WellbeingAttendanceDto | null;
  variacionPuntaje?: number | null;
}

/** Wire shape of the weekly attendance. */
export interface WellbeingAttendanceDto {
  presentes?: number | null;
  total?: number | null;
  porcentaje?: number | null;
}

/** Wire shape of the seven-day score history. */
export interface WellbeingEvolutionDto {
  dias?: WellbeingScorePointDto[] | null;
  variacion?: number | null;
  variacionPorcentual?: number | null;
}

/** Wire shape of one score point. */
export interface WellbeingScorePointDto {
  fecha?: string;
  puntaje?: number | null;
  estado?: string | null;
}

/** Wire shape of the pillar balance. */
export interface WellbeingPillarBalanceDto {
  promedio?: number | null;
  objetivo?: number | null;
  sobreObjetivo?: number | null;
  total?: number | null;
}

/** State returned by the backend, always in lowercase. */
export type WellbeingState = 'triste' | 'neutro' | 'feliz';

/** Qualitative quality of the AI usage. */
export type WellbeingQuality = 'baja' | 'media' | 'alta';

/** Known component keys. */
export type WellbeingComponentKey = 'AVANCE' | 'XP' | 'VIDAS_CONSTANCIA' | 'IA';

/** One component of the score. */
export interface WellbeingComponent {
  key: string;
  weight: number;
  note: number | null;
  contribution: number | null;
  excluded: boolean;
  detail: WellbeingComponentDetail;
}

/** Detail values shown below a component. Missing values stay null. */
export interface WellbeingComponentDetail {
  passed: number | null;
  available: number | null;
  optionalAvailable: number | null;
  percentile: number | null;
  recentXp: number | null;
  courseMedian: number | null;
  totalXp: number | null;
  lives: number | null;
  maxLives: number | null;
  activeWeeks: number | null;
  windowWeeks: number | null;
  currentStreak: number | null;
  evaluations: number | null;
  quality: WellbeingQuality | null;
  livesNote: number | null;
  constancyNote: number | null;
}

/** Suggested action of one feedback item. */
export interface WellbeingFeedbackAction {
  type: string;
  label: string;
}

/** Optional comparison against the course average. */
export interface WellbeingComparison {
  value: number;
  unit: string | null;
  reference: string | null;
}

/** One praise or suggestion. */
export interface WellbeingFeedback {
  metric: string;
  title: string | null;
  text: string;
  action: WellbeingFeedbackAction | null;
  comparison: WellbeingComparison | null;
}

/** Weekly summary. */
export interface WellbeingWeeklySummary {
  xpEarned: number | null;
  activities: number | null;
  attendance: WellbeingAttendance | null;
  scoreVariation: number | null;
}

/** Weekly attendance. */
export interface WellbeingAttendance {
  present: number;
  total: number;
  percentage: number;
}

/** Seven-day evolution. */
export interface WellbeingEvolution {
  days: WellbeingScorePoint[];
  variation: number | null;
  variationPercentage: number | null;
}

/** One point of the evolution chart. */
export interface WellbeingScorePoint {
  date: string;
  score: number;
  state: WellbeingState | null;
}

/** Balance of the four pillars. */
export interface WellbeingPillarBalance {
  average: number | null;
  objective: number | null;
  aboveObjective: number | null;
  total: number | null;
}

/** Wellbeing of the authenticated student in one course. */
export interface Wellbeing {
  courseId: string;
  score: number | null;
  state: WellbeingState | null;
  pointsToNextState: number | null;
  components: WellbeingComponent[];
  weakest: string | null;
  strengths: WellbeingFeedback[];
  improvements: WellbeingFeedback[];
  calculatedAt: string | null;
  reason: string | null;
  weeklySummary: WellbeingWeeklySummary | null;
  evolution: WellbeingEvolution | null;
  pillarBalance: WellbeingPillarBalance | null;
}

/** Reason returned when the backend has no data yet. */
export const WELLBEING_NO_DATA_REASON = 'SIN_DATOS_SUFICIENTES';
