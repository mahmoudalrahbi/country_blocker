package com.mahmoudalrahbi.countryblocker

import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberType
import com.google.i18n.phonenumbers.PhoneNumberUtil.ValidationResult
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber.CountryCodeSource

/** One enabled entry of the user's blocklist. */
data class BlockRule(val phoneCode: String, val isoCode: String) {
    /** A blank ISO code is an incomplete saved rule, matched broadly so it keeps blocking. */
    val isCustom: Boolean get() = isoCode.isBlank() || isoCode == CUSTOM_RULE_ISO_CODE

    private companion object {
        /** Stored by the Flutter app (`add_country_screen.dart`) for rules typed in by the user. */
        const val CUSTOM_RULE_ISO_CODE = "UNKNOWN"
    }
}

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
     * A country covers only calls that originate there. A custom rule may be a local prefix, so it
     * covers the digits exactly as the carrier delivered them, or a whole country calling code.
     */
    private fun BlockRule.covers(caller: Caller, deliveredDigits: String): Boolean =
        if (isCustom) {
            deliveredDigits.startsWith(phoneCode) || caller.proto?.countryCode?.toString() == phoneCode
        } else {
            caller.internationalDigits.startsWith(phoneCode)
        }

    private fun resolveCaller(number: String, deliveredDigits: String, defaultRegion: String): Caller {
        val asDialed = parseOrNull(number, defaultRegion)
        val international = parseOrNull("+$deliveredDigits", null)

        return when {
            asDialed != null && phoneUtil.isValidNumber(asDialed) -> callerFrom(asDialed)
            international != null && phoneUtil.isValidNumber(international) -> callerFrom(international)
            // Neither reading is a valid number, so go by its shape. Short codes and unlisted ranges
            // are local calls; a number too long to be local is international, missing its `+`.
            asDialed == null || startsWithDoubleZero(number) -> Caller(deliveredDigits, international)
            asDialed.statesItsCountry() || !asDialed.isTooLongToBeLocal() -> callerFrom(asDialed)
            else -> Caller(deliveredDigits, international)
        }
    }

    private fun PhoneNumber.statesItsCountry(): Boolean =
        countryCodeSource != CountryCodeSource.FROM_DEFAULT_COUNTRY

    private fun PhoneNumber.isTooLongToBeLocal(): Boolean =
        phoneUtil.isPossibleNumberForTypeWithReason(this, PhoneNumberType.FIXED_LINE_OR_MOBILE) ==
            ValidationResult.TOO_LONG

    private fun callerFrom(proto: PhoneNumber) =
        Caller(normalizeForPrefixMatch(phoneUtil.format(proto, PhoneNumberFormat.E164)), proto)

    private fun parseOrNull(number: String, region: String?): PhoneNumber? =
        try {
            phoneUtil.parseAndKeepRawInput(number, region)
        } catch (e: NumberParseException) {
            null // Expected for hidden or malformed numbers; callers fall back to the digits.
        }

    private fun startsWithDoubleZero(number: String): Boolean =
        number.replace(NON_DIGITS, "").startsWith(INTERNATIONAL_DIAL_PREFIX)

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
