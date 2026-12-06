package com.utn.socialnotifications.chat.moderation.model;

/**
 * Status verdict returned by Phase 1 local moderation pipeline steps.
 */
public enum LocalFilterStatus {
    /**
     * Exact match hit in the Caffeine L1 cache of pre-approved messages.
     */
    CACHE_HIT,

    /**
     * Clean message approved by the local dictionary filter.
     */
    ALLOWED,

    /**
     * Message containing suspect or ambiguous terms requiring AI analysis.
     */
    SUSPECT,

    /**
     * Message blocked locally due to explicit forbidden dictionary match.
     */
    BLOCKED_LOCAL
}
