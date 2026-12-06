package com.tunemate.app.core.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndSessionRuleTest {
    @Test fun userSignOutEndsAStoredSession() {
        assertTrue(AuthRepository.shouldEnd(stored = "new", rejectedToken = null))
    }

    @Test fun nothingStoredNothingToEnd() {
        assertFalse(AuthRepository.shouldEnd(stored = null, rejectedToken = null))
        assertFalse(AuthRepository.shouldEnd(stored = "", rejectedToken = "old"))
    }

    @Test fun a401ForTheStoredTokenEndsIt() {
        assertTrue(AuthRepository.shouldEnd(stored = "tok", rejectedToken = "tok"))
    }

    @Test fun a401ForThePreviousAccountsTokenKeepsTheNewSession() {
        // Account switch (QA screens D1): a request sent with account 1's token answers 401 after
        // account 2 signed in. That must not sign account 2 out.
        assertFalse(AuthRepository.shouldEnd(stored = "account2", rejectedToken = "account1"))
    }
}
