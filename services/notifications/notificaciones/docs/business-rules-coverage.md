# el equipo del módulo — Business rules coverage (T12)

Traceability of every business rule (BR-XX) defined in el equipo del módulo-T01..T11 to at least one automated
test. Test names use the form `ClassName#method`.

Run the whole suite (tests + Checkstyle + PMD + JaCoCo gate):

```bash
mvn -B verify --file notificaciones/pom.xml
```

CI runs the same command on every pull request to `main`/`release/**`
(`.github/workflows/verify.yml`), so a regression fails the build.

## Traceability matrix

| Rule | Task | Rule summary | Covering test(s) |
| --- | --- | --- | --- |
| BR-01 | T01 | templateId required, unique, immutable | `NotificationTemplateTest#shouldRejectBlankTemplateId`, `NotificationTemplateTest#shouldRejectTemplateIdWithInvalidCharacters` |
| BR-02 | T01 | Exactly one event type per template | `NotificationTemplateMapperTest#roundTripKeepsEveryField` |
| BR-03 | T01 | title ≤ 120, body ≤ 500 | `NotificationTemplateTest#shouldRejectTitleLongerThan120Characters`, `NotificationTemplateTest#shouldRejectBodyLongerThan500Characters` |
| BR-04 | T01 | Required vs. fallback variable | `NotificationTemplateTest#shouldRejectVariableBothRequiredAndWithFallback`, `NotificationTemplateTest#shouldAllowFallbackForVariableNotRequired` |
| BR-05 | T01 | Only APROBADA templates are usable | `NotificationTemplateTest#onlyApprovedTemplatesAreUsable`, `NotificationTemplateEngineTest#shouldReturnNotFoundWhenTemplateIsNotApproved` |
| BR-06 | T01 | Editing approved creates a new draft version | `NotificationTemplateTest#editingApprovedTemplateCreatesNewDraftVersion` |
| BR-07 | T01 | Variable names snake_case and unique | `NotificationTemplateTest#shouldRejectVariableNotInSnakeCase`, `NotificationTemplateTest#shouldRejectDuplicateVariablesInSameTemplate` |
| BR-01 | T02 | (template_id, version) unique | `NotificationTemplateRepositoryIntegrationTest#migrationV4IsAppliedWithPrimaryKeyAndPartialUniqueIndex`, `NotificationTemplateIdTest#differentWhenAnyComponentDiffers` |
| BR-02 | T02 | At most one APROBADA per event type | `NotificationTemplateRepositoryIntegrationTest#findApprovedByEventTypeReturnsOnlyTheApprovedVersion`, `NotificationTemplateRepositoryIntegrationTest#databaseRejectsASecondApprovedTemplateForTheSameEventType` |
| BR-03 | T02 | Persisted version content is immutable | `TemplateVersioningPersistenceTest#editingAnApprovedTemplateKeepsThePreviousVersionContent` |
| BR-01 | T03 | Balanced placeholder delimiters | `TemplateSyntaxValidatorTest#unclosedPlaceholderIsRejectedWithItsPosition`, `TemplateSyntaxValidatorTest#nestedPlaceholderIsRejected`, `TemplateSyntaxValidatorTest#closingWithoutOpeningIsRejected` |
| BR-02 | T03 | Referenced variable must be declared | `TemplateSyntaxValidatorTest#undeclaredVariableIsRejected` |
| BR-03 | T03 | Declared but unused variable is only a warning | `TemplateSyntaxValidatorTest#declaredButUnusedVariableIsOnlyAWarning` |
| BR-01 | T04 | Resolution by key, never a branch per event | `EngineResolutionArchitectureTest#engineMustNotDependOnTheRepository`, `EngineResolutionArchitectureTest#engineResolvesThroughTheResolverPort` |
| BR-02 | T04 | Missing/invalid variable falls back | `NotificationTemplateEngineTest#shouldApplyFallbackWhenVariableIsNull`, `NotificationTemplateEngineTest#shouldApplyFallbackWhenTypeMismatchOccurs` |
| BR-03 | T04 | Surplus payload fields are ignored | `NotificationTemplateEngineTest#shouldIgnoreSurplusFieldsInPayloadWithoutError` |
| BR-04 | T04 | Every value is sanitized before insertion | `NotificationTemplateEngineTest#shouldVerifyAllInsertionPathsPassThroughSanitizer` |
| BR-05 | T04 | No approved template ⇒ result, not exception | `NotificationTemplateEngineTest#shouldReturnNotFoundWhenNoApprovedTemplateExists` |
| BR-01 | T05 | Payload values are sanitized | `TemplateVariableSanitizerTest#shouldNeutralizeScriptTagInjection`, `TemplateVariableSanitizerTest#shouldNeutralizeInlineEventHandlers`, `TemplateVariableSanitizerTest#shouldNeutralizeDangerousPseudoprotocols` |
| BR-02 | T05 | Sanitization keeps the text readable | `TemplateVariableSanitizerTest#shouldNotAlterCleanText`, `TemplateVariableSanitizerTest#shouldPreserveLegitimateWordJavascript` |
| BR-03 | T05 | No path inserts without sanitizing | `NotificationTemplateEngineTest#shouldVerifyAllInsertionPathsPassThroughSanitizer` |
| BR-01 | T06 | Each variable has a type (STRING default) | `NotificationTemplateTest#variablesWithoutDeclaredTypeAreStrings`, `VariableTypeCoercerTest#templateWithoutDeclaredTypesRendersValuesExactlyAsBefore` |
| BR-02 | T06 | Type mismatch falls back | `VariableTypeCoercerTest#unparseableDateFallsBackWithoutThrowing`, `NotificationTemplateEngineTest#shouldApplyFallbackWhenTypeMismatchOccurs` |
| BR-03 | T06 | Type validation never throws | `VariableTypeCoercerTest#nullValueOrTypeIsEmpty`, `VariableTypeCoercerTest#nonDateValuesAreRejected` |
| BR-01 | T07 | Invalid registration persists nothing | `NotificationTemplateAdminControllerTest#createWithInvalidSyntaxReturnsStructuredErrors`, `NotificationTemplateAdminServiceTest#createRejectsATemplateWithBrokenPlaceholders` |
| BR-02 | T07 | Editing approved never modifies the version in use | `NotificationTemplateAdminServiceTest#updateOfAnApprovedTemplateCreatesANewDraftVersion` |
| BR-03 | T07 | Approving leaves at most one APROBADA per event type | `NotificationTemplateAdminServiceTest#approveDeprecatesTheCurrentVersionAndApprovesTheDraft`, `NotificationTemplateRepositoryIntegrationTest#databaseRejectsASecondApprovedTemplateForTheSameEventType` |
| BR-01 | T08 | No template never returns 5xx | `NotificationRenderInternalControllerTest#shouldReturn200WithNotFoundIndicatorWhenNoTemplate` |
| BR-02 | T08 | Internal, service-authenticated callers only | `NotificationRenderInternalSecurityTest#rejectsAnonymousRequests`, `NotificationRenderInternalSecurityTest#rejectsUserEvenWithAdminRole`, `NotificationRenderInternalSecurityTest#rejectsUserWithStudentRole`, `NotificationRenderInternalSecurityTest#allowsServiceCallerAndRendersSuccessfully` |
| BR-01 | T09 | Only ADMIN (or authorized processes) can manage templates | `NotificationTemplateAdminSecurityTest#rejectsAUserWithoutTheAdminRole`, `NotificationTemplateAdminSecurityTest#rejectsAServiceToken`, `NotificationTemplateAdminSecurityTest#allowsAnAdminToCreateATemplate` |
| BR-02 | T09 | Forbidden variable names are rejected | `TemplateSyntaxValidatorTest#variableMatchingAForbiddenTermIsRejected`, `TemplateSyntaxValidatorTest#forbiddenTermInAFallbackVariableIsRejected` |
| BR-03 | T09 | The acting admin is recorded | `NotificationTemplateAdminSecurityTest#allowsAnAdminToCreateATemplate` |
| BR-01 | T10 | After approval the next render uses the new version | `NotificationTemplateAdminServiceTest#approveDeprecatesTheCurrentVersionAndApprovesTheDraft`, `TemplateVersioningPersistenceTest#renderingUsesTheNewlyApprovedVersionAfterAnEdit` |
| BR-02 | T10 | A cache miss resolves from the repository | `CachedApprovedTemplateResolverTest#fallsBackToTheRepositoryAndRepopulatesOnMiss` |
| BR-03 | T10 | Every cache entry carries a TTL (backup) | `ApprovedTemplateCacheServiceTest#putWritesJsonWithConfiguredTtl`, `ApprovedTemplateCacheServiceTest#getReturnsEmptyAndSwallowsConnectionFailure` |
| BR-01 | T11 | Every discrepancy emits exactly one WARN | `TemplateDiscrepancyIntegrationTest#shouldLogFallbackAppliedWhenVariableIsNull`, `TemplateDiscrepancyIntegrationTest#shouldLogTipoInvalidoWhenCoercionFails`, `TemplateDiscrepancyIntegrationTest#shouldLogCampoSobranteForSurplusPayloadFields`, `TemplateDiscrepancyIntegrationTest#shouldDeduplicateLoggingWhenVariableAppearsInBothTitleAndBody` |
| BR-02 | T11 | A clean event emits no warning | `TemplateDiscrepancyIntegrationTest#shouldNotEmitAnyWarnLogForCleanEvent` |

## Bounded load tests

| Scope | Test | Budget |
| --- | --- | --- |
| T04 render | `NotificationTemplateEngineTest#shouldMeetHighThroughputAndLowLatencyBenchmark` | 2000 renders, average < 20 ms and < 2 ms per render (> 500 ops/s) |
| T05 sanitize | `TemplateVariableSanitizerTest#shouldMeetHighThroughputRequirement` | 20000 sanitizations < 500 ms (> 500 ops/s) |
| T10 cache path | `CachedApprovedTemplateResolverPerformanceTest#cacheHitsAreServedWithoutDatabaseRoundTripsWithinBudget` | 5000 cache hits < 500 ms and zero repository calls |

No coverage gap is currently open: every BR-XX of el equipo del módulo-T01..T11 has at least one automated test
that runs in CI (the H2-based end-to-end tests run without Docker; the PostgreSQL integration
tests are skipped when Docker is unavailable).
