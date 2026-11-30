package com.example.money_saver_android.domain.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Normalizer
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private val LOAN_ISO_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
private val LOAN_ISO_DATE_TIME_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}$")
private val WHITESPACE_COLLAPSE_REGEX = Regex("\\s+")
private val DIACRITICS_REGEX = Regex("\\p{Mn}+")

/**
 * Normalizes a person's display name by trimming Unicode whitespace and collapsing
 * internal Unicode whitespace runs to a single space.
 */
fun normalizeLoanPersonName(raw: String): String {
    val trimmed = raw.trim { it.isWhitespace() }
    if (trimmed.isEmpty()) return ""
    return buildString(trimmed.length) {
        var inSpace = false
        for (ch in trimmed) {
            if (ch.isWhitespace()) {
                if (!inSpace) {
                    append(' ')
                    inSpace = true
                }
            } else {
                append(ch)
                inSpace = false
            }
        }
    }
}

/**
 * Returns the canonical uniqueness key for a person's name (Unicode-trimmed and lowercase).
 */
fun normalizeLoanPersonKey(raw: String): String =
    normalizeLoanPersonName(raw).lowercase(Locale.ROOT)

private fun foldLoanPersonForSearch(raw: String): String {
    val normalized = normalizeLoanPersonName(raw)
    if (normalized.isEmpty()) return ""
    val decomposed = Normalizer.normalize(normalized, Normalizer.Form.NFD)
    return DIACRITICS_REGEX.replace(decomposed, "").lowercase(Locale.ROOT)
}

/**
 * Case-insensitive and diacritic-insensitive substring match for person names.
 */
fun matchesLoanPersonSearch(name: String, query: String): Boolean {
    val foldedQuery = foldLoanPersonForSearch(query)
    if (foldedQuery.isEmpty()) return true
    return foldLoanPersonForSearch(name).contains(foldedQuery)
}

data class LoanPerson(
    val id: Long = 0,
    val name: String
)

data class LoanPersonSummary(
    val person: LoanPerson,
    val totalLent: Double,
    val totalToReceive: Double,
    val totalPaid: Double,
    val totalPending: Double,
    val activeLoansCount: Int,
    val completedLoansCount: Int,
    val totalLoansCount: Int
)

internal fun normalizeLoanPaymentDateTime(raw: String): String =
    raw.trim { it.isWhitespace() }.replace(WHITESPACE_COLLAPSE_REGEX, " ")

internal fun isValidLoanIsoDateString(dateStr: String): Boolean {
    val trimmed = dateStr.trim { it.isWhitespace() }
    if (!LOAN_ISO_DATE_REGEX.matches(trimmed)) return false
    return parseStrictUtcLoanDate(trimmed, "yyyy-MM-dd")
}

internal fun isValidLoanPaymentDateTimeString(
    dateTimeStr: String,
    normalizeWhitespace: Boolean = false
): Boolean {
    val candidate = if (normalizeWhitespace) {
        normalizeLoanPaymentDateTime(dateTimeStr)
    } else {
        dateTimeStr.trim { it.isWhitespace() }
    }
    val pattern = when {
        LOAN_ISO_DATE_TIME_REGEX.matches(candidate) -> "yyyy-MM-dd HH:mm"
        LOAN_ISO_DATE_REGEX.matches(candidate) -> "yyyy-MM-dd"
        else -> return false
    }
    return parseStrictUtcLoanDate(candidate, pattern)
}

private fun parseStrictUtcLoanDate(value: String, pattern: String): Boolean {
    return try {
        val parser = SimpleDateFormat(pattern, Locale.ROOT).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val pos = ParsePosition(0)
        val parsed = parser.parse(value, pos)
        parsed != null && pos.index == value.length && pos.errorIndex == -1
    } catch (_: Exception) {
        false
    }
}

data class LoanInstallment(
    val id: Long = 0,
    val loanId: Long = 0,
    val dueDate: String,
    val expectedAmount: Double,
    val paymentAmount: Double = 0.0
) {
    private val validExpectedDecimal: BigDecimal
        get() = if (expectedAmount.isFinite() && expectedAmount > 0.0) {
            BigDecimal.valueOf(expectedAmount)
        } else {
            BigDecimal.ZERO
        }

    private val validPaidDecimal: BigDecimal
        get() = if (paymentAmount.isFinite() && paymentAmount > 0.0) {
            BigDecimal.valueOf(paymentAmount)
        } else {
            BigDecimal.ZERO
        }

    val remainingAmount: Double
        get() {
            val remaining = validExpectedDecimal
                .subtract(validPaidDecimal)
                .max(BigDecimal.ZERO)
            if (remaining <= BigDecimal.ZERO) return 0.0
            val value = remaining.toDouble()
            return if (value.isFinite()) value else Double.MAX_VALUE
        }

    val isPaid: Boolean
        get() = validExpectedDecimal > BigDecimal.ZERO &&
            validExpectedDecimal.subtract(validPaidDecimal) <= BigDecimal.ZERO
}

data class LoanPayment(
    val id: Long = 0,
    val loanId: Long = 0,
    val amount: Double,
    val paidAt: String,
    val savingCategory: String,
    val installmentId: Long? = null
)

data class LoanDueBadgeInfo(
    val nextDueDate: String,
    val additionalCount: Int,
    val isOverdue: Boolean
)

data class Loan(
    val id: Long = 0,
    val personName: String,
    val amountLent: Double,
    val amountToReceive: Double,
    val note: String = "",
    val savingCategory: String = "",
    val installments: List<LoanInstallment> = emptyList(),
    val payments: List<LoanPayment> = emptyList(),
    val isReactivated: Boolean = false,
    val personId: Long = 0
) {
    private val paidDecimal: BigDecimal
        get() = payments
            .filter { it.amount.isFinite() && it.amount > 0.0 }
            .fold(BigDecimal.ZERO) { acc, item -> acc.add(BigDecimal.valueOf(item.amount)) }

    val paidAmount: Double
        get() {
            if (paidDecimal <= BigDecimal.ZERO) return 0.0
            val value = paidDecimal.toDouble()
            return if (value.isFinite()) value else Double.MAX_VALUE
        }

    val pendingAmount: Double
        get() {
            if (!amountToReceive.isFinite() || amountToReceive <= 0.0) return 0.0
            val pending = BigDecimal.valueOf(amountToReceive)
                .subtract(paidDecimal)
                .max(BigDecimal.ZERO)
            if (pending <= BigDecimal.ZERO) return 0.0
            val value = pending.toDouble()
            return if (value.isFinite()) value else Double.MAX_VALUE
        }

    val isSettled: Boolean
        get() {
            if (!amountToReceive.isFinite() || amountToReceive <= 0.0) return false
            return BigDecimal.valueOf(amountToReceive).subtract(paidDecimal) <= BigDecimal.ZERO
        }

    val isInHistory: Boolean
        get() = isSettled && !isReactivated

    val lastPaymentPaidAt: String?
        get() = payments
            .asSequence()
            .filter { it.amount.isFinite() && it.amount > 0.0 }
            .mapNotNull { payment ->
                val normalized = normalizeLoanPaymentDateTime(payment.paidAt)
                if (isValidLoanPaymentDateTimeString(normalized)) {
                    payment.id to normalized
                } else {
                    null
                }
            }
            .maxWithOrNull(compareBy<Pair<Long, String>> { it.second }.thenBy { it.first })
            ?.second

    val settledDateIso: String?
        get() = lastPaymentPaidAt
            ?.split(WHITESPACE_COLLAPSE_REGEX)
            ?.firstOrNull()
            ?.takeIf { it.isNotEmpty() && isValidLoanIsoDateString(it) }

    val progressFraction: Float
        get() {
            if (!amountToReceive.isFinite() || amountToReceive <= 0.0) return 0f
            val target = BigDecimal.valueOf(amountToReceive)
            if (target <= BigDecimal.ZERO) return 0f
            if (paidDecimal >= target) return 1f
            return paidDecimal.divide(target, 6, RoundingMode.HALF_UP)
                .toFloat()
                .coerceIn(0f, 1f)
        }
}
