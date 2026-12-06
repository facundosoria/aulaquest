/** Parameters owned by Courses and exposed by the cohort configuration API. */
export const COURSE_PARAMETER_KEYS = [
  'PAR-01',
  'PAR-02',
  'PAR-03',
  'PAR-04',
  'PAR-05',
  'PAR-08',
  'PAR-09',
  'PAR-12',
  'PAR-13',
  'PAR-19',
  'PAR-20',
] as const;

export type CourseParameterKey = (typeof COURSE_PARAMETER_KEYS)[number];
/** Known parameters plus future keys delivered by dynamic microservice catalogs. */
export type CohortParameterKey = CourseParameterKey | (string & {});
export type CohortParameterValueType =
  'INTEGER' | 'DECIMAL' | 'BOOLEAN' | 'STRING' | 'OBJECT' | 'ARRAY';
export type CohortParameterMode = 'DEFAULT' | 'OVERRIDDEN';
export type CohortParameterMap = Record<string, CohortParameterState> &
  Partial<Record<CourseParameterKey, CohortParameterState>>;

export interface CohortParameterState {
  value: unknown;
  globalVersion: number;
  mode: CohortParameterMode;
  overridden: boolean;
  basedOnGlobalVersion: number | null;
  updatedBy: string | null;
  updatedAt: string | null;
  name?: string;
  description?: string;
  valueType?: CohortParameterValueType;
  constraints?: Record<string, unknown> | null;
}

export interface CohortParametersConfiguration {
  courseCohortId: string;
  revision: number;
  parameters: CohortParameterMap;
}

export interface CohortParametersPatchRequest {
  parameters: Record<string, unknown>;
}

/** Readable metadata used by the cohort editor; values always come from Courses. */
export const COURSE_PARAMETER_METADATA: Readonly<
  Record<CourseParameterKey, { readonly name: string; readonly description: string }>
> = {
  'PAR-01': {
    name: 'courses.parameters.items.PAR01.name',
    description: 'courses.parameters.items.PAR01.description',
  },
  'PAR-02': {
    name: 'courses.parameters.items.PAR02.name',
    description: 'courses.parameters.items.PAR02.description',
  },
  'PAR-03': {
    name: 'courses.parameters.items.PAR03.name',
    description: 'courses.parameters.items.PAR03.description',
  },
  'PAR-04': {
    name: 'courses.parameters.items.PAR04.name',
    description: 'courses.parameters.items.PAR04.description',
  },
  'PAR-05': {
    name: 'courses.parameters.items.PAR05.name',
    description: 'courses.parameters.items.PAR05.description',
  },
  'PAR-08': {
    name: 'courses.parameters.items.PAR08.name',
    description: 'courses.parameters.items.PAR08.description',
  },
  'PAR-09': {
    name: 'courses.parameters.items.PAR09.name',
    description: 'courses.parameters.items.PAR09.description',
  },
  'PAR-12': {
    name: 'courses.parameters.items.PAR12.name',
    description: 'courses.parameters.items.PAR12.description',
  },
  'PAR-13': {
    name: 'courses.parameters.items.PAR13.name',
    description: 'courses.parameters.items.PAR13.description',
  },
  'PAR-19': {
    name: 'courses.parameters.items.PAR19.name',
    description: 'courses.parameters.items.PAR19.description',
  },
  'PAR-20': {
    name: 'courses.parameters.items.PAR20.name',
    description: 'courses.parameters.items.PAR20.description',
  },
};

export function isCourseParameterKey(value: string): value is CourseParameterKey {
  return (COURSE_PARAMETER_KEYS as readonly string[]).includes(value);
}
