/** Opt-in, in-memory fixtures for the first challenge creation screen. */
const BASE = '/api/practical-challenge';
const COHORT_ID = '11111111-1111-4111-8111-111111111111';
const COURSE_ID = '22222222-2222-4222-8222-222222222222';

const TYPES = [
  'ALGORITHMS_WITH_AUTOMATIC_TESTS',
  'BUG_FIXING',
  'REFACTORING',
  'BUG_HUNTING',
  'CODE_COMPLETION',
  'SQL_QUERY',
];

function combinations(types, available = true) {
  return types.map(challenge_type => ({
    challenge_type,
    frontend_kind: 'none',
    persistence_kind: 'none',
    available,
    availability_reason: available ? null : 'No hay plantilla base configurada para este tipo.',
  }));
}

function language(
  id,
  code,
  name,
  runtime,
  execution_roles,
  extensions,
  default_file,
  types,
  available,
  reason = null,
) {
  return {
    id,
    version: '1',
    technology: id,
    framework: null,
    runtime,
    supported_roles: ['PROFESSOR', 'STUDENT'],
    execution_roles,
    capabilities: id === 'sql-query' ? ['SQL_QUERY'] : ['ALGORITHMS_WITH_AUTOMATIC_TESTS'],
    available,
    availability_reason: reason,
    language: code,
    display_name: name,
    extensions: available ? extensions : [],
    default_file: available ? default_file : null,
    available_frontend_kinds: available ? ['none'] : [],
    evaluation: available
      ? { applicable_dimensions: [], available_style_checks: [], default_style_checks: [] }
      : null,
    challenge_types: available ? combinations(types) : [],
  };
}

const TECHNOLOGIES = [
  language(
    'java',
    'JAVA',
    'Java',
    'jvm',
    ['BACKEND'],
    ['java'],
    'Main.java',
    TYPES.slice(0, 5),
    true,
  ),
  language(
    'csharp',
    'CSHARP',
    'C#',
    'dotnet',
    ['BACKEND'],
    ['cs'],
    'Program.cs',
    ['ALGORITHMS_WITH_AUTOMATIC_TESTS', 'BUG_HUNTING', 'CODE_COMPLETION'],
    true,
  ),
  // As Practical publishes it: a query, and the inline types where SQL is the file's language.
  language(
    'sql-query',
    'SQL',
    'SQL',
    'h2',
    [],
    ['sql'],
    'query.sql',
    ['SQL_QUERY', 'BUG_HUNTING', 'CODE_COMPLETION'],
    true,
  ),
  language(
    'javascript',
    'JAVASCRIPT',
    'JavaScript',
    'node',
    ['BOTH'],
    ['js'],
    'index.js',
    TYPES.slice(0, 5),
    true,
  ),
  language(
    'typescript',
    'TYPESCRIPT',
    'TypeScript',
    'node',
    ['FRONTEND'],
    ['ts'],
    'index.ts',
    ['ALGORITHMS_WITH_AUTOMATIC_TESTS', 'BUG_HUNTING', 'CODE_COMPLETION'],
    true,
  ),
  {
    id: 'angular',
    version: '1',
    technology: 'typescript',
    framework: 'angular',
    runtime: 'node',
    supported_roles: ['PROFESSOR', 'STUDENT'],
    execution_roles: ['FRONTEND'],
    capabilities: ['FRONTEND'],
    available: true,
    availability_reason: null,
    language: null,
    display_name: 'Angular',
    extensions: [],
    default_file: null,
    available_frontend_kinds: [],
    evaluation: null,
    challenge_types: [],
  },
  {
    id: 'h2',
    version: '1',
    technology: 'h2',
    framework: null,
    runtime: 'jvm',
    supported_roles: ['PROFESSOR', 'STUDENT'],
    execution_roles: [],
    capabilities: ['PERSISTENCE'],
    persistence_kind: 'H2',
    available: true,
    availability_reason: null,
    language: null,
    display_name: 'H2',
    extensions: [],
    default_file: null,
    available_frontend_kinds: [],
    evaluation: null,
    challenge_types: [],
  },
];

const COHORT = {
  id: COHORT_ID,
  course_base_id: COURSE_ID,
  course_base_name: 'Programación IV',
  professor_role: 'PROFESSOR',
  professor_id: '00000000-0000-4000-8000-000000000002',
  status: 'ACTIVE',
  start_date: '2026-08-10',
  end_date: '2026-12-15',
  ai_enabled: false,
  authoring_enabled: true,
};

export function registerCreateChallengePreview(app, { requireSession }) {
  const professor = (req, res) => {
    const user = requireSession(req, res);
    if (!user) return null;
    if (user.role !== 'PROFESSOR') {
      res.status(403).json({ detail: 'Este escenario requiere el usuario PROFESSOR.' });
      return null;
    }
    return user;
  };

  app.get('/api/users/me/capabilities', (req, res) => {
    const user = professor(req, res);
    if (user)
      res.json({
        user_id: user.id,
        organization_id: null,
        version: 1,
        permissions: ['practical-challenge.challenge.write', 'course.cohort.read'],
      });
  });
  app.get('/api/course/course-cohorts/me', (req, res) => {
    if (professor(req, res))
      res.json({ content: [COHORT], page: 0, size: 100, total_elements: 1, total_pages: 1 });
  });
  app.get('/api/course/course-cohorts/:id', (req, res) => {
    if (!professor(req, res)) return;
    if (req.params.id !== COHORT_ID) return res.sendStatus(404);
    res.json(COHORT);
  });
  app.get('/api/engine-challenge/challenges/authoring-parameters', (req, res) => {
    if (professor(req, res))
      res.json({
        max_retries: 4,
        xp_by_difficulty: { easy: 100, medium: 250, hard: 500 },
        xp_by_complexity: { low: 10, medium: 20, high: 30 },
        quality_variation_percent: 15,
        ai_adjustment_percent: 20,
        versions: { 'PAR-13': 3 },
      });
  });
  app.get(`${BASE}/technology-catalog`, (req, res) => {
    if (professor(req, res)) res.json({ catalog_version: 1, technologies: TECHNOLOGIES });
  });
  // The course needs a roadmap to hold the new challenge: two units, one reading and one challenge,
  // so the wizard can place the node. Only what the authoring step reads.
  app.get('/api/roadmap/courses/:cohortId', (req, res) => {
    if (!professor(req, res)) return;
    res.json({
      data: {
        id: 'roadmap-preview',
        course_id: req.params.cohortId,
        archived: false,
        sections: [
          {
            id: 'section-1',
            name: 'Unidad 1',
            sort_order: 1,
            biome: 'MEADOW',
            nodes: [
              { id: 'node-1', type: 'CONTENT', name: 'Lectura', sort_order: 1, mandatory: true },
            ],
          },
          { id: 'section-2', name: 'Unidad 2', sort_order: 2, nodes: [] },
        ],
      },
    });
  });
  app.post(`${BASE}/technology-catalog/composition`, (req, res) => {
    if (!professor(req, res)) return;
    const selection = TECHNOLOGIES.filter(item => req.body?.technologies?.includes(item.id)).map(
      item => item.id,
    );
    const primary = TECHNOLOGIES.find(item => selection.includes(item.id) && item.language);
    const unavailable = TECHNOLOGIES.find(item => selection.includes(item.id) && !item.available);
    const status = unavailable ? 'UNSUPPORTED' : primary ? 'RESOLVED' : 'NEEDS_CLARIFICATION';
    const frontend = selection.includes('angular')
      ? 'ANGULAR'
      : selection.includes('typescript')
        ? 'TYPESCRIPT'
        : selection.includes('javascript')
          ? 'JAVASCRIPT'
          : 'none';
    res.json({
      catalog_version: 1,
      selection,
      status,
      language: status === 'RESOLVED' ? primary.language : null,
      frontend_kind: frontend,
      composition_version: status === 'RESOLVED' ? 1 : null,
      persistence_kind: selection.includes('h2') ? 'H2' : null,
      execution_function: req.body?.execution_function ?? null,
      components:
        status === 'RESOLVED'
          ? selection.map(id => ({
              technology: id,
              role: id === 'h2' ? 'PERSISTENCE' : 'BACKEND',
              runtime: TECHNOLOGIES.find(item => item.id === id).runtime,
            }))
          : [],
      questions:
        status === 'NEEDS_CLARIFICATION'
          ? [
              {
                id: 'backend',
                technologies: selection,
                options: ['java'],
                reason: 'Elegí un lenguaje principal.',
              },
            ]
          : [],
      unsupported_reason: unavailable?.availability_reason ?? null,
      message: null,
    });
  });
  app.get(`${BASE}/technology-catalog/composition-capabilities`, (req, res) => {
    if (professor(req, res))
      res.json({
        catalog_version: 1,
        document_version: 1,
        max_components: 3,
        publication: 'preview',
        capabilities: [],
        // Backend shape: a sibling of `capabilities`, omitted entirely when there is none.
        // Same combinations as the stack contract: Spring Boot and ASP.NET Core, with and without
        // their in-process database, and no stack at all for the other technologies.
        web_stacks: [
          {
            stack_id: 'spring-boot',
            technology_id: 'java',
            framework: 'spring_boot',
            persistence: null,
            mode: 'HTTP_SERVICE',
            available: true,
          },
          {
            stack_id: 'spring-boot-jpa-h2',
            technology_id: 'java',
            framework: 'spring_boot',
            persistence: 'jpa_h2',
            mode: 'HTTP_SERVICE',
            available: true,
          },
          {
            stack_id: 'aspnet-core',
            technology_id: 'csharp',
            framework: 'aspnet_core',
            persistence: null,
            mode: 'HTTP_SERVICE',
            available: true,
          },
          {
            stack_id: 'aspnet-core-efcore-sqlite',
            technology_id: 'csharp',
            framework: 'aspnet_core',
            persistence: 'efcore_sqlite',
            mode: 'HTTP_SERVICE',
            available: true,
          },
        ],
      });
  });
}
