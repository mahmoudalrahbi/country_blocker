package com.mahmoudalrahbi.countryblocker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallMatcherTest {

    private val matcher = CallMatcher()

    private fun country(code: String) = BlockRule(phoneCode = code, isoCode = "XX")

    private fun custom(code: String) = BlockRule(phoneCode = code, isoCode = "UNKNOWN")

    private fun assertRejected(number: String, rule: BlockRule, sim: String = OMAN) =
        assertNotNull("$number should be rejected by $rule", matcher.findMatch(number, sim, listOf(rule)))

    private fun assertAllowed(number: String, rule: BlockRule, sim: String = OMAN) =
        assertNull("$number should be allowed by $rule", matcher.findMatch(number, sim, listOf(rule)))

    // ── Calls from a Blocked Country ──────────────────────────────────────────

    @Test
    fun `call from a blocked country is rejected in every delivery format`() {
        assertRejected("+919876543210", country("91"))
        assertRejected("00919876543210", country("91"))
        assertRejected("919876543210", country("91"))
        assertRejected("+91 98765 43210", country("91"))
    }

    @Test
    fun `call from a country that is not blocked is allowed`() {
        assertAllowed("+447911123456", country("91"))
        assertAllowed("+96891234567", country("91"))
    }

    @Test
    fun `bare international number the phone library considers invalid is still rejected`() {
        assertRejected("2438707037817", country("243"))
        assertRejected("002438707037817", country("243"))
        assertRejected("+2438707037817", country("243"))
    }

    @Test
    fun `US exit code is understood on a US SIM`() {
        assertRejected("011919876543210", country("91"), sim = USA)
        assertRejected("0112438707037817", country("243"), sim = USA)
    }

    @Test
    fun `exit codes longer than 00 are understood on SIMs that use them`() {
        assertRejected("001919876543210", country("91"), sim = THAILAND)
        assertRejected("0011919876543210", country("91"), sim = AUSTRALIA)
        assertRejected("002919876543210", country("91"), sim = TAIWAN)
        assertRejected("0021919876543210", country("91"), sim = BRAZIL)
    }

    @Test
    fun `bare invalid number is rejected on SIMs whose special numbers are as long`() {
        for (sim in listOf("IN", "JP", "KR", "PH", "TH", "TR", "NG", "RU")) {
            assertRejected("2438707037817", country("243"), sim)
        }
    }

    @Test
    fun `local number is rejected when the user's own country is blocked`() {
        assertRejected("91234567", country("968"))
    }

    @Test
    fun `dial code longer than the country calling code is rejected`() {
        assertRejected("+16846331234", country("1-684"))
        assertAllowed("+16502530000", country("1-684"))
    }

    // ── Local numbers that merely look like a Blocked Country ─────────────────

    @Test
    fun `valid local number is allowed when its digits look like a blocked country code`() {
        assertAllowed("91234567", country("91"))
        assertAllowed("79123456", country("7"))
        assertAllowed("24123456", country("241"))
        assertAllowed("9195551234", country("91"), sim = USA)
    }

    @Test
    fun `short local number is allowed when its digits look like a blocked country code`() {
        assertAllowed("1234", country("1"))
        assertAllowed("90001", country("90"))
    }

    // ── Custom rules ──────────────────────────────────────────────────────────

    @Test
    fun `custom rule with a local prefix rejects matching local numbers`() {
        assertRejected("24123456", custom("24"))
        assertAllowed("91234567", custom("24"))
    }

    @Test
    fun `custom local prefix is not compared with the SIM country code`() {
        assertAllowed("24123456", custom("9"))
        assertAllowed("24123456", custom("96"))
        assertAllowed("07911123456", custom("4"), sim = UK)
    }

    @Test
    fun `custom rule for the user's own country code rejects local numbers`() {
        assertRejected("91234567", custom("968"))
    }

    @Test
    fun `rule is custom unless it carries the ISO code of a picked country`() {
        assertTrue(BlockRule(phoneCode = "24", isoCode = "UNKNOWN").isCustom)
        assertTrue(BlockRule(phoneCode = "24", isoCode = "").isCustom)
        assertFalse(BlockRule(phoneCode = "91", isoCode = "IN").isCustom)
    }

    @Test
    fun `custom rule with an international prefix rejects matching numbers`() {
        assertRejected("+243970000000", custom("2439"))
        assertAllowed("+243810000000", custom("2439"))
    }

    // ── Edge cases and reporting ──────────────────────────────────────────────

    @Test
    fun `hidden number and rule without digits never match`() {
        assertAllowed("", country("91"))
        assertAllowed("+919876543210", custom("abc"))
    }

    @Test
    fun `any matching rule in the blocklist rejects the call and reports its origin`() {
        val match = matcher.findMatch("+919876543210", OMAN, listOf(country("7"), country("91")))

        assertEquals(CallMatch(countryCode = "91", regionCode = "IN"), match)
    }

    private companion object {
        const val OMAN = "OM"
        const val USA = "US"
        const val UK = "GB"
        const val THAILAND = "TH"
        const val AUSTRALIA = "AU"
        const val TAIWAN = "TW"
        const val BRAZIL = "BR"
    }
}
