/**
 * Public API of the roadmap editor for other features: the course content of Courses edits the
 * roadmap nodes of each section with these pieces, without reaching into the roadmap internals.
 */
export { RoadmapCourseStatusComponent } from './course-status/roadmap-course-status.component';
export { provideRoadmapEditor } from './roadmap-editor.providers';
export {
  RoadmapSectionNodesComponent,
  type ResourceTarget,
} from './section-nodes/roadmap-section-nodes.component';
export {
  nodeRequirementsOf,
  type NodeRequirementsSummary,
} from './section-nodes/node-requirements';
export type { SectionResource } from './section-nodes/section-resource';
export { RoadmapUnitSettingsComponent } from './unit-settings/roadmap-unit-settings.component';
