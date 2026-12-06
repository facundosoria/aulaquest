import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import {
  GenericRubricCriterion,
  GenericActivityKindBadge,
  GenericActivityStatusBadge,
  GenericButton,
  GenericCourseCard,
  GenericCourseHeader,
  GenericCourseMetaBadges,
  GenericCourseOutline,
  GenericCoursePill,
  GenericCourseStatusBadge,
  GenericCurriculumEdge,
  GenericCurriculumGraph,
  GenericCurriculumNode,
  GenericGradeBadge,
  GenericLessonHeader,
  GenericNavTabItem,
  GenericOutlineModule,
  GenericRubricPanel,
} from '@2026-p4-fe/ui/public-api';

/** Showcase page: Aprendizaje. */
import { KitUses } from '../kit-uses';

import { EventLine } from '../event-line';

@Component({
  selector: 'tpi-showcase-learning',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EventLine,
    KitUses,
    GenericActivityKindBadge,
    GenericActivityStatusBadge,
    GenericButton,
    GenericCourseCard,
    GenericCourseHeader,
    GenericCourseMetaBadges,
    GenericCourseOutline,
    GenericCoursePill,
    GenericCourseStatusBadge,
    GenericCurriculumGraph,
    GenericGradeBadge,
    GenericLessonHeader,
    GenericRubricPanel,
  ],
  templateUrl: './learning.page.html',
})
export class LearningPage {
  readonly courseTabs: GenericNavTabItem[] = [
    { id: 'content', label: 'Contenido', href: '#learning' },
    { id: 'students', label: 'Alumnos', href: '#learning' },
    { id: 'grades', label: 'Calificaciones', href: '#learning' },
    { id: 'store', label: 'Tienda', href: '#learning' },
    { id: 'community', label: 'Comunidad', href: '#learning' },
    { id: 'settings', label: 'Ajustes', href: '#learning' },
  ];

  readonly studentCourseTabs: GenericNavTabItem[] = [
    { id: 'general', label: 'General', href: '#learning' },
    { id: 'progress', label: 'Mi progreso', href: '#learning' },
    { id: 'community', label: 'Comunidad', href: '#learning' },
    { id: 'ranking', label: 'Ranking', href: '#learning' },
    { id: 'market', label: 'Mercado', href: '#learning' },
    { id: 'inventory', label: 'Inventario', href: '#learning' },
    { id: 'ai-credits', label: 'Mis créditos de IA', href: '#learning' },
  ];

  readonly rubric = signal<GenericRubricCriterion[]>([
    {
      id: 'c1',
      label: 'Claridad del código',
      levels: [
        { label: 'Bajo', points: 1 },
        { label: 'Medio', points: 2 },
        { label: 'Alto', points: 3, description: 'Nombres y funciones claras.' },
      ],
      selectedLevelIndex: 2,
    },
  ]);

  /** Marks the chosen level of a criterion, so the total in the panel updates. */
  selectLevel({
    criterion,
    levelIndex,
  }: {
    criterion: GenericRubricCriterion;
    levelIndex: number;
  }): void {
    this.rubric.update(items =>
      items.map(c => (c.id === criterion.id ? { ...c, selectedLevelIndex: levelIndex } : c)),
    );
    this.learningEvent.set(`${criterion.label}: nivel ${criterion.levels[levelIndex].label}`);
  }

  readonly learningEvent = signal('');
  /** Student course sections: states, subsections and activity actions. */
  readonly courseSections: GenericOutlineModule[] = [
    {
      id: 'sec-1',
      label: '1. Información del curso',
      state: 'completed',
      statusLabel: '✓ Completada',
      lessons: [
        {
          id: 'a0',
          label: 'Programa',
          icon: 'pdf',
          category: 1,
          meta: 'Archivo · Obligatorio',
          action: 'read',
        },
      ],
    },
    {
      id: 'sec-2',
      label: '2. Spring Boot',
      state: 'current',
      statusLabel: '2 subsecciones · 6 actividades',
      lessons: [],
      subsections: [
        {
          id: 'sec-2-1',
          label: '2.1 Teoría',
          statusLabel: '4 actividades',
          lessons: [
            {
              id: 'a1',
              label: 'Introducción a Spring',
              icon: 'pdf',
              category: 1,
              meta: 'Archivo · 205 KB · Obligatorio',
              action: 'read',
            },
            {
              id: 'a2',
              label: 'Inyección de dependencias',
              icon: 'pdf',
              category: 1,
              meta: 'Archivo · Obligatorio',
              note: 'Disponible hasta el 12/11/26 23:36',
              action: 'markAsRead',
            },
            {
              id: 'a3',
              label: 'API con validaciones',
              icon: 'terminal',
              category: 4,
              meta: 'Desafío práctico · Obligatorio · Tu próximo paso',
              action: 'start',
            },
            {
              id: 'a4',
              label: 'Inyección SQL',
              icon: 'terminal',
              category: 4,
              meta: 'Desafío práctico · Obligatorio',
              action: 'locked',
              actionLabel: 'Bloqueado · sin vidas',
            },
          ],
        },
        {
          id: 'sec-2-2',
          label: '2.2 Práctica',
          statusLabel: '2 actividades',
          lessons: [
            {
              id: 'a5',
              label: 'Cuestionario de repaso',
              icon: 'quiz',
              category: 5,
              meta: 'Desafío teórico · Obligatorio',
              action: 'pending',
            },
            {
              id: 'a6',
              label: 'Clase grabada',
              icon: 'video',
              category: 2,
              meta: 'Video · Opcional',
              action: 'pending',
            },
          ],
        },
      ],
    },
    {
      id: 'sec-3',
      label: '3. Mensajería',
      state: 'pending',
      statusLabel: '1 actividad',
      lessons: [{ id: 'a7', label: 'Colas', icon: 'pdf', category: 1, action: 'pending' }],
    },
    {
      id: 'sec-4',
      label: '4. Proyecto final',
      state: 'locked',
      statusLabel: 'Se abre al completar la anterior',
      lessons: [],
    },
  ];
  readonly graphNodes: GenericCurriculumNode[] = [
    { id: 'u1', label: 'Unidad 1: Concurrencia', subtitle: '3 desafíos', x: 0, y: 0 },
    { id: 'u2', label: 'Unidad 2: Capas', subtitle: '4 desafíos', x: 260, y: 0 },
    { id: 'u3', label: 'Unidad 3: Mensajería', subtitle: '2 desafíos', x: 520, y: 0 },
    { id: 'u4', label: 'Integrador', subtitle: 'Proyecto', x: 390, y: 140 },
  ];
  readonly graphEdges = signal<GenericCurriculumEdge[]>([
    { from: 'u1', to: 'u2' },
    { from: 'u2', to: 'u3' },
    { from: 'u2', to: 'u4' },
  ]);
  addGraphEdge(edge: GenericCurriculumEdge): void {
    this.graphEdges.update(edges => [...edges, edge]);
    this.learningEvent.set(`Conexión: ${edge.from} → ${edge.to}`);
  }
}
