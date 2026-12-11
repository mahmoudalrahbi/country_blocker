package com.mahmoudalrahbi.countryblocker

import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat
import com.google.i18n.phonenumbers.PhoneNumberUtil.ValidationResult
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber.CountryCodeSource

/** One enabled entry of the user's blocklist. */
data class BlockRule(val phoneCode: String, val isCustom: Boolean)

/** Where a rejected call came from, as far as it could be determined. */
data class CallMatch(val countryCode: String, val regionCode: String?)

/** Decides whether an incoming number is covered by the blocklist. Free of Android dependencies. */
class CallMatcher(private val phoneUtil: PhoneNumberUtil = PhoneNumberUtil.getInstance()) {

    fun findMatch(number: String, defaultRegion: String, rules: List<BlockRule>): CallMatch? {
        val deliveredDigits = normalizeForPrefixMatch(number)
        val caller = resolveCaller(number, deliveredDigits, defaultRegion)

        val matchedCode = rules
            .map { it.copy(phoneCode = it.phoneCode.replace(NON_DIGITS, "")) }
            .firstOrNull { it.phoneCode.isNotEmpty() && it.covers(caller, deliveredDigits) }
            ?.phoneCode
            ?: return null

        return CallMatch(
            countryCode = caller.proto?.countryCode?.toString() ?: matchedCode,
            regionCode = caller.proto?.let(phoneUtil::getRegionCodeForNumber),
        )
    }

    /**
     * A country covers only calls that originate there. A custom rule may also be a local prefix,
     * so it additionally covers the digits exactly as the carrier delivered them.
     */
    private fun BlockRule.covers(caller: Caller, deliveredDigits: String): Boolean =
        caller.internationalDigits.startsWith(phoneCode) ||
            (isCustom && deliveredDigits.startsWith(phoneCode))

    private fun resolveCaller(number: String, deliveredDigits: String, defaultRegion: String): Caller {
        val hasExitCode = number.replace(NON_DIGITS, "").startsWith(INTERNATIONAL_DIAL_PREFIX)
        val international = parseOrNull("+$deliveredDigits", null)
        val asDialed = if (hasExitCode) international else parseOrNull(number, defaultRegion)

        return when {
            asDialed == null -> Caller(deliveredDigits, international)
            asDialed.statesItsCountry() || phoneUtil.isValidNumber(asDialed) -> callerFrom(asDialed)
            international != null && phoneUtil.isValidNumber(international) -> callerFrom(international)
            // Neither reading is a valid number. Short codes and unlisted ranges are local calls;
            // only a number too long to be local must be an international one missing its `+`.
            asDialed.isTooLongToBeLocal() -> Caller(deliveredDigits, international)
            else -> callerFrom(asDialed)
        }
    }

    private fun PhoneNumber.statesItsCountry(): Boolean =
        countryCodeSource != CountryCodeSource.FROM_DEFAULT_COUNTRY

    private fun PhoneNumber.isTooLongToBeLocal(): Boolean =
        phoneUtil.isPossibleNumberWithReason(this) == ValidationResult.TOO_LONG

    private fun callerFrom(proto: PhoneNumber) =
        Caller(normalizeForPrefixMatch(phoneUtil.format(proto, PhoneNumberFormat.E164)), proto)

    private fun parseOrNull(number: String, region: String?): PhoneNumber? =
        try {
            phoneUtil.parseAndKeepRawInput(number, region)
        } catch (e: NumberParseException) {
            null
        }

    /** [internationalDigits] start with the country calling code, without `+` or `00`. */
    private data class Caller(val internationalDigits: String, val proto: PhoneNumber?)

    companion object {
        private val NON_DIGITS = Regex("\\D")
        private const val INTERNATIONAL_DIAL_PREFIX = "00"

        /**
         * Strips all non-digit characters and removes a leading `00` international-dial prefix
         * so that prefix-matching works regardless of whether the carrier delivers the number
         * as `+243...`, `00243...`, or plain `243...`.
         */
        fun normalizeForPrefixMatch(number: String): String =
            number.replace(NON_DIGITS, "").removePrefix(INTERNATIONAL_DIAL_PREFIX)
    }
}
