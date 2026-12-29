package com.spotshield.browser.logging

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityLogStoreTest {

    @Test
    fun `sensitive tokens and passwords are redacted`() {
        val store = ActivityLogStore()
        store.add(
            category = LogCategory.BROWSER_LIFECYCLE,
            playbackState = "PLAYING",
            message = "Loaded URL with token=abc123secret&password=mypassword&cookie=xyz"
        )

        val logged = store.logs.value.first().message
        assertFalse(logged.contains("abc123secret"))
        assertFalse(logged.contains("mypassword"))
        assertFalse(logged.contains("xyz"))
        assertTrue(logged.contains("token=[REDACTED]"))
        assertTrue(logged.contains("password=[REDACTED]"))
        assertTrue(logged.contains("cookie=[REDACTED]"))
    }
}
