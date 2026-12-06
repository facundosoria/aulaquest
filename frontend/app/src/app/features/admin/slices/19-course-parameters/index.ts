// Public API of the course parameters editor, for the modules that embed it (e.g. the Cursos
// course settings page) and provide their own `COURSE_PARAMETERS_API`.
export { CourseParametersEditorComponent } from './pages/course-parameters-editor/course-parameters-editor.component';
export { COURSE_PARAMETERS_API } from './data-access/course-parameters.api';
export type {
  CourseParameterMode,
  CourseParameterView,
  CourseParametersApi,
  ParameterValidation,
  ParameterValidationError,
} from './data-access/course-parameters.models';
