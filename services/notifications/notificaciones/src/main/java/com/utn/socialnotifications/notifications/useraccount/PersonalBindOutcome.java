package com.utn.socialnotifications.notifications.useraccount;

/**
 * What happened to a personal Telegram /start code. The bot answers each case differently.
 */
public enum PersonalBindOutcome {

    /** The chat is now linked to the user who issued the code. */
    LINKED,

    /** The code is unknown, expired or already used. */
    INVALID_CODE,

    /** That Telegram account is already linked to another platform user. */
    TELEGRAM_IN_USE,

    /** The update is not a private chat, so nothing is answered. */
    IGNORED
}
