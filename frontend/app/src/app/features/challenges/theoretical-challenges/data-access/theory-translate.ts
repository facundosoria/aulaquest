/** Translates UI copy without coupling pure domain rules to the Angular injector. */
export type TheoryTranslate = (key: string, params?: Record<string, string | number>) => string;
