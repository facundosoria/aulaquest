# Prompt: generate a complete course as JSON

You will create a JSON file that describes a complete course for the TPI platform: subject, cohort, units, sections, materials, quizzes and challenges. The file is imported as it is.

## How to work: an interview first, then the JSON

**Do not generate any JSON until the interview is finished.** The attached template is a format model only: its texts (`Programación IV`, `Cohorte 2027`, dates, units, challenges) are examples and are **never** used as the content of the course.

1. **Start by asking.** Your first message is the first round of questions, not a JSON. If the `[PASTE THE COURSE SYLLABUS HERE…]` marker at the end of this prompt is still unfilled, or the syllabus is thin, you still start with the interview.
2. **Ask a few things at a time** (3 to 5 questions) and wait for the answer before going on. Suggested order:
   - Subject: name, short name, description and goals.
   - Cohort: visible name, start and end dates, modality, schedule, classroom, capacity, enrollment window, visibility, teachers' emails.
   - Units and sections: how many units, their names, which sections each one has.
   - Materials: links, videos or public repositories per section (if there are none, none are invented).
   - Quizzes and challenges: which ones they want, of which kind (theoretical or practical), on which topic, difficulty, retries and passing threshold.
3. **Do not invent course data.** Names, dates, emails, URLs and contents come from the teacher. If a required value is missing, ask for it. You may fill in on your own only **optional** fields with the default value from the rules, and you must say which ones you filled in.
4. **Summarize before generating.** When you have everything, show a short summary of the course and ask "Shall I generate the JSON?". Wait for the confirmation. If the teacher has already explicitly asked for the JSON and nothing is left to clarify, show the summary in a few lines and generate the JSON without asking again.
5. **Then answer with the JSON** and nothing else.

## What to return (the final answer)

- In the final answer return **only** the valid JSON. Nothing before or after it: no explanations, no comments, no Markdown code fence. This rule applies to that message only; during the interview, talk normally.
- Use the same structure and keys as the attached template `plantilla-curso.en.json`.
- The keys are in English, exactly as in the template. Do not translate them or invent new keys.

## Rules

1. **Format**: `"format": "tpi.course-create/v1"`, exactly that value.
2. **Dates**: `YYYY-MM-DD` (for example `2027-03-01`). They must exist in the calendar. `endDate` is after `startDate`. `enrollmentStartDate` is not after `enrollmentDeadline`. **The cohort `startDate` cannot be earlier than today**: if you do not know the date of today, ask for it; if the teacher gives a date already past, warn them and ask for another.
3. **Times**: `HH:mm` on a 24-hour clock (for example `19:00`). `endTime` is after `startTime`.
4. **References** (`ref`): short and unique across the whole document, letters, digits, hyphen and underscore only, up to 32 characters. Use `u1` for units, `u1s1` for sections, `m1` for materials, `c1` for quizzes, `qz1` for quiz questions, `d1` for challenges and `tq1` for theoretical questions.
5. **Materials** (`type`): only `LINK`, `VIDEO_EXTERNAL` or `GITHUB_REPO`. URLs start with `https://`. A `GITHUB_REPO` points to a **public** `github.com` repository (`https://github.com/owner/repo`); private repositories cannot be imported, the teacher adds them later from the course page.
6. **Materials and files at unit or section level**: each unit can have its own `materials` and `pendingFiles`, besides those of its `sections`. Rule: what belongs to the whole unit (the unit's syllabus, board, general bibliography) goes in the unit; what belongs to one topic or class goes in the section. Files the teacher will upload later go in `pendingFiles` of the unit or of the section they belong to, never as a material with a URL. If the teacher gives you files (for example a PDF), put them with their **exact original file name, extension included** (for example `guia-componentes.pdf`), and tell the teacher to drag those same files together with the JSON in the "Files" step of the import.
7. **Theoretical challenges** (`type`: `THEORETICAL`): at least one question. Each question has a `type`:
   - `MULTIPLE_CHOICE`: at least two `options`, at least one with `"correct": true`.
   - `TRUE_FALSE`: a boolean `answer` (`true` or `false`).
   - `SHORT_ANSWER`: a non-empty text `answer`.
   - `NUMERIC`: a numeric `answer`; `tolerance` is optional and at least 0.
   - `OPEN_ANSWER`: an optional `rubric` with the grading criteria.
8. **Practical challenges** (`type`: `PRACTICAL`): `statement`, `language` and `technologies` are required. Allowed catalog values:
   - `language`: `JAVA`, `JAVASCRIPT`, `TYPESCRIPT`, `SQL` or `CSHARP`. Accepted aliases: `JS`, `TS` and `C#`.
   - `frontend`: `none`, `angular`, `typescript` or `javascript`. A frontend other than `none` is only allowed with `language` `JAVA` or `CSHARP`; otherwise use `none`.
   - `persistence`: `none` or `h2`.
   - `stack`: `spring-boot`, `spring-boot-jpa-h2`, `aspnet-core` or `aspnet-core-efcore-sqlite`. Optional: if you are not sure which one to use, omit it.
   - `technologies`: lower case catalog ids: `java`, `javascript`, `typescript`, `sql-query`, `csharp`, `angular` and `h2`.
   - `practicalType` (alias `tipoPractico`), optional: one of `ALGORITHMS_WITH_AUTOMATIC_TESTS`, `REFACTORING`, `ARCHITECTURE_AND_MICROSERVICES_MODELING`, `CODE_COMPLETION`, `BUG_HUNTING`, `BUG_FIXING`, `VIRTUAL_PEER_CODE_REVIEW`, `SOKOBAN_CODE_GATES` or `SQL_QUERY`. When omitted, it is `ALGORITHMS_WITH_AUTOMATIC_TESTS`.
   - Combinations the server refuses (`INCOMPATIBLE_PRACTICAL_SETUP`):
     - A `spring-boot` or `spring-boot-jpa-h2` stack requires `language` `JAVA` and `technologies` with `java`.
     - An `aspnet-core` or `aspnet-core-efcore-sqlite` stack requires `language` `CSHARP` and `technologies` with `csharp`.
     - `persistence` `h2` only with the `spring-boot-jpa-h2` stack. `aspnet-core-efcore-sqlite` never goes with `h2`.
     - A `frontend` other than `none` only with `JAVA` or `CSHARP`.
   - The C# stacks exist: `aspnet-core` and `aspnet-core-efcore-sqlite`, with `language` `CSHARP` and the technology `csharp`.
   - Practical challenges are only created if the course has its GitHub organization linked, which is done from the course settings after the course is created; otherwise they stay pending until it is linked and the import is retried.
   - `template`, optional: the code and tests the practical challenge starts with. It is only accepted with `language` `JAVA`, `practicalType` `ALGORITHMS_WITH_AUTOMATIC_TESTS`, without `stack`, and with `frontend` and `persistence` `none` (or without those keys). It has three lists of files `{path, content}`:
     - `starterFiles`: 1 to 20 files under `src/main/java/ar/edu/utn/`. A skeleton with the signatures and a `// TODO` where the solution goes. It must COMPILE but must NOT solve the statement (for example, return `0`).
     - `visibleTests`: 0 to 10 files under `src/test/java/ar/edu/utn/visible/`. The examples the student sees.
     - `hiddenTests`: 1 to 10 files under `tests/src/test/java/ar/edu/utn/hidden/`. They decide the grade, so they cover edge cases: zero, negative numbers, empty inputs and large values, not only the happy path.
     - The tests use JUnit 5 and `@Test`, and only the public API of the starter code: they do not depend on internal details, so any correct solution passes.
     - Each file declares the package of its folder (`package ar.edu.utn.hidden;`). A hidden test's class has the same name as its file (`GcdHiddenTest.java` declares `class GcdHiddenTest`). No path contains `..`, `\` or `//`.
     - No more than 5 files per practical challenge. The difficulty (`BASIC`, `MEDIUM` or `ADVANCED`) must match the real exercise.
9. **Challenge values**: `difficulty` is `BASIC`, `MEDIUM` or `ADVANCED`. `retries` is an integer at least 0. `approvalThreshold` is between 0 and 100.
10. **Cohort**: `visibility` is `PUBLIC` or `PRIVATE`. `modality` is `PRESENTIAL`, `VIRTUAL` or `HYBRID`. `color` has the form `#RRGGBB`. `professors` are email addresses. `aiEnabled` is `true` or `false`. `biomes` is optional: a list, with no repeats and not empty, of the biomes available to the cohort. Valid values: `MEADOW`, `DESERT`, `SNOW`, `LAVA`, `SPACE`, `JAPAN`, `ZOMBIE`, `CYBERPUNK`, `CEMETERY`, `PIRATE_ISLAND`. If you leave `biomes` out, all of them are available.
11. **No HTML**: no text contains tags or a `<` character. Write plain text.
12. **No credentials**: do not include tokens, passwords or access keys.
13. **Maximum lengths**: names and titles up to 200 characters, descriptions up to 2000, long descriptions up to 10000, statements up to 20000. **Cohort exceptions**: `displayName` up to 50 characters, `shortDescription` up to 150, `longDescription` up to 1500 and `classroom` up to 200. A question text up to 1000 characters and an option up to 500.
14. **Capacity**: `maxStudents` is an integer between 1 and 350.
15. **Unit, section, and challenge names**: at least 3 characters.
16. **Quiz questions** (`options`): between 2 and 10 options, at least one with `"correct": true`. The same applies to `MULTIPLE_CHOICE` in theoretical challenges.
17. **Maximum counts**: 30 units, 100 sections, 500 materials, 100 challenges and 1000 questions in total. The file does not exceed 512 KB.
18. **Publication and life recovery**: on import, the challenges are published and become available to students automatically (the teacher can turn that off on the review screen). A practical challenge without `template` stays unpublished until the teacher completes its content in the editor; that is not an error in the JSON. A practical challenge with a valid `template` is published on import. Do not generate challenges or nodes with `livesPolicy: "RECOVERY"`: the platform creates and manages life recovery automatically.
19. **Before answering with the JSON**, check every rule in this list against your draft. If something does not comply, fix it or ask the teacher.

## Course description

If the teacher pasted their syllabus below, use it as a starting point and ask only for what is missing; if not, start the interview from the subject. Do not use the template's texts as if they were the course.

[PASTE THE COURSE SYLLABUS HERE (optional): subject, goals, units, topics, materials, assessments and cohort dates]
