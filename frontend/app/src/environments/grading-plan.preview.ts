export const environment = {
  production: false,
  godMode: true,
  apiUrl: '/api',
  // Professor MCP server address shown by the agent access tutorial; the app never calls it.
  agentMcpServerUrl: 'https://aulaquest-mcp.marketplace-utn.tech/mcp',
  helpFromManual: true,
  // Organization logo (SYS-07). Off until the backend knows the key: the shell keeps the text brand
  // and the settings form hides the logo field.
  organizationLogoEnabled: false,
  // Public OAuth client id of the Google sign-in (not a secret). The backend checks it against the token's
  // audience. Blank keeps the buttons visible but answers "not available".
  googleClientId: '958751134076-h5d4ra88u93ldbnnlchijd5japgglpa9.apps.googleusercontent.com',
  // Custom sounds for notifications and chat events by microservice
  customNotificationSoundsEnabled: true,
  // Local preview ONLY (`npm run dev:grading-plan`): environment.ts with the grading plan on.
  gradingPlanEnabled: true,
  // Same as environment.ts, so the preview compiles against the same Environment shape.
  chestCoinPrizesEnabled: true,
  chestXpPrizesEnabled: true,
  // Mock AI credits template in the publish form while tpi-market keeps `market.ai-credits.enabled`
  // off: the professor can walk the form, nothing is saved. Remove it when that flag is turned on.
  aiCreditsMockEnabled: true,
  variantsEnabled: true,
  courseJsonImportEnabled: true,
  surveyCommentsEnabled: true,
  // "Mi cuaderno" lets the student choose the key (course or own) and the model it answers with.
  // Off until llm-service ships `PUT .../agent/notebook/key` and the `key` choice fields.
  notebookKeyChoiceEnabled: false,
  // Virtual peer code review (VPCR). On in previews, as in environment.ts.
  vpcrEnabled: true,
};
