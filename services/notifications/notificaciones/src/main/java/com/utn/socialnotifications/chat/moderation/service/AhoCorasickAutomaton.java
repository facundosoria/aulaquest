package com.utn.socialnotifications.chat.moderation.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

/**
 * Self-contained Aho-Corasick automaton for O(n) multi-pattern string scanning.
 */
@SuppressWarnings({"PMD.CompareObjectsWithEquals", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class AhoCorasickAutomaton {

    /** Root state of the trie. */
    private final State root;

    private AhoCorasickAutomaton(final State rootState) {
        this.root = rootState;
    }

    /**
     * Creates a new builder for constructing an automaton instance.
     *
     * @return new Builder instance.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Scans text for keywords satisfying word boundaries.
     *
     * @param text input text to scan.
     * @return matched keywords found in text.
     */
    public List<String> parseText(final String text) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }

        final List<String> matches = new ArrayList<>();
        State currentState = root;

        for (int i = 0; i < text.length(); i++) {
            currentState = advanceState(currentState, text.charAt(i));
            if (!currentState.outputs.isEmpty()) {
                collectMatchesAtPosition(text, i, currentState, matches);
            }
        }

        return matches;
    }

    private State advanceState(final State initialState, final char c) {
        State current = initialState;
        while (current != root && !current.success.containsKey(c)) {
            current = current.failure;
        }
        return current.success.getOrDefault(c, root);
    }

    private void collectMatchesAtPosition(
            final String text,
            final int index,
            final State state,
            final List<String> matches
    ) {
        for (final String keyword : state.outputs) {
            final int startIndex = index - keyword.length() + 1;
            final int endIndex = index + 1;
            if (isWordBoundary(text, startIndex, endIndex)) {
                matches.add(keyword);
            }
        }
    }

    /**
     * Validates word boundaries for a match.
     *
     * @param text full text.
     * @param start start index.
     * @param end end index.
     * @return true if boundaries are valid.
     */
    private static boolean isWordBoundary(final String text, final int start, final int end) {
        final boolean leftBoundary = start == 0
                || !Character.isLetterOrDigit(text.charAt(start - 1));
        final boolean rightBoundary = end >= text.length()
                || !Character.isLetterOrDigit(text.charAt(end));
        return leftBoundary && rightBoundary;
    }

    /**
     * State node representing a transition point in the trie.
     */
    private static final class State {
        /** Map of character transitions to next states. */
        private final Map<Character, State> success = new HashMap<>();

        /** Failure link for fallback transitions. */
        private State failure;

        /** List of matched keywords terminating at or reachable from this state. */
        private final List<String> outputs = new ArrayList<>();
    }

    /**
     * Builder for assembling keywords into a compiled AhoCorasickAutomaton.
     */
    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    public static final class Builder {

        /** Root state for building the trie. */
        private final State rootState = new State();

        /**
         * Adds a keyword to the trie.
         *
         * @param keyword word to add.
         * @return this builder.
         */
        public Builder addKeyword(final String keyword) {
            if (keyword == null || keyword.isEmpty()) {
                return this;
            }

            State current = rootState;
            for (int i = 0; i < keyword.length(); i++) {
                final char c = keyword.charAt(i);
                State next = current.success.get(c);
                if (next == null) {
                    next = new State();
                    current.success.put(c, next);
                }
                current = next;
            }
            current.outputs.add(keyword);
            return this;
        }

        /**
         * Compiles the trie and constructs failure links via BFS.
         *
         * @return constructed AhoCorasickAutomaton.
         */
        public AhoCorasickAutomaton build() {
            final Queue<State> queue = new LinkedList<>();

            for (final State child : rootState.success.values()) {
                child.failure = rootState;
                queue.add(child);
            }

            while (!queue.isEmpty()) {
                final State current = queue.poll();

                for (final Map.Entry<Character, State> entry : current.success.entrySet()) {
                    final char transition = entry.getKey();
                    final State target = entry.getValue();

                    State fall = current.failure;
                    while (fall != null && !fall.success.containsKey(transition)) {
                        fall = fall.failure;
                    }

                    if (fall == null) {
                        target.failure = rootState;
                    } else {
                        target.failure = fall.success.get(transition);
                        target.outputs.addAll(target.failure.outputs);
                    }

                    queue.add(target);
                }
            }

            return new AhoCorasickAutomaton(rootState);
        }
    }
}
