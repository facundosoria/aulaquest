/** A node of `generic-curriculum-graph`, usually one unit of a course. Presentation data only. */
export interface GenericCurriculumNode {
  /** Unique id; edges refer to it. */
  id: string;
  /** Name drawn in the node and used as its accessible name. */
  label: string;
  /** Second line under the name, e.g. "5 challenges". */
  subtitle?: string;
  /** Horizontal position of the node's centre, in graph units. */
  x: number;
  /** Vertical position of the node's centre, in graph units. */
  y: number;
}

/** A directed edge: `from` must be done before `to`. */
export interface GenericCurriculumEdge {
  from: string;
  to: string;
}

/** Why a requested connection was refused. */
export type GenericCurriculumRejection = 'self' | 'duplicate' | 'cycle';

/** Emitted when a connection is asked for and refused. */
export interface GenericCurriculumRejectedConnection extends GenericCurriculumEdge {
  reason: GenericCurriculumRejection;
}

/** Visible-to-assistive-technology and button texts. Override any subset with `labels`. */
export interface GenericCurriculumLabels {
  zoomIn: string;
  zoomOut: string;
  zoomReset: string;
  /** "Requires" list in a node's description. */
  requires: string;
  /** "Unlocks" list in a node's description. */
  unlocks: string;
  /** Said for a node that is part of a cycle. */
  inCycle: string;
  /** Said for the node chosen as the start of a connection. */
  connecting: string;
  /** Announcement after choosing the start node ("Origen: {name}. Elegí el destino."). */
  pickTarget: string;
  /** Announcement after a connection is created. */
  connected: string;
  /** Announcement when a connection is refused. */
  rejectedSelf: string;
  rejectedDuplicate: string;
  rejectedCycle: string;
  /** Announcement when the connection in progress is cancelled. */
  cancelled: string;
  /** Announcement after selecting a node. */
  selected: string;
  /** Name of the minimap region (decorative, so only for tests and tooling). */
  minimap: string;
}

/** Spanish defaults, like the rest of the kit. */
export const DEFAULT_CURRICULUM_LABELS: GenericCurriculumLabels = {
  zoomIn: 'Acercar',
  zoomOut: 'Alejar',
  zoomReset: 'Restablecer vista',
  requires: 'Requiere',
  unlocks: 'Habilita',
  inCycle: 'Forma parte de un ciclo',
  connecting: 'Origen de la conexión',
  pickTarget: 'Origen',
  connected: 'Conexión creada',
  rejectedSelf: 'Una unidad no puede depender de sí misma',
  rejectedDuplicate: 'Esa conexión ya existe',
  rejectedCycle: 'No se puede conectar: crearía un ciclo',
  cancelled: 'Conexión cancelada',
  selected: 'Seleccionada',
  minimap: 'Minimapa',
};
