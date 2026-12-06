// Public API of the admin feature for the application root. The root only needs the
// Backoffice error interceptor, which must be registered in the root HttpClient because
// HttpGenericService is provided in root; slices stay internal to the feature.
export { adminErrorInterceptor } from './slices/08-resilience-error-api/admin-error.interceptor';

// The course parameters editor is embedded by other features (Cursos), which provide the
// `COURSE_PARAMETERS_API` port with their own implementation.
export * from './slices/19-course-parameters';
