package com.example.money_saver_android.domain.usecase

import com.example.money_saver_android.data.Category
import com.example.money_saver_android.data.repository.ExpenseRepository
import com.example.money_saver_android.data.repository.LoanRepository
import com.example.money_saver_android.data.repository.SavingsRepository
import com.example.money_saver_android.domain.model.Expense
import com.example.money_saver_android.domain.model.Loan
import com.example.money_saver_android.domain.model.LoanDueBadgeInfo
import com.example.money_saver_android.domain.model.LoanInstallment
import com.example.money_saver_android.domain.model.LoanPayment
import com.example.money_saver_android.domain.model.LoanPerson
import com.example.money_saver_android.domain.model.LoanPersonSummary
import com.example.money_saver_android.domain.model.Saving
import com.example.money_saver_android.domain.model.isValidLoanIsoDateString
import com.example.money_saver_android.domain.model.isValidLoanPaymentDateTimeString
import com.example.money_saver_android.domain.model.matchesLoanPersonSearch
import com.example.money_saver_android.domain.model.normalizeLoanPersonKey
import com.example.money_saver_android.domain.model.normalizeLoanPersonName
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

sealed class LoanResult {
    object Success : LoanResult()
    data class Error(val message: String) : LoanResult()
}

data class LoanTabMetrics(
    val activeReceivable: Double,
    val activePaid: Double,
    val historyLent: Double,
    val historyPaid: Double
)

data class LoanInstallmentInput(
    val dueDate: String,
    val expectedAmountInput: String,
    val persistedId: Long = 0L,
    val paymentAmount: Double = 0.0
)

sealed class LoanInstallmentValidationResult {
    data class Valid(val installment: LoanInstallment) : LoanInstallmentValidationResult()
    data class Error(val message: String) : LoanInstallmentValidationResult()
}

sealed class PartialPaymentScheduleOption {
    object KeepCurrent : PartialPaymentScheduleOption()
    data class SetNewDueDate(val dueDate: String) : PartialPaymentScheduleOption()
    data class AddInstallment(val dueDate: String, val amountInput: String) : PartialPaymentScheduleOption()
    data class AdjustNextInstallment(
        val amountInput: String,
        val remainderDueDate: String = ""
    ) : PartialPaymentScheduleOption()
}

fun parseLoanAmount(rawInput: String): Double? = parseAmountInput(rawInput)

internal fun isValidLoanIsoDate(dateStr: String): Boolean = isValidLoanIsoDateString(dateStr)

internal fun isValidLoanPaymentDateTime(dateTimeStr: String): Boolean =
    isValidLoanPaymentDateTimeString(dateTimeStr)

fun calculateLoanDueBadgeInfo(
    installments: List<LoanInstallment>,
    todayIso: String
): LoanDueBadgeInfo? {
    val validInstallments = installments
        .filter { !it.isPaid && isValidLoanIsoDate(it.dueDate) }
        .sortedWith(compareBy<LoanInstallment> { it.dueDate.trim { ch -> ch.isWhitespace() } }.thenBy { it.id })
    val earliest = validInstallments.firstOrNull() ?: return null
    val nextDate = earliest.dueDate.trim { it.isWhitespace() }
    val isOverdue = isValidLoanIsoDate(todayIso) && nextDate < todayIso.trim { it.isWhitespace() }
    return LoanDueBadgeInfo(
        nextDueDate = nextDate,
        additionalCount = validInstallments.size - 1,
        isOverdue = isOverdue
    )
}

fun previewLoanInstallmentsAfterPayment(
    loan: Loan,
    paymentAmount: Double,
    targetInstallmentId: Long? = null
): List<LoanInstallment> {
    val sortedAll = loan.installments
        .filter { it.expectedAmount.isFinite() && it.expectedAmount > 0.0 }
        .sortedWith(compareBy<LoanInstallment> { it.dueDate.trim { ch -> ch.isWhitespace() } }.thenBy { it.id })
    if (sortedAll.isEmpty() || !paymentAmount.isFinite() || paymentAmount <= 0.0) {
        return sortedAll
    }

    val paidOnes = sortedAll.filter { it.isPaid }
    val unpaid = sortedAll.filter { !it.isPaid }
    if (unpaid.isEmpty()) return sortedAll

    val targetIndex = targetInstallmentId?.let { id -> unpaid.indexOfFirst { it.id == id }.takeIf { it >= 0 } } ?: 0
    var remainingToApply = BigDecimal.valueOf(paymentAmount)
    val orderedIndices = listOf(targetIndex) + unpaid.indices.filterNot { it == targetIndex }
    val updatedByIndex = arrayOfNulls<LoanInstallment>(unpaid.size)

    for (idx in orderedIndices) {
        val inst = unpaid[idx]
        if (remainingToApply <= BigDecimal.ZERO) {
            updatedByIndex[idx] = inst
            continue
        }
        val instRemaining = BigDecimal.valueOf(inst.remainingAmount)
        val applied = remainingToApply.min(instRemaining)
        remainingToApply = remainingToApply.subtract(applied)
        val existingPaid = if (inst.paymentAmount.isFinite() && inst.paymentAmount > 0.0) {
            BigDecimal.valueOf(inst.paymentAmount)
        } else {
            BigDecimal.ZERO
        }
        updatedByIndex[idx] = inst.copy(paymentAmount = existingPaid.add(applied).toDouble())
    }

    return (paidOnes + updatedByIndex.filterNotNull())
        .sortedWith(compareBy<LoanInstallment> { it.dueDate.trim { ch -> ch.isWhitespace() } }.thenBy { it.id })
}

fun hasFutureLoanInstallments(installments: List<LoanInstallment>, todayIso: String): Boolean {
    val normalizedToday = todayIso.trim { it.isWhitespace() }
    if (!isValidLoanIsoDate(normalizedToday)) return false
    return installments.any {
        !it.isPaid &&
            isValidLoanIsoDate(it.dueDate) &&
            it.dueDate.trim { ch -> ch.isWhitespace() } >= normalizedToday
    }
}

fun formatLoanShortDate(isoDate: String, languageTag: String): String {
    val trimmed = isoDate.trim { it.isWhitespace() }
    if (!isValidLoanIsoDate(trimmed)) return trimmed
    return try {
        val utc = TimeZone.getTimeZone("UTC")
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
            isLenient = false
            timeZone = utc
        }
        val parsed = parser.parse(trimmed) ?: return trimmed
        val cal = Calendar.getInstance(utc).apply { time = parsed }
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val year = cal.get(Calendar.YEAR)
        val locale = Locale.forLanguageTag(languageTag)
        val monthLabel = SimpleDateFormat("MMM", locale).apply { timeZone = utc }.format(parsed)
            .replace(".", "")
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
        "$day $monthLabel $year"
    } catch (_: Exception) {
        trimmed
    }
}

fun formatLoanPaymentDateTime(paidAt: String, languageTag: String): String {
    val trimmed = paidAt.trim { it.isWhitespace() }
    if (trimmed.isEmpty()) return trimmed
    val parts = trimmed.split(Regex("\\s+"))
    val formattedDate = formatLoanShortDate(parts[0], languageTag)
    return if (parts.size >= 2 && parts[1].isNotBlank()) {
        "$formattedDate ${parts[1]}"
    } else {
        formattedDate
    }
}

class LoanUseCase(
    private val loanRepository: LoanRepository,
    private val savingsRepository: SavingsRepository? = null,
    private val expenseRepository: ExpenseRepository? = null,
    private val loanMutex: Mutex = FinancialAllocationLock.mutex,
    private val currentDateProvider: () -> String = {
        SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
    },
    private val currentDateTimeProvider: (() -> String)? = null
) {
    fun todayIso(): String = currentDateProvider().trim { it.isWhitespace() }

    fun nowDateTimeIso(): String {
        val custom = currentDateTimeProvider?.invoke()?.trim { it.isWhitespace() }
        if (!custom.isNullOrEmpty()) return custom
        val today = todayIso()
        val time = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date())
        return if (isValidLoanIsoDate(today)) "$today $time" else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date())
    }

    fun getAllLoans(): Flow<List<Loan>> = loanRepository.getAllLoans()

    fun getAllPersons(): Flow<List<LoanPerson>> = loanRepository.getAllPersons()

    fun getAllSavings(): Flow<List<Saving>> = savingsRepository?.getAllSavings() ?: emptyFlow()

    fun getAllExpenses(): Flow<List<Expense>> = expenseRepository?.getAllExpenses() ?: emptyFlow()

    fun getSavingCategories(): Flow<List<Category>> = savingsRepository?.getAllCategories() ?: emptyFlow()

    fun filterActiveLoans(loans: List<Loan>, searchQuery: String = ""): List<Loan> =
        loans.filter { !it.isInHistory && matchesLoanPersonSearch(it.personName, searchQuery) }

    fun filterHistoryLoans(loans: List<Loan>, searchQuery: String = ""): List<Loan> =
        loans
            .filter { it.isInHistory && matchesLoanPersonSearch(it.personName, searchQuery) }
            .sortedWith(
                compareByDescending<Loan> { it.lastPaymentPaidAt.orEmpty() }
                    .thenByDescending { it.id }
            )

    fun filterPersons(persons: List<LoanPerson>, query: String): List<LoanPerson> =
        persons.filter { matchesLoanPersonSearch(it.name, query) }

    fun buildPersonSummaries(
        persons: List<LoanPerson>,
        loans: List<Loan>
    ): List<LoanPersonSummary> {
        val loansByPersonId = loans.filter { it.personId > 0L }.groupBy { it.personId }
        val unlinkedLoansByKey = loans.filter { it.personId <= 0L }.groupBy { normalizeLoanPersonKey(it.personName) }
        return persons.map { person ->
            val personKey = normalizeLoanPersonKey(person.name)
            val personLoans = (loansByPersonId[person.id].orEmpty() + unlinkedLoansByKey[personKey].orEmpty())
            val totalLent = sumMetric(personLoans) { it.amountLent }
            val totalToReceive = sumMetric(personLoans) { it.amountToReceive }
            val totalPaid = sumMetric(personLoans) { it.paidAmount }
            val totalPending = sumMetric(personLoans) { if (it.isInHistory) 0.0 else it.pendingAmount }
            val completedCount = personLoans.count { it.isInHistory }
            val activeCount = personLoans.size - completedCount
            LoanPersonSummary(
                person = person,
                totalLent = totalLent,
                totalToReceive = totalToReceive,
                totalPaid = totalPaid,
                totalPending = totalPending,
                activeLoansCount = activeCount,
                completedLoansCount = completedCount,
                totalLoansCount = personLoans.size
            )
        }.sortedWith(
            compareByDescending<LoanPersonSummary> { it.totalLent }
                .thenBy { it.person.name.lowercase(Locale.ROOT) }
                .thenBy { it.person.id }
        )
    }

    private fun <T> sumMetric(items: List<T>, selector: (T) -> Double): Double {
        val totalDecimal = items
            .map(selector)
            .filter { it.isFinite() && it > 0.0 }
            .sumBigDecimal()
        if (totalDecimal <= BigDecimal.ZERO) return 0.0
        val total = totalDecimal.toDouble()
        return if (total.isFinite()) total else Double.MAX_VALUE
    }

    fun calculateTotalReceivable(loans: List<Loan>): Double =
        sumMetric(loans) { it.pendingAmount }

    fun calculateTotalPaid(loans: List<Loan>): Double =
        sumMetric(loans) { it.paidAmount }

    fun calculateTotalLent(loans: List<Loan>): Double =
        sumMetric(loans) { it.amountLent }

    fun calculatePersonsTotalLent(summaries: List<LoanPersonSummary>): Double =
        sumMetric(summaries) { it.totalLent }

    fun calculatePersonsTotalPending(summaries: List<LoanPersonSummary>): Double =
        sumMetric(summaries) { it.totalPending }

    suspend fun addPerson(nameInput: String): LoanResult {
        val cleanName = normalizeLoanPersonName(nameInput)
        if (cleanName.isEmpty()) {
            return LoanResult.Error("Debes ingresar el nombre de la persona")
        }
        return loanMutex.withLock {
            val existingPersons = loanRepository.getAllPersons().first()
            val key = normalizeLoanPersonKey(cleanName)
            if (existingPersons.any { normalizeLoanPersonKey(it.name) == key }) {
                return@withLock LoanResult.Error("Ya existe una persona registrada con ese nombre")
            }
            loanRepository.insertPerson(cleanName)
            LoanResult.Success
        }
    }

    suspend fun updatePerson(personId: Long, nameInput: String): LoanResult {
        val cleanName = normalizeLoanPersonName(nameInput)
        if (cleanName.isEmpty()) {
            return LoanResult.Error("Debes ingresar el nombre de la persona")
        }
        return loanMutex.withLock {
            val existingPersons = loanRepository.getAllPersons().first()
            val target = existingPersons.find { it.id == personId }
                ?: return@withLock LoanResult.Error("Persona no encontrada")
            val key = normalizeLoanPersonKey(cleanName)
            if (existingPersons.any { it.id != personId && normalizeLoanPersonKey(it.name) == key }) {
                return@withLock LoanResult.Error("Ya existe otra persona registrada con ese nombre")
            }
            loanRepository.updatePerson(target.copy(name = cleanName))
            LoanResult.Success
        }
    }

    suspend fun deletePerson(personId: Long): LoanResult {
        return loanMutex.withLock {
            val existingPersons = loanRepository.getAllPersons().first()
            existingPersons.find { it.id == personId }
                ?: return@withLock LoanResult.Error("Persona no encontrada")
            val linkedCount = loanRepository.countLoansForPerson(personId)
            val allLoans = loanRepository.getAllLoans().first()
            if (linkedCount > 0 || allLoans.any { it.personId == personId }) {
                return@withLock LoanResult.Error(
                    "No se puede eliminar la persona porque tiene préstamos asociados"
                )
            }
            loanRepository.deletePerson(personId)
            LoanResult.Success
        }
    }

    fun calculateTabMetrics(loans: List<Loan>): LoanTabMetrics {
        val active = filterActiveLoans(loans)
        val history = filterHistoryLoans(loans)
        return LoanTabMetrics(
            activeReceivable = calculateTotalReceivable(active),
            activePaid = calculateTotalPaid(active),
            historyLent = calculateTotalLent(history),
            historyPaid = calculateTotalPaid(history)
        )
    }

    suspend fun reactivateLoan(loanId: Long): LoanResult {
        return loanMutex.withLock {
            val existingLoan = loanRepository.getAllLoans().first().find { it.id == loanId }
                ?: return@withLock LoanResult.Error("Préstamo no encontrado")
            if (!existingLoan.isSettled) {
                return@withLock LoanResult.Error("Solo se pueden reactivar préstamos completados")
            }
            if (!existingLoan.isReactivated) {
                loanRepository.setLoanReactivated(loanId = loanId, isReactivated = true)
            }
            LoanResult.Success
        }
    }

    fun previewInstallmentsAfterPayment(
        loan: Loan,
        paymentAmount: Double,
        targetInstallmentId: Long? = null
    ): List<LoanInstallment> = previewLoanInstallmentsAfterPayment(loan, paymentAmount, targetInstallmentId)

    fun hasFutureInstallments(installments: List<LoanInstallment>, todayIso: String = this.todayIso()): Boolean =
        hasFutureLoanInstallments(installments, todayIso)

    fun validateInstallmentDraft(
        dueDateInput: String,
        expectedAmountInput: String,
        persistedDueDate: String? = null,
        existingPaymentAmount: Double = 0.0
    ): LoanInstallmentValidationResult {
        val allowPast = persistedDueDate != null &&
            persistedDueDate.trim { it.isWhitespace() } == dueDateInput.trim { it.isWhitespace() }
        val (installment, error) = parseAndValidateInstallment(
            input = LoanInstallmentInput(
                dueDate = dueDateInput,
                expectedAmountInput = expectedAmountInput,
                paymentAmount = existingPaymentAmount
            ),
            today = todayIso(),
            allowPersistedPastDate = allowPast
        )
        return if (installment != null) {
            LoanInstallmentValidationResult.Valid(installment)
        } else {
            LoanInstallmentValidationResult.Error(error ?: "Datos de cuota inválidos")
        }
    }

    suspend fun saveLoan(
        personNameInput: String,
        amountLentInput: String,
        amountToReceiveInput: String,
        noteInput: String = "",
        savingCategoryInput: String = "",
        installmentInputs: List<LoanInstallmentInput> = emptyList(),
        personId: Long = 0L
    ): LoanResult = saveLoanReturningCreated(
        personNameInput = personNameInput,
        amountLentInput = amountLentInput,
        amountToReceiveInput = amountToReceiveInput,
        noteInput = noteInput,
        savingCategoryInput = savingCategoryInput,
        installmentInputs = installmentInputs,
        personId = personId
    ).first

    suspend fun saveLoanReturningCreated(
        personNameInput: String,
        amountLentInput: String,
        amountToReceiveInput: String,
        noteInput: String = "",
        savingCategoryInput: String = "",
        installmentInputs: List<LoanInstallmentInput> = emptyList(),
        personId: Long = 0L
    ): Pair<LoanResult, Loan?> {
        val trimmedPerson = normalizeLoanPersonName(personNameInput)
        if (trimmedPerson.isEmpty()) {
            return LoanResult.Error("Debes ingresar el nombre de la persona") to null
        }

        val amountLent = parseAmountInput(amountLentInput) ?: 0.0
        if (!amountLent.isFinite() || amountLent <= 0.0) {
            return LoanResult.Error("El monto prestado debe ser mayor a cero") to null
        }

        val amountToReceive = parseAmountInput(amountToReceiveInput)
        if (amountToReceive == null || !amountToReceive.isFinite() ||
            BigDecimal.valueOf(amountToReceive) < BigDecimal.valueOf(amountLent)
        ) {
            return LoanResult.Error("El monto a recibir debe ser mayor o igual al monto prestado") to null
        }

        val (validatedInstallments, scheduleError) = validateScheduleForLoan(
            inputs = installmentInputs,
            expectedTargetAmount = amountToReceive,
            existingById = emptyMap()
        )
        if (scheduleError != null) {
            return LoanResult.Error(scheduleError) to null
        }

        val trimmedNote = noteInput.trim { it.isWhitespace() }
        val trimmedSavingCategory = savingCategoryInput.trim { it.isWhitespace() }
        if (trimmedSavingCategory.isEmpty()) {
            val draftLoan = Loan(
                personName = trimmedPerson,
                amountLent = amountLent,
                amountToReceive = amountToReceive,
                note = trimmedNote,
                savingCategory = "",
                installments = validatedInstallments,
                personId = personId
            )
            val newId = loanRepository.insertLoan(draftLoan)
            return LoanResult.Success to draftLoan.copy(id = newId)
        }

        val savingsRepo = savingsRepository
            ?: return LoanResult.Error("Módulo de ahorros no configurado") to null

        return loanMutex.withLock {
            val allSavings = savingsRepo.getAllSavings().first()
            val allExpenses = expenseRepository?.getAllExpenses()?.first() ?: emptyList()
            val allLoans = loanRepository.getAllLoans().first()
            val matchingSavings = allSavings.filter {
                it.amount.isFinite() && it.amount > 0.0 &&
                    it.category.trim { ch -> ch.isWhitespace() }.equals(trimmedSavingCategory, ignoreCase = true)
            }
            val matchingRepaymentCategory = allLoans
                .flatMap { it.payments }
                .firstOrNull {
                    it.amount.isFinite() && it.amount > 0.0 &&
                        it.savingCategory.trim { ch -> ch.isWhitespace() }.equals(trimmedSavingCategory, ignoreCase = true)
                }?.savingCategory?.trim { it.isWhitespace() }
            val available = calculateCategoryAvailableSavings(
                categoryName = trimmedSavingCategory,
                savings = allSavings,
                expenses = allExpenses,
                loans = allLoans
            )
            val canonicalCategory = matchingSavings.firstOrNull()?.category?.trim { it.isWhitespace() }
                ?: matchingRepaymentCategory
            if (canonicalCategory == null || BigDecimal.valueOf(amountLent) > available) {
                return@withLock LoanResult.Error("Saldo insuficiente en la categoría de ahorro") to null
            }

            val draftLoan = Loan(
                personName = trimmedPerson,
                amountLent = amountLent,
                amountToReceive = amountToReceive,
                note = trimmedNote,
                savingCategory = canonicalCategory,
                installments = validatedInstallments,
                personId = personId
            )
            val newId = loanRepository.insertLoan(draftLoan)
            LoanResult.Success to draftLoan.copy(id = newId)
        }
    }

    suspend fun recordLoanPayment(
        loanId: Long,
        amountInput: String,
        paidAtInput: String,
        savingCategoryInput: String = "",
        targetInstallmentId: Long? = null,
        scheduleOption: PartialPaymentScheduleOption = PartialPaymentScheduleOption.KeepCurrent
    ): LoanResult {
        val amount = parseAmountInput(amountInput)
        if (amount == null || !amount.isFinite() || amount <= 0.0) {
            return LoanResult.Error("El monto del pago debe ser mayor a cero")
        }

        val trimmedPaidAt = paidAtInput.trim { it.isWhitespace() }
        if (!isValidLoanPaymentDateTime(trimmedPaidAt)) {
            return LoanResult.Error("La fecha y hora del pago no son válidas")
        }

        val savingsRepo = savingsRepository
            ?: return LoanResult.Error("Módulo de ahorros no configurado")

        return loanMutex.withLock {
            val allLoans = loanRepository.getAllLoans().first()
            val loan = allLoans.find { it.id == loanId }
                ?: return@withLock LoanResult.Error("Préstamo no encontrado")

            val pendingBefore = BigDecimal.valueOf(loan.pendingAmount)
            if (pendingBefore <= BigDecimal.ZERO) {
                return@withLock LoanResult.Error("El préstamo ya está saldado")
            }

            val paymentDec = BigDecimal.valueOf(amount)
            if (paymentDec > pendingBefore) {
                return@withLock LoanResult.Error("El monto del pago supera el saldo pendiente")
            }

            val unpaidBefore = loan.installments
                .filter { !it.isPaid }
                .sortedWith(compareBy<LoanInstallment> { it.dueDate.trim { ch -> ch.isWhitespace() } }.thenBy { it.id })
            val resolvedTargetInstallment = if (unpaidBefore.isNotEmpty()) {
                if (targetInstallmentId != null) {
                    unpaidBefore.find { it.id == targetInstallmentId }
                        ?: return@withLock LoanResult.Error("Debes seleccionar una cuota pendiente válida")
                } else {
                    unpaidBefore.first()
                }
            } else {
                null
            }

            val categories = savingsRepo.getAllCategories().first()
            val destinationCategory = if (loan.savingCategory.trim { it.isWhitespace() }.isNotEmpty()) {
                val origin = loan.savingCategory.trim { it.isWhitespace() }
                categories.find { it.name.trim { ch -> ch.isWhitespace() }.equals(origin, ignoreCase = true) }
                    ?.name?.trim { it.isWhitespace() } ?: origin
            } else {
                val chosen = savingCategoryInput.trim { it.isWhitespace() }
                if (chosen.isEmpty()) {
                    return@withLock LoanResult.Error("Debes seleccionar una categoría de ahorro destino")
                }
                val matched = categories.find {
                    it.name.trim { ch -> ch.isWhitespace() }.equals(chosen, ignoreCase = true)
                } ?: return@withLock LoanResult.Error("La categoría de ahorro seleccionada no existe")
                matched.name.trim { it.isWhitespace() }
            }

            val remainingAfter = pendingBefore.subtract(paymentDec).max(BigDecimal.ZERO)
            val (updatedInstallments, scheduleError) = resolveUpdatedInstallmentsForPayment(
                loan = loan,
                paymentAmount = amount,
                targetInstallmentId = resolvedTargetInstallment?.id,
                remainingAfter = remainingAfter,
                scheduleOption = scheduleOption
            )
            if (scheduleError != null) {
                return@withLock LoanResult.Error(scheduleError)
            }

            loanRepository.recordPayment(
                payment = LoanPayment(
                    loanId = loan.id,
                    amount = amount,
                    paidAt = trimmedPaidAt,
                    savingCategory = destinationCategory,
                    installmentId = resolvedTargetInstallment?.id
                ),
                updatedInstallments = updatedInstallments.map { it.copy(loanId = loan.id) }
            )
            if (loan.isReactivated) {
                loanRepository.setLoanReactivated(loanId = loan.id, isReactivated = false)
            }
            LoanResult.Success
        }
    }

    fun recomputeInstallmentsWithoutPayment(loan: Loan, excludedPaymentId: Long): List<LoanInstallment> {
        val baseInstallments = loan.installments
            .map { it.copy(paymentAmount = 0.0) }
            .sortedWith(compareBy<LoanInstallment> { it.dueDate.trim { ch -> ch.isWhitespace() } }.thenBy { it.id })
        if (baseInstallments.isEmpty()) return emptyList()

        val remainingPayments = loan.payments
            .filterNot { it.id == excludedPaymentId }
            .sortedWith(compareBy<LoanPayment> { it.paidAt }.thenBy { it.id })

        val amountToReceiveDec = if (loan.amountToReceive.isFinite() && loan.amountToReceive > 0.0) {
            BigDecimal.valueOf(loan.amountToReceive)
        } else {
            BigDecimal.ZERO
        }
        val baseExpectedSum = baseInstallments
            .filter { it.expectedAmount.isFinite() && it.expectedAmount > 0.0 }
            .map { it.expectedAmount }
            .sumBigDecimal()
        var preScheduleDeficit = amountToReceiveDec.subtract(baseExpectedSum).max(BigDecimal.ZERO)

        val baseIds = baseInstallments.map { it.id }.filter { it > 0L }.toSet()
        val paymentsToReplay = mutableListOf<LoanPayment>()
        for (payment in remainingPayments) {
            if (!payment.amount.isFinite() || payment.amount <= 0.0) continue
            val isLinkedToBase = payment.installmentId != null && payment.installmentId in baseIds
            if (!isLinkedToBase && preScheduleDeficit > BigDecimal.ZERO) {
                val payDec = BigDecimal.valueOf(payment.amount)
                if (payDec <= preScheduleDeficit) {
                    preScheduleDeficit = preScheduleDeficit.subtract(payDec)
                    continue
                } else {
                    val residual = payDec.subtract(preScheduleDeficit)
                    preScheduleDeficit = BigDecimal.ZERO
                    paymentsToReplay.add(payment.copy(amount = residual.toDouble()))
                    continue
                }
            }
            paymentsToReplay.add(payment)
        }

        val reconciledBase = if (preScheduleDeficit > BigDecimal.ZERO) {
            val lastIdx = baseInstallments.lastIndex
            baseInstallments.mapIndexed { idx, inst ->
                if (idx == lastIdx) {
                    val baseExp = if (inst.expectedAmount.isFinite() && inst.expectedAmount > 0.0) {
                        BigDecimal.valueOf(inst.expectedAmount)
                    } else {
                        BigDecimal.ZERO
                    }
                    inst.copy(expectedAmount = baseExp.add(preScheduleDeficit).toDouble())
                } else {
                    inst
                }
            }
        } else {
            baseInstallments
        }

        var runningLoan = loan.copy(installments = reconciledBase, payments = emptyList())
        for (payment in paymentsToReplay) {
            if (!payment.amount.isFinite() || payment.amount <= 0.0) continue
            val nextInstallments = previewLoanInstallmentsAfterPayment(
                loan = runningLoan,
                paymentAmount = payment.amount,
                targetInstallmentId = payment.installmentId
            )
            runningLoan = runningLoan.copy(
                installments = nextInstallments,
                payments = runningLoan.payments + payment
            )
        }
        return runningLoan.installments
    }

    suspend fun updateLoanPayment(
        loanId: Long,
        paymentId: Long,
        amountInput: String,
        paidAtInput: String,
        savingCategoryInput: String = "",
        targetInstallmentId: Long? = null,
        scheduleOption: PartialPaymentScheduleOption = PartialPaymentScheduleOption.KeepCurrent
    ): LoanResult {
        val amount = parseAmountInput(amountInput)
        if (amount == null || !amount.isFinite() || amount <= 0.0) {
            return LoanResult.Error("El monto del pago debe ser mayor a cero")
        }

        val trimmedPaidAt = paidAtInput.trim { it.isWhitespace() }
        if (!isValidLoanPaymentDateTime(trimmedPaidAt)) {
            return LoanResult.Error("La fecha y hora del pago no son válidas")
        }

        val savingsRepo = savingsRepository
            ?: return LoanResult.Error("Módulo de ahorros no configurado")

        return loanMutex.withLock {
            val allLoans = loanRepository.getAllLoans().first()
            val loan = allLoans.find { it.id == loanId }
                ?: return@withLock LoanResult.Error("Préstamo no encontrado")
            val existingPayment = loan.payments.find { it.id == paymentId }
                ?: return@withLock LoanResult.Error("Pago no encontrado")

            val otherPayments = loan.payments.filterNot { it.id == paymentId }
            val otherPaidDec = otherPayments
                .filter { it.amount.isFinite() && it.amount > 0.0 }
                .map { it.amount }
                .sumBigDecimal()
            val maxAllowed = BigDecimal.valueOf(loan.amountToReceive)
                .subtract(otherPaidDec)
                .max(BigDecimal.ZERO)
            val paymentDec = BigDecimal.valueOf(amount)
            if (paymentDec > maxAllowed) {
                return@withLock LoanResult.Error("El monto del pago supera el saldo pendiente")
            }

            val categories = savingsRepo.getAllCategories().first()
            val destinationCategory = if (loan.savingCategory.trim { it.isWhitespace() }.isNotEmpty()) {
                val origin = loan.savingCategory.trim { it.isWhitespace() }
                categories.find { it.name.trim { ch -> ch.isWhitespace() }.equals(origin, ignoreCase = true) }
                    ?.name?.trim { it.isWhitespace() } ?: origin
            } else {
                val chosen = savingCategoryInput.trim { it.isWhitespace() }
                if (chosen.isEmpty()) {
                    return@withLock LoanResult.Error("Debes seleccionar una categoría de ahorro destino")
                }
                val matched = categories.find {
                    it.name.trim { ch -> ch.isWhitespace() }.equals(chosen, ignoreCase = true)
                } ?: return@withLock LoanResult.Error("La categoría de ahorro seleccionada no existe")
                matched.name.trim { it.isWhitespace() }
            }

            val updatedPayment = existingPayment.copy(
                amount = amount,
                paidAt = trimmedPaidAt,
                savingCategory = destinationCategory
            )
            val allSavings = savingsRepo.getAllSavings().first()
            val allExpenses = expenseRepository?.getAllExpenses()?.first() ?: emptyList()
            val simulatedLoans = allLoans.map {
                if (it.id == loanId) it.copy(payments = otherPayments + updatedPayment) else it
            }
            val oldCat = existingPayment.savingCategory.trim { it.isWhitespace() }
            if (oldCat.isNotEmpty()) {
                val inflowsBefore = calculateCategorySavingsInflows(oldCat, allSavings, allLoans)
                val inflowsAfter = calculateCategorySavingsInflows(oldCat, allSavings, simulatedLoans)
                val outflows = calculateCategorySavingsOutflows(oldCat, allExpenses, allLoans)
                if (inflowsAfter < inflowsBefore && outflows > inflowsAfter) {
                    return@withLock LoanResult.Error("No se puede modificar el pago porque el ahorro acreditado respalda gastos o préstamos registrados")
                }
            }

            val installmentsAfterOthers = recomputeInstallmentsWithoutPayment(loan, paymentId)
            val unpaidAfterOthers = installmentsAfterOthers
                .filter { !it.isPaid }
                .sortedWith(compareBy<LoanInstallment> { it.dueDate.trim { ch -> ch.isWhitespace() } }.thenBy { it.id })
            val resolvedTargetInstallment = if (unpaidAfterOthers.isNotEmpty()) {
                if (targetInstallmentId != null) {
                    unpaidAfterOthers.find { it.id == targetInstallmentId }
                        ?: return@withLock LoanResult.Error("Debes seleccionar una cuota pendiente válida")
                } else {
                    unpaidAfterOthers.first()
                }
            } else {
                null
            }

            val loanForApply = loan.copy(payments = otherPayments, installments = installmentsAfterOthers)
            val remainingAfter = maxAllowed.subtract(paymentDec).max(BigDecimal.ZERO)
            val (updatedInstallments, scheduleError) = resolveUpdatedInstallmentsForPayment(
                loan = loanForApply,
                paymentAmount = amount,
                targetInstallmentId = resolvedTargetInstallment?.id,
                remainingAfter = remainingAfter,
                scheduleOption = scheduleOption
            )
            if (scheduleError != null) {
                return@withLock LoanResult.Error(scheduleError)
            }

            loanRepository.updatePayment(
                payment = updatedPayment.copy(installmentId = resolvedTargetInstallment?.id),
                updatedInstallments = updatedInstallments.map { it.copy(loanId = loan.id) }
            )
            if (loan.isReactivated) {
                loanRepository.setLoanReactivated(loanId = loan.id, isReactivated = false)
            }
            LoanResult.Success
        }
    }

    suspend fun deleteLoanPayment(loanId: Long, paymentId: Long): LoanResult {
        return loanMutex.withLock {
            val allLoans = loanRepository.getAllLoans().first()
            val loan = allLoans.find { it.id == loanId }
                ?: return@withLock LoanResult.Error("Préstamo no encontrado")
            val existingPayment = loan.payments.find { it.id == paymentId }
                ?: return@withLock LoanResult.Error("Pago no encontrado")

            val remainingPayments = loan.payments.filterNot { it.id == paymentId }
            val savingsRepo = savingsRepository
            if (savingsRepo != null && existingPayment.savingCategory.trim { it.isWhitespace() }.isNotEmpty()) {
                val allSavings = savingsRepo.getAllSavings().first()
                val allExpenses = expenseRepository?.getAllExpenses()?.first() ?: emptyList()
                val simulatedLoans = allLoans.map {
                    if (it.id == loanId) it.copy(payments = remainingPayments) else it
                }
                val cat = existingPayment.savingCategory.trim { it.isWhitespace() }
                val outflows = calculateCategorySavingsOutflows(cat, allExpenses, allLoans)
                val inflowsAfter = calculateCategorySavingsInflows(cat, allSavings, simulatedLoans)
                if (outflows > inflowsAfter) {
                    return@withLock LoanResult.Error("No se puede eliminar el pago porque el ahorro acreditado respalda gastos o préstamos registrados")
                }
            }

            val updatedInstallments = recomputeInstallmentsWithoutPayment(loan, paymentId)
            loanRepository.deletePayment(
                loanId = loanId,
                paymentId = paymentId,
                updatedInstallments = updatedInstallments.map { it.copy(loanId = loanId) }
            )
            if (loan.isReactivated) {
                loanRepository.setLoanReactivated(loanId = loanId, isReactivated = false)
            }
            LoanResult.Success
        }
    }

    private fun resolveUpdatedInstallmentsForPayment(
        loan: Loan,
        paymentAmount: Double,
        targetInstallmentId: Long?,
        remainingAfter: BigDecimal,
        scheduleOption: PartialPaymentScheduleOption
    ): Pair<List<LoanInstallment>, String?> {
        val afterApplying = previewLoanInstallmentsAfterPayment(loan, paymentAmount, targetInstallmentId)
        if (remainingAfter <= BigDecimal.ZERO) {
            return afterApplying to null
        }

        val today = todayIso()
        val settledOnes = afterApplying.filter { it.isPaid }
        val unpaidAfter = afterApplying.filter { !it.isPaid }

        return when (scheduleOption) {
            is PartialPaymentScheduleOption.KeepCurrent -> {
                afterApplying to null
            }
            is PartialPaymentScheduleOption.SetNewDueDate -> {
                val trimmedDate = scheduleOption.dueDate.trim { it.isWhitespace() }
                val dateError = validateFutureDate(trimmedDate, today)
                if (dateError != null) {
                    emptyList<LoanInstallment>() to dateError
                } else {
                    val finalizedPaidFromUnpaid = unpaidAfter.mapNotNull { inst ->
                        val paidDec = BigDecimal.valueOf(inst.paymentAmount)
                        if (paidDec > BigDecimal.ZERO) {
                            inst.copy(expectedAmount = paidDec.toDouble())
                        } else {
                            null
                        }
                    }
                    val nextInst = LoanInstallment(
                        loanId = loan.id,
                        dueDate = trimmedDate,
                        expectedAmount = remainingAfter.toDouble(),
                        paymentAmount = 0.0
                    )
                    (settledOnes + finalizedPaidFromUnpaid + nextInst)
                        .sortedWith(compareBy<LoanInstallment> { it.dueDate.trim { ch -> ch.isWhitespace() } }.thenBy { it.id }) to null
                }
            }
            is PartialPaymentScheduleOption.AddInstallment -> {
                val trimmedDate = scheduleOption.dueDate.trim { it.isWhitespace() }
                val dateError = validateFutureDate(trimmedDate, today)
                if (dateError != null) {
                    return emptyList<LoanInstallment>() to dateError
                }
                val extraAmount = parseAmountInput(scheduleOption.amountInput)
                if (extraAmount == null || !extraAmount.isFinite() || extraAmount <= 0.0) {
                    return emptyList<LoanInstallment>() to "El monto de la nueva cuota debe ser mayor a cero"
                }
                val extraDec = BigDecimal.valueOf(extraAmount)
                if (extraDec > remainingAfter) {
                    return emptyList<LoanInstallment>() to "El monto de la nueva cuota supera el saldo pendiente"
                }
                if (unpaidAfter.isEmpty()) {
                    if (extraDec.compareTo(remainingAfter) != 0) {
                        return emptyList<LoanInstallment>() to
                            "La suma de los montos esperados debe ser exactamente igual al monto pendiente"
                    }
                    val added = LoanInstallment(
                        loanId = loan.id,
                        dueDate = trimmedDate,
                        expectedAmount = extraDec.toDouble(),
                        paymentAmount = 0.0
                    )
                    return (settledOnes + added)
                        .sortedWith(compareBy<LoanInstallment> { it.dueDate.trim { ch -> ch.isWhitespace() } }.thenBy { it.id }) to null
                }

                var toDeduct = extraDec
                val adjustedUnpaid = mutableListOf<LoanInstallment>()
                for (inst in unpaidAfter) {
                    val paidDec = BigDecimal.valueOf(inst.paymentAmount)
                    val remDec = BigDecimal.valueOf(inst.remainingAmount)
                    if (toDeduct <= BigDecimal.ZERO) {
                        adjustedUnpaid.add(inst)
                    } else if (remDec <= toDeduct) {
                        toDeduct = toDeduct.subtract(remDec)
                        if (paidDec > BigDecimal.ZERO) {
                            adjustedUnpaid.add(inst.copy(expectedAmount = paidDec.toDouble()))
                        }
                    } else {
                        val newRem = remDec.subtract(toDeduct)
                        toDeduct = BigDecimal.ZERO
                        adjustedUnpaid.add(inst.copy(expectedAmount = paidDec.add(newRem).toDouble()))
                    }
                }
                if (toDeduct > BigDecimal.ZERO) {
                    return emptyList<LoanInstallment>() to
                        "No hay suficiente saldo programado en cuotas pendientes para redistribuir"
                }
                val added = LoanInstallment(
                    loanId = loan.id,
                    dueDate = trimmedDate,
                    expectedAmount = extraDec.toDouble(),
                    paymentAmount = 0.0
                )
                (settledOnes + adjustedUnpaid + added)
                    .sortedWith(compareBy<LoanInstallment> { it.dueDate.trim { ch -> ch.isWhitespace() } }.thenBy { it.id }) to null
            }
            is PartialPaymentScheduleOption.AdjustNextInstallment -> {
                if (unpaidAfter.isEmpty()) {
                    return emptyList<LoanInstallment>() to "No hay una siguiente cuota para ajustar"
                }
                val adjustedRemaining = parseAmountInput(scheduleOption.amountInput)
                if (adjustedRemaining == null || !adjustedRemaining.isFinite() || adjustedRemaining <= 0.0) {
                    return emptyList<LoanInstallment>() to "El monto de la siguiente cuota debe ser mayor a cero"
                }
                val adjustedDec = BigDecimal.valueOf(adjustedRemaining)
                if (adjustedDec > remainingAfter) {
                    return emptyList<LoanInstallment>() to "El monto de la siguiente cuota supera el saldo pendiente"
                }
                val first = unpaidAfter.first()
                val firstPaid = BigDecimal.valueOf(first.paymentAmount)
                val updatedFirst = first.copy(expectedAmount = firstPaid.add(adjustedDec).toDouble())

                if (adjustedDec.compareTo(remainingAfter) == 0) {
                    val finalizedTail = unpaidAfter.drop(1).mapNotNull { inst ->
                        val paidDec = BigDecimal.valueOf(inst.paymentAmount)
                        if (paidDec > BigDecimal.ZERO) inst.copy(expectedAmount = paidDec.toDouble()) else null
                    }
                    return (settledOnes + updatedFirst + finalizedTail)
                        .sortedWith(compareBy<LoanInstallment> { it.dueDate.trim { ch -> ch.isWhitespace() } }.thenBy { it.id }) to null
                }

                val restTarget = remainingAfter.subtract(adjustedDec)
                if (unpaidAfter.size == 1) {
                    val trimmedRemDate = scheduleOption.remainderDueDate.trim { it.isWhitespace() }
                    val dateError = validateFutureDate(trimmedRemDate, today)
                    if (dateError != null) {
                        return emptyList<LoanInstallment>() to dateError
                    }
                    val remInst = LoanInstallment(
                        loanId = loan.id,
                        dueDate = trimmedRemDate,
                        expectedAmount = restTarget.toDouble(),
                        paymentAmount = 0.0
                    )
                    (settledOnes + updatedFirst + remInst)
                        .sortedWith(compareBy<LoanInstallment> { it.dueDate.trim { ch -> ch.isWhitespace() } }.thenBy { it.id }) to null
                } else {
                    val tail = unpaidAfter.drop(1)
                    val tailRemSum = tail.map { it.remainingAmount }.sumBigDecimal()
                    val rebalancedTail = if (restTarget >= tailRemSum) {
                        val extra = restTarget.subtract(tailRemSum)
                        tail.mapIndexed { idx, inst ->
                            if (idx == tail.lastIndex) {
                                inst.copy(expectedAmount = BigDecimal.valueOf(inst.expectedAmount).add(extra).toDouble())
                            } else {
                                inst
                            }
                        }
                    } else {
                        var budget = restTarget
                        val kept = mutableListOf<LoanInstallment>()
                        for (inst in tail) {
                            val paidDec = BigDecimal.valueOf(inst.paymentAmount)
                            val remDec = BigDecimal.valueOf(inst.remainingAmount)
                            if (budget <= BigDecimal.ZERO) {
                                if (paidDec > BigDecimal.ZERO) {
                                    kept.add(inst.copy(expectedAmount = paidDec.toDouble()))
                                }
                            } else if (remDec <= budget) {
                                kept.add(inst)
                                budget = budget.subtract(remDec)
                            } else {
                                kept.add(inst.copy(expectedAmount = paidDec.add(budget).toDouble()))
                                budget = BigDecimal.ZERO
                            }
                        }
                        kept
                    }
                    (settledOnes + updatedFirst + rebalancedTail)
                        .sortedWith(compareBy<LoanInstallment> { it.dueDate.trim { ch -> ch.isWhitespace() } }.thenBy { it.id }) to null
                }
            }
        }
    }

    private fun validateFutureDate(trimmedDate: String, today: String): String? {
        if (!isValidLoanIsoDate(trimmedDate)) {
            return "La fecha de la cuota no es válida"
        }
        if (!isValidLoanIsoDate(today) || trimmedDate < today) {
            return "No se pueden programar cuotas con fecha anterior a hoy"
        }
        return null
    }

    suspend fun updateLoanInstallments(
        loanId: Long,
        installmentInputs: List<LoanInstallmentInput>
    ): LoanResult {
        return loanMutex.withLock {
            val existingLoan = loanRepository.getAllLoans().first().find { it.id == loanId }
                ?: return@withLock LoanResult.Error("Préstamo no encontrado")

            val existingById = existingLoan.installments
                .filter { it.id > 0L }
                .associateBy { it.id }

            val (validatedInstallments, scheduleError) = validateScheduleForLoan(
                inputs = installmentInputs,
                expectedTargetAmount = existingLoan.pendingAmount,
                existingById = existingById
            )
            if (scheduleError != null) {
                return@withLock LoanResult.Error(scheduleError)
            }

            loanRepository.replaceInstallments(
                loanId = loanId,
                installments = validatedInstallments.map { it.copy(loanId = loanId) }
            )
            LoanResult.Success
        }
    }

    suspend fun updateLoan(
        loanId: Long,
        personNameInput: String,
        amountLentInput: String,
        amountToReceiveInput: String,
        noteInput: String = "",
        savingCategoryInput: String = "",
        installmentInputs: List<LoanInstallmentInput> = emptyList(),
        personId: Long = 0L
    ): LoanResult {
        val trimmedPerson = normalizeLoanPersonName(personNameInput)
        if (trimmedPerson.isEmpty()) {
            return LoanResult.Error("Debes ingresar el nombre de la persona")
        }

        val amountLent = parseAmountInput(amountLentInput) ?: 0.0
        if (!amountLent.isFinite() || amountLent <= 0.0) {
            return LoanResult.Error("El monto prestado debe ser mayor a cero")
        }

        val amountToReceive = parseAmountInput(amountToReceiveInput)
        if (amountToReceive == null || !amountToReceive.isFinite() ||
            BigDecimal.valueOf(amountToReceive) < BigDecimal.valueOf(amountLent)
        ) {
            return LoanResult.Error("El monto a recibir debe ser mayor o igual al monto prestado")
        }

        val trimmedNote = noteInput.trim { it.isWhitespace() }
        val trimmedSavingCategory = savingCategoryInput.trim { it.isWhitespace() }

        return loanMutex.withLock {
            val allLoans = loanRepository.getAllLoans().first()
            val existingLoan = allLoans.find { it.id == loanId }
                ?: return@withLock LoanResult.Error("Préstamo no encontrado")

            val existingPaidDec = existingLoan.payments
                .filter { it.amount.isFinite() && it.amount > 0.0 }
                .map { it.amount }
                .sumBigDecimal()
            if (BigDecimal.valueOf(amountToReceive) < existingPaidDec) {
                return@withLock LoanResult.Error("El monto a recibir no puede ser menor al monto ya pagado")
            }

            val existingById = existingLoan.installments
                .filter { it.id > 0L }
                .associateBy { it.id }

            val pendingTarget = BigDecimal.valueOf(amountToReceive)
                .subtract(existingPaidDec)
                .max(BigDecimal.ZERO)
                .toDouble()

            val (validatedInstallments, scheduleError) = validateScheduleForLoan(
                inputs = installmentInputs,
                expectedTargetAmount = pendingTarget,
                existingById = existingById
            )
            if (scheduleError != null) {
                return@withLock LoanResult.Error(scheduleError)
            }

            val resolvedCategory = if (trimmedSavingCategory.isEmpty()) {
                ""
            } else {
                val savingsRepo = savingsRepository
                    ?: return@withLock LoanResult.Error("Módulo de ahorros no configurado")
                val allSavings = savingsRepo.getAllSavings().first()
                val allExpenses = expenseRepository?.getAllExpenses()?.first() ?: emptyList()
                val matchingSavings = allSavings.filter {
                    it.amount.isFinite() && it.amount > 0.0 &&
                        it.category.trim { ch -> ch.isWhitespace() }.equals(trimmedSavingCategory, ignoreCase = true)
                }
                val matchingRepaymentCategory = allLoans
                    .flatMap { it.payments }
                    .firstOrNull {
                        it.amount.isFinite() && it.amount > 0.0 &&
                            it.savingCategory.trim { ch -> ch.isWhitespace() }.equals(trimmedSavingCategory, ignoreCase = true)
                    }?.savingCategory?.trim { it.isWhitespace() }
                val available = calculateCategoryAvailableSavings(
                    categoryName = trimmedSavingCategory,
                    savings = allSavings,
                    expenses = allExpenses,
                    loans = allLoans,
                    excludeLoanId = loanId
                )
                val canonicalCategory = matchingSavings.firstOrNull()?.category?.trim { it.isWhitespace() }
                    ?: matchingRepaymentCategory
                if (canonicalCategory == null || BigDecimal.valueOf(amountLent) > available) {
                    return@withLock LoanResult.Error("Saldo insuficiente en la categoría de ahorro")
                }
                canonicalCategory
            }

            val resolvedPersonId = when {
                personId > 0L -> personId
                normalizeLoanPersonKey(trimmedPerson) == normalizeLoanPersonKey(existingLoan.personName) ->
                    existingLoan.personId
                else -> 0L
            }
            loanRepository.updateLoan(
                Loan(
                    id = loanId,
                    personName = trimmedPerson,
                    amountLent = amountLent,
                    amountToReceive = amountToReceive,
                    note = trimmedNote,
                    savingCategory = resolvedCategory,
                    installments = validatedInstallments.map { it.copy(loanId = loanId) },
                    payments = existingLoan.payments,
                    isReactivated = false,
                    personId = resolvedPersonId
                )
            )
            LoanResult.Success
        }
    }

    suspend fun deleteLoan(loanId: Long): LoanResult {
        return loanMutex.withLock {
            val allLoans = loanRepository.getAllLoans().first()
            val existingLoan = allLoans.find { it.id == loanId }
                ?: return@withLock LoanResult.Error("Préstamo no encontrado")

            val savingsRepo = savingsRepository
            if (savingsRepo != null && existingLoan.payments.isNotEmpty()) {
                val affectedCategories = existingLoan.payments
                    .filter { it.amount.isFinite() && it.amount > 0.0 }
                    .map { it.savingCategory.trim { ch -> ch.isWhitespace() } }
                    .filter { it.isNotEmpty() }
                    .distinctBy { it.lowercase(Locale.ROOT) }
                if (affectedCategories.isNotEmpty()) {
                    val allSavings = savingsRepo.getAllSavings().first()
                    val allExpenses = expenseRepository?.getAllExpenses()?.first() ?: emptyList()
                    val remainingLoans = allLoans.filterNot { it.id == loanId }
                    for (category in affectedCategories) {
                        val outflowsAfter = calculateCategorySavingsOutflows(category, allExpenses, remainingLoans)
                        val inflowsAfter = calculateCategorySavingsInflows(category, allSavings, remainingLoans)
                        if (outflowsAfter > inflowsAfter) {
                            return@withLock LoanResult.Error(
                                "No se puede eliminar el préstamo porque sus pagos acreditados respaldan gastos o préstamos registrados"
                            )
                        }
                    }
                }
            }

            loanRepository.deleteLoan(loanId)
            LoanResult.Success
        }
    }

    private fun validateScheduleForLoan(
        inputs: List<LoanInstallmentInput>,
        expectedTargetAmount: Double,
        existingById: Map<Long, LoanInstallment>
    ): Pair<List<LoanInstallment>, String?> {
        val paidExistingIds = existingById.values
            .filter { it.paymentAmount.isFinite() && it.paymentAmount > 0.0 }
            .map { it.id }
            .toSet()

        if (inputs.isEmpty()) {
            return if (paidExistingIds.isEmpty()) {
                emptyList<LoanInstallment>() to null
            } else {
                emptyList<LoanInstallment>() to "No se pueden eliminar cuotas que ya tienen pagos registrados"
            }
        }

        val today = todayIso()
        val parsed = mutableListOf<LoanInstallment>()
        val seenPersistedIds = mutableSetOf<Long>()
        for (input in inputs) {
            if (input.persistedId < 0L) {
                return emptyList<LoanInstallment>() to "La cuota seleccionada no existe"
            }
            val existing = if (input.persistedId > 0L) {
                if (!seenPersistedIds.add(input.persistedId)) {
                    return emptyList<LoanInstallment>() to "No se pueden duplicar cuotas existentes"
                }
                existingById[input.persistedId]
                    ?: return emptyList<LoanInstallment>() to "La cuota seleccionada no existe"
            } else {
                if (!input.paymentAmount.isFinite() || input.paymentAmount != 0.0) {
                    return emptyList<LoanInstallment>() to "No se puede asignar un monto pagado a una cuota nueva"
                }
                null
            }
            val allowPast = existing != null &&
                existing.dueDate.trim { it.isWhitespace() } == input.dueDate.trim { it.isWhitespace() }
            val resolvedPaymentAmount = existing?.paymentAmount ?: 0.0
            val (item, error) = parseAndValidateInstallment(
                input = input.copy(paymentAmount = resolvedPaymentAmount),
                today = today,
                allowPersistedPastDate = allowPast
            )
            if (error != null || item == null) {
                return emptyList<LoanInstallment>() to (error ?: "Datos de cuota inválidos")
            }
            parsed.add(item)
        }

        if (!paidExistingIds.all { it in seenPersistedIds }) {
            return emptyList<LoanInstallment>() to "No se pueden eliminar cuotas que ya tienen pagos registrados"
        }

        val totalRemainingScheduled = parsed.map { it.remainingAmount }.sumBigDecimal()
        val expectedTotal = BigDecimal.valueOf(expectedTargetAmount)
        if (totalRemainingScheduled.compareTo(expectedTotal) != 0) {
            return emptyList<LoanInstallment>() to
                "La suma de los montos esperados debe ser exactamente igual al monto a recibir"
        }

        return parsed.sortedBy { it.dueDate } to null
    }

    private fun parseAndValidateInstallment(
        input: LoanInstallmentInput,
        today: String,
        allowPersistedPastDate: Boolean
    ): Pair<LoanInstallment?, String?> {
        val trimmedDate = input.dueDate.trim { it.isWhitespace() }
        if (!isValidLoanIsoDate(trimmedDate)) {
            return null to "La fecha de la cuota no es válida"
        }
        if (!allowPersistedPastDate && (!isValidLoanIsoDate(today) || trimmedDate < today)) {
            return null to "No se pueden programar cuotas con fecha anterior a hoy"
        }
        val expectedAmount = parseAmountInput(input.expectedAmountInput)
        if (expectedAmount == null || !expectedAmount.isFinite() || expectedAmount <= 0.0) {
            return null to "El monto esperado de cada cuota debe ser mayor a cero"
        }
        val paidAmount = if (input.paymentAmount.isFinite() && input.paymentAmount > 0.0) {
            input.paymentAmount
        } else {
            0.0
        }
        if (BigDecimal.valueOf(expectedAmount) < BigDecimal.valueOf(paidAmount)) {
            return null to "El monto esperado no puede ser menor al monto ya pagado de la cuota"
        }
        return LoanInstallment(
            id = input.persistedId,
            dueDate = trimmedDate,
            expectedAmount = expectedAmount,
            paymentAmount = paidAmount
        ) to null
    }
}
