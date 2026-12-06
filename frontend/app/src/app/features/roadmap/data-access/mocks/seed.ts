import { DEMO_LIFE_POLICY } from './mock-life-policy';
import {
  Activity,
  Student,
  Connection,
  Difficulty,
  NodeStatus,
  Progress,
  NodeProgress,
  Roadmap,
  NodeType,
  ResourceTheoryType,
} from '../roadmap/roadmap.models';
import { Biome } from '../roadmap/biomes';

// Example course (03-plan-de-implementacion.md, Phase 0): 4 sections, 6 activities
// each, 12 students. It is what decouples the 4 squads — nobody waits for anybody.

// Matches DemoData.COURSE_COHORT_ID in tpi-roadmap (backend `demo` profile seeder) — the only
// thing that populates student_course locally (Cursos/Tema 02 enrollment gap). Keep both in sync.
export const COURSE_SEED_ID = '10000000-0000-4000-8000-000000000001';

// "Current session" student for RoadmapStore.progress/addProgress/markContentRead, used only
// against HttpRoadmapAdapter (the mock path below keeps its own separate 'stu-01' convention —
// see seedProgress() — since InMemoryRoadmapAdapter has no notion of a backend UUID). Against
// the real backend this id must have an enrollment row (student_course) or getProgress 403s with
// student.not-enrolled. It is the first of the 12 students the backend `demo` seeder creates
// (DemoData.STUDENT_ID_FORMAT, number 1) — there is no enrollment endpoint yet (Cursos/Tema 02
// gap), so a hand-inserted id would 403 as soon as the DB is reset.
export const DEMO_STUDENT_ID = '30000000-0000-4000-8000-000000000001';

const SECTION_NAMES = [
  'Fundamentos',
  'Estructuras de control',
  'Funciones',
  'Estructuras de datos',
  'Concurrencia y Redes',
  'Aldea y Filosofía Zen',
];
const THRESHOLDS = [0, 500, 1200, 2000, 3200, 4500];
// Same visual result the name/order heuristic in section-map.ts already gave.
// The 5th section uses Space and the 6th section uses Japan (pagodas, torii gates, red plum trees).
const SECTION_BIOMES: Biome[] = ['Desert', 'Forest', 'Cyberpunk', 'Snow', 'Space', 'Japan'];

interface Row {
  name: string;
  type: NodeType;
  isMandatory: boolean;
  retries: number;
  description?: string;
  difficulty?: Difficulty;
  resourceUrl?: string;
  resourceType?: ResourceTheoryType;
}

// 7 nodes per section: theory content (reading, no evaluation) → theory quiz → 3
// practice → challenge → boss. The first node is an example to test the 3rd type of
// content (see PLAN_CONTENIDO_TEORICO.md): an external link (here, a sample video)
// that the student watches before tackling the theory quiz that evaluates those concepts.
const TEMPLATE: Row[] = [
  {
    name: 'Introducción de la unidad',
    type: 'theory',
    isMandatory: true,
    retries: 0,
    description: 'Mirá el video antes de encarar el desafío teórico de la unidad.',
    resourceUrl: 'https://www.youtube.com/watch?v=EjemploVid1',
    resourceType: 'video',
  },
  {
    name: 'Teoría',
    type: 'theoretical-challenge',
    isMandatory: true,
    retries: 0,
    description: 'Preguntas sobre los conceptos teóricos de la unidad.',
    difficulty: 'BASIC',
  },
  {
    name: 'Práctica guiada',
    type: 'practical-challenge',
    isMandatory: true,
    retries: 0,
    description: 'Ejercicios resueltos paso a paso.',
    difficulty: 'BASIC',
  },
  {
    name: 'Práctica libre',
    type: 'practical-challenge',
    isMandatory: false,
    retries: 0,
    description: 'Ejercitación adicional opcional.',
    difficulty: 'BASIC',
  },
  {
    name: 'Ejercicio integrador',
    type: 'practical-challenge',
    isMandatory: true,
    retries: 0,
    description: 'Combina los temas de la unidad.',
    difficulty: 'MEDIUM',
  },
  {
    name: 'Desafío',
    type: 'practical-challenge',
    isMandatory: true,
    retries: 1,
    difficulty: 'MEDIUM',
  },
  { name: 'Boss', type: 'boss', isMandatory: true, retries: 1, difficulty: 'ADVANCED' },
];

// Default position grid (same 4-column serpentine that `section-map.ts` computed
// before the graphical editor exposed posicion_x/y).
const GRID_COLS = 4;
const GRID_CW = 168;
const GRID_CH = 138;
const GRID_X0 = 104;
const GRID_Y0 = 96;

function positionSerpentine(index: number): { positionX: number; positionY: number } {
  const row = Math.floor(index / GRID_COLS);
  const inRow = index % GRID_COLS;
  const col = row % 2 === 0 ? inRow : GRID_COLS - 1 - inRow;
  return { positionX: GRID_X0 + col * GRID_CW, positionY: GRID_Y0 + row * GRID_CH };
}

export function roadmapSeed(): Roadmap {
  const sections = SECTION_NAMES.map((name, i) => ({
    id: `u${i + 1}`,
    name,
    xpThreshold: THRESHOLDS[i],
    order: i + 1,
    biome: SECTION_BIOMES[i],
    activities: TEMPLATE.map((p, j): Activity => {
      const isChallenge = p.type !== 'milestone' && p.type !== 'theory';
      return {
        id: `u${i + 1}-a${j + 1}`,
        name: p.name,
        type: p.type,
        isMandatory: p.isMandatory,
        allowedRetries: p.retries,
        challengeId: isChallenge ? `desafio-ext-${i + 1}-${j + 1}` : undefined,
        description: p.description,
        difficulty: p.difficulty,
        resourceUrl: p.resourceUrl,
        resourceType: p.resourceType,
        ...positionSerpentine(j),
      };
    }),
  }));

  // Linear prerequisites within each section (the template is already theory → practice →
  // challenge → boss): it demonstrates the connection graph as soon as the graphical editor is opened.
  const connections: Connection[] = sections.flatMap(u =>
    u.activities.slice(0, -1).map((a, j): Connection => ({
      id: `cx-${u.id}-${j + 1}`,
      nodeOriginId: a.id,
      nodeDestinationId: u.activities[j + 1].id,
    })),
  );

  return {
    courseCohortId: COURSE_SEED_ID,
    name: 'Programación I — 2026 C1',
    sections,
    connections,
  };
}

const LAST_NAMES = [
  'Gómez',
  'Fernández',
  'Rodríguez',
  'López',
  'Martínez',
  'Sánchez',
  'Pérez',
  'Romero',
  'Sosa',
  'Torres',
  'Ramírez',
  'Flores',
];
const NAMES = [
  'Camila',
  'Mateo',
  'Valentina',
  'Benjamín',
  'Martina',
  'Thiago',
  'Emma',
  'Joaquín',
  'Catalina',
  'Bautista',
  'Isabella',
  'Lautaro',
];

export function studentsSeed(): Student[] {
  return LAST_NAMES.map((lastName, i) => ({
    id: `stu-${String(i + 1).padStart(2, '0')}`,
    name: NAMES[i],
    lastName,
    fileNumber: `${90000 + i + 1}`,
  }));
}

// Initial progress of each student: first section enabled (README §6.8), the rest
// locked. Student 01 carries some progress so the home has something to show.
export function seedProgress(studentId: string): Progress {
  const rm = roadmapSeed();
  const statusOf = (ui: number, ai: number): NodeStatus => {
    if (ui > 0) return 'locked';
    if (studentId === 'stu-01') return ai < 3 ? 'completed' : ai === 3 ? 'enabled' : 'locked';
    return ai === 0 ? 'enabled' : 'locked';
  };
  const nodes: NodeProgress[] = rm.sections.flatMap((u, ui) =>
    u.activities.map((a, ai) => ({ nodeId: a.id, status: statusOf(ui, ai) })),
  );
  return {
    studentId,
    courseCohortId: COURSE_SEED_ID,
    xpTotal: studentId === 'stu-01' ? 350 : 0,
    currentLives: DEMO_LIFE_POLICY.initialLives,
    currentStreak: studentId === 'stu-01' ? 3 : 0,
    maxStreak: studentId === 'stu-01' ? 5 : 0,
    nodes,
    readingsContent: [],
  };
}
