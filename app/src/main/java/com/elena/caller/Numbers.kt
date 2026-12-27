package com.elena.caller

import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberType
import java.util.Locale

/** What the number alone tells us. [key] is the form used to compare numbers (E.164, or bare digits for short codes). */
data class NumberInfo(
    val key: String,
    val display: String,
    val place: String,
    val type: String,
    val foreign: Boolean,
)

object Numbers {
    private const val HOME = "MY"
    private val util: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }

    fun describe(raw: String): NumberInfo {
        val digits = raw.filter { it.isDigit() || it == '+' }
        val n = try {
            util.parse(raw, HOME)
        } catch (e: NumberParseException) {
            return NumberInfo(digits, raw, "", "Short or special number", false)
        }
        if (!util.isPossibleNumber(n) || digits.length < 7) {
            return NumberInfo(digits, raw, "", "Short or special number", false)
        }
        val foreign = n.countryCode != 60
        val key = util.format(n, PhoneNumberFormat.E164)
        val type = when (util.getNumberType(n)) {
            PhoneNumberType.MOBILE -> "Mobile"
            PhoneNumberType.FIXED_LINE -> "Landline"
            PhoneNumberType.FIXED_LINE_OR_MOBILE -> "Phone"
            PhoneNumberType.TOLL_FREE -> "Toll-free line"
            PhoneNumberType.PREMIUM_RATE -> "Premium-rate line"
            PhoneNumberType.SHARED_COST, PhoneNumberType.UAN -> "Company line"
            PhoneNumberType.VOIP -> "Internet (VoIP) line"
            else -> "Unrecognised number format"
        }
        val place = if (foreign) {
            val region = util.getRegionCodeForNumber(n) ?: util.getRegionCodeForCountryCode(n.countryCode)
            if (region == null || region == "ZZ" || region == "001") "Overseas"
            else Locale("", region).getDisplayCountry(Locale.ENGLISH)
        } else {
            if (util.getNumberType(n) == PhoneNumberType.FIXED_LINE) malaysianArea(n.nationalNumber.toString()) else "Malaysia"
        }
        return NumberInfo(
            key = key,
            display = util.format(n, if (foreign) PhoneNumberFormat.INTERNATIONAL else PhoneNumberFormat.NATIONAL),
            place = place,
            type = type,
            foreign = foreign,
        )
    }

    fun key(raw: String): String = describe(raw).key

    private fun malaysianArea(national: String): String = when {
        national.startsWith("3") -> "KL / Selangor / Putrajaya"
        national.startsWith("4") -> "Penang / Kedah / Perlis"
        national.startsWith("5") -> "Perak / Cameron Highlands"
        national.startsWith("6") -> "Melaka / Negeri Sembilan / Muar"
        national.startsWith("7") -> "Johor"
        national.startsWith("9") -> "Kelantan / Terengganu / Pahang"
        national.startsWith("87") -> "Labuan / interior Sabah"
        national.startsWith("88") || national.startsWith("89") -> "Sabah"
        national.startsWith("8") -> "Sarawak"
        else -> "Malaysia"
    }
}
