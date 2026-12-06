package com.utn.socialnotifications.chat.moderation.service;

import com.utn.socialnotifications.chat.moderation.dto.LexicalFilterResult;
import com.utn.socialnotifications.chat.moderation.model.LocalFilterStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationDictionaryTerm;
import com.utn.socialnotifications.chat.moderation.model.TermCategory;
import com.utn.socialnotifications.chat.moderation.repository.ModerationDictionaryRepository;
import jakarta.annotation.PostConstruct;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Implementation of {@link LexicalFilterService} using in-memory
 * Aho-Corasick automaton for O(n) scanning and regex matching.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public final class LexicalFilterServiceImpl implements LexicalFilterService {

    /** Repository for retrieving dictionary terms. */
    private final ModerationDictionaryRepository dictionaryRepository;

    /** Text normalization service. */
    private final TextNormalizationService normalizationService;

    /** Atomic reference holding the active Aho-Corasick automata. */
    private final AtomicReference<AutomatonHolder> automatonHolderRef = new AtomicReference<>(
            new AutomatonHolder(
                    AhoCorasickAutomaton.builder().build(),
                    new HashMap<>(),
                    AhoCorasickAutomaton.builder().build(),
                    new HashMap<>(),
                    List.of()));

    /**
     * Constructs the lexical filter service.
     *
     * @param repository database repository for dictionary terms.
     * @param normService text normalization service.
     */
    @Autowired
    public LexicalFilterServiceImpl(final ModerationDictionaryRepository repository,
                                    final TextNormalizationService normService) {
        this.dictionaryRepository = Objects.requireNonNull(repository, "repository must not be null");
        this.normalizationService = Objects.requireNonNull(normService, "normService must not be null");
    }

    /**
     * Backward-compatible constructor for standalone tests.
     *
     * @param repository database repository for dictionary terms.
     */
    public LexicalFilterServiceImpl(final ModerationDictionaryRepository repository) {
        this(repository, new TextNormalizationServiceImpl());
    }

    /**
     * Initializes the in-memory automaton after bean construction.
     */
    @PostConstruct
    public void init() {
        reloadDictionary();
    }

    @Override
    public void reloadDictionary() {
        final List<ModerationDictionaryTerm> allTerms = dictionaryRepository.findAll();
        final AhoCorasickAutomaton.Builder primaryBuilder = AhoCorasickAutomaton.builder();
        final AhoCorasickAutomaton.Builder secondaryBuilder = AhoCorasickAutomaton.builder();
        final Map<String, TermCategory> primaryCategoryMap = new HashMap<>();
        final Map<String, TermCategory> secondaryCategoryMap = new HashMap<>();
        final List<CompiledRegex> regexList = new java.util.ArrayList<>();

        for (final ModerationDictionaryTerm termEntity : allTerms) {
            if (termEntity.isRegex()) {
                final String rawRegex = termEntity.getTerm();
                regexList.add(new CompiledRegex(
                        Pattern.compile(rawRegex, Pattern.CASE_INSENSITIVE),
                        termEntity.getCategory(),
                        rawRegex
                ));
            } else {
                final String normalizedTerm = normalizationService.normalize(termEntity.getTerm());
                if (normalizedTerm != null && !normalizedTerm.isBlank()) {
                    primaryBuilder.addKeyword(normalizedTerm);
                    primaryCategoryMap.put(normalizedTerm, termEntity.getCategory());
                }

                final String phoneticTerm = normalizationService.normalizePhonetic(termEntity.getTerm());
                if (phoneticTerm != null && !phoneticTerm.isBlank()) {
                    secondaryBuilder.addKeyword(phoneticTerm);
                    secondaryCategoryMap.put(phoneticTerm, termEntity.getCategory());
                }
            }
        }

        automatonHolderRef.set(new AutomatonHolder(
                primaryBuilder.build(),
                primaryCategoryMap,
                secondaryBuilder.build(),
                secondaryCategoryMap,
                regexList
        ));
    }

    @Override
    public LexicalFilterResult scanText(final String normalizedText) {
        if (normalizedText == null || normalizedText.isBlank()) {
            return LexicalFilterResult.allowed();
        }

        final AutomatonHolder currentHolder = automatonHolderRef.get();

        // 1. Primary scan — exact string matches from Aho-Corasick
        final LexicalFilterResult primaryExact = scanExactMatches(
                currentHolder.primaryAutomaton(), currentHolder.primaryCategoryMap(), normalizedText);
        if (primaryExact.status() == LocalFilterStatus.BLOCKED_LOCAL) {
            return primaryExact;
        }

        // 2. Primary scan — regex pattern matches
        final LexicalFilterResult primaryRegex = scanRegexMatches(currentHolder.regexes(), normalizedText);
        if (primaryRegex.status() == LocalFilterStatus.BLOCKED_LOCAL) {
            return primaryRegex;
        }

        // 3. Secondary scan: phonetic letter unification
        // (v->u, k/qu/q->c, z->s)
        final String phoneticText = normalizationService.normalizePhonetic(normalizedText);
        final LexicalFilterResult secondaryExact = scanExactMatches(
                currentHolder.secondaryAutomaton(), currentHolder.secondaryCategoryMap(), phoneticText);
        if (secondaryExact.status() == LocalFilterStatus.BLOCKED_LOCAL) {
            return secondaryExact;
        }

        final LexicalFilterResult secondaryRegex = scanRegexMatches(currentHolder.regexes(), phoneticText);
        if (secondaryRegex.status() == LocalFilterStatus.BLOCKED_LOCAL) {
            return secondaryRegex;
        }

        // 4. Return SUSPECT if found in any scan (prioritizing primary),
        // otherwise ALLOWED
        if (primaryExact.status() == LocalFilterStatus.SUSPECT) {
            return primaryExact;
        }
        if (primaryRegex.status() == LocalFilterStatus.SUSPECT) {
            return primaryRegex;
        }
        if (secondaryExact.status() == LocalFilterStatus.SUSPECT) {
            return secondaryExact;
        }
        if (secondaryRegex.status() == LocalFilterStatus.SUSPECT) {
            return secondaryRegex;
        }

        return LexicalFilterResult.allowed();
    }

    /**
     * Scans text against exact string terms using an Aho-Corasick automaton.
     *
     * @param automaton target Aho-Corasick automaton.
     * @param categoryMap term-to-category mapping.
     * @param text input text to scan.
     * @return filter result from exact matches.
     */
    private LexicalFilterResult scanExactMatches(
            final AhoCorasickAutomaton automaton,
            final Map<String, TermCategory> categoryMap,
            final String text
    ) {
        final List<String> matches = automaton.parseText(text);
        String suspectTerm = null;

        for (final String keyword : matches) {
            final TermCategory category = categoryMap.get(keyword);
            if (category == TermCategory.EXPLICIT) {
                return new LexicalFilterResult(LocalFilterStatus.BLOCKED_LOCAL, keyword, category);
            }
            if (category == TermCategory.SUSPECT && suspectTerm == null) {
                suspectTerm = keyword;
            }
        }

        if (suspectTerm != null) {
            return new LexicalFilterResult(LocalFilterStatus.SUSPECT, suspectTerm, TermCategory.SUSPECT);
        }

        return LexicalFilterResult.allowed();
    }

    /**
     * Scans text against compiled regex patterns.
     *
     * @param regexes compiled regex patterns.
     * @param text input text to scan.
     * @return filter result from regex matches.
     */
    private LexicalFilterResult scanRegexMatches(
            final List<CompiledRegex> regexes,
            final String text
    ) {
        String suspectTerm = null;

        for (final CompiledRegex compiledRegex : regexes) {
            final boolean matches = hasWordBoundaryMatch(compiledRegex.pattern(), text);
            if (matches) {
                if (compiledRegex.category() == TermCategory.EXPLICIT) {
                    return new LexicalFilterResult(
                            LocalFilterStatus.BLOCKED_LOCAL,
                            compiledRegex.rawPattern(),
                            compiledRegex.category()
                    );
                }
                if (suspectTerm == null) {
                    suspectTerm = compiledRegex.rawPattern();
                }
            }
        }

        if (suspectTerm != null) {
            return new LexicalFilterResult(LocalFilterStatus.SUSPECT, suspectTerm, TermCategory.SUSPECT);
        }

        return LexicalFilterResult.allowed();
    }

    private static boolean hasWordBoundaryMatch(final Pattern pattern, final String text) {
        final Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            final int start = matcher.start();
            final int end = matcher.end();
            final boolean leftOk = start == 0
                    || !Character.isLetterOrDigit(text.charAt(start - 1));
            final boolean rightOk = end >= text.length()
                    || !Character.isLetterOrDigit(text.charAt(end));
            if (leftOk && rightOk) {
                return true;
            }
        }
        return false;
    }

    /**
     * Holder for active automata, categories, and regexes.
     *
     * @param primaryAutomaton primary automaton.
     * @param primaryCategoryMap map for primary automaton.
     * @param secondaryAutomaton secondary phonetic automaton.
     * @param secondaryCategoryMap map for secondary automaton.
     * @param regexes compiled regex patterns.
     */
    @SuppressWarnings("PMD.CommentSize")
    private record AutomatonHolder(
            AhoCorasickAutomaton primaryAutomaton,
            Map<String, TermCategory> primaryCategoryMap,
            AhoCorasickAutomaton secondaryAutomaton,
            Map<String, TermCategory> secondaryCategoryMap,
            List<CompiledRegex> regexes
    ) { }

    /**
     * Compiled regex pattern and its category.
     *
     * @param pattern compiled Pattern.
     * @param category term category.
     * @param rawPattern raw string pattern.
     */
    @SuppressWarnings("PMD.CommentSize")
    private record CompiledRegex(
            Pattern pattern,
            TermCategory category,
            String rawPattern
    ) { }
}
