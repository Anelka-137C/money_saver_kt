package com.example.money_saver_android.adversarial

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.room.Room
import com.example.money_saver_android.data.Category
import com.example.money_saver_android.data.Currency
import com.example.money_saver_android.data.Subcategory
import com.example.money_saver_android.data.local.LoansDatabase
import com.example.money_saver_android.data.repository.ExpenseRepository
import com.example.money_saver_android.data.repository.LoanRepository
import com.example.money_saver_android.data.repository.RoomLoanRepository
import com.example.money_saver_android.data.repository.SavingsRepository
import com.example.money_saver_android.domain.model.Expense
import com.example.money_saver_android.domain.model.Loan
import com.example.money_saver_android.domain.model.LoanInstallment
import com.example.money_saver_android.domain.model.LoanPayment
import com.example.money_saver_android.domain.model.Saving
import com.example.money_saver_android.domain.usecase.LoanResult
import com.example.money_saver_android.domain.usecase.LoanUseCase
import com.example.money_saver_android.domain.usecase.calculateCategoryAvailableSavings
import com.example.money_saver_android.domain.usecase.calculateLoanDueBadgeInfo
import com.example.money_saver_android.i18n.I18nManager
import com.example.money_saver_android.i18n.LocalI18nManager
import com.example.money_saver_android.ui.LoansView
import com.example.money_saver_android.ui.components.loans.LoanHistoryCardItem
import com.example.money_saver_android.viewmodel.LoansTab
import com.example.money_saver_android.viewmodel.LoansViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.math.BigDecimal
import java.util.Locale
import kotlin.random.Random

/**
 * Suite adversarial para la historia #19:
 * Pestañas de Préstamos ("Deudas pendientes" / "Historial"), tarjeta de resumen contextual,
 * tarjeta compacta de historial, reactivación persistida (`LoansDatabase` v4 -> v5) y
 * transiciones automáticas entre pestañas.
 *
 * Restricción adversarial: NO modifica código fuente productivo; los tests marcados con
 * "EXPOSES BUG" documentan fallos reales detectados en el código actual.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class LoansHistoryTabsAdversarialTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var context: Context
    private lateinit var i18nManager: I18nManager

    private val usd = Currency(code = "USD", name = "US Dollar", symbol = "$", formatPattern = "#,##0.00")
    private val jpy = Currency(code = "JPY", name = "Japanese Yen", symbol = "¥", formatPattern = "#,##0")

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        i18nManager = I18nManager().apply {
            initFromContext(context)
            setLanguage("es")
        }
    }

    // =========================================================================
    // Test Doubles (autocontenidos y configurables para fallos y concurrencia)
    // =========================================================================

    private class AdversarialHistoryLoanRepo(
        private val autoClearReactivatedOnRecordPayment: Boolean = false
    ) : LoanRepository {
        val loansFlow = MutableStateFlow<List<Loan>>(emptyList())
        private var nextLoanId = 1L
        private var nextInstallmentId = 1L
        private var nextPaymentId = 1L

        var setReactivatedCallCount = 0
            private set
        var setReactivatedGate: CompletableDeferred<Unit>? = null
        var setReactivatedStarted: CompletableDeferred<Unit>? = null
        var throwOnSetReactivated: Throwable? = null

        override fun getAllLoans(): Flow<List<Loan>> = loansFlow

        override suspend fun insertLoan(loan: Loan): Long {
            val id = if (loan.id > 0L) loan.id else nextLoanId++
            val savedInstallments = loan.installments
                .map { inst ->
                    val instId = if (inst.id > 0L) inst.id else nextInstallmentId++
                    inst.copy(id = instId, loanId = id)
                }
                .sortedWith(compareBy({ it.dueDate }, { it.id }))
            val savedPayments = loan.payments
                .map { p ->
                    val pId = if (p.id > 0L) p.id else nextPaymentId++
                    p.copy(id = pId, loanId = id)
                }
                .sortedWith(compareBy({ it.paidAt }, { it.id }))
            loansFlow.value = listOf(
                loan.copy(id = id, installments = savedInstallments, payments = savedPayments)
            ) + loansFlow.value
            return id
        }

        override suspend fun updateLoan(loan: Loan) {
            val savedInstallments = loan.installments
                .map { inst ->
                    val instId = if (inst.id > 0L) inst.id else nextInstallmentId++
                    inst.copy(id = instId, loanId = loan.id)
                }
                .sortedWith(compareBy({ it.dueDate }, { it.id }))
            loansFlow.value = loansFlow.value.map { existing ->
                if (existing.id == loan.id) {
                    loan.copy(installments = savedInstallments, payments = existing.payments)
                } else {
                    existing
                }
            }
        }

        override suspend fun deleteLoan(loanId: Long) {
            loansFlow.value = loansFlow.value.filterNot { it.id == loanId }
        }

        override suspend fun replaceInstallments(loanId: Long, installments: List<LoanInstallment>) {
            val savedInstallments = installments
                .map { inst ->
                    val instId = if (inst.id > 0L) inst.id else nextInstallmentId++
                    inst.copy(id = instId, loanId = loanId)
                }
                .sortedWith(compareBy({ it.dueDate }, { it.id }))
            loansFlow.value = loansFlow.value.map { existing ->
                if (existing.id == loanId) existing.copy(installments = savedInstallments) else existing
            }
        }

        override suspend fun recordPayment(payment: LoanPayment, updatedInstallments: List<LoanInstallment>) {
            val savedInstallments = updatedInstallments
                .map { inst ->
                    val instId = if (inst.id > 0L) inst.id else nextInstallmentId++
                    inst.copy(id = instId, loanId = payment.loanId)
                }
                .sortedWith(compareBy({ it.dueDate }, { it.id }))
            val savedPayment = payment.copy(id = nextPaymentId++)
            loansFlow.value = loansFlow.value.map { existing ->
                if (existing.id == payment.loanId) {
                    existing.copy(
                        installments = savedInstallments,
                        payments = (existing.payments + savedPayment).sortedWith(compareBy({ it.paidAt }, { it.id })),
                        isReactivated = if (autoClearReactivatedOnRecordPayment) false else existing.isReactivated
                    )
                } else {
                    existing
                }
            }
        }

        override suspend fun updatePayment(payment: LoanPayment, updatedInstallments: List<LoanInstallment>) {
            val savedInstallments = updatedInstallments
                .map { inst ->
                    val instId = if (inst.id > 0L) inst.id else nextInstallmentId++
                    inst.copy(id = instId, loanId = payment.loanId)
                }
                .sortedWith(compareBy({ it.dueDate }, { it.id }))
            loansFlow.value = loansFlow.value.map { existing ->
                if (existing.id == payment.loanId) {
                    existing.copy(
                        installments = savedInstallments,
                        payments = existing.payments
                            .map { if (it.id == payment.id) payment else it }
                            .sortedWith(compareBy({ it.paidAt }, { it.id }))
                    )
                } else {
                    existing
                }
            }
        }

        override suspend fun deletePayment(loanId: Long, paymentId: Long, updatedInstallments: List<LoanInstallment>) {
            val savedInstallments = updatedInstallments
                .map { inst ->
                    val instId = if (inst.id > 0L) inst.id else nextInstallmentId++
                    inst.copy(id = instId, loanId = loanId)
                }
                .sortedWith(compareBy({ it.dueDate }, { it.id }))
            loansFlow.value = loansFlow.value.map { existing ->
                if (existing.id == loanId) {
                    existing.copy(
                        installments = savedInstallments,
                        payments = existing.payments.filterNot { it.id == paymentId }
                    )
                } else {
                    existing
                }
            }
        }

        override suspend fun setLoanReactivated(loanId: Long, isReactivated: Boolean) {
            setReactivatedCallCount++
            setReactivatedStarted?.complete(Unit)
            setReactivatedGate?.await()
            throwOnSetReactivated?.let { throw it }
            loansFlow.value = loansFlow.value.map { existing ->
                if (existing.id == loanId) existing.copy(isReactivated = isReactivated) else existing
            }
        }
    }

    private class AdversarialSavingsRepo(
        initialSavings: List<Saving> = emptyList(),
        initialCategories: List<Category> = listOf(
            Category("Emergencias", "🚨", "#3B82F6", emptyList()),
            Category("Viajes", "✈️", "#10B981", emptyList())
        )
    ) : SavingsRepository {
        val savingsFlow = MutableStateFlow(initialSavings)
        val categoriesFlow = MutableStateFlow(initialCategories)

        override fun getAllSavings(): Flow<List<Saving>> = savingsFlow
        override fun getSavingsByPeriod(periodId: Long): Flow<List<Saving>> =
            savingsFlow.map { list -> list.filter { it.periodId == periodId } }
        override suspend fun getSavingById(id: Long): Saving? = savingsFlow.value.find { it.id == id }
        override suspend fun insertSaving(saving: Saving): Long {
            val id = (savingsFlow.value.maxOfOrNull { it.id } ?: 0L) + 1L
            savingsFlow.value = savingsFlow.value + saving.copy(id = id)
            return id
        }
        override suspend fun updateSaving(saving: Saving) {}
        override suspend fun deleteSaving(id: Long) {}
        override suspend fun countSavingsForCategory(categoryName: String): Int = 0
        override suspend fun countSavingsForSubcategory(categoryName: String, subcategoryName: String): Int = 0
        override fun getAllCategories(): Flow<List<Category>> = categoriesFlow
        override suspend fun insertCategory(category: Category) { categoriesFlow.value += category }
        override suspend fun insertSubcategory(categoryName: String, subcategory: Subcategory) {}
        override suspend fun deleteCategory(categoryName: String) {}
        override suspend fun deleteSubcategory(categoryName: String, subcategoryName: String) {}
        override suspend fun preloadDefaultCategoriesIfNeeded() {}
    }

    private class AdversarialExpenseRepo(
        initialExpenses: List<Expense> = emptyList()
    ) : ExpenseRepository {
        val expensesFlow = MutableStateFlow(initialExpenses)
        override fun getAllExpenses(): Flow<List<Expense>> = expensesFlow
        override suspend fun insertExpense(expense: Expense) { expensesFlow.value += expense }
        override suspend fun updateExpense(expense: Expense) {}
        override suspend fun deleteExpense(id: Long) {}
    }

    // =========================================================================
    // 1. Property-Based Testing (Invariantes con semilla determinista)
    // =========================================================================

    /**
     * Propiedad (200 iteraciones):
     * Para cualquier mezcla aleatoria de préstamos (vigentes, saldados, reactivados, sobrepagados
     * o con valores numéricos corruptos como NaN/Infinity/negativos):
     * - `filterActiveLoans(L)` y `filterHistoryLoans(L)` forman una partición disjunta y exacta de `L`.
     * - `calculateTotalReceivable(history)` siempre es exactamente `0.0`.
     * - `activePaid + historyPaid == calculateTotalPaid(all)` sin pérdida de precisión.
     * - Todas las métricas en `LoanTabMetrics` son finitas y `>= 0.0`.
     */
    @Test
    fun property_partitionAndTabMetrics_strictConservationAndAdditivity() {
        val rng = Random(20261129L)
        val useCase = LoanUseCase(AdversarialHistoryLoanRepo(), loanMutex = Mutex())

        repeat(200) { iter ->
            val count = rng.nextInt(0, 18)
            val loans = (1..count).map { idx ->
                val corrupt = rng.nextInt(10) == 0
                val amountLent = when {
                    corrupt && idx % 3 == 0 -> Double.NaN
                    corrupt && idx % 3 == 1 -> Double.POSITIVE_INFINITY
                    corrupt -> -rng.nextDouble(1.0, 500.0)
                    else -> rng.nextInt(10, 5000).toDouble()
                }
                val amountToReceive = when {
                    corrupt && idx % 2 == 0 -> 0.0
                    corrupt -> Double.NEGATIVE_INFINITY
                    else -> (if (amountLent.isFinite() && amountLent > 0.0) amountLent else 100.0) +
                        rng.nextInt(0, 500).toDouble()
                }
                val paymentCount = rng.nextInt(0, 4)
                val payments = (1..paymentCount).map { pIdx ->
                    val amt = when (rng.nextInt(8)) {
                        0 -> Double.NaN
                        1 -> -50.0
                        2 -> 0.0
                        else -> rng.nextInt(50, 2000).toDouble()
                    }
                    val month = rng.nextInt(1, 13)
                    val day = rng.nextInt(1, 29)
                    val hour = rng.nextInt(0, 24)
                    val minute = rng.nextInt(0, 60)
                    LoanPayment(
                        id = (idx * 100 + pIdx).toLong(),
                        loanId = idx.toLong(),
                        amount = amt,
                        paidAt = String.format(Locale.ROOT, "2026-%02d-%02d %02d:%02d", month, day, hour, minute),
                        savingCategory = "Emergencias"
                    )
                }
                Loan(
                    id = idx.toLong(),
                    personName = "Persona $idx",
                    amountLent = amountLent,
                    amountToReceive = amountToReceive,
                    payments = payments,
                    isReactivated = rng.nextBoolean()
                )
            }

            val active = useCase.filterActiveLoans(loans)
            val history = useCase.filterHistoryLoans(loans)
            val activeIds = active.map { it.id }.toSet()
            val historyIds = history.map { it.id }.toSet()
            val allIds = loans.map { it.id }.toSet()

            assertEquals("Iter $iter: active + history size must equal total", loans.size, active.size + history.size)
            assertTrue("Iter $iter: active and history must be disjoint", (activeIds intersect historyIds).isEmpty())
            assertEquals("Iter $iter: union must equal all loans", allIds, activeIds union historyIds)

            // Every history loan must be settled and not reactivated
            history.forEach { h ->
                assertTrue("Iter $iter: history loan ${h.id} must be settled", h.isSettled)
                assertFalse("Iter $iter: history loan ${h.id} must not be reactivated", h.isReactivated)
            }

            val metrics = useCase.calculateTabMetrics(loans)
            assertTrue("Iter $iter: activeReceivable finite & >= 0", metrics.activeReceivable.isFinite() && metrics.activeReceivable >= 0.0)
            assertTrue("Iter $iter: activePaid finite & >= 0", metrics.activePaid.isFinite() && metrics.activePaid >= 0.0)
            assertTrue("Iter $iter: historyLent finite & >= 0", metrics.historyLent.isFinite() && metrics.historyLent >= 0.0)
            assertTrue("Iter $iter: historyPaid finite & >= 0", metrics.historyPaid.isFinite() && metrics.historyPaid >= 0.0)

            assertEquals("Iter $iter: history receivable must always be 0.0", 0.0, useCase.calculateTotalReceivable(history), 0.0)
            assertEquals(
                "Iter $iter: active receivable must equal global receivable",
                useCase.calculateTotalReceivable(loans),
                metrics.activeReceivable,
                0.0001
            )

            val sumPaidTabs = BigDecimal.valueOf(metrics.activePaid).add(BigDecimal.valueOf(metrics.historyPaid))
            val globalPaid = BigDecimal.valueOf(useCase.calculateTotalPaid(loans))
            assertEquals("Iter $iter: activePaid + historyPaid == totalPaid", 0, sumPaidTabs.compareTo(globalPaid))
        }
    }

    /**
     * Propiedad (150 iteraciones):
     * `filterHistoryLoans` siempre produce una lista estrictamente ordenada de forma descendente
     * por fecha/hora del último pago válido y desempata por `id` descendente.
     */
    @Test
    fun property_filterHistoryLoans_strictDescendingChronologicalOrderAndTieBreaking() {
        val rng = Random(99118822L)
        val useCase = LoanUseCase(AdversarialHistoryLoanRepo(), loanMutex = Mutex())

        repeat(150) { iter ->
            val n = rng.nextInt(2, 20)
            val loans = (1..n).map { idx ->
                val pCount = rng.nextInt(1, 5)
                val payments = (1..pCount).map { pIdx ->
                    val month = rng.nextInt(1, 13)
                    val day = rng.nextInt(1, 29)
                    val hour = rng.nextInt(0, 24)
                    val minute = rng.nextInt(0, 60)
                    LoanPayment(
                        id = (idx * 10 + pIdx).toLong(),
                        loanId = idx.toLong(),
                        amount = 200.0,
                        paidAt = String.format(Locale.ROOT, "2026-%02d-%02d %02d:%02d", month, day, hour, minute),
                        savingCategory = "Emergencias"
                    )
                }.shuffled(rng)
                Loan(
                    id = idx.toLong(),
                    personName = "Hist $idx",
                    amountLent = 100.0,
                    amountToReceive = 100.0,
                    payments = payments,
                    isReactivated = false
                )
            }

            val history = useCase.filterHistoryLoans(loans)
            assertEquals("Iter $iter: all loans are settled and non-reactivated", n, history.size)
            for (i in 0 until history.size - 1) {
                val curr = history[i]
                val next = history[i + 1]
                val currTs = curr.lastPaymentPaidAt.orEmpty()
                val nextTs = next.lastPaymentPaidAt.orEmpty()
                assertTrue(
                    "Iter $iter: history[$i]($currTs, id=${curr.id}) must precede history[${i + 1}]($nextTs, id=${next.id})",
                    currTs > nextTs || (currTs == nextTs && curr.id >= next.id)
                )
            }
        }
    }

    /**
     * Propiedad (100 iteraciones):
     * Reactivar un préstamo completado NUNCA modifica sus pagos, cuotas ni el saldo neto disponible
     * de ninguna categoría de ahorro.
     */
    @Test
    fun property_reactivateLoan_neverAltersPaymentsInstallmentsOrNetSavings() = runBlocking {
        val rng = Random(44556677L)

        repeat(100) { iter ->
            val loanRepo = AdversarialHistoryLoanRepo()
            val savingsRepo = AdversarialSavingsRepo(
                initialSavings = listOf(
                    Saving(id = 1L, amount = rng.nextInt(500, 5000).toDouble(), category = "Emergencias", periodId = 1L),
                    Saving(id = 2L, amount = rng.nextInt(500, 5000).toDouble(), category = "Viajes", periodId = 1L)
                )
            )
            val expenseRepo = AdversarialExpenseRepo()
            val useCase = LoanUseCase(
                loanRepository = loanRepo,
                savingsRepository = savingsRepo,
                expenseRepository = expenseRepo,
                loanMutex = Mutex(),
                currentDateProvider = { "2026-11-29" }
            )

            val cat = if (rng.nextBoolean()) "Emergencias" else ""
            val lent = rng.nextInt(50, 400).toDouble()
            val receive = lent + rng.nextInt(0, 100).toDouble()
            val loanId = loanRepo.insertLoan(
                Loan(
                    personName = "Cliente $iter",
                    amountLent = lent,
                    amountToReceive = receive,
                    savingCategory = cat,
                    installments = listOf(LoanInstallment(dueDate = "2026-12-10", expectedAmount = receive))
                )
            )
            assertTrue(
                useCase.recordLoanPayment(
                    loanId = loanId,
                    amountInput = receive.toInt().toString(),
                    paidAtInput = "2026-11-29 10:00",
                    savingCategoryInput = "Viajes"
                ) is LoanResult.Success
            )

            val beforeLoan = loanRepo.loansFlow.value.single { it.id == loanId }
            val beforeEmergencias = calculateCategoryAvailableSavings(
                "Emergencias",
                savingsRepo.savingsFlow.value,
                expenseRepo.expensesFlow.value,
                loanRepo.loansFlow.value
            )
            val beforeViajes = calculateCategoryAvailableSavings(
                "Viajes",
                savingsRepo.savingsFlow.value,
                expenseRepo.expensesFlow.value,
                loanRepo.loansFlow.value
            )

            assertTrue(useCase.reactivateLoan(loanId) is LoanResult.Success)

            val afterLoan = loanRepo.loansFlow.value.single { it.id == loanId }
            val afterEmergencias = calculateCategoryAvailableSavings(
                "Emergencias",
                savingsRepo.savingsFlow.value,
                expenseRepo.expensesFlow.value,
                loanRepo.loansFlow.value
            )
            val afterViajes = calculateCategoryAvailableSavings(
                "Viajes",
                savingsRepo.savingsFlow.value,
                expenseRepo.expensesFlow.value,
                loanRepo.loansFlow.value
            )

            assertTrue("Iter $iter: must be reactivated", afterLoan.isReactivated)
            assertFalse("Iter $iter: must leave history", afterLoan.isInHistory)
            assertEquals("Iter $iter: payments untouched", beforeLoan.payments, afterLoan.payments)
            assertEquals("Iter $iter: installments untouched", beforeLoan.installments, afterLoan.installments)
            assertEquals("Iter $iter: Emergencias net savings invariant", 0, beforeEmergencias.compareTo(afterEmergencias))
            assertEquals("Iter $iter: Viajes net savings invariant", 0, beforeViajes.compareTo(afterViajes))
        }
    }

    // =========================================================================
    // 2. Edge Cases de Dominio y Exposición de Bugs Reales
    // =========================================================================

    /**
     * EXPOSES BUG (`Loan.kt` L98-L108 y `LoanUseCase.kt` L232-L238):
     * `lastPaymentPaidAt` realiza comparación lexicográfica directa sin validar formato ISO ni
     * normalizar separadores internos:
     * - Caso A: Un `paidAt` con tabulador o doble espacio (`"2026-06-12\t23:00"`) pierde frente a
     *   `"2026-06-12 08:00"` porque `'\t'` (0x09) < `' '` (0x20), eligiendo la hora más temprana.
     * - Caso B: Un `paidAt` corrupto/no-ISO (`"zzz"`) vence lexicográficamente a `"2026-06-12 14:00"`,
     *   contaminando `settledDateIso` con `"zzz"` y clavando el préstamo corrupto al tope del historial.
     */
    @Test
    fun lastPaymentPaidAt_corruptNonIsoOrWhitespacePaidAt_mustNotOverrideValidLatestIsoDate() {
        val whitespaceLoan = Loan(
            id = 1L,
            personName = "Espacios",
            amountLent = 200.0,
            amountToReceive = 200.0,
            payments = listOf(
                LoanPayment(id = 1L, loanId = 1L, amount = 100.0, paidAt = "2026-06-12 08:00", savingCategory = "Emergencias"),
                LoanPayment(id = 2L, loanId = 1L, amount = 100.0, paidAt = "2026-06-12\t23:00", savingCategory = "Emergencias")
            )
        )
        assertTrue(
            "23:00 payment separated by tab must win over 08:00 payment on same day; got ${whitespaceLoan.lastPaymentPaidAt}",
            whitespaceLoan.lastPaymentPaidAt?.contains("23:00") == true
        )

        val corruptDateLoan = Loan(
            id = 2L,
            personName = "Corrupto",
            amountLent = 200.0,
            amountToReceive = 200.0,
            payments = listOf(
                LoanPayment(id = 3L, loanId = 2L, amount = 100.0, paidAt = "2026-06-12 14:00", savingCategory = "Emergencias"),
                LoanPayment(id = 4L, loanId = 2L, amount = 100.0, paidAt = "zzz", savingCategory = "Emergencias")
            )
        )
        assertEquals(
            "Non-ISO corrupt paidAt ('zzz') must not override valid ISO date '2026-06-12'",
            "2026-06-12",
            corruptDateLoan.settledDateIso
        )
    }

    /**
     * Invariante: Pagos con monto `0.0`, negativo o `NaN` no deben falsificar la fecha de liquidación.
     */
    @Test
    fun lastPaymentPaidAt_zeroNegativeOrNaNPayments_mustNotForgeSettlementDate() {
        val loan = Loan(
            id = 5L,
            personName = "Valido",
            amountLent = 100.0,
            amountToReceive = 100.0,
            payments = listOf(
                LoanPayment(id = 1L, loanId = 5L, amount = 100.0, paidAt = "2026-05-01 10:00", savingCategory = "Emergencias"),
                LoanPayment(id = 2L, loanId = 5L, amount = 0.0, paidAt = "2099-12-31 23:59", savingCategory = "Emergencias"),
                LoanPayment(id = 3L, loanId = 5L, amount = -50.0, paidAt = "2099-12-30 23:59", savingCategory = "Emergencias"),
                LoanPayment(id = 4L, loanId = 5L, amount = Double.NaN, paidAt = "2099-12-29 23:59", savingCategory = "Emergencias")
            )
        )
        assertEquals("2026-05-01 10:00", loan.lastPaymentPaidAt)
        assertEquals("2026-05-01", loan.settledDateIso)
    }

    /**
     * Frontera numérica: Suma de `amountLent` que excede `Double.MAX_VALUE` debe acotarse en
     * `Double.MAX_VALUE` (nunca `Infinity` ni colapsar silenciosamente a `0.0`).
     */
    @Test
    fun calculateTotalLent_hugeFiniteLoansExceedingDoubleMax_capsAtDoubleMaxNotZeroOrInfinity() {
        val useCase = LoanUseCase(AdversarialHistoryLoanRepo(), loanMutex = Mutex())
        val huge = Double.MAX_VALUE * 0.75
        val loans = listOf(
            Loan(id = 1L, personName = "A", amountLent = huge, amountToReceive = huge),
            Loan(id = 2L, personName = "B", amountLent = huge, amountToReceive = huge)
        )
        val totalLent = useCase.calculateTotalLent(loans)
        assertTrue("Total lent must remain finite", totalLent.isFinite())
        assertEquals(Double.MAX_VALUE, totalLent, 0.0)
    }

    /**
     * EXPOSES BUG (`LoanUseCase.kt` L495-L510 — `recordLoanPayment` omite limpiar `isReactivated`):
     * A diferencia de `updateLoan`, `updateLoanPayment` y `deleteLoanPayment`, `recordLoanPayment`
     * nunca invoca `loanRepository.setLoanReactivated(loan.id, false)`. Si un préstamo con saldo
     * pendiente conserva `isReactivated = true` y se salda mediante un `LoanRepository` que delega
     * la regla de reactivación al dominio, queda atrapado en "Deudas pendientes" (`isInHistory == false`).
     */
    @Test
    fun recordLoanPayment_onLoanWithStaleReactivatedFlag_mustClearFlagAndMoveToHistoryWhenSettled() = runBlocking {
        val loanRepo = AdversarialHistoryLoanRepo(autoClearReactivatedOnRecordPayment = false)
        val savingsRepo = AdversarialSavingsRepo()
        val useCase = LoanUseCase(
            loanRepository = loanRepo,
            savingsRepository = savingsRepo,
            loanMutex = Mutex(),
            currentDateProvider = { "2026-11-29" }
        )

        val loanId = loanRepo.insertLoan(
            Loan(
                personName = "Residual",
                amountLent = 200.0,
                amountToReceive = 200.0,
                isReactivated = true
            )
        )

        val res = useCase.recordLoanPayment(
            loanId = loanId,
            amountInput = "200",
            paidAtInput = "2026-11-29 12:00",
            savingCategoryInput = "Emergencias"
        )
        assertTrue("Payment must succeed", res is LoanResult.Success)

        val settledLoan = loanRepo.loansFlow.value.single { it.id == loanId }
        assertTrue("Loan must be settled", settledLoan.isSettled)
        assertFalse(
            "LoanUseCase.recordLoanPayment must clear isReactivated so settled loan moves to History",
            settledLoan.isReactivated
        )
        assertTrue("Settled loan must be in History", settledLoan.isInHistory)
    }

    /**
     * Fronteras e idempotencia en `reactivateLoan`: IDs inexistentes (`0`, `-1`, `Long.MAX_VALUE`),
     * préstamo activo no saldado rechazado y doble reactivación idempotente sin escrituras redundantes.
     */
    @Test
    fun reactivateLoan_rejectsInvalidOrActiveLoans_andIsIdempotentOnAlreadyReactivated() = runBlocking {
        val loanRepo = AdversarialHistoryLoanRepo()
        val useCase = LoanUseCase(loanRepository = loanRepo, loanMutex = Mutex())

        assertTrue(useCase.reactivateLoan(0L) is LoanResult.Error)
        assertTrue(useCase.reactivateLoan(-1L) is LoanResult.Error)
        assertTrue(useCase.reactivateLoan(Long.MAX_VALUE) is LoanResult.Error)

        val activeId = loanRepo.insertLoan(Loan(personName = "Pendiente", amountLent = 100.0, amountToReceive = 100.0))
        assertTrue("Active unsettled loan must be rejected", useCase.reactivateLoan(activeId) is LoanResult.Error)
        assertEquals(0, loanRepo.setReactivatedCallCount)

        val settledId = loanRepo.insertLoan(
            Loan(
                personName = "Saldado",
                amountLent = 100.0,
                amountToReceive = 100.0,
                payments = listOf(
                    LoanPayment(amount = 100.0, paidAt = "2026-11-20 09:00", savingCategory = "Emergencias")
                )
            )
        )
        assertTrue(useCase.reactivateLoan(settledId) is LoanResult.Success)
        assertEquals(1, loanRepo.setReactivatedCallCount)

        // Second reactivation on already-reactivated loan must be idempotent without extra DB write
        assertTrue(useCase.reactivateLoan(settledId) is LoanResult.Success)
        assertEquals(1, loanRepo.setReactivatedCallCount)
    }

    /**
     * Concurrencia bajo contención (30 corrutinas):
     * Carreras simultáneas entre `reactivateLoan`, `updateLoan` y `updateLoanPayment` sobre el mismo
     * préstamo deben serializarse vía `loanMutex` sin excepciones ni corrupción de pagos/saldos.
     */
    @Test
    fun reactivateLoan_concurrentRaceWithUpdateAndPaymentEdit_preservesConsistentState() = runBlocking {
        val loanRepo = AdversarialHistoryLoanRepo(autoClearReactivatedOnRecordPayment = true)
        val savingsRepo = AdversarialSavingsRepo(
            initialSavings = listOf(Saving(id = 1L, amount = 2000.0, category = "Emergencias", periodId = 1L))
        )
        val useCase = LoanUseCase(
            loanRepository = loanRepo,
            savingsRepository = savingsRepo,
            loanMutex = Mutex(),
            currentDateProvider = { "2026-11-29" }
        )

        val loanId = loanRepo.insertLoan(
            Loan(
                personName = "Concurrencia",
                amountLent = 300.0,
                amountToReceive = 300.0,
                savingCategory = "Emergencias",
                payments = listOf(
                    LoanPayment(amount = 300.0, paidAt = "2026-11-20 10:00", savingCategory = "Emergencias")
                )
            )
        )
        val paymentId = loanRepo.loansFlow.value.single().payments.single().id

        val jobs = (1..30).map { i ->
            async(Dispatchers.Default) {
                when (i % 3) {
                    0 -> useCase.reactivateLoan(loanId)
                    1 -> useCase.updateLoan(
                        loanId = loanId,
                        personNameInput = "Concurrencia $i",
                        amountLentInput = "300",
                        amountToReceiveInput = "300",
                        savingCategoryInput = "Emergencias"
                    )
                    else -> useCase.updateLoanPayment(
                        loanId = loanId,
                        paymentId = paymentId,
                        amountInput = "300",
                        paidAtInput = "2026-11-20 10:00"
                    )
                }
            }
        }
        val results = jobs.awaitAll()
        assertTrue("Every serialized operation must succeed", results.all { it is LoanResult.Success })

        val finalLoan = loanRepo.loansFlow.value.single { it.id == loanId }
        assertEquals(1, finalLoan.payments.size)
        assertEquals(300.0, finalLoan.paidAmount, 0.001)
        assertEquals(0.0, finalLoan.pendingAmount, 0.001)
    }

    // =========================================================================
    // 3. Persistencia Room y Migraciones v1 -> v5 / v4 -> v5
    // =========================================================================

    /**
     * Migración completa `1 -> 2 -> 3 -> 4 -> 5` con nombres con SQL injection y Unicode,
     * más persistencia de `isReactivated`, limpieza atómica en `recordPayment`/`updatePayment`/`deletePayment`
     * y resiliencia ante valor SQLite no booleano (`isReactivated = 2`).
     */
    @Test
    fun room_migration1To5_sqlInjectionUnicodeAndAtomicReactivationReset() = runBlocking {
        val dbFile = File(context.cacheDir, "adv_loans_hist_v1_v5_${System.nanoTime()}.db")
        if (dbFile.exists()) dbFile.delete()

        val v1 = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        v1.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `loans` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `personName` TEXT NOT NULL,
                `amountLent` REAL NOT NULL,
                `amountToReceive` REAL NOT NULL,
                `note` TEXT NOT NULL,
                `savingCategory` TEXT
            )
            """.trimIndent()
        )
        v1.execSQL(
            "INSERT INTO `loans` (`id`, `personName`, `amountLent`, `amountToReceive`, `note`, `savingCategory`) " +
                "VALUES (1, 'Sofía ''DROP TABLE loans;--', 400.0, 400.0, 'Nota 😀', 'EDUCACIÓN')"
        )
        v1.version = 1
        v1.close()

        val roomDb = Room.databaseBuilder(context, LoansDatabase::class.java, dbFile.absolutePath)
            .addMigrations(
                LoansDatabase.MIGRATION_1_2,
                LoansDatabase.MIGRATION_2_3,
                LoansDatabase.MIGRATION_3_4,
                LoansDatabase.MIGRATION_4_5,
                LoansDatabase.MIGRATION_5_6
            )
            .allowMainThreadQueries()
            .build()

        try {
            val repo = RoomLoanRepository(roomDb.loanDao())
            val migrated = repo.getAllLoans().first().single()
            assertEquals("Sofía 'DROP TABLE loans;--", migrated.personName)
            assertFalse("Default isReactivated must be false after migration", migrated.isReactivated)
            assertFalse(migrated.isInHistory)

            // Pay in full -> moves to history
            repo.recordPayment(
                payment = LoanPayment(
                    loanId = 1L,
                    amount = 400.0,
                    paidAt = "2026-11-28 14:30",
                    savingCategory = "EDUCACIÓN"
                ),
                updatedInstallments = emptyList()
            )
            val settled = repo.getAllLoans().first().single()
            assertTrue(settled.isInHistory)
            assertEquals("2026-11-28", settled.settledDateIso)

            // Reactivate -> persists across reads without modifying payments
            repo.setLoanReactivated(1L, true)
            val reactivated = repo.getAllLoans().first().single()
            assertTrue(reactivated.isReactivated)
            assertFalse(reactivated.isInHistory)
            assertEquals(1, reactivated.payments.size)

            // Simulate non-boolean SQLite truthy value (2) and verify updatePayment clears it atomically
            roomDb.openHelper.writableDatabase.execSQL("UPDATE `loans` SET `isReactivated` = 2 WHERE `id` = 1")
            val existingPayment = reactivated.payments.single()
            repo.updatePayment(
                payment = existingPayment.copy(paidAt = "2026-11-29 09:00"),
                updatedInstallments = emptyList()
            )
            val afterPaymentEdit = repo.getAllLoans().first().single()
            assertFalse("updatePayment transaction must clear isReactivated even from non-0/1 value", afterPaymentEdit.isReactivated)
            assertTrue("Loan with 0 pending returns to history", afterPaymentEdit.isInHistory)
            assertEquals("2026-11-29", afterPaymentEdit.settledDateIso)
        } finally {
            roomDb.close()
            dbFile.delete()
        }
    }

    // =========================================================================
    // 4. LoansViewModel: Concurrencia, Fallos de Almacenamiento y Ciclo de Vida
    // =========================================================================

    /**
     * Triple-tap en `reactivateLoan` sobre el mismo préstamo debe ser idempotente (1 sola llamada),
     * y ante una falla de almacenamiento debe mostrar `errorMessage` y liberar `isSaving` para reintentar.
     */
    @Test
    fun loansViewModel_reactivateLoan_tripleTapIdempotencyAndStorageErrorRecovery() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val loanRepo = AdversarialHistoryLoanRepo()
            val settledId = loanRepo.insertLoan(
                Loan(
                    personName = "Elena",
                    amountLent = 300.0,
                    amountToReceive = 300.0,
                    payments = listOf(
                        LoanPayment(amount = 300.0, paidAt = "2026-11-20 10:00", savingCategory = "Emergencias")
                    )
                )
            )
            val viewModel = LoansViewModel(
                LoanUseCase(loanRepo, AdversarialSavingsRepo(), loanMutex = Mutex(), currentDateProvider = { "2026-11-29" })
            )
            advanceUntilIdle()

            viewModel.selectTab(LoansTab.HISTORY)
            val target = viewModel.uiState.value.historyLoans.single { it.id == settledId }

            val gate = CompletableDeferred<Unit>()
            loanRepo.setReactivatedGate = gate
            viewModel.reactivateLoan(target)
            viewModel.reactivateLoan(target)
            viewModel.reactivateLoan(target)
            testScheduler.runCurrent()

            assertEquals("Rapid triple-tap on same loan must invoke repository once", 1, loanRepo.setReactivatedCallCount)
            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(LoansViewModel.MSG_LOAN_REACTIVATED, viewModel.uiState.value.toastMessage)
            assertTrue(viewModel.uiState.value.historyLoans.isEmpty())
            assertEquals(1, viewModel.uiState.value.activeLoans.size)

            // Now test storage failure & retry on another settled loan
            val secondId = loanRepo.insertLoan(
                Loan(
                    personName = "Carlos",
                    amountLent = 200.0,
                    amountToReceive = 200.0,
                    payments = listOf(
                        LoanPayment(amount = 200.0, paidAt = "2026-11-21 10:00", savingCategory = "Emergencias")
                    )
                )
            )
            advanceUntilIdle()

            loanRepo.setReactivatedGate = null
            loanRepo.throwOnSetReactivated = IllegalStateException("SQLite I/O error")
            val second = viewModel.uiState.value.historyLoans.single { it.id == secondId }
            viewModel.reactivateLoan(second)
            advanceUntilIdle()

            assertNotNull("Storage failure must surface errorMessage", viewModel.uiState.value.errorMessage)
            assertEquals(1, viewModel.uiState.value.historyLoans.size)

            // Clear failure and retry -> must not stay stuck with isSaving = true
            loanRepo.throwOnSetReactivated = null
            viewModel.reactivateLoan(second)
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.errorMessage)
            assertTrue(viewModel.uiState.value.historyLoans.isEmpty())
        } finally {
            Dispatchers.resetMain()
        }
    }

    /**
     * EXPOSES BUG (`LoansViewModel.kt` L222-L224 — bloqueo global `isSaving` compartido entre préstamos):
     * Si el usuario pulsa "Reactivar deuda" en el préstamo A y acto seguido (antes de que termine I/O)
     * pulsa "Reactivar deuda" en el préstamo B, el guard global `if (isSaving) return` descarta
     * silenciosamente la reactivación de B.
     */
    @Test
    fun loansViewModel_reactivateTwoDistinctLoansRapidly_mustNotSilentlyDropSecondLoan() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val loanRepo = AdversarialHistoryLoanRepo()
            val idA = loanRepo.insertLoan(
                Loan(
                    personName = "Préstamo A",
                    amountLent = 100.0,
                    amountToReceive = 100.0,
                    payments = listOf(LoanPayment(amount = 100.0, paidAt = "2026-11-10 10:00", savingCategory = "Emergencias"))
                )
            )
            val idB = loanRepo.insertLoan(
                Loan(
                    personName = "Préstamo B",
                    amountLent = 200.0,
                    amountToReceive = 200.0,
                    payments = listOf(LoanPayment(amount = 200.0, paidAt = "2026-11-12 10:00", savingCategory = "Emergencias"))
                )
            )
            val viewModel = LoansViewModel(
                LoanUseCase(loanRepo, AdversarialSavingsRepo(), loanMutex = Mutex(), currentDateProvider = { "2026-11-29" })
            )
            advanceUntilIdle()

            val loanA = viewModel.uiState.value.historyLoans.single { it.id == idA }
            val loanB = viewModel.uiState.value.historyLoans.single { it.id == idB }

            val gate = CompletableDeferred<Unit>()
            loanRepo.setReactivatedGate = gate

            viewModel.reactivateLoan(loanA)
            testScheduler.runCurrent()
            viewModel.reactivateLoan(loanB)
            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(
                "Reactivating two distinct loans back-to-back must not silently drop the second loan",
                2,
                viewModel.uiState.value.activeLoans.size
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    /**
     * EXPOSES BUG (`LoansViewModel.kt` L68 — falta de `SavedStateHandle` / estado persistible en recreación):
     * Cuando el usuario está en la pestaña "Historial" y ocurre recreación de proceso/ViewModel,
     * `LoansView` pierde la pestaña activa y revierte silenciosamente a "Deudas pendientes".
     */
    @Test
    fun compose_loansView_processDeathRecreation_mustPreserveSelectedHistoryTab() {
        val loanRepo = AdversarialHistoryLoanRepo()
        val useCase = LoanUseCase(loanRepo, AdversarialSavingsRepo(), loanMutex = Mutex(), currentDateProvider = { "2026-11-29" })
        var activeVm by mutableStateOf(LoansViewModel(useCase))

        composeTestRule.setContent {
            CompositionLocalProvider(LocalI18nManager provides i18nManager) {
                LoansView(loansViewModel = activeVm, i18nManager = i18nManager, currency = usd)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("tab_loans_history").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("text_loans_history_section_title").assertIsDisplayed()

        // Simulate ViewModel recreation (process death)
        composeTestRule.runOnUiThread {
            activeVm = LoansViewModel(useCase)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("text_loans_history_section_title").assertIsDisplayed()
    }

    /**
     * EXPOSES BUG (`LoansViewModel.kt` L1084-L1088 — `rebalanceEditDraftInstallments` sobre préstamo
     * reactivado con cuota histórica ya pagada):
     * Si un préstamo histórico tiene una cuota ya pagada con fecha pasada (`2026-10-01`) y el usuario
     * lo reactiva y aumenta `amountToReceive` hoy (`2026-11-29`) de $300 a $450, el rebalanceo suma
     * los $150 nuevos a la cuota pasada `2026-10-01`, marcando el nuevo saldo como VENCIDO (`isOverdue = true`)
     * de forma inmediata.
     */
    @Test
    fun loansViewModel_editReactivatedLoanRaisingAmountWithPastPaidInstallment_mustNotMarkNewBalanceImmediatelyOverdue() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val loanRepo = AdversarialHistoryLoanRepo(autoClearReactivatedOnRecordPayment = true)
            val loanId = loanRepo.insertLoan(
                Loan(
                    personName = "Histórico con cuota",
                    amountLent = 300.0,
                    amountToReceive = 300.0,
                    installments = listOf(
                        LoanInstallment(dueDate = "2026-10-01", expectedAmount = 300.0, paymentAmount = 300.0)
                    ),
                    payments = listOf(
                        LoanPayment(amount = 300.0, paidAt = "2026-10-01 11:00", savingCategory = "Emergencias")
                    )
                )
            )
            val viewModel = LoansViewModel(
                LoanUseCase(loanRepo, AdversarialSavingsRepo(), loanMutex = Mutex(), currentDateProvider = { "2026-11-29" })
            )
            advanceUntilIdle()

            viewModel.reactivateLoan(viewModel.uiState.value.historyLoans.single { it.id == loanId })
            advanceUntilIdle()

            val reactivated = viewModel.uiState.value.activeLoans.single { it.id == loanId }
            viewModel.startEditingLoan(reactivated)
            viewModel.onAmountToReceiveChange("450")
            viewModel.saveLoan()
            advanceUntilIdle()

            val updated = viewModel.uiState.value.activeLoans.single { it.id == loanId }
            assertEquals(150.0, updated.pendingAmount, 0.001)
            val badge = calculateLoanDueBadgeInfo(updated.installments, "2026-11-29")
            assertFalse(
                "Newly added \$150 pending balance on 2026-11-29 must not inherit past settled dueDate 2026-10-01 as overdue",
                badge?.isOverdue == true
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    // =========================================================================
    // 5. Compose UI, Estrés, Pantallas Estrechas e i18n
    // =========================================================================

    /**
     * EXPOSES BUG (`LoanHistoryCardItem.kt` L64-L65 — `loan.amountLent` sin sanitizar):
     * A diferencia de `Loan.paidAmount` y `LoanUseCase.sumLoanMetric` (que filtran `isFinite() && > 0`),
     * `LoanHistoryCardItem` formatea directamente `loan.amountLent`: si llega un valor corrupto
     * (`NaN` o negativo) renderiza `"NaN"` o monto negativo en la tarjeta mientras el resumen muestra `$ 0.00`.
     */
    @Test
    fun compose_loanHistoryCardItem_corruptNaNOrNegativeAmountLent_mustNotRenderNaNOrNegative() {
        val corruptLoan = Loan(
            id = 77L,
            personName = "Corrupto",
            amountLent = Double.NaN,
            amountToReceive = 100.0,
            payments = listOf(
                LoanPayment(id = 1L, loanId = 77L, amount = 100.0, paidAt = "2026-06-12 10:00", savingCategory = "Emergencias")
            )
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalI18nManager provides i18nManager) {
                LoanHistoryCardItem(
                    loan = corruptLoan,
                    currency = usd,
                    onReactivateClick = {},
                    onPaymentHistoryClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("loan_history_amounts_77", useUnmergedTree = true)
            .assertTextContains("$ 0.00 • Pagado: $ 100.00")
    }

    /**
     * EXPOSES BUG (`LoansView.kt` L237 — `rememberScrollState()` compartido entre pestañas):
     * Al hacer scroll hacia abajo en "Deudas pendientes" y cambiar a "Historial", el offset de scroll
     * se arrastra a la otra pestaña porque ambas comparten la misma instancia de `ScrollState`.
     */
    @Test
    fun compose_loansView_tabSwitchMustNotLeakScrollOffsetBetweenPendingAndHistory() {
        val loanRepo = AdversarialHistoryLoanRepo()
        runBlocking {
            repeat(25) { i ->
                loanRepo.insertLoan(
                    Loan(personName = "Pendiente $i", amountLent = 100.0, amountToReceive = 100.0)
                )
            }
            repeat(25) { i ->
                loanRepo.insertLoan(
                    Loan(
                        personName = "Completado $i",
                        amountLent = 100.0,
                        amountToReceive = 100.0,
                        payments = listOf(
                            LoanPayment(
                                amount = 100.0,
                                paidAt = String.format(Locale.ROOT, "2026-06-%02d 10:00", (i % 28) + 1),
                                savingCategory = "Emergencias"
                            )
                        )
                    )
                )
            }
        }
        val viewModel = LoansViewModel(
            LoanUseCase(loanRepo, AdversarialSavingsRepo(), loanMutex = Mutex(), currentDateProvider = { "2026-11-29" })
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalI18nManager provides i18nManager) {
                LoansView(loansViewModel = viewModel, i18nManager = i18nManager, currency = usd)
            }
        }
        composeTestRule.waitForIdle()

        // Scroll deep down on Pending tab
        repeat(6) {
            composeTestRule.onNodeWithTag("list_loans_pending").performTouchInput { swipeUp() }
        }
        composeTestRule.waitForIdle()

        // Switch to History -> top-most (newest) history card must be immediately visible at scroll 0
        composeTestRule.onNodeWithTag("tab_loans_history").performClick()
        composeTestRule.waitForIdle()

        val newestHistoryId = viewModel.uiState.value.historyLoans.first().id
        composeTestRule.onNodeWithTag("loan_history_card_$newestHistoryId").assertIsDisplayed()
    }

    /**
     * Estrés UI: 50 préstamos históricos con nombres extremos (300 chars, emojis/pares sustitutos UTF-16,
     * RTL), divisa sin decimales (JPY), verificando que la tarjeta compacta y su menú de exactamente
     * 2 opciones rendericen sin crash ni acciones prohibidas (editar/eliminar/cuotas).
     */
    @Test
    fun compose_loansView_stress50HistoryLoansUnicodeZeroDecimalCurrencyAndStrictTwoOptionMenu() {
        val loanRepo = AdversarialHistoryLoanRepo()
        val specialId = runBlocking {
            val id = loanRepo.insertLoan(
                Loan(
                    personName = "🚀👨‍👩‍👧‍👦 العربية " + "X".repeat(280),
                    amountLent = 1500.0,
                    amountToReceive = 1500.0,
                    payments = listOf(
                        LoanPayment(amount = 1500.0, paidAt = "2026-11-28 23:59", savingCategory = "Emergencias")
                    )
                )
            )
            repeat(49) { idx ->
                loanRepo.insertLoan(
                    Loan(
                        personName = "Usuario Histórico $idx",
                        amountLent = 500.0,
                        amountToReceive = 500.0,
                        payments = listOf(
                            LoanPayment(
                                amount = 500.0,
                                paidAt = String.format(Locale.ROOT, "2026-%02d-%02d 09:00", (idx % 10) + 1, (idx % 28) + 1),
                                savingCategory = "Emergencias"
                            )
                        )
                    )
                )
            }
            id
        }
        val viewModel = LoansViewModel(
            LoanUseCase(loanRepo, AdversarialSavingsRepo(), loanMutex = Mutex(), currentDateProvider = { "2026-11-29" })
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalI18nManager provides i18nManager) {
                LoansView(loansViewModel = viewModel, i18nManager = i18nManager, currency = jpy)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("tab_loans_history").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("text_loans_history_count").assertTextContains("50 registros")
        composeTestRule.onNodeWithTag("text_loans_history_total_lent").assertTextContains("¥ 26,000")
        composeTestRule.onNodeWithTag("text_loans_history_total_paid").assertTextContains("¥ 26,000")
        composeTestRule.onNodeWithTag("btn_add_loan_bottom").assertDoesNotExist()
        composeTestRule.onNodeWithTag("btn_add_loan_top").assertIsDisplayed()

        composeTestRule.onNodeWithTag("loan_history_card_$specialId").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_options_history_loan_$specialId").performClick()
        composeTestRule.onNodeWithTag("btn_reactivate_loan_$specialId").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_history_payment_history_loan_$specialId").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_edit_loan_$specialId").assertDoesNotExist()
        composeTestRule.onNodeWithTag("btn_delete_loan_$specialId").assertDoesNotExist()
        composeTestRule.onNodeWithTag("btn_installments_loan_$specialId").assertDoesNotExist()
    }

    /**
     * Pantalla estrecha (`320dp`) con idioma alemán (`de`, etiquetas más extensas) y montos altos:
     * la barra de pestañas, tarjeta de resumen y tarjeta compacta de historial deben renderizar sin fallos.
     */
    @Test
    fun compose_loansView_narrow320dpGermanLocaleLargeAmounts_rendersCleanly() {
        i18nManager.setLanguage("de")
        val loanRepo = AdversarialHistoryLoanRepo()
        val id = runBlocking {
            loanRepo.insertLoan(
                Loan(
                    personName = "Maximilian Mustermann-Schneider",
                    amountLent = 9999999.99,
                    amountToReceive = 9999999.99,
                    payments = listOf(
                        LoanPayment(amount = 9999999.99, paidAt = "2026-11-28 18:00", savingCategory = "Emergencias")
                    )
                )
            )
        }
        val viewModel = LoansViewModel(
            LoanUseCase(loanRepo, AdversarialSavingsRepo(), loanMutex = Mutex(), currentDateProvider = { "2026-11-29" })
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalI18nManager provides i18nManager) {
                Box(modifier = Modifier.width(320.dp)) {
                    LoansView(loansViewModel = viewModel, i18nManager = i18nManager, currency = usd)
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("tab_loans_history").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("loan_history_card_$id").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("text_loans_history_count").assertTextContains("1 Eintrag")
    }

    /**
     * Paridad i18n en los 4 idiomas (`es`, `en`, `de`, `pt`):
     * Todas las claves nuevas de la historia #19 y `loans.empty.message` deben existir, no estar vacías
     * ni hacer fallback a la clave cruda; además, en `es` deben coincidir exactamente con el spec.
     */
    @Test
    fun i18n_story19Keys_completeNonBlankAndSpecCompliantAcrossAllFourLanguages() {
        val story19Keys = listOf(
            "loans.tabs.pending",
            "loans.tabs.history",
            "loans.summary.total_receivable",
            "loans.summary.paid",
            "loans.summary.total_lent",
            "loans.summary.total_paid",
            "loans.section.pending_title",
            "loans.section.history_title",
            "loans.section.count_singular",
            "loans.section.count_plural",
            "loans.section.record_singular",
            "loans.section.record_plural",
            "loans.empty.message",
            "loans.empty.pending_message",
            "loans.empty.history_message",
            "loans.options.reactivate",
            "loans.options.view_payment_history",
            "loans.messages.reactivated"
        )

        listOf("es", "en", "de", "pt").forEach { lang ->
            i18nManager.setLanguage(lang)
            story19Keys.forEach { key ->
                val value = i18nManager.t(key)
                assertTrue("[$lang] Key '$key' must not be blank", value.isNotBlank())
                assertNotEquals("[$lang] Key '$key' fell back to raw key", key, value)
            }
        }

        i18nManager.setLanguage("es")
        assertEquals("Deudas pendientes", i18nManager.t("loans.tabs.pending"))
        assertEquals("Historial", i18nManager.t("loans.tabs.history"))
        assertEquals("Total prestado", i18nManager.t("loans.summary.total_lent"))
        assertEquals("Total pagado", i18nManager.t("loans.summary.total_paid"))
        assertEquals("Historial de préstamos", i18nManager.t("loans.section.history_title"))
        assertEquals("Reactivar deuda", i18nManager.t("loans.options.reactivate"))
        assertEquals("Ver historial de pagos", i18nManager.t("loans.options.view_payment_history"))
    }
}
