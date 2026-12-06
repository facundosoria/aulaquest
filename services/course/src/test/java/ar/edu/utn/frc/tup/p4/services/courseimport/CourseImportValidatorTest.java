package ar.edu.utn.frc.tup.p4.services.courseimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Unit;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportViolationDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CourseImportValidatorTest {

    private static final String NAME_PATH = "units[0].name";
    private static final String HTML_MESSAGE = "must be plain text, HTML is not accepted";
    private static final LocalDate TODAY = LocalDate.of(2026, 1, 1);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String STARTER_PATH = "src/main/java/ar/edu/utn/Main.java";
    private static final String VISIBLE_PATH = "src/test/java/ar/edu/utn/visible/VisibleTest.java";
    private static final String HIDDEN_PATH = "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java";
    private static final String STARTER = file(STARTER_PATH, "package ar.edu.utn;public class Main {}");
    private static final String VISIBLE =
            file(VISIBLE_PATH, "package ar.edu.utn.visible;class VisibleTest { @Test void t() {} }");
    private static final String HIDDEN =
            file(HIDDEN_PATH, "package ar.edu.utn.hidden;class HiddenTest { @Test void t() {} }");
    private static final String VALID_TEMPLATE = template(STARTER, VISIBLE, HIDDEN);
    /** Path of the template of the practical challenge of the base document (the second challenge). */
    private static final String TEMPLATE = "units[0].challenges[1].template";
    private static final String INVALID_PATH = "COURSE_IMPORT_PRACTICAL_TEMPLATE_INVALID_PATH";
    private static final String INVALID_CONTENT = "COURSE_IMPORT_PRACTICAL_TEMPLATE_INVALID_CONTENT";
    private static final String TOO_MANY = "COURSE_IMPORT_PRACTICAL_TEMPLATE_TOO_MANY_FILES";

    /** A document with no violations: one unit, one section, two materials, one quiz, two challenges. */
    private static final String BASE = "{\"format\":\"tpi.course-create/v1\","
            + "\"subject\":{\"id\":\"5f0c7a2e-1d3e-4f56-8a9b-0c1d2e3f4a5b\"},"
            + "\"cohort\":{\"display_name\":\"Prog IV 2027\",\"start_date\":\"2027-03-01\",\"end_date\":\"2027-07-01\","
            + "\"modality\":\"VIRTUAL\",\"visibility\":\"PUBLIC\",\"start_time\":\"08:00\",\"end_time\":\"10:00\","
            + "\"max_students\":30,\"color\":\"#1A2B3C\",\"professors\":[\"usuario14@example.com\"],\"tags\":[\"java\"],"
            + "\"ai_enabled\":false},"
            + "\"units\":[{\"ref\":\"u1\",\"name\":\"Unit one\",\"sections\":[{\"ref\":\"s1\",\"name\":\"Section one\","
            + "\"materials\":[{\"ref\":\"m1\",\"type\":\"LINK\",\"title\":\"Guide\",\"url\":\"https://spring.io\"}],"
            + "\"quizzes\":[{\"ref\":\"qz1\",\"title\":\"Quiz\",\"questions\":[{\"text\":\"2+2?\",\"options\":"
            + "[{\"text\":\"4\",\"correct\":true},{\"text\":\"5\",\"correct\":false}]}]}]}],"
            + "\"challenges\":[{\"ref\":\"d1\",\"type\":\"THEORETICAL\",\"title\":\"Quiz U1\",\"difficulty\":\"BASIC\","
            + "\"retries\":2,\"approval_threshold\":60,\"questions\":[{\"ref\":\"q1\",\"type\":\"NUMERIC\","
            + "\"statement\":\"x?\",\"answer\":4,\"tolerance\":0.5}]},"
            + "{\"ref\":\"d2\",\"type\":\"PRACTICAL\",\"title\":\"Tasks API\",\"difficulty\":\"MEDIUM\",\"retries\":0,"
            + "\"approval_threshold\":60,\"statement\":\"Build\",\"language\":\"JAVA\"}]}]}";

    private static List<CourseImportViolationDto> validateUnitName(String name) {
        Unit unit = new Unit("u1", name, null, null, List.of(), List.of());
        CourseImportPayloadDto payload = new CourseImportPayloadDto("tpi.course-create/v1", null, null,
                UUID.randomUUID(), null, List.of(unit));
        return CourseImportValidator.validate(payload, LocalDate.of(2026, 1, 1));
    }

    private static boolean rejectedAsHtml(String name) {
        return validateUnitName(name).stream()
                .anyMatch(v -> NAME_PATH.equals(v.path()) && HTML_MESSAGE.equals(v.message()));
    }

    private static List<CourseImportViolationDto> check(String json) throws Exception {
        return CourseImportValidator.validate(JSON.readValue(json, CourseImportPayloadDto.class), TODAY);
    }

    /** The base document with one replacement; the target text must exist, so no edit is silently a no-op. */
    private static String edit(String from, String to) {
        assertThat(BASE).contains(from);
        return BASE.replace(from, to);
    }

    /** The violation with this code at this path; fails when there is none. */
    private static CourseImportViolationDto find(String json, String code, String path) throws Exception {
        List<CourseImportViolationDto> all = check(json);
        return all.stream().filter(v -> code.equals(v.code()) && path.equals(v.path())).findFirst()
                .orElseThrow(() -> new AssertionError("no " + code + " at " + path + " in " + all));
    }

    @ParameterizedTest
    @ValueSource(strings = {"List<Object>", "Optional<Button>", "Map<A>", "Pair<I>", "List<Input>", "Map<K, V>",
        "a < b", "List<String>"})
    void genericsInPlainTextAreAccepted(String text) {
        assertThat(rejectedAsHtml(text)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"<script>x</script>", "texto <b>x</b>", "texto<b>x</b>", "x<script>alert(1)</script>",
        "a<img src=x onerror=1>", "x<br/>", "<A HREF=x>", "<!-- x -->", "<!doctype html>", "</div>",
        "List<object>"})
    void realHtmlIsRejected(String text) {
        assertThat(rejectedAsHtml(text)).isTrue();
    }

    @Test
    void theBaseDocumentIsValid() throws Exception {
        assertThat(check(BASE)).isEmpty();
    }

    @Test
    void aMissingOrEmptyUnitsKeyIsValid() throws Exception {
        CourseImportPayloadDto base = JSON.readValue(BASE, CourseImportPayloadDto.class);
        CourseImportPayloadDto absent = new CourseImportPayloadDto(base.format(), base.schemaVersion(),
                base.subject(), base.courseBaseId(), base.cohort(), null);
        CourseImportPayloadDto empty = new CourseImportPayloadDto(base.format(), base.schemaVersion(),
                base.subject(), base.courseBaseId(), base.cohort(), List.of());

        assertThat(CourseImportValidator.validate(absent, TODAY)).isEmpty();
        assertThat(CourseImportValidator.validate(empty, TODAY)).isEmpty();
    }

    @Test
    void challengeLivesPolicyIsOptionalAndMustBeAKnownValue() throws Exception {
        String anchor = "\"difficulty\":\"MEDIUM\"";
        assertThat(check(BASE)).isEmpty();
        for (String value : List.of("STANDARD", "RECOVERY", "LLM")) {
            assertThat(check(edit(anchor, anchor + ",\"lives_policy\":\"" + value + "\""))).isEmpty();
        }
        find(edit(anchor, anchor + ",\"lives_policy\":\"FREE\""), "COURSE_IMPORT_INVALID_ENUM",
                "units[0].challenges[1].lives_policy");
    }

    @Test
    void cohortBiomesAreOptionalAndMustBeKnownDistinctAndNotEmpty() throws Exception {
        String anchor = "\"ai_enabled\":false";
        assertThat(check(BASE)).isEmpty();
        assertThat(check(edit(anchor, anchor + ",\"biomes\":[\"MEADOW\",\"PIRATE_ISLAND\"]"))).isEmpty();

        find(edit(anchor, anchor + ",\"biomes\":[\"MEADOW\",\"ATLANTIS\"]"),
                "COURSE_IMPORT_INVALID_ENUM", "cohort.biomes[1]");
        find(edit(anchor, anchor + ",\"biomes\":[\"MEADOW\",\"MEADOW\"]"),
                "COURSE_IMPORT_INVALID", "cohort.biomes[1]");
        find(edit(anchor, anchor + ",\"biomes\":[]"), "COURSE_IMPORT_REQUIRED", "cohort.biomes");
    }

    @Test
    void visibilityTagsProfessorsAndAiAreOptionalBecauseTheFrontendDefaultsThem() throws Exception {
        String withoutDefaults = edit(",\"professors\":[\"usuario14@example.com\"],\"tags\":[\"java\"],\"ai_enabled\":false",
                "");
        assertThat(check(withoutDefaults)).isEmpty();
        assertThat(check(edit("\"visibility\":\"PUBLIC\",", ""))).isEmpty();
    }

    @Test
    void displayNameIsRequiredAndLimited() throws Exception {
        assertThat(find(edit("\"display_name\":\"Prog IV 2027\",", ""), "COURSE_IMPORT_REQUIRED",
                "cohort.display_name")).isNotNull();
        assertThat(find(edit("\"display_name\":\"Prog IV 2027\"", "\"display_name\":\"   \""), "COURSE_IMPORT_REQUIRED",
                "cohort.display_name")).isNotNull();
        assertThat(find(edit("Prog IV 2027", "a".repeat(101)), "COURSE_IMPORT_TOO_LONG", "cohort.display_name")
                .params()).containsOnly(entry("max", 100));
    }

    @Test
    void modalityIsRequiredAndMustBeAKnownValue() throws Exception {
        assertThat(find(edit("\"modality\":\"VIRTUAL\",", ""), "COURSE_IMPORT_REQUIRED", "cohort.modality"))
                .isNotNull();
        assertThat(find(edit("\"modality\":\"VIRTUAL\"", "\"modality\":\"FOO\""), "COURSE_IMPORT_INVALID_ENUM",
                "cohort.modality")).isNotNull();
    }

    @Test
    void professorEmailsAreChecked() throws Exception {
        assertThat(find(edit("\"usuario14@example.com\"", "\"foo\""), "COURSE_IMPORT_INVALID_EMAIL",
                "cohort.professors[0]")).isNotNull();
    }

    @Test
    void colorMustBeHexRrggbb() throws Exception {
        assertThat(find(edit("\"#1A2B3C\"", "\"#12345\""), "COURSE_IMPORT_INVALID_COLOR", "cohort.color"))
                .isNotNull();
        assertThat(check(edit("\"#1A2B3C\"", "\"#abcdef\""))).isEmpty();
    }

    @Test
    void endTimeMustBeAfterStartTime() throws Exception {
        assertThat(find(edit("\"end_time\":\"10:00\"", "\"end_time\":\"07:00\""), "COURSE_IMPORT_DATE_ORDER",
                "cohort.end_time")).isNotNull();
        assertThat(find(edit("\"end_time\":\"10:00\"", "\"end_time\":\"08:00\""), "COURSE_IMPORT_DATE_ORDER",
                "cohort.end_time")).isNotNull();
        assertThat(find(edit("\"start_time\":\"08:00\"", "\"start_time\":\"25:00\""), "COURSE_IMPORT_INVALID_TIME",
                "cohort.start_time")).isNotNull();
    }

    @Test
    void endDateMustBeAfterStartDateAndDatesMustExist() throws Exception {
        assertThat(find(edit("\"end_date\":\"2027-07-01\"", "\"end_date\":\"2027-02-01\""), "COURSE_IMPORT_DATE_ORDER",
                "cohort.end_date")).isNotNull();
        assertThat(find(edit("\"start_date\":\"2027-03-01\"", "\"start_date\":\"2027-02-30\""),
                "COURSE_IMPORT_INVALID_DATE", "cohort.start_date")).isNotNull();
    }

    @Test
    void enrollmentDeadlineMustNotBeBeforeEnrollmentStart() throws Exception {
        String json = edit("\"color\":\"#1A2B3C\"", "\"color\":\"#1A2B3C\",\"enrollment_start_date\":\"2027-03-10\","
                + "\"enrollment_deadline\":\"2027-03-05\"");
        assertThat(find(json, "COURSE_IMPORT_DATE_ORDER", "cohort.enrollment_deadline")).isNotNull();
    }

    @Test
    void aStartDateBeforeTodayIsDateInPastNotInvalid() throws Exception {
        CourseImportViolationDto past = find(edit("\"start_date\":\"2027-03-01\"", "\"start_date\":\"2025-12-31\""),
                "COURSE_IMPORT_DATE_IN_PAST", "cohort.start_date");
        assertThat(past.code()).isEqualTo("COURSE_IMPORT_DATE_IN_PAST");
        assertThat(check(edit("\"start_date\":\"2027-03-01\"", "\"start_date\":\"2026-01-01\""))).isEmpty();
    }

    @Test
    void dateOrderNamesTheFieldItIsRelatedTo() throws Exception {
        assertThat(find(edit("\"end_date\":\"2027-07-01\"", "\"end_date\":\"2027-02-01\""), "COURSE_IMPORT_DATE_ORDER",
                "cohort.end_date").params()).containsOnly(entry("field", "start_date"));
        assertThat(find(edit("\"end_time\":\"10:00\"", "\"end_time\":\"07:00\""), "COURSE_IMPORT_DATE_ORDER",
                "cohort.end_time").params()).containsOnly(entry("field", "start_time"));
        assertThat(find(edit("\"color\":\"#1A2B3C\"", "\"color\":\"#1A2B3C\",\"enrollment_start_date\":\"2027-03-10\","
                + "\"enrollment_deadline\":\"2027-03-05\""), "COURSE_IMPORT_DATE_ORDER", "cohort.enrollment_deadline")
                .params()).containsOnly(entry("field", "enrollment_start_date"));
        assertThat(find(edit("\"color\":\"#1A2B3C\"", "\"color\":\"#1A2B3C\",\"enrollment_deadline\":\"2027-08-01\""),
                "COURSE_IMPORT_DATE_ORDER", "cohort.enrollment_deadline").params())
                .containsOnly(entry("field", "end_date"));
    }

    @Test
    void maxStudentsIsBetweenOneAndTheLimit() throws Exception {
        assertThat(find(edit("\"max_students\":30", "\"max_students\":0"), "COURSE_IMPORT_OUT_OF_RANGE",
                "cohort.max_students").params()).containsOnly(entry("min", 1), entry("max", 350));
        assertThat(find(edit("\"max_students\":30", "\"max_students\":351"), "COURSE_IMPORT_OUT_OF_RANGE",
                "cohort.max_students")).isNotNull();
    }

    @Test
    void shortUnitAndChallengeTitlesAreAcceptedButBlankOnesAreNot() throws Exception {
        assertThat(check(edit("\"name\":\"Unit one\"", "\"name\":\"U\""))).isEmpty();
        assertThat(check(edit("\"title\":\"Quiz U1\"", "\"title\":\"Q1\""))).isEmpty();
        assertThat(find(edit("\"name\":\"Unit one\"", "\"name\":\" \""), "COURSE_IMPORT_REQUIRED",
                NAME_PATH)).isNotNull();
    }

    @Test
    void challengeDifficultyIsRequiredAndMustBeKnown() throws Exception {
        assertThat(find(edit("\"difficulty\":\"BASIC\",", ""), "COURSE_IMPORT_REQUIRED",
                "units[0].challenges[0].difficulty")).isNotNull();
        assertThat(find(edit("\"difficulty\":\"BASIC\"", "\"difficulty\":\"EASY\""), "COURSE_IMPORT_INVALID_ENUM",
                "units[0].challenges[0].difficulty")).isNotNull();
    }

    @Test
    void retriesAreRequiredAndNotNegative() throws Exception {
        assertThat(find(edit("\"retries\":2,", ""), "COURSE_IMPORT_REQUIRED", "units[0].challenges[0].retries"))
                .isNotNull();
        assertThat(find(edit("\"retries\":2", "\"retries\":-1"), "COURSE_IMPORT_OUT_OF_RANGE",
                "units[0].challenges[0].retries").params()).containsOnly(entry("min", 0));
    }

    @Test
    void approvalThresholdIsRequiredAndBetweenZeroAndOneHundred() throws Exception {
        assertThat(find(edit("\"approval_threshold\":60,\"questions\"", "\"questions\""), "COURSE_IMPORT_REQUIRED",
                "units[0].challenges[0].approval_threshold")).isNotNull();
        assertThat(find(edit("\"approval_threshold\":60,\"questions\"", "\"approval_threshold\":101,\"questions\""),
                "COURSE_IMPORT_OUT_OF_RANGE", "units[0].challenges[0].approval_threshold").params())
                .containsOnly(entry("min", 0), entry("max", 100));
    }

    @Test
    void aPracticalChallengeNeedsALanguage() throws Exception {
        assertThat(find(edit(",\"language\":\"JAVA\"", ""), "COURSE_IMPORT_REQUIRED",
                "units[0].challenges[1].language")).isNotNull();
    }

    @Test
    void aTheoreticalChallengeNeedsQuestions() throws Exception {
        String json = edit("\"questions\":[{\"ref\":\"q1\",\"type\":\"NUMERIC\",\"statement\":\"x?\",\"answer\":4,"
                + "\"tolerance\":0.5}]", "\"questions\":[]");
        assertThat(find(json, "COURSE_IMPORT_MISSING_QUESTIONS", "units[0].challenges[0].questions")).isNotNull();
    }

    @Test
    void numericAnswerAndToleranceMustBeNumbers() throws Exception {
        assertThat(find(edit("\"answer\":4,", ""), "COURSE_IMPORT_REQUIRED",
                "units[0].challenges[0].questions[0].answer")).isNotNull();
        assertThat(find(edit("\"answer\":4", "\"answer\":\"4\""), "COURSE_IMPORT_INVALID_TYPE",
                "units[0].challenges[0].questions[0].answer")).isNotNull();
        assertThat(check(edit("\"answer\":4", "\"answer\":4.5"))).isEmpty();
        assertThat(find(edit("\"tolerance\":0.5", "\"tolerance\":\"x\""), "COURSE_IMPORT_INVALID_TYPE",
                "units[0].challenges[0].questions[0].tolerance")).isNotNull();
        assertThat(find(edit("\"tolerance\":0.5", "\"tolerance\":-1"), "COURSE_IMPORT_OUT_OF_RANGE",
                "units[0].challenges[0].questions[0].tolerance").params()).containsOnly(entry("min", 0));
    }

    @Test
    void quizQuestionsNeedOptionsAndACorrectOne() throws Exception {
        String options = "units[0].sections[0].quizzes[0].questions[0].options";
        assertThat(find(edit("{\"text\":\"4\",\"correct\":true}", "{\"text\":\"4\",\"correct\":false}"),
                "COURSE_IMPORT_MISSING_CORRECT_OPTION", options)).isNotNull();
        assertThat(find(edit(",{\"text\":\"5\",\"correct\":false}", ""), "COURSE_IMPORT_REQUIRED", options))
                .isNotNull();
        StringBuilder many = new StringBuilder("{\"text\":\"4\",\"correct\":true}");
        for (int i = 0; i < 10; i++) {
            many.append(",{\"text\":\"o").append(i).append("\",\"correct\":false}");
        }
        assertThat(find(edit("{\"text\":\"4\",\"correct\":true},{\"text\":\"5\",\"correct\":false}", many.toString()),
                "COURSE_IMPORT_LIMIT_EXCEEDED", options).params()).containsOnly(entry("max", 10));
        assertThat(find(edit("{\"text\":\"2+2?\",\"options\":[{\"text\":\"4\",\"correct\":true},"
                + "{\"text\":\"5\",\"correct\":false}]}", ""), "COURSE_IMPORT_REQUIRED",
                "units[0].sections[0].quizzes[0].questions")).isNotNull();
    }

    @Test
    void materialUrlIsLimitedTo2048Characters() throws Exception {
        String prefix = "https://a.com/";
        assertThat(check(edit("https://spring.io", prefix + "a".repeat(2048 - prefix.length())))).isEmpty();
        assertThat(find(edit("https://spring.io", prefix + "a".repeat(2049 - prefix.length())),
                "COURSE_IMPORT_INVALID_URL", "units[0].sections[0].materials[0].url")).isNotNull();
    }

    @Test
    void materialTitleIsRequired() throws Exception {
        assertThat(find(edit("\"title\":\"Guide\"", "\"title\":\" \""), "COURSE_IMPORT_REQUIRED",
                "units[0].sections[0].materials[0].title")).isNotNull();
    }

    @Test
    void htmlInAStructuredTextIsReportedWithItsOwnCode() throws Exception {
        assertThat(find(edit("\"title\":\"Quiz\"", "\"title\":\"<b>Quiz</b>\""), "COURSE_IMPORT_HTML_NOT_ALLOWED",
                "units[0].sections[0].quizzes[0].title")).isNotNull();
    }

    @Test
    void genericTypeNamesAreNotHtmlInACourseTitle() throws Exception {
        assertThat(check(edit("\"title\":\"Quiz U1\"", "\"title\":\"List<Object>\""))).isEmpty();
    }

    @Test
    void aTitleOfTwoCharactersIsRejectedWithTheCodeNotTheGenericOne() throws Exception {
        assertThat(check(edit("\"title\":\"Quiz U1\"", "\"title\":\"Q1\"")).stream()
                .map(CourseImportViolationDto::code)).doesNotContain("COURSE_IMPORT_INVALID");
    }

    /** The values are JSON text: the escape of NUL written in the document, for instance. */
    @ParameterizedTest
    @ValueSource(strings = {"Unit\\u0000one", "Unit\\u0008one", "Unit\\u000Bone", "Unit\\u000Cone", "Unit\\u001Fone",
        "Unit\\u007Fone", "Unit\\ud800one", "Unit\\udc00one", "Unit\\ud800\\u0041", "Unit\\ud83d\\ude00\\udc00"})
    void controlCharactersAndLoneSurrogatesAreRejectedInNames(String name) throws Exception {
        assertThat(find(edit("\"name\":\"Unit one\"", "\"name\":\"" + name + "\""),
                "COURSE_IMPORT_INVALID_CHARACTERS", "units[0].name")).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Unit\\tone", "Unit\\none\\n", "Unit\\rone", "Unit \\ud83d\\ude00", "Unit\\ud83d\\ude00x"})
    void tabNewlineCarriageReturnAndEmojiPairsAreAccepted(String name) throws Exception {
        assertThat(check(edit("\"name\":\"Unit one\"", "\"name\":\"" + name + "\""))).isEmpty();
    }

    @Test
    void controlCharactersAreRejectedInUrlsTagsProfessorsAndLanguages() throws Exception {
        assertThat(find(edit("https://spring.io", "https://spring\\u0000.io"), "COURSE_IMPORT_INVALID_CHARACTERS",
                "units[0].sections[0].materials[0].url")).isNotNull();
        assertThat(find(edit("\"tags\":[\"java\"]", "\"tags\":[\"ja\\u0001va\"]"), "COURSE_IMPORT_INVALID_CHARACTERS",
                "cohort.tags[0]")).isNotNull();
        assertThat(find(edit("\"usuario14@example.com\"", "\"ana@utn\\u0000.edu.ar\""), "COURSE_IMPORT_INVALID_CHARACTERS",
                "cohort.professors[0]")).isNotNull();
        assertThat(find(edit("\"language\":\"JAVA\"", "\"language\":\"JA\\u0000VA\""), "COURSE_IMPORT_INVALID_CHARACTERS",
                "units[0].challenges[1].language")).isNotNull();
    }

    @Test
    void controlCharactersAreRejectedInFreeFormAnswers() throws Exception {
        assertThat(find(edit("\"answer\":4", "\"answer\":{\"k\":\"a\\ud800\"}"), "COURSE_IMPORT_INVALID_CHARACTERS",
                "units[0].challenges[0].questions[0].answer.k")).isNotNull();
    }

    /** The NUMERIC question of the base document turned into a multiple-choice one with these options. */
    private static String multipleChoice(String options) {
        return edit("\"type\":\"NUMERIC\",\"statement\":\"x?\",\"answer\":4,\"tolerance\":0.5",
                "\"type\":\"MULTIPLE_CHOICE\",\"statement\":\"x?\",\"options\":[" + options + "]");
    }

    @Test
    void aMultipleChoiceOptionThatRepeatsAnEarlierOneIsRejected() throws Exception {
        String repeated = multipleChoice("{\"text\":\"Java\",\"correct\":true},{\"text\":\"Python\"},"
                + "{\"text\":\" java \"}");
        CourseImportViolationDto duplicate = find(repeated, "COURSE_IMPORT_DUPLICATE_OPTION",
                "units[0].challenges[0].questions[0].options[2].text");
        assertThat(duplicate.params()).containsEntry("duplicate_of", 0);

        assertThat(check(multipleChoice("{\"text\":\"Java\",\"correct\":true},{\"text\":\"Python\"},"
                + "{\"text\":\"C++\"}"))).isEmpty();
    }

    @Test
    void aQuizOptionThatRepeatsAnEarlierOneIsRejected() throws Exception {
        String repeated = edit("{\"text\":\"5\",\"correct\":false}", "{\"text\":\" 4 \",\"correct\":false}");
        CourseImportViolationDto duplicate = find(repeated, "COURSE_IMPORT_DUPLICATE_OPTION",
                "units[0].sections[0].quizzes[0].questions[0].options[1].text");
        assertThat(duplicate.params()).containsEntry("duplicate_of", 0);
    }

    @Test
    void refsAreUniqueWhateverTheCase() throws Exception {
        assertThat(find(edit("\"ref\":\"d2\"", "\"ref\":\"D1\""), "COURSE_IMPORT_DUPLICATE_REF",
                "units[0].challenges[1].ref")).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://user:pass@spring.io", "https://user@spring.io"})
    void urlsWithCredentialsAreRejected(String url) throws Exception {
        assertThat(find(edit("https://spring.io", url), "COURSE_IMPORT_URL_WITH_CREDENTIALS",
                "units[0].sections[0].materials[0].url")).isNotNull();
    }

    /** A JSON array of {@code count} distinct tags. */
    private static String tags(int count) {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("\"t").append(i).append('"');
        }
        return json.append(']').toString();
    }

    @Test
    void aCohortHasAtMostTwentyTags() throws Exception {
        assertThat(check(edit("\"tags\":[\"java\"]", "\"tags\":" + tags(20)))).isEmpty();
        CourseImportViolationDto tooMany = find(edit("\"tags\":[\"java\"]", "\"tags\":" + tags(21)),
                "COURSE_IMPORT_LIMIT_EXCEEDED", "cohort.tags");
        assertThat(tooMany.params()).containsEntry("max", 20);
    }

    /** A JSON template file. The content must not hold quotes or line breaks. */
    private static String file(String path, String content) {
        return "{\"path\":\"" + path + "\",\"content\":\"" + content + "\"}";
    }

    /** A JSON template from the JSON arrays of its three groups. */
    private static String template(String starter, String visible, String hidden) {
        return "{\"starter_files\":[" + starter + "],\"visible_tests\":[" + visible + "],\"hidden_tests\":["
                + hidden + "]}";
    }

    /** {@code count} JSON template files: the path and the content are formatted with the index. */
    private static String numbered(String pathFormat, String contentFormat, int count) {
        StringBuilder json = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append(file(String.format(pathFormat, i), String.format(contentFormat, i)));
        }
        return json.toString();
    }

    /** The base document with the template on its practical challenge. */
    private static String withTemplate(String template) {
        return edit("\"language\":\"JAVA\"}]}]}", "\"language\":\"JAVA\",\"template\":" + template + "}]}]}");
    }

    @Test
    void aCompletePracticalTemplateIsValid() throws Exception {
        assertThat(check(withTemplate(VALID_TEMPLATE))).isEmpty();
        assertThat(check(withTemplate(template(STARTER, "", HIDDEN)))).isEmpty();
        assertThat(check(edit("\"language\":\"JAVA\"}]}]}", "\"language\":\"JAVA\",\"frontend\":\"NONE\","
                + "\"persistence\":\"NONE\",\"practical_type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\",\"template\":"
                + VALID_TEMPLATE + "}]}]}"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"language\":\"PYTHON\"", "\"language\":\"JAVA\",\"stack\":\"SPRING\"",
        "\"language\":\"JAVA\",\"frontend\":\"REACT\"", "\"language\":\"JAVA\",\"persistence\":\"POSTGRES\"",
        "\"language\":\"JAVA\",\"practical_type\":\"SQL_QUERY\""})
    void aTemplateNeedsAJavaPracticalWithAutomaticTestsAndNoStackFrontendOrPersistence(String setup)
            throws Exception {
        String json = edit("\"language\":\"JAVA\"}]}]}", setup + ",\"template\":" + VALID_TEMPLATE + "}]}]}");

        assertThat(find(json, "COURSE_IMPORT_PRACTICAL_TEMPLATE_UNSUPPORTED_SETUP", TEMPLATE)).isNotNull();
    }

    @Test
    void theStarterFilesAreOneToTwentyUnderTheMainTree() throws Exception {
        assertThat(find(withTemplate(template("", VISIBLE, HIDDEN)), "COURSE_IMPORT_REQUIRED",
                TEMPLATE + ".starter_files")).isNotNull();
        CourseImportViolationDto tooMany = find(withTemplate(template(
                numbered("src/main/java/ar/edu/utn/Main%d.java", "package ar.edu.utn;class Main%d {}", 21),
                VISIBLE, HIDDEN)), TOO_MANY, TEMPLATE + ".starter_files");
        assertThat(tooMany.params()).containsEntry("max", 20).containsEntry("actual", 21);
    }

    @ParameterizedTest
    @ValueSource(strings = {"src/main/java/ar/edu/utn//Main.java", "src/main/java/ar/edu/utn/../Main.java",
        "/src/main/java/ar/edu/utn/Main.java", "src/main/java/ar/edu/utn/Main.java/",
        "src/main/java/ar/edu/utn/Main.txt", "src/main/java/Main.java",
        "src\\\\main\\\\java\\\\ar\\\\edu\\\\utn\\\\Main.java"})
    void aStarterPathOutsideTheMainTreeIsRejected(String path) throws Exception {
        String json = withTemplate(template(file(path, "package ar.edu.utn;class Main {}"), VISIBLE, HIDDEN));

        assertThat(find(json, INVALID_PATH, TEMPLATE + ".starter_files[0].path")).isNotNull();
    }

    @Test
    void theVisibleTestsAreZeroToTenAndUnderTheVisiblePackage() throws Exception {
        assertThat(check(withTemplate(template(STARTER, numbered("src/test/java/ar/edu/utn/visible/V%dTest.java",
                "package ar.edu.utn.visible;class V%dTest { @Test void t() {} }", 10), HIDDEN)))).isEmpty();
        assertThat(find(withTemplate(template(STARTER, numbered("src/test/java/ar/edu/utn/visible/V%dTest.java",
                "package ar.edu.utn.visible;class V%dTest { @Test void t() {} }", 11), HIDDEN)), TOO_MANY,
                TEMPLATE + ".visible_tests")).isNotNull();
        assertThat(find(withTemplate(template(STARTER,
                file("src/test/java/ar/edu/utn/visible/sub/VisibleTest.java",
                        "package ar.edu.utn.visible.sub;class VisibleTest { @Test void t() {} }"), HIDDEN)),
                INVALID_PATH, TEMPLATE + ".visible_tests[0].path")).isNotNull();
    }

    @Test
    void theHiddenTestsAreOneToTenAndUnderTheHiddenPackage() throws Exception {
        assertThat(find(withTemplate(template(STARTER, VISIBLE, "")),
                "COURSE_IMPORT_PRACTICAL_TEMPLATE_HIDDEN_TESTS_REQUIRED", TEMPLATE + ".hidden_tests")).isNotNull();
        String eleven = numbered("tests/src/test/java/ar/edu/utn/hidden/H%d.java",
                "package ar.edu.utn.hidden;class H%d { @Test void t() {} }", 11);
        assertThat(find(withTemplate(template(STARTER, VISIBLE, eleven)), TOO_MANY,
                TEMPLATE + ".hidden_tests")).isNotNull();
        assertThat(find(withTemplate(template(STARTER, VISIBLE, file(
                "tests/src/test/java/ar/edu/utn/visible/HiddenTest.java",
                "package ar.edu.utn.visible;class HiddenTest { @Test void t() {} }"))), INVALID_PATH,
                TEMPLATE + ".hidden_tests[0].path")).isNotNull();
    }

    @Test
    void aTemplateHasAtMost512KiBInTotal() throws Exception {
        // Each file fits its own limit; together they go over the 512 KiB total.
        CourseImportViolationDto tooLarge = find(withTemplate(template(
                numbered("src/main/java/ar/edu/utn/Big%d.java", "package ar.edu.utn;" + "x".repeat(60_000), 9),
                VISIBLE, HIDDEN)), "COURSE_IMPORT_PRACTICAL_TEMPLATE_TOO_LARGE", TEMPLATE);
        assertThat(tooLarge.params()).containsEntry("max", 524_288);
    }

    @Test
    void aTemplateFileHasNoDuplicatePathWhateverTheCase() throws Exception {
        String twin = file("src/main/java/ar/edu/utn/main.java", "package ar.edu.utn;class main {}");
        String json = withTemplate(template(file(STARTER_PATH, "package ar.edu.utn;class Main {}") + "," + twin,
                VISIBLE, HIDDEN));

        CourseImportViolationDto duplicate = find(json, "COURSE_IMPORT_PRACTICAL_TEMPLATE_DUPLICATE_PATH",
                TEMPLATE + ".starter_files[1].path");
        assertThat(duplicate.params()).containsEntry("duplicate_of", STARTER_PATH);
    }

    @Test
    void aTemplateFileIsNotEmptyHasNoNulAndIsAtMost64KiB() throws Exception {
        assertThat(find(withTemplate(template(file(STARTER_PATH, ""), VISIBLE, HIDDEN)), INVALID_CONTENT,
                TEMPLATE + ".starter_files[0].content")).isNotNull();
        assertThat(find(withTemplate(template(file(STARTER_PATH, "package ar.edu.utn;\\u0000class Main {}"),
                VISIBLE, HIDDEN)), INVALID_CONTENT, TEMPLATE + ".starter_files[0].content")).isNotNull();
        CourseImportViolationDto tooLarge = find(withTemplate(template(
                file(STARTER_PATH, "package ar.edu.utn;" + "x".repeat(65_537)), VISIBLE, HIDDEN)),
                "COURSE_IMPORT_PRACTICAL_TEMPLATE_FILE_TOO_LARGE", TEMPLATE + ".starter_files[0].content");
        assertThat(tooLarge.params()).containsEntry("max", 65_536);
    }

    @Test
    void theJavaContentFollowsItsPackageAndItsTests() throws Exception {
        assertThat(find(withTemplate(template(file(STARTER_PATH, "package other;class Main {}"), VISIBLE, HIDDEN)),
                INVALID_CONTENT, TEMPLATE + ".starter_files[0].content")).isNotNull();
        assertThat(find(withTemplate(template(STARTER,
                file(VISIBLE_PATH, "package ar.edu.utn.visible;class VisibleTest {}"), HIDDEN)),
                INVALID_CONTENT, TEMPLATE + ".visible_tests[0].content")).isNotNull();
        assertThat(find(withTemplate(template(STARTER, VISIBLE,
                file(HIDDEN_PATH, "package ar.edu.utn.hidden;class HiddenTest { void t() {} }"))),
                INVALID_CONTENT, TEMPLATE + ".hidden_tests[0].content")).isNotNull();
        assertThat(find(withTemplate(template(STARTER, VISIBLE,
                file(HIDDEN_PATH, "package ar.edu.utn.hidden;class Other { @Test void t() {} }"))),
                INVALID_CONTENT, TEMPLATE + ".hidden_tests[0].content")).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"@Test", "@ParameterizedTest", "@RepeatedTest(2)", "@TestFactory", "@TestTemplate",
        "@org.junit.jupiter.api.Test", "@org.junit.jupiter.params.ParameterizedTest"})
    void everyJUnitTestAnnotationMarksATest(String annotation) throws Exception {
        String content = "package ar.edu.utn.visible;class VisibleTest { " + annotation + " void t() {} }";

        assertThat(check(withTemplate(template(STARTER, file(VISIBLE_PATH, content), HIDDEN)))).isEmpty();
    }

    @Test
    void aTestWithoutAnyTestAnnotationIsRejectedNamingTheAcceptedOnes() throws Exception {
        CourseImportViolationDto violation = find(withTemplate(template(STARTER,
                file(VISIBLE_PATH, "package ar.edu.utn.visible;class VisibleTest { void t() {} }"), HIDDEN)),
                INVALID_CONTENT, TEMPLATE + ".visible_tests[0].content");

        assertThat(violation.message()).isEqualTo("a test must use one of @Test, @ParameterizedTest, "
                + "@RepeatedTest, @TestFactory or @TestTemplate");
    }

    @Test
    void aPackageInsideABlockCommentIsNotTheDeclaration() throws Exception {
        String visible = file(VISIBLE_PATH, "/*\\n package old.pkg;\\n*/\\npackage ar.edu.utn.visible;"
                + "class VisibleTest { @Test void t() {} }");

        assertThat(check(withTemplate(template(STARTER, visible, HIDDEN)))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"// @Test\\n void t() {}", "/* @Test */ void t() {}", "/*\\n @Test\\n*/ void t() {}"})
    void aTestAnnotationInsideACommentDoesNotCount(String body) throws Exception {
        String content = "package ar.edu.utn.visible;class VisibleTest { " + body + " }";

        assertThat(find(withTemplate(template(STARTER, file(VISIBLE_PATH, content), HIDDEN)), INVALID_CONTENT,
                TEMPLATE + ".visible_tests[0].content")).isNotNull();
    }

    @Test
    void commentMarkersInsideLiteralsAreNotComments() throws Exception {
        String starter = file(STARTER_PATH, "package ar.edu.utn;class Main { String s = \\\"// no comment\\\"; }");
        String visible = file(VISIBLE_PATH, "package ar.edu.utn.visible;class VisibleTest { String s = \\\"/*\\\";"
                + " char c = '\\\"'; @Test void t() {} }");

        assertThat(check(withTemplate(template(starter, visible, HIDDEN)))).isEmpty();
    }

    @Test
    void aLongFileWithManyLineBreaksIsCheckedInLinearTime() throws Exception {
        String content = "x" + "\n".repeat(60_000);
        String starter = "{\"path\":" + JSON.writeValueAsString(STARTER_PATH) + ",\"content\":"
                + JSON.writeValueAsString(content) + "}";
        String json = withTemplate(template(starter, VISIBLE, HIDDEN));

        CourseImportViolationDto violation = assertTimeout(Duration.ofSeconds(2),
                () -> find(json, INVALID_CONTENT, TEMPLATE + ".starter_files[0].content"));

        assertThat(violation.message()).isEqualTo("must declare package ar.edu.utn");
    }

    @Test
    void aFileOverTheByteLimitIsNotScannedAsJava() throws Exception {
        String json = withTemplate(template(file(STARTER_PATH, "x".repeat(65_537)), VISIBLE, HIDDEN));

        assertThat(check(json)).noneMatch(v -> (TEMPLATE + ".starter_files[0].content").equals(v.path())
                && INVALID_CONTENT.equals(v.code()));
        assertThat(find(json, "COURSE_IMPORT_PRACTICAL_TEMPLATE_FILE_TOO_LARGE",
                TEMPLATE + ".starter_files[0].content")).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"src/main/java/ar/edu/utn/1util/Main.java", "src/main/java/ar/edu/utn/2Main.java"})
    void aPackageOrClassNameThatIsNotAJavaIdentifierIsRejected(String path) throws Exception {
        String json = withTemplate(template(file(path, "package ar.edu.utn;class Main {}"), VISIBLE, HIDDEN));

        assertThat(find(json, INVALID_PATH, TEMPLATE + ".starter_files[0].path")).isNotNull();
    }
}
