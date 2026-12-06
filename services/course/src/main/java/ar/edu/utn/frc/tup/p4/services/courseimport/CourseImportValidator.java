package ar.edu.utn.frc.tup.p4.services.courseimport;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Challenge;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.ChallengeQuestion;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Cohort;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Material;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Option;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.PracticalTemplate;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Quiz;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.QuizQuestion;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Section;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.TemplateFile;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto.Unit;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportViolationDto;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortSettingsValidator;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Content rules of the canonical course import document (plan section 3.4).
 * Every rule reports its path; the same code runs for dryRun and for creation.
 * Codes mirror the frontend validator: the COURSE_IMPORT_ prefix plus the name
 * the frontend uses. {@code COURSE_IMPORT_INVALID} is kept for structural errors.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public final class CourseImportValidator {

    /** Document format of version 1. */
    public static final String FORMAT = "tpi.course-create/v1";

    /** Material types created by the import. */
    public static final Set<String> MATERIAL_TYPES = Set.of("LINK", "VIDEO_EXTERNAL", "GITHUB_REPO");

    /** Challenge types. */
    public static final Set<String> CHALLENGE_TYPES = Set.of("THEORETICAL", "PRACTICAL");

    /** Challenge difficulties. */
    private static final Set<String> DIFFICULTIES = Set.of("BASIC", "MEDIUM", "ADVANCED");

    /** Values of ChallengeType in tpi-practical-challenge. */
    private static final Set<String> PRACTICAL_TYPES = Set.of("ALGORITHMS_WITH_AUTOMATIC_TESTS", "REFACTORING",
            "TIMED_HACKATHON", "ARCHITECTURE_AND_MICROSERVICES_MODELING", "CODE_COMPLETION", "BUG_HUNTING",
            "BUG_FIXING", "VIRTUAL_PEER_CODE_REVIEW", "SOKOBAN_CODE_GATES", "SQL_QUERY");

    /** Values of LivesPolicy in tpi-roadmap. */
    private static final Set<String> LIVES_POLICIES = Set.of("STANDARD", "RECOVERY", "LLM");

    /** Question types of version 1. */
    private static final Set<String> QUESTION_TYPES =
            Set.of("MULTIPLE_CHOICE", "TRUE_FALSE", "SHORT_ANSWER", "NUMERIC", "OPEN_ANSWER");

    /** Cohort modalities. */
    private static final Set<String> MODALITIES = Set.of("PRESENTIAL", "VIRTUAL", "HYBRID");

    /** Cohort visibilities. */
    private static final Set<String> VISIBILITIES = Set.of("PUBLIC", "PRIVATE");

    /** Reference: 1 to 32 characters of letters, digits, underscore or hyphen. */
    private static final Pattern REF_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    /** Time HH:mm. */
    private static final Pattern TIME_PATTERN = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");
    /** Suffix used to report description validation paths. */
    private static final String DESCRIPTION_SUFFIX = ".description";
    /** Suffix used to report question option validation paths. */
    private static final String OPTIONS_SUFFIX = ".options";

    /** Color #RRGGBB. */
    private static final Pattern COLOR = Pattern.compile("#[0-9A-Fa-f]{6}");

    /** Same shape as the frontend's email check: no spaces, one @, a dot after it. */
    private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");

    /** Whitespace anywhere in a URL. */
    private static final Pattern WHITESPACE = Pattern.compile("\\s");

    /**
     * Control characters except tab, LF and CR, and lone surrogates. Matching
     * is by code point: a valid surrogate pair never matches.
     */
    private static final Pattern INVALID_CHARACTERS =
            Pattern.compile("[\\x{0}-\\x{8}\\x{B}\\x{C}\\x{E}-\\x{1F}\\x{7F}\\x{D800}-\\x{DFFF}]");

    /**
     * Real HTML only: comments, doctype and known tags (mirrors the frontend
     * validator), so generic type names and comparisons in plain text stay valid.
     * Text is HTML when it has a comment or doctype, a closing tag anywhere, an
     * opening tag with attributes or a self-closing tag anywhere, or a bare tag.
     * A bare tag preceded by an identifier char ({@code x<script>}) is HTML only
     * in lowercase, so {@code List<Object>} stays valid.
     */
    private static final String HTML_TAGS = "(?:a|abbr|b|blockquote|body|br|button|code|div|em|embed|form|h[1-6]|head"
            + "|hr|html|i|iframe|img|input|li|link|meta|object|ol|p|pre|script|select|small|span|strong|style|sub"
            + "|sup|svg|table|tbody|td|textarea|th|thead|tr|u|ul|video)";
    /** Real HTML, as described by {@code HTML_TAGS}: rejected as markup. */
    private static final Pattern HTML = Pattern.compile("(?i:<!--|<!doctype)"
            + "|(?i:</" + HTML_TAGS + "\\s*>)"
            + "|(?i:<" + HTML_TAGS + "\\s[^>]*>|<" + HTML_TAGS + "\\s*/>)"
            + "|(?<![\\w$])(?i:<" + HTML_TAGS + ">)"
            + "|(?<=[\\w$])<" + HTML_TAGS + ">");

    /** Longest URL in characters, as the frontend and the backend accept it. */
    private static final int URL_MAX = 2048;
    /** Quiz title max length. */
    private static final int QUIZ_TITLE_MAX = 200;
    /** Quiz description max length. */
    private static final int QUIZ_DESCRIPTION_MAX = 2000;
    /** Maximum questions of one quiz. */
    private static final int QUIZ_QUESTIONS_MAX = 100;
    /** Question text max length. */
    private static final int QUESTION_TEXT_MAX = 1000;
    /** Minimum options of a question. */
    private static final int OPTIONS_MIN = 2;
    /** Maximum options of a question. */
    private static final int OPTIONS_MAX = 10;
    /** Maximum tags of a cohort. */
    private static final int TAGS_MAX = 20;
    /** Option text max length. */
    private static final int OPTION_TEXT_MAX = 500;
    /** Generic text max length. */
    private static final int TEXT_MAX = 5000;
    /** Practical statement max length. */
    private static final int STATEMENT_MAX = 20000;
    /** Maximum approval threshold. */
    private static final int PERCENT_MAX = 100;
    /** Seconds in a minute, to turn a time of day into minutes. */
    private static final int SECONDS_PER_MINUTE = 60;
    /** Param key naming the related field of a DATE_ORDER violation. */
    private static final String FIELD = "field";
    /** Numeric question type, which needs an answer. */
    private static final String NUMERIC_TYPE = "NUMERIC";
    /** Multiple-choice question type, whose options must not repeat. */
    private static final String MULTIPLE_CHOICE = "MULTIPLE_CHOICE";
    /** Theoretical challenge type. */
    private static final String THEORETICAL = "THEORETICAL";
    /** Practical challenge type. */
    private static final String PRACTICAL = "PRACTICAL";

    /** Error parameter containing an allowed maximum. */
    private static final String MAX_PARAMETER = "max";

    /** JSON path suffix for template file content. */
    private static final String CONTENT_PATH_SUFFIX = ".content";

    /** Java source slash character. */
    private static final char SLASH = '/';
    /** Java source block-comment marker. */
    private static final char STAR = '*';
    /** Java source line-feed character. */
    private static final char LINE_FEED = '\n';
    /** Java source carriage-return character. */
    private static final char CARRIAGE_RETURN = '\r';
    /** Java source escape character. */
    private static final char BACKSLASH = '\\';
    /** Java source string delimiter. */
    private static final char DOUBLE_QUOTE = '"';
    /** Java source character delimiter. */
    private static final char SINGLE_QUOTE = '\'';
    /** Language a practical template must have: Java projects only. */
    private static final String TEMPLATE_LANGUAGE = "JAVA";
    /**
     * Practical type a template needs when it is given. A missing practical_type is accepted
     * because the frontend applies this same type by default (ALGORITHMS_WITH_AUTOMATIC_TESTS).
     * If that default ever changes, the rule must require this value explicitly.
     */
    private static final String TEMPLATE_PRACTICAL_TYPE = "ALGORITHMS_WITH_AUTOMATIC_TESTS";
    /** Frontend and persistence value of a practical without them. */
    private static final String NONE = "NONE";
    /** Maximum starter files of a practical template. */
    private static final int TEMPLATE_STARTER_MAX = 20;
    /** Maximum visible tests, and maximum hidden tests, of a practical template. */
    private static final int TEMPLATE_TESTS_MAX = 10;
    /** Maximum UTF-8 bytes of one template file. */
    private static final int TEMPLATE_FILE_BYTES_MAX = 65_536;
    /**
     * Maximum UTF-8 bytes of a practical template, all files together. In practice the
     * effective cap is the whole document: 1 MiB, with the JSON escaping of the files counted.
     */
    private static final int TEMPLATE_BYTES_MAX = 524_288;
    /** Extension of the Java files of a template. */
    private static final String JAVA_EXTENSION = ".java";
    /** Opening and closing delimiter of a Java text block. */
    private static final String TEXT_BLOCK_DELIMITER = "\"\"\"";
    /** JUnit 5 annotations that mark a test method, with or without their package prefix. */
    private static final Pattern TEST_ANNOTATION = Pattern.compile("@(?:org\\.junit\\.jupiter\\.(?:api|params)\\.)?"
            + "(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\\b");
    /** Package declaration of a Java file; linear, with no nested quantifiers. */
    private static final Pattern PACKAGE_DECLARATION = Pattern.compile("(?m)^[ \\t]*package[ \\t]+([\\w.]+)[ \\t]*;");

    /** The violations. */
    private final List<CourseImportViolationDto> violations = new ArrayList<>();

    /** The refs. */
    private final Set<String> refs = new HashSet<>();

    private CourseImportValidator() {
    }

    /**
     * Validates a document.
     * @param payload typed canonical document
     * @param today current date, for the cohort start
     * @return every violation found, empty when valid
     */
    public static List<CourseImportViolationDto> validate(CourseImportPayloadDto payload, LocalDate today) {
        CourseImportValidator validator = new CourseImportValidator();
        validator.document(payload, today);
        return List.copyOf(validator.violations);
    }

    private void document(CourseImportPayloadDto payload, LocalDate today) {
        if (payload.format() == null && payload.schemaVersion() == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, "format", "format is required");
        }
        boolean formatIsText = !invalidCharacters(payload.format(), "format");
        if (payload.format() != null && formatIsText && !FORMAT.equals(payload.format())) {
            invalid("format", "format must be " + FORMAT);
        }
        if (payload.schemaVersion() != null && payload.schemaVersion() != 1) {
            invalid("schema_version", "schema_version must be 1");
        }
        subject(payload);
        cohort(payload.cohort(), today);
        // A missing units key is an empty list: a course without units is valid.
        List<Unit> units = list(payload.units());
        for (int i = 0; i < units.size(); i++) {
            unit(units.get(i), "units[" + i + "]");
        }
    }

    private void subject(CourseImportPayloadDto payload) {
        CourseImportPayloadDto.Subject subject = payload.subject();
        if (subject == null) {
            if (payload.courseBaseId() == null) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, "subject", "subject is required");
            }
            return;
        }
        if ((subject.id() == null) == (subject.create() == null)) {
            invalid("subject", "subject needs exactly one of id or create");
            return;
        }
        if (payload.courseBaseId() != null && !payload.courseBaseId().equals(subject.id())) {
            invalid("course_base_id", "course_base_id does not match subject.id");
        }
        CourseImportPayloadDto.SubjectCreate create = subject.create();
        if (create != null) {
            required(create.name(), "subject.create.name", CourseBase.MAX_NAME_LENGTH);
            optional(create.shortName(), "subject.create.short_name", CourseBase.MAX_SHORT_NAME_LENGTH);
            optional(create.shortDescription(), "subject.create.short_description",
                    CohortSettingsValidator.SHORT_DESCRIPTION_MAX_LENGTH);
            optional(create.longDescription(), "subject.create.long_description",
                    CohortSettingsValidator.LONG_DESCRIPTION_MAX_LENGTH);
        }
    }

    private void cohort(Cohort cohort, LocalDate today) {
        if (cohort == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, "cohort", "cohort is required");
            return;
        }
        cohortText(cohort);
        cohortDates(cohort, today);
        cohortTimes(cohort);
        oneOf(cohort.modality(), MODALITIES, "cohort.modality", true);
        oneOf(cohort.visibility(), VISIBILITIES, "cohort.visibility", false);
        cohortColorAndCapacity(cohort);
        cohortProfessors(cohort);
        cohortBiomes(cohort);
    }

    /**
     * Optional biomes: when present, a non-empty list of known Biome identifiers without repeats.
     * @param cohort cohort fields
     */
    private void cohortBiomes(Cohort cohort) {
        List<String> biomes = cohort.biomes();
        if (biomes == null) {
            return;
        }
        if (biomes.isEmpty()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, "cohort.biomes",
                    "biomes must not be empty when present");
            return;
        }
        Map<String, Integer> firstIndex = new HashMap<>();
        for (int i = 0; i < biomes.size(); i++) {
            String biome = biomes.get(i);
            String path = "cohort.biomes[" + i + "]";
            if (biome == null || !CohortSettingsValidator.BIOME_IDS.contains(biome)) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_ENUM, path,
                        "must be one of " + CohortSettingsValidator.BIOME_IDS.stream().sorted().toList());
                continue;
            }
            Integer first = firstIndex.putIfAbsent(biome, i);
            if (first != null) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID, path,
                        "must not repeat another biome", param("duplicate_of", first));
            }
        }
    }

    private void cohortText(Cohort cohort) {
        required(cohort.displayName(), "cohort.display_name", CohortSettingsValidator.DISPLAY_NAME_MAX_LENGTH);
        optional(cohort.shortDescription(), "cohort.short_description",
                CohortSettingsValidator.SHORT_DESCRIPTION_MAX_LENGTH);
        optional(cohort.longDescription(), "cohort.long_description",
                CohortSettingsValidator.LONG_DESCRIPTION_MAX_LENGTH);
        optional(cohort.classroom(), "cohort.classroom", CohortSettingsValidator.CLASSROOM_MAX_LENGTH);
        invalidCharacters(cohort.gitOrganization(), "cohort.git_organization");
        List<String> tags = list(cohort.tags());
        if (tags.size() > TAGS_MAX) {
            limit("cohort.tags", TAGS_MAX);
        }
        texts(tags, "cohort.tags");
    }

    private void cohortDates(Cohort cohort, LocalDate today) {
        LocalDate start = date(cohort.startDate(), "cohort.start_date", true);
        LocalDate end = date(cohort.endDate(), "cohort.end_date", true);
        if (start != null && start.isBefore(today)) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_DATE_IN_PAST, "cohort.start_date",
                    "start_date cannot be before today");
        }
        if (start != null && end != null && !end.isAfter(start)) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_DATE_ORDER, "cohort.end_date",
                    "end_date must be after start_date", param(FIELD, "start_date"));
        }
        LocalDate enrollmentStart = date(cohort.enrollmentStartDate(), "cohort.enrollment_start_date", false);
        LocalDate deadline = date(cohort.enrollmentDeadline(), "cohort.enrollment_deadline", false);
        if (enrollmentStart != null && deadline != null && deadline.isBefore(enrollmentStart)) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_DATE_ORDER, "cohort.enrollment_deadline",
                    "enrollment_deadline must not be before enrollment_start_date",
                    param(FIELD, "enrollment_start_date"));
        }
        if (deadline != null && end != null && deadline.isAfter(end)) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_DATE_ORDER, "cohort.enrollment_deadline",
                    "enrollment_deadline must not be after end_date", param(FIELD, "end_date"));
        }
    }

    private void cohortTimes(Cohort cohort) {
        Integer startTime = time(cohort.startTime(), "cohort.start_time");
        Integer endTime = time(cohort.endTime(), "cohort.end_time");
        if (startTime != null && endTime != null && endTime <= startTime) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_DATE_ORDER, "cohort.end_time",
                    "end_time must be after start_time", param(FIELD, "start_time"));
        }
    }

    private void cohortColorAndCapacity(Cohort cohort) {
        if (cohort.color() != null && !COLOR.matcher(cohort.color()).matches()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_COLOR, "cohort.color", "color must be #RRGGBB");
        }
        Integer maxStudents = cohort.maxStudents();
        if (maxStudents != null && (maxStudents < 1 || maxStudents > CohortSettingsValidator.MAX_STUDENTS_LIMIT)) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_OUT_OF_RANGE, "cohort.max_students",
                    "max_students must be between 1 and " + CohortSettingsValidator.MAX_STUDENTS_LIMIT,
                    range(1, CohortSettingsValidator.MAX_STUDENTS_LIMIT));
        }
    }

    private void cohortProfessors(Cohort cohort) {
        if (cohort.professors() == null) {
            return;
        }
        for (int i = 0; i < cohort.professors().size(); i++) {
            String email = cohort.professors().get(i);
            if (invalidCharacters(email, "cohort.professors[" + i + "]")) {
                continue;
            }
            if (email == null || !EMAIL.matcher(email).matches()) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_EMAIL, "cohort.professors[" + i + "]",
                        "must be an email address");
            }
        }
    }

    private void unit(Unit unit, String path) {
        if (unit == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path, "unit is required");
            return;
        }
        ref(unit.ref(), path);
        name(unit.name(), path + ".name", CourseSection.MAX_TITLE_LENGTH);
        optional(unit.description(), path + DESCRIPTION_SUFFIX, TEXT_MAX);
        List<Section> unitSections = list(unit.sections());
        for (int i = 0; i < unitSections.size(); i++) {
            section(unitSections.get(i), path + ".sections[" + i + "]");
        }
        List<Challenge> unitChallenges = list(unit.challenges());
        for (int i = 0; i < unitChallenges.size(); i++) {
            challenge(unitChallenges.get(i), path + ".challenges[" + i + "]");
        }
    }

    private void section(Section section, String path) {
        if (section == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path, "section is required");
            return;
        }
        ref(section.ref(), path);
        name(section.name(), path + ".name", CourseSection.MAX_TITLE_LENGTH);
        optional(section.description(), path + DESCRIPTION_SUFFIX, TEXT_MAX);
        List<Material> sectionMaterials = list(section.materials());
        for (int i = 0; i < sectionMaterials.size(); i++) {
            material(sectionMaterials.get(i), path + ".materials[" + i + "]");
        }
        List<Quiz> quizzes = list(section.quizzes());
        for (int i = 0; i < quizzes.size(); i++) {
            quiz(quizzes.get(i), path + ".quizzes[" + i + "]");
        }
        List<CourseImportPayloadDto.PendingFile> files = list(section.pendingFiles());
        for (int i = 0; i < files.size(); i++) {
            String filePath = path + ".pending_files[" + i + "]";
            if (files.get(i) == null) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, filePath, "pending file is required");
                continue;
            }
            required(files.get(i).name(), filePath + ".name", CourseContent.MAX_NAME_LENGTH);
            optional(files.get(i).description(), filePath + DESCRIPTION_SUFFIX, TEXT_MAX);
        }
    }

    private void material(Material material, String path) {
        if (material == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path, "material is required");
            return;
        }
        ref(material.ref(), path);
        if (!oneOf(material.type(), MATERIAL_TYPES, path + ".type", true)) {
            return;
        }
        required(material.title(), path + ".title", CourseContent.MAX_TITLE_LENGTH);
        optional(material.description(), path + DESCRIPTION_SUFFIX, TEXT_MAX);
        URI uri = url(material.url(), path + ".url");
        if (uri != null && "GITHUB_REPO".equals(material.type())) {
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if (!"github.com".equals(host) && !"www.github.com".equals(host)) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_URL, path + ".url",
                        "GITHUB_REPO must point to github.com");
            }
        }
    }

    private void quiz(Quiz quiz, String path) {
        if (quiz == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path, "quiz is required");
            return;
        }
        ref(quiz.ref(), path);
        required(quiz.title(), path + ".title", QUIZ_TITLE_MAX);
        optional(quiz.description(), path + DESCRIPTION_SUFFIX, QUIZ_DESCRIPTION_MAX);
        List<QuizQuestion> quizQuestions = list(quiz.questions());
        if (quizQuestions.isEmpty()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path + ".questions",
                    "a quiz needs at least one question");
        } else if (quizQuestions.size() > QUIZ_QUESTIONS_MAX) {
            limit(path + ".questions", QUIZ_QUESTIONS_MAX);
        }
        for (int i = 0; i < quizQuestions.size(); i++) {
            String questionPath = path + ".questions[" + i + "]";
            QuizQuestion question = quizQuestions.get(i);
            if (question == null) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, questionPath, "question is required");
                continue;
            }
            if (question.ref() != null) {
                ref(question.ref(), questionPath);
            }
            required(question.text(), questionPath + ".text", QUESTION_TEXT_MAX);
            options(question.options(), questionPath + OPTIONS_SUFFIX, true);
            duplicateOptions(question.options(), questionPath + OPTIONS_SUFFIX);
        }
    }

    /**
     * Options of a question: at least two (REQUIRED otherwise), at most ten,
     * and one correct when the question needs it (MISSING_CORRECT_OPTION).
     * The correct check runs only when the count is valid, as the frontend does.
     * @param options options of the question, may be null
     * @param path document path of the options
     * @param needsCorrect whether one option must be correct
     */
    private void options(List<Option> options, String path, boolean needsCorrect) {
        List<Option> values = list(options);
        boolean correct = false;
        for (int i = 0; i < values.size(); i++) {
            Option option = values.get(i);
            if (option == null) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path + "[" + i + "]", "option is required");
                continue;
            }
            required(option.text(), path + "[" + i + "].text", OPTION_TEXT_MAX);
            correct |= Boolean.TRUE.equals(option.correct());
        }
        if (values.size() < OPTIONS_MIN) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path,
                    "between " + OPTIONS_MIN + " and " + OPTIONS_MAX + " options are required");
        } else if (values.size() > OPTIONS_MAX) {
            limit(path, OPTIONS_MAX);
        } else if (needsCorrect && !correct) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_MISSING_CORRECT_OPTION, path,
                    "at least one option must be correct");
        }
    }

    /**
     * Options that repeat an earlier one of a multiple-choice question, compared
     * after trim and case-folding: the theory engine rejects them.
     * @param options options of the question, may be null
     * @param path document path of the options
     */
    private void duplicateOptions(List<Option> options, String path) {
        List<Option> values = list(options);
        Map<String, Integer> firstIndex = new HashMap<>();
        for (int i = 0; i < values.size(); i++) {
            Option option = values.get(i);
            if (option == null || option.text() == null || option.text().isBlank()) {
                continue;
            }
            String key = option.text().trim().toLowerCase(Locale.ROOT);
            Integer first = firstIndex.putIfAbsent(key, i);
            if (first != null) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_DUPLICATE_OPTION, path + "[" + i + "].text",
                        "must not repeat another option", param("duplicate_of", first));
            }
        }
    }

    private void challenge(Challenge challenge, String path) {
        if (challenge == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path, "challenge is required");
            return;
        }
        ref(challenge.ref(), path);
        boolean typed = oneOf(challenge.type(), CHALLENGE_TYPES, path + ".type", true);
        // The title names the challenge's Roadmap node: it needs the minimum length.
        name(challenge.title(), path + ".title", CourseSection.MAX_TITLE_LENGTH);
        optional(challenge.description(), path + DESCRIPTION_SUFFIX, TEXT_MAX);
        oneOf(challenge.difficulty(), DIFFICULTIES, path + ".difficulty", true);
        oneOf(challenge.practicalType(), PRACTICAL_TYPES, path + ".practical_type", false);
        oneOf(challenge.livesPolicy(), LIVES_POLICIES, path + ".lives_policy", false);
        challengeTexts(challenge, path);
        retriesAndThreshold(challenge, path);
        List<ChallengeQuestion> challengeQuestions = list(challenge.questions());
        challengeTypeRules(challenge, path, typed, challengeQuestions.isEmpty());
        for (int i = 0; i < challengeQuestions.size(); i++) {
            challengeQuestion(challengeQuestions.get(i), path + ".questions[" + i + "]");
        }
        practicalTemplate(challenge, path);
    }

    /**
     * Free-text fields of a challenge that have no other rule: stack, frontend,
     * persistence, technologies and language.
     * @param challenge the challenge
     * @param path document path of the challenge
     */
    private void challengeTexts(Challenge challenge, String path) {
        invalidCharacters(challenge.language(), path + ".language");
        invalidCharacters(challenge.stack(), path + ".stack");
        invalidCharacters(challenge.frontend(), path + ".frontend");
        invalidCharacters(challenge.persistence(), path + ".persistence");
        texts(challenge.technologies(), path + ".technologies");
    }

    /**
     * Retries and approval threshold: required, and in range.
     * @param challenge the challenge
     * @param path document path of the challenge
     */
    private void retriesAndThreshold(Challenge challenge, String path) {
        if (challenge.retries() == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path + ".retries", "retries is required");
        } else if (challenge.retries() < 0) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_OUT_OF_RANGE, path + ".retries",
                    "retries must be at least 0", range(0, null));
        }
        if (challenge.approvalThreshold() == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path + ".approval_threshold",
                    "approval_threshold is required");
        } else if (challenge.approvalThreshold() < 0 || challenge.approvalThreshold() > PERCENT_MAX) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_OUT_OF_RANGE, path + ".approval_threshold",
                    "approval_threshold must be between 0 and 100", range(0, PERCENT_MAX));
        }
    }

    // Rules that depend on the challenge type: questions, statement and language.
    private void challengeTypeRules(Challenge challenge, String path, boolean typed, boolean noQuestions) {
        if (typed && THEORETICAL.equals(challenge.type()) && noQuestions) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_MISSING_QUESTIONS, path + ".questions",
                    "a theoretical challenge needs at least one question");
        }
        if (typed && PRACTICAL.equals(challenge.type())) {
            required(challenge.statement(), path + ".statement", STATEMENT_MAX);
            // The catalog of languages is checked elsewhere; here only its presence.
            if (challenge.language() == null || challenge.language().isBlank()) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path + ".language", "language is required");
            }
        }
    }

    private void challengeQuestion(ChallengeQuestion question, String questionPath) {
        if (question == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, questionPath, "question is required");
            return;
        }
        ref(question.ref(), questionPath);
        oneOf(question.type(), QUESTION_TYPES, questionPath + ".type", true);
        required(question.statement(), questionPath + ".statement", QUESTION_TEXT_MAX);
        objectTexts(question.answer(), questionPath + ".answer");
        objectTexts(question.tolerance(), questionPath + ".tolerance");
        objectTexts(question.rubric(), questionPath + ".rubric");
        if (question.options() != null) {
            options(question.options(), questionPath + OPTIONS_SUFFIX,
                    "MULTIPLE_CHOICE".equals(question.type()) || "TRUE_FALSE".equals(question.type()));
            if (MULTIPLE_CHOICE.equals(question.type())) {
                duplicateOptions(question.options(), questionPath + OPTIONS_SUFFIX);
            }
        }
        if (NUMERIC_TYPE.equals(question.type())) {
            numeric(question, questionPath);
        }
    }

    /**
     * A numeric question: the answer and the tolerance must be JSON numbers.
     * @param question the numeric question
     * @param path document path of the question
     */
    private void numeric(ChallengeQuestion question, String path) {
        if (question.answer() == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path + ".answer", "answer is required");
        } else if (!(question.answer() instanceof Number)) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_TYPE, path + ".answer", "answer must be a number");
        }
        if (question.tolerance() != null) {
            if (!(question.tolerance() instanceof Number tolerance)) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_TYPE, path + ".tolerance",
                        "tolerance must be a number");
            } else if (tolerance.doubleValue() < 0) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_OUT_OF_RANGE, path + ".tolerance",
                        "tolerance must be at least 0", range(0, null));
            }
        }
    }

    private void ref(String ref, String path) {
        if (ref == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path + ".ref", "ref is required");
        } else if (!REF_PATTERN.matcher(ref).matches()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_REF, path + ".ref",
                    "ref must have 1 to 32 characters of [A-Za-z0-9_-]");
        } else if (!refs.add(ref.toLowerCase(Locale.ROOT))) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_DUPLICATE_REF, path + ".ref",
                    "ref " + ref + " is used more than once in the document");
        }
    }

    private void name(String value, String path, int max) {
        // Any non-blank length: Courses decides and the Roadmap sync mirrors it.
        required(value, path, max);
    }

    private boolean required(String value, String path, int max) {
        if (value == null || value.isBlank()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path, "is required");
            return false;
        }
        return optional(value, path, max);
    }

    private boolean optional(String value, String path, int max) {
        if (value == null) {
            return true;
        }
        if (invalidCharacters(value, path)) {
            return false;
        }
        if (value.length() > max) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_TOO_LONG, path,
                    "must have at most " + max + " characters", param(MAX_PARAMETER, max));
            return false;
        }
        if (HTML.matcher(value).find()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_HTML_NOT_ALLOWED, path,
                    "must be plain text, HTML is not accepted");
            return false;
        }
        return true;
    }

    /**
     * Reports a text with a control character or an unpaired surrogate. Such text is
     * never stored: Postgres rejects NUL, and the rest is not valid Unicode.
     * @param value text, may be null
     * @param path document path of the text
     * @return true when the text was rejected
     */
    private boolean invalidCharacters(String value, String path) {
        if (value != null && INVALID_CHARACTERS.matcher(value).find()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_CHARACTERS, path,
                    "contains control characters or invalid Unicode");
            return true;
        }
        return false;
    }

    /**
     * Checks each text of a list of strings, such as tags or technologies.
     * @param values the texts, may be null
     * @param path document path of the list
     */
    private void texts(List<String> values, String path) {
        List<String> items = list(values);
        for (int i = 0; i < items.size(); i++) {
            invalidCharacters(items.get(i), path + "[" + i + "]");
        }
    }

    /**
     * Checks every text inside a free-form JSON value (answer, tolerance, rubric):
     * the strings, their object keys, and the strings of nested lists and objects.
     * @param value JSON value as bound, may be null
     * @param path document path of the value
     */
    private void objectTexts(Object value, String path) {
        if (value instanceof String text) {
            invalidCharacters(text, path);
        } else if (value instanceof Map<?, ?> map) {
            map.forEach((key, item) -> {
                String childPath = path + "." + key;
                invalidCharacters(String.valueOf(key), childPath);
                objectTexts(item, childPath);
            });
        } else if (value instanceof List<?> items) {
            for (int i = 0; i < items.size(); i++) {
                objectTexts(items.get(i), path + "[" + i + "]");
            }
        }
    }

    private boolean oneOf(String value, Set<String> allowed, String path, boolean mandatory) {
        if (value == null) {
            if (mandatory) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path, "is required");
            }
            return false;
        }
        if (!allowed.contains(value)) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_ENUM, path,
                    "must be one of " + allowed.stream().sorted().toList());
            return false;
        }
        return true;
    }

    private LocalDate date(String value, String path, boolean mandatory) {
        if (value == null || value.isBlank()) {
            if (mandatory) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path, "is required");
            }
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException ex) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_DATE, path, "must be a date YYYY-MM-DD");
            return null;
        }
    }

    /**
     * Minutes after midnight of a valid HH:mm time; null when absent or invalid.
     * @param value time as written in the document
     * @param path document path of the time
     * @return minutes after midnight, or null
     */
    private Integer time(String value, String path) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (!TIME_PATTERN.matcher(value).matches()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_TIME, path, "must be a time HH:mm");
            return null;
        }
        return LocalTime.parse(value).toSecondOfDay() / SECONDS_PER_MINUTE;
    }

    private URI url(String value, String path) {
        if (value == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path, "url is required");
            return null;
        }
        if (invalidCharacters(value, path)) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.length() > URL_MAX || WHITESPACE.matcher(trimmed).find()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_URL, path, "url is not valid");
            return null;
        }
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if ((!"http".equals(scheme) && !"https".equals(scheme)) || uri.getHost() == null) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_URL, path, "only http(s) URLs are accepted");
                return null;
            }
            if (uri.getRawUserInfo() != null) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_URL_WITH_CREDENTIALS, path,
                        "url must not contain user name or password");
                return null;
            }
            return uri;
        } catch (URISyntaxException ex) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID_URL, path, "url is not valid");
            return null;
        }
    }

    private void limit(String path, int max) {
        violation(CourseErrorCodeDto.COURSE_IMPORT_LIMIT_EXCEEDED, path, "at most " + max + " are allowed",
                param(MAX_PARAMETER, max));
    }

    private void invalid(String path, String message) {
        violation(CourseErrorCodeDto.COURSE_IMPORT_INVALID, path, message);
    }

    private void violation(CourseErrorCodeDto code, String path, String message) {
        violations.add(new CourseImportViolationDto(code.getValue(), path, message));
    }

    private void violation(CourseErrorCodeDto code, String path, String message, Map<String, Object> params) {
        violations.add(new CourseImportViolationDto(code.getValue(), path, message, params));
    }

    private static Map<String, Object> param(String key, Object value) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put(key, value);
        return params;
    }

    /**
     * Bounds of an OUT_OF_RANGE violation; a null bound is left out, as the
     * frontend does.
     * @param min lower bound, or null when open
     * @param max upper bound, or null when open
     * @return params with the bounds that are set
     */
    private static Map<String, Object> range(Integer min, Integer max) {
        Map<String, Object> params = new LinkedHashMap<>();
        if (min != null) {
            params.put("min", min);
        }
        if (max != null) {
            params.put(MAX_PARAMETER, max);
        }
        return params;
    }

    /**
     * Optional starter code and tests of a PRACTICAL challenge: the setup must be one
     * the import can publish, the groups must have their sizes, and every file must pass.
     * @param challenge the challenge
     * @param path document path of the challenge
     */
    private void practicalTemplate(Challenge challenge, String path) {
        PracticalTemplate template = challenge.template();
        if (template == null) {
            return;
        }
        String templatePath = path + ".template";
        if (!supportsTemplate(challenge)) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_PRACTICAL_TEMPLATE_UNSUPPORTED_SETUP, templatePath,
                    "a template needs a PRACTICAL challenge in JAVA with automatic tests and no stack,"
                            + " frontend or persistence");
            return;
        }
        List<TemplateFile> starter = list(template.starterFiles());
        List<TemplateFile> visible = list(template.visibleTests());
        List<TemplateFile> hidden = list(template.hiddenTests());
        templateSizes(templatePath, starter, visible, hidden);
        Map<String, String> seen = new HashMap<>();
        templateFiles(starter, templatePath + ".starter_files", TemplateGroup.STARTER, seen);
        templateFiles(visible, templatePath + ".visible_tests", TemplateGroup.VISIBLE, seen);
        templateFiles(hidden, templatePath + ".hidden_tests", TemplateGroup.HIDDEN, seen);
    }

    /**
     * Sizes of the template groups and of the whole template.
     * @param templatePath document path of the template
     * @param starter starter files
     * @param visible visible tests
     * @param hidden hidden tests
     */
    private void templateSizes(String templatePath, List<TemplateFile> starter, List<TemplateFile> visible,
            List<TemplateFile> hidden) {
        if (starter.isEmpty()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, templatePath + ".starter_files",
                    "at least one starter file is required");
        } else if (starter.size() > TEMPLATE_STARTER_MAX) {
            templateLimit(templatePath + ".starter_files", TEMPLATE_STARTER_MAX, starter.size());
        }
        if (hidden.isEmpty()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_PRACTICAL_TEMPLATE_HIDDEN_TESTS_REQUIRED,
                    templatePath + ".hidden_tests", "at least one hidden test is required", param("min", 1));
        } else if (hidden.size() > TEMPLATE_TESTS_MAX) {
            templateLimit(templatePath + ".hidden_tests", TEMPLATE_TESTS_MAX, hidden.size());
        }
        if (visible.size() > TEMPLATE_TESTS_MAX) {
            templateLimit(templatePath + ".visible_tests", TEMPLATE_TESTS_MAX, visible.size());
        }
        long bytes = 0;
        for (List<TemplateFile> group : List.of(starter, visible, hidden)) {
            for (TemplateFile file : group) {
                bytes += file == null ? 0 : utf8Length(file.content());
            }
        }
        if (bytes > TEMPLATE_BYTES_MAX) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_PRACTICAL_TEMPLATE_TOO_LARGE, templatePath,
                    "the template must have at most " + TEMPLATE_BYTES_MAX + " bytes",
                    Map.of(MAX_PARAMETER, TEMPLATE_BYTES_MAX, "actual", bytes));
        }
    }

    private void templateLimit(String path, int max, int actual) {
        violation(CourseErrorCodeDto.COURSE_IMPORT_PRACTICAL_TEMPLATE_TOO_MANY_FILES, path,
                "at most " + max + " files are allowed", Map.of(MAX_PARAMETER, max, "actual", actual));
    }

    private void templateFiles(List<TemplateFile> files, String path, TemplateGroup group, Map<String, String> seen) {
        for (int i = 0; i < files.size(); i++) {
            templateFile(files.get(i), path + "[" + i + "]", group, seen);
        }
    }

    /**
     * One file of a template: its path, its content and, when the path is valid, its Java coherence.
     * @param file the file, may be null
     * @param path document path of the file
     * @param group the group the file belongs to
     * @param seen paths of the template so far, lower-cased, with their first spelling
     */
    private void templateFile(TemplateFile file, String path, TemplateGroup group, Map<String, String> seen) {
        if (file == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path, "file is required");
            return;
        }
        String filePath = file.path();
        boolean validPath = filePath != null && group.pattern.matcher(filePath).matches();
        if (filePath == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path + ".path", "path is required");
        } else if (!validPath) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_PRACTICAL_TEMPLATE_INVALID_PATH, path + ".path",
                    "path must match " + group.pattern.pattern());
        } else {
            String first = seen.putIfAbsent(filePath.toLowerCase(Locale.ROOT), filePath);
            if (first != null) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_PRACTICAL_TEMPLATE_DUPLICATE_PATH, path + ".path",
                        "path repeats another template file", param("duplicate_of", first));
            }
        }
        String content = file.content();
        if (content == null) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_REQUIRED, path + CONTENT_PATH_SUFFIX,
                    "content is required");
            return;
        }
        if (content.isBlank()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_PRACTICAL_TEMPLATE_INVALID_CONTENT,
                    path + CONTENT_PATH_SUFFIX,
                    "content must not be empty");
            return;
        }
        if (content.indexOf('\0') >= 0) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_PRACTICAL_TEMPLATE_INVALID_CONTENT,
                    path + CONTENT_PATH_SUFFIX,
                    "content must not contain NUL characters");
            return;
        }
        long bytes = utf8Length(content);
        if (bytes > TEMPLATE_FILE_BYTES_MAX) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_PRACTICAL_TEMPLATE_FILE_TOO_LARGE,
                    path + CONTENT_PATH_SUFFIX,
                    "content must have at most " + TEMPLATE_FILE_BYTES_MAX + " bytes",
                    Map.of(MAX_PARAMETER, TEMPLATE_FILE_BYTES_MAX, "actual", bytes));
            return;
        }
        if (validPath) {
            javaContent(filePath, content, path + CONTENT_PATH_SUFFIX, group);
        }
    }

    /**
     * Java coherence of a template file: the package follows its directory, a test has
     * {@code @Test}, and a hidden test declares a type named as its file.
     * @param filePath valid path of the file
     * @param content file content
     * @param path document path of the content
     * @param group the group the file belongs to
     */
    private void javaContent(String filePath, String content, String path, TemplateGroup group) {
        String relative = filePath.substring(group.root.length());
        int slash = relative.lastIndexOf('/');
        String expectedPackage = relative.substring(0, slash).replace('/', '.');
        // Comments do not count: a commented package or @Test is not a declaration.
        String code = stripJavaComments(content);
        Matcher declared = PACKAGE_DECLARATION.matcher(code);
        if (!declared.find() || !expectedPackage.equals(declared.group(1))) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_PRACTICAL_TEMPLATE_INVALID_CONTENT, path,
                    "must declare package " + expectedPackage);
        }
        if (group.test && !TEST_ANNOTATION.matcher(code).find()) {
            violation(CourseErrorCodeDto.COURSE_IMPORT_PRACTICAL_TEMPLATE_INVALID_CONTENT, path,
                    "a test must use one of @Test, @ParameterizedTest, @RepeatedTest, @TestFactory or @TestTemplate");
        }
        if (group.hiddenTest) {
            String className = relative.substring(slash + 1, relative.length() - JAVA_EXTENSION.length());
            Pattern type = Pattern.compile("\\b(class|record|interface|enum)\\s+" + Pattern.quote(className) + "\\b");
            if (!type.matcher(code).find()) {
                violation(CourseErrorCodeDto.COURSE_IMPORT_PRACTICAL_TEMPLATE_INVALID_CONTENT, path,
                        "must declare a type named " + className);
            }
        }
    }

    /**
     * Java source without comments, in one linear pass over the text. Line comments are removed up to
     * the end of the line and block comments up to their {@code *}{@code /}; an unclosed block comment
     * drops the rest of the file. Line breaks inside comments are kept. String, character and text-block
     * literals are copied as they are, so a comment opener inside one of them is not a comment.
     * @param source Java source
     * @return the source with its comments removed
     */
    private static String stripJavaComments(String source) {
        int n = source.length();
        StringBuilder out = new StringBuilder(n);
        int i = 0;
        while (i < n) {
            char c = source.charAt(i);
            if (startsComment(source, i, SLASH, SLASH)) {
                i = skipLineComment(source, i + 2);
            } else if (startsComment(source, i, SLASH, STAR)) {
                i = skipBlockComment(source, i + 2, out);
            } else if (source.startsWith(TEXT_BLOCK_DELIMITER, i)) {
                i = copyTextBlock(source, i, out);
            } else if (c == DOUBLE_QUOTE || c == SINGLE_QUOTE) {
                i = copyQuotedLiteral(source, i, c, out);
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private static boolean startsComment(String source, int index, char first, char second) {
        return source.charAt(index) == first && index + 1 < source.length()
                && source.charAt(index + 1) == second;
    }

    private static int skipLineComment(String source, int index) {
        int cursor = index;
        while (cursor < source.length() && source.charAt(cursor) != LINE_FEED
                && source.charAt(cursor) != CARRIAGE_RETURN) {
            cursor++;
        }
        return cursor;
    }

    private static int skipBlockComment(String source, int index, StringBuilder out) {
        int cursor = index;
        while (cursor < source.length() && !startsComment(source, cursor, STAR, SLASH)) {
            if (source.charAt(cursor) == LINE_FEED) {
                out.append(LINE_FEED);
            }
            cursor++;
        }
        return Math.min(source.length(), cursor + 2);
    }

    private static int copyTextBlock(String source, int index, StringBuilder out) {
        int end = index + TEXT_BLOCK_DELIMITER.length();
        while (end < source.length() && !source.startsWith(TEXT_BLOCK_DELIMITER, end)) {
            end += source.charAt(end) == BACKSLASH ? 2 : 1;
        }
        end = Math.min(source.length(), end + TEXT_BLOCK_DELIMITER.length());
        out.append(source, index, end);
        return end;
    }

    private static int copyQuotedLiteral(String source, int index, char quote, StringBuilder out) {
        int end = index + 1;
        while (end < source.length() && source.charAt(end) != quote
                && source.charAt(end) != LINE_FEED) {
            end += source.charAt(end) == BACKSLASH ? 2 : 1;
        }
        end = Math.min(source.length(), end + 1);
        out.append(source, index, end);
        return end;
    }

    /**
     * Whether a challenge can carry a template: PRACTICAL, JAVA, automatic tests, and
     * no stack, frontend or persistence. A missing practical_type is accepted because the
     * frontend defaults to TEMPLATE_PRACTICAL_TYPE; if that default changes, require the value here.
     * @param challenge the challenge
     * @return true when the template is allowed
     */
    private static boolean supportsTemplate(Challenge challenge) {
        return PRACTICAL.equals(challenge.type())
                && TEMPLATE_LANGUAGE.equals(challenge.language())
                && (challenge.practicalType() == null || TEMPLATE_PRACTICAL_TYPE.equals(challenge.practicalType()))
                && (challenge.stack() == null || challenge.stack().isBlank())
                && (challenge.frontend() == null || NONE.equals(challenge.frontend()))
                && (challenge.persistence() == null || NONE.equals(challenge.persistence()));
    }

    private static long utf8Length(String value) {
        return value == null ? 0 : value.getBytes(StandardCharsets.UTF_8).length;
    }

    private static <T> List<T> list(List<T> values) {
        return values == null ? List.of() : values;
    }

    /** Groups of template files, with the root, path pattern and Java rules of each one. */
    private enum TemplateGroup {
        /** Base code the student starts from. */
        STARTER("src/main/java/",
                Pattern.compile("src/main/java/ar/edu/utn/(?:[A-Za-z_][A-Za-z0-9_]*/)*[A-Za-z_][A-Za-z0-9_]*\\.java"),
                false, false),
        /** Tests the student can read. */
        VISIBLE("src/test/java/", Pattern.compile("src/test/java/ar/edu/utn/visible/[A-Za-z_][A-Za-z0-9_]*\\.java"),
                true, false),
        /** Tests that grade the attempt. */
        HIDDEN("tests/src/test/java/",
                Pattern.compile("tests/src/test/java/ar/edu/utn/hidden/[A-Za-z_][A-Za-z0-9_]*\\.java"), true, true);

        /** Directory the path starts with. */
        private final String root;
        /** Whole-path pattern of the group. */
        private final Pattern pattern;
        /** Whether the files are tests, which need a @Test method. */
        private final boolean test;
        /** Whether the files are hidden tests, which declare a type named as the file. */
        private final boolean hiddenTest;

        TemplateGroup(String directory, Pattern filePattern, boolean isTest, boolean isHidden) {
            this.root = directory;
            this.pattern = filePattern;
            this.test = isTest;
            this.hiddenTest = isHidden;
        }
    }
}
