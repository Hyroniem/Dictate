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

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServerCooldownTest {
    private var time = 5_000L
    private val cooldown = ServerCooldown { time }

    @Test
    fun aServerIsAskedUntilItFailsToAnswer() {
        assertFalse(cooldown.isActive("home"))
        cooldown.noteNoAnswer("home")
        assertTrue(cooldown.isActive("home"))
    }

    @Test
    fun itIsAskedAgainOnceTheTimeIsUp() {
        cooldown.noteNoAnswer("home")
        time += ServerCooldown.COOLDOWN_MS - 1
        assertTrue(cooldown.isActive("home"))
        time += 1
        assertFalse(cooldown.isActive("home"))
    }

    @Test
    fun anotherServerIsNotSkipped() {
        cooldown.noteNoAnswer("home")
        assertFalse(cooldown.isActive("openai"))
    }
}
