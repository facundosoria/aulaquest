import { Injectable, inject } from '@angular/core';
import { Observable, throwError } from 'rxjs';

import { CourseParameterView, CourseParametersApi } from './course-parameters.models';
import { CourseParametersService } from './course-parameters.service';

/** Raised by an implementation that cannot save overrides. */
export class CourseParametersReadOnlyError extends Error {
  constructor() {
    super('Course parameter overrides are not stored by Backoffice.');
    this.name = 'CourseParametersReadOnlyError';
  }
}

/**
 * Default implementation of the port: reads the course defaults from Backoffice. Backoffice does
 * not store overrides (they belong to Cursos), so every course shows the defaults it inherits and
 * saving is not offered. It is the fallback until the course module provides its own.
 */
@Injectable({ providedIn: 'root' })
export class BackofficeCourseParametersApi implements CourseParametersApi {
  private readonly service = inject(CourseParametersService);

  readonly writable = false;

  getCourseParameters(_courseId: string): Observable<CourseParameterView[]> {
    return this.service.courseDefaults('ALL');
  }

  updateCourseParameter(
    _courseId: string,
    _key: string,
    _value: unknown,
  ): Observable<CourseParameterView> {
    return throwError(() => new CourseParametersReadOnlyError());
  }

  restoreDefault(_courseId: string, _key: string): Observable<CourseParameterView> {
    return throwError(() => new CourseParametersReadOnlyError());
  }
}
