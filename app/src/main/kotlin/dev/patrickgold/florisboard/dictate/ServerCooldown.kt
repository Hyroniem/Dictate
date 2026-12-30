/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate

/**
 * Remembers the server that last gave no answer, so that the next dictation does not wait to find out again.
 *
 * A server that was too busy to answer one dictation is probably still busy for the next. It is skipped for
 * [COOLDOWN_MS], and the end of that time is the recovery: at worst a few dictations run on-device while the
 * server is already back. Lives as long as the process, on purpose.
 *
 * @param now a monotonic clock in milliseconds.
 */
internal class ServerCooldown(private val now: () -> Long) {
    @Volatile private var last: Pair<String, Long>? = null

    /** [server] could not be reached or stayed silent, and the on-device engine stepped in. */
    fun noteNoAnswer(server: String) {
        last = server to now()
    }

    /** Whether [server] gave no answer recently enough to skip it. */
    fun isActive(server: String): Boolean = last?.let { (id, at) -> id == server && now() - at < COOLDOWN_MS } == true

    companion object {
        const val COOLDOWN_MS = 90_000L
    }
}
