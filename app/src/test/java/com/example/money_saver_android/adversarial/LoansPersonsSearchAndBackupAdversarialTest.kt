package com.example.money_saver_android.adversarial

import android.content.Context
import android.content.pm.ApplicationInfo
import android.database.sqlite.SQLiteDatabase
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import com.example.money_saver_android.R
import com.example.money_saver_android.data.Category
import com.example.money_saver_android.data.Currency
import com.example.money_saver_android.data.Subcategory
import com.example.money_saver_android.data.local.LoansDatabase
import com.example.money_saver_android.data.repository.BackupPreferenceRepository
import com.example.money_saver_android.data.repository.BudgetRepository
import com.example.money_saver_android.data.repository.CategoryRepository
import com.example.money_saver_android.data.repository.CurrencyPreferenceRepository
import com.example.money_saver_android.data.repository.ExpenseRepository
import com.example.money_saver_android.data.repository.FinancialPeriodRepository
import com.example.money_saver_android.data.repository.IncomeRepository
import com.example.money_saver_android.data.repository.LanguagePreferenceRepository
import com.example.money_saver_android.data.repository.LoanRepository
import com.example.money_saver_android.data.repository.RoomLoanRepository
import com.example.money_saver_android.data.repository.SavingsRepository
import com.example.money_saver_android.domain.model.Budget
import com.example.money_saver_android.domain.model.Expense
import com.example.money_saver_android.domain.model.FinancialPeriod
import com.example.money_saver_android.domain.model.Income
import com.example.money_saver_android.domain.model.Loan
import com.example.money_saver_android.domain.model.LoanInstallment
import com.example.money_saver_android.domain.model.LoanPayment
import com.example.money_saver_android.domain.model.LoanPerson
import com.example.money_saver_android.domain.model.LoanPersonSummary
import com.example.money_saver_android.domain.model.Saving
import com.example.money_saver_android.domain.model.matchesLoanPersonSearch
import com.example.money_saver_android.domain.model.normalizeLoanPersonKey
import com.example.money_saver_android.domain.model.normalizeLoanPersonName
import com.example.money_saver_android.domain.usecase.BackupUseCase
import com.example.money_saver_android.domain.usecase.LoanResult
import com.example.money_saver_android.domain.usecase.LoanUseCase
import com.example.money_saver_android.domain.usecase.RestoreParseResult
import com.example.money_saver_android.domain.usecase.RestoreResult
import com.example.money_saver_android.i18n.I18nManager
import com.example.money_saver_android.i18n.LocalI18nManager
import com.example.money_saver_android.ui.AppTab
import com.example.money_saver_android.ui.LoansView
import com.example.money_saver_android.ui.components.loans.AddLoanDialog
import com.example.money_saver_android.ui.components.loans.LoanPersonCardItem
import com.example.money_saver_android.ui.components.navigation.FloatingBottomNavigationBar
import com.example.money_saver_android.viewmodel.LoansTab
import com.example.money_saver_android.viewmodel.LoansViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

/**
 * Suite adversarial para los cambios recientes:
 * - Búsqueda por persona en Deudas pendientes (botón lupa en card, caja debajo de card, recálculo de totales)
 * - Gestión de personas (`loan_persons`), `LoansDatabase` v5 -> v6 y `replaceAllLoansAndPersons`
 * - Backup & Restore v2 (`BackupUseCase`) incluyendo préstamos y personas
 * - Navegación inferior reordenada y configuración de manifest/recursos (`allowBackup=false`, `Money Saver`)
 *
 * Restricción adversarial: NO modifica código productivo. Los tests marcados con `EXPOSES_BUG`
 * contienen la aserción correcta esperada y documentan fallos reales detectados en producción.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class LoansPersonsSearchAndBackupAdversarialTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var context: Context
    private lateinit var i18nManager: I18nManager
    private val usd = Currency(code = "USD", name = "US Dollar", symbol = "$", formatPattern = "#,##0.00")

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        i18nManager = I18nManager().apply {
            initFromContext(context)
            setLanguage("es")
        }
    }

    // =========================================================================
    // Test Doubles autocontenidos
    // =========================================================================

    private class InMemoryLoanRepo : LoanRepository {
        val personsFlow = MutableStateFlow<List<LoanPerson>>(emptyList())
        val loansFlow = MutableStateFlow<List<Loan>>(emptyList())
        private var nextPersonId = 1L
        private var nextLoanId = 1L
        var onInsertLoanHook: (suspend () -> Unit)? = null

        override fun getAllLoans(): Flow<List<Loan>> = loansFlow
        override fun getAllPersons(): Flow<List<LoanPerson>> = personsFlow

        override suspend fun insertPerson(name: String): Long {
            val clean = normalizeLoanPersonName(name)
            val key = normalizeLoanPersonKey(clean)
            if (personsFlow.value.any { normalizeLoanPersonKey(it.name) == key }) {
                throw IllegalStateException("Duplicate person key: $key")
            }
            val id = nextPersonId++
            personsFlow.value = (personsFlow.value + LoanPerson(id = id, name = clean))
                .sortedWith(compareBy<LoanPerson> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id })
            return id
        }

        override suspend fun updatePerson(person: LoanPerson) {
            val clean = normalizeLoanPersonName(person.name)
            personsFlow.value = personsFlow.value.map { if (it.id == person.id) it.copy(name = clean) else it }
            loansFlow.value = loansFlow.value.map { if (it.personId == person.id) it.copy(personName = clean) else it }
        }

        override suspend fun deletePerson(personId: Long) {
            personsFlow.value = personsFlow.value.filterNot { it.id == personId }
        }

        override suspend fun countLoansForPerson(personId: Long): Int =
            loansFlow.value.count { it.personId == personId }

        override suspend fun insertLoan(loan: Loan): Long {
            onInsertLoanHook?.invoke()
            val cleanName = normalizeLoanPersonName(loan.personName)
            val key = normalizeLoanPersonKey(cleanName)
            val person = personsFlow.value.find { it.id == loan.personId && normalizeLoanPersonKey(it.name) == key }
                ?: personsFlow.value.find { normalizeLoanPersonKey(it.name) == key }
                ?: run {
                    val pid = insertPerson(cleanName)
                    personsFlow.value.single { it.id == pid }
                }
            val id = nextLoanId++
            loansFlow.value = listOf(loan.copy(id = id, personId = person.id, personName = person.name)) + loansFlow.value
            return id
        }

        override suspend fun replaceAllLoansAndPersons(persons: List<LoanPerson>, loans: List<Loan>) {
            personsFlow.value = persons
            loansFlow.value = loans
        }
    }

    private fun buildBackupUseCaseWithLoanRepo(
        loanRepo: LoanRepository,
        mutex: Mutex = Mutex()
    ): BackupUseCase {
        val emptyPeriodRepo = object : FinancialPeriodRepository {
            override suspend fun savePeriod(period: FinancialPeriod): Long = 0L
            override suspend fun getPeriodForDate(date: String): FinancialPeriod? = null
            override fun getLatestPeriod(): Flow<FinancialPeriod?> = MutableStateFlow(null)
            override fun getAllPeriods(): Flow<List<FinancialPeriod>> = MutableStateFlow(emptyList())
            override suspend fun deletePeriod(id: Long) {}
            override suspend fun replaceAllPeriods(periods: List<FinancialPeriod>) {}
        }
        val emptyIncomeRepo = object : IncomeRepository {
            override fun getIncomesByPeriod(periodId: Long): Flow<List<Income>> = MutableStateFlow(emptyList())
            override suspend fun insertIncome(income: Income): Long = 0L
            override suspend fun updateIncome(income: Income) {}
            override suspend fun deleteIncome(id: Long) {}
            override fun getAllCategories(): Flow<List<Category>> = MutableStateFlow(emptyList())
            override suspend fun insertCategory(category: Category) {}
            override suspend fun insertSubcategory(categoryName: String, subcategory: Subcategory) {}
            override suspend fun deleteCategory(categoryName: String) {}
            override suspend fun countIncomesForCategory(categoryName: String): Int = 0
            override suspend fun deleteSubcategory(categoryName: String, subcategoryName: String) {}
            override suspend fun countIncomesForSubcategory(categoryName: String, subcategoryName: String): Int = 0
            override suspend fun preloadDefaultCategoriesIfNeeded() {}
        }
        val emptyBudgetRepo = object : BudgetRepository {
            override fun getBudgetsByPeriod(periodId: Long): Flow<List<Budget>> = MutableStateFlow(emptyList())
            override suspend fun insertBudget(budget: Budget): Long = 0L
            override suspend fun updateBudget(budget: Budget) {}
            override suspend fun getBudgetById(id: Long): Budget? = null
            override suspend fun deleteBudget(id: Long) {}
            override fun getAllCategories(): Flow<List<Category>> = MutableStateFlow(emptyList())
            override suspend fun insertCategory(category: Category) {}
            override suspend fun insertSubcategory(categoryName: String, subcategory: Subcategory) {}
            override suspend fun deleteCategory(categoryName: String) {}
            override suspend fun deleteSubcategory(categoryName: String, subcategoryName: String) {}
            override suspend fun countBudgetsForCategory(categoryName: String): Int = 0
            override suspend fun countBudgetsForSubcategory(categoryName: String, subcategoryName: String): Int = 0
            override suspend fun preloadDefaultCategoriesIfNeeded() {}
        }
        val emptyExpenseRepo = object : ExpenseRepository {
            override fun getAllExpenses(): Flow<List<Expense>> = MutableStateFlow(emptyList())
            override suspend fun insertExpense(expense: Expense) {}
            override suspend fun updateExpense(expense: Expense) {}
            override suspend fun deleteExpense(id: Long) {}
        }
        val emptyExpenseCatRepo = object : CategoryRepository {
            override fun getAllCategories(): Flow<List<Category>> = MutableStateFlow(emptyList())
            override suspend fun insertCategory(category: Category) {}
            override suspend fun insertSubcategory(categoryName: String, subcategory: Subcategory) {}
            override suspend fun deleteCategory(categoryName: String) {}
            override suspend fun deleteSubcategory(categoryName: String, subcategoryName: String) {}
            override suspend fun preloadDefaultCategoriesIfNeeded() {}
        }
        val emptySavingsRepo = object : SavingsRepository {
            override fun getAllSavings(): Flow<List<Saving>> = MutableStateFlow(emptyList())
            override fun getSavingsByPeriod(periodId: Long): Flow<List<Saving>> = MutableStateFlow(emptyList())
            override suspend fun getSavingById(id: Long): Saving? = null
            override suspend fun insertSaving(saving: Saving): Long = 0L
            override suspend fun updateSaving(saving: Saving) {}
            override suspend fun deleteSaving(id: Long) {}
            override suspend fun countSavingsForCategory(categoryName: String): Int = 0
            override suspend fun countSavingsForSubcategory(categoryName: String, subcategoryName: String): Int = 0
            override fun getAllCategories(): Flow<List<Category>> = MutableStateFlow(emptyList())
            override suspend fun insertCategory(category: Category) {}
            override suspend fun insertSubcategory(categoryName: String, subcategory: Subcategory) {}
            override suspend fun deleteCategory(categoryName: String) {}
            override suspend fun deleteSubcategory(categoryName: String, subcategoryName: String) {}
            override suspend fun preloadDefaultCategoriesIfNeeded() {}
        }
        return BackupUseCase(
            periodRepository = emptyPeriodRepo,
            incomeRepository = emptyIncomeRepo,
            budgetRepository = emptyBudgetRepo,
            expenseRepository = emptyExpenseRepo,
            expenseCategoryRepository = emptyExpenseCatRepo,
            savingsRepository = emptySavingsRepo,
            languagePreferenceRepository = object : LanguagePreferenceRepository {
                override fun getLanguage(): String = "es"
                override fun saveLanguage(languageCode: String) {}
            },
            currencyPreferenceRepository = object : CurrencyPreferenceRepository {
                override fun getCurrency(): String = "USD"
                override fun saveCurrency(currencyCode: String) {}
            },
            backupPreferenceRepository = object : BackupPreferenceRepository {
                override fun getLastBackupTimestamp(): Long? = null
                override fun saveLastBackupTimestamp(timestampMillis: Long) {}
            },
            allocationMutex = mutex,
            nowProvider = { 1_764_300_000_000L },
            loanRepository = loanRepo
        )
    }

    private fun buildMinimalV2BackupJson(
        loanPersons: JSONArray = JSONArray(),
        loans: JSONArray = JSONArray()
    ): String {
        return JSONObject().apply {
            put("schemaVersion", BackupUseCase.SCHEMA_VERSION)
            put("exportedAtMillis", 1_764_300_000_000L)
            put("preferences", JSONObject().apply {
                put("language", "es")
                put("currency", "USD")
            })
            put("periods", JSONArray())
            put("incomes", JSONArray())
            put("budgets", JSONArray())
            put("expenses", JSONArray())
            put("savings", JSONArray())
            put("categories", JSONObject().apply {
                put("incomes", JSONArray())
                put("budget", JSONArray())
                put("expenses", JSONArray())
                put("savings", JSONArray())
            })
            put("loanPersons", loanPersons)
            put("loans", loans)
        }.toString()
    }

    // =========================================================================
    // SECTION 1: Property-Based Tests (Deterministic Invariants)
    // =========================================================================

    @Test
    fun pbt_normalizeAndSearch_idempotencyAndAccentInsensitivityInvariants() {
        val rng = Random(seed = 20261130L)
        val tokens = listOf(
            "María", "José", "Álvarez", "Ñoño", "Ülrich", "Cédric", "Sofía",
            "   Carlos  ", "\tAna\n", "Pedro", "Óscar", "Íñigo"
        )
        repeat(200) { trial ->
            val raw = (1..rng.nextInt(1, 4))
                .joinToString(separator = if (rng.nextBoolean()) "   " else "\t ") {
                    tokens[rng.nextInt(tokens.size)]
                }
            val normalized = normalizeLoanPersonName(raw)
            assertEquals("Trial #$trial: normalizeLoanPersonName must be idempotent", normalized, normalizeLoanPersonName(normalized))
            assertFalse("Trial #$trial: normalized name must not have consecutive ASCII spaces", normalized.contains("  "))

            val key = normalizeLoanPersonKey(raw)
            assertEquals("Trial #$trial: normalizeLoanPersonKey must be idempotent", key, normalizeLoanPersonKey(key))

            // Empty or whitespace-only query must match any name
            assertTrue("Trial #$trial: blank query must always match", matchesLoanPersonSearch(normalized, "   \t "))
            // Self match (uppercased and lowercased) must always hold
            assertTrue("Trial #$trial: self match must hold", matchesLoanPersonSearch(normalized, normalized.uppercase(Locale.ROOT)))
            assertTrue("Trial #$trial: self match lowercase must hold", matchesLoanPersonSearch(normalized, normalized.lowercase(Locale.ROOT)))
        }
    }

    @Test
    fun pbt_pendingSearchAndTotals_filteringInvariantsAndCloseRestoration() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val rng = Random(seed = 424242L)
            val names = listOf("María Castillo", "José Álvarez", "Carlos Ruiz", "Ana María", "Sofía Méndez")
            val queries = listOf("maria", "ALVAREZ", "carlos", "   ", "zzznomatch", "a")

            repeat(50) { trial ->
                val repo = InMemoryLoanRepo()
                val useCase = LoanUseCase(repo, currentDateProvider = { "2026-11-30" })
                val vm = LoansViewModel(useCase)

                val count = rng.nextInt(0, 8)
                repeat(count) { idx ->
                    val lent = (rng.nextInt(10, 5000)).toDouble()
                    val toReceive = lent + rng.nextInt(0, 500).toDouble()
                    val paid = if (rng.nextBoolean()) rng.nextInt(0, toReceive.toInt() + 1).toDouble() else 0.0
                    val payments = if (paid > 0.0) {
                        listOf(LoanPayment(id = idx + 1L, amount = paid, paidAt = "2026-11-20 10:00", savingCategory = ""))
                    } else {
                        emptyList()
                    }
                    repo.insertLoan(
                        Loan(
                            personName = names[rng.nextInt(names.size)],
                            amountLent = lent,
                            amountToReceive = toReceive,
                            payments = payments,
                            isReactivated = rng.nextBoolean()
                        )
                    )
                }
                advanceUntilIdle()

                val fullActive = vm.uiState.value.activeLoans
                val fullReceivable = useCase.calculateTotalReceivable(fullActive)
                val fullPaid = useCase.calculateTotalPaid(fullActive)

                val q = queries[rng.nextInt(queries.size)]
                vm.togglePendingSearch()
                vm.onPendingSearchQueryChange(q)

                val filteredState = vm.uiState.value
                assertTrue("Trial #$trial: filteredActiveLoans must be subset of activeLoans", fullActive.containsAll(filteredState.filteredActiveLoans))
                assertTrue(
                    "Trial #$trial: every filtered loan must match query '$q'",
                    filteredState.filteredActiveLoans.all { matchesLoanPersonSearch(it.personName, q) }
                )
                assertEquals(
                    "Trial #$trial: totalReceivable must equal sum of filteredActiveLoans.pendingAmount",
                    useCase.calculateTotalReceivable(filteredState.filteredActiveLoans),
                    filteredState.totalReceivable,
                    1e-6
                )
                assertEquals(
                    "Trial #$trial: totalPaid must equal sum of filteredActiveLoans.paidAmount",
                    useCase.calculateTotalPaid(filteredState.filteredActiveLoans),
                    filteredState.totalPaid,
                    1e-6
                )

                // Toggling search off MUST restore all active loans and global totals
                vm.togglePendingSearch()
                val closedState = vm.uiState.value
                assertFalse("Trial #$trial: search must be hidden after toggle off", closedState.isPendingSearchVisible)
                assertEquals("Trial #$trial: query must be cleared on toggle off", "", closedState.pendingSearchQuery)
                assertEquals("Trial #$trial: full active loans restored", fullActive, closedState.filteredActiveLoans)
                assertEquals("Trial #$trial: full receivable restored", fullReceivable, closedState.totalReceivable, 1e-6)
                assertEquals("Trial #$trial: full paid restored", fullPaid, closedState.totalPaid, 1e-6)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun pbt_backupV2LoansAndPersons_roundTripThroughRealRoomLoansDatabase() = runBlocking {
        val rng = Random(seed = 9001L)
        val db = Room.inMemoryDatabaseBuilder(context, LoansDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val roomLoanRepo = RoomLoanRepository(db.loanDao())
            val backupUseCase = buildBackupUseCaseWithLoanRepo(roomLoanRepo)

            repeat(25) { trial ->
                val personCount = rng.nextInt(1, 5)
                val persons = (1..personCount).map { idx ->
                    LoanPerson(id = (trial * 100 + idx).toLong(), name = "Persona_${trial}_$idx")
                }
                val loans = (1..rng.nextInt(0, 6)).map { idx ->
                    val owner = persons[rng.nextInt(persons.size)]
                    val loanId = (trial * 1000 + idx).toLong()
                    val lent = (rng.nextInt(10, 10_000) / 100.0)
                    val toReceive = lent + (rng.nextInt(0, 5_000) / 100.0)
                    val instId = loanId * 10 + 1
                    val inst = LoanInstallment(
                        id = instId,
                        loanId = loanId,
                        dueDate = "2026-12-${String.format(Locale.ROOT, "%02d", (idx % 28) + 1)}",
                        expectedAmount = toReceive,
                        paymentAmount = if (rng.nextBoolean()) lent else 0.0
                    )
                    val payments = if (inst.paymentAmount > 0.0) {
                        listOf(
                            LoanPayment(
                                id = loanId * 10 + 2,
                                loanId = loanId,
                                amount = inst.paymentAmount,
                                paidAt = "2026-11-25 12:00",
                                savingCategory = if (rng.nextBoolean()) "Viajes" else "",
                                installmentId = instId
                            )
                        )
                    } else {
                        emptyList()
                    }
                    Loan(
                        id = loanId,
                        personId = owner.id,
                        personName = owner.name,
                        amountLent = lent,
                        amountToReceive = toReceive,
                        note = if (rng.nextBoolean()) "Nota '$trial'; DROP TABLE loans;--" else "",
                        savingCategory = if (rng.nextBoolean()) "Viajes" else "",
                        installments = listOf(inst),
                        payments = payments,
                        isReactivated = rng.nextBoolean()
                    )
                }

                roomLoanRepo.replaceAllLoansAndPersons(persons, loans)
                val exportedJson = backupUseCase.buildBackupJson()
                val parsed = backupUseCase.parseBackupJson(exportedJson)
                assertTrue("Trial #$trial: parsed backup must be Valid", parsed is RestoreParseResult.Valid)

                // Wipe and restore
                roomLoanRepo.replaceAllLoansAndPersons(emptyList(), emptyList())
                val restoreResult = backupUseCase.restoreBackup((parsed as RestoreParseResult.Valid).snapshot)
                assertTrue("Trial #$trial: restore must succeed", restoreResult is RestoreResult.Success)

                val restoredPersons = roomLoanRepo.getAllPersons().first()
                val restoredLoans = roomLoanRepo.getAllLoans().first()
                assertEquals(
                    "Trial #$trial: restored persons must match exactly",
                    persons.sortedWith(compareBy<LoanPerson> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id }),
                    restoredPersons
                )
                assertEquals(
                    "Trial #$trial: restored loans must match exactly",
                    loans.sortedByDescending { it.id },
                    restoredLoans.sortedByDescending { it.id }
                )
            }
        } finally {
            db.close()
        }
    }

    // =========================================================================
    // SECTION 2: Adversarial Edge Cases & BUG EXPOSURES — Room & Backup
    // =========================================================================

    /**
     * EXPOSES BUG-01 [CRITICAL — Silent Payment Data Loss in LoanDao.replaceAllLoansAndPersons]:
     * In `LoansDatabase.kt`, `replaceAllLoansAndPersons` inserts payments in batch via
     * `insertPayments(mappedPayments)` (`OnConflictStrategy.REPLACE`) WITHOUT recording SQLite's
     * auto-generated payment IDs into `usedPaymentIds`.
     *
     * When Loan 1 has a payment with `id = 0L`, SQLite assigns `id = 1L`.
     * When Loan 2 subsequently has a payment with explicit `id = 1L`, `usedPaymentIds.add(1L)`
     * succeeds because `1L` was never recorded, and `INSERT OR REPLACE` silently OVERWRITES
     * and DESTROYS Loan 1's payment!
     */
    @Test
    fun adversarial_EXPOSES_BUG_replaceAllLoansAndPersons_autoGeneratedPaymentIdOverwrittenByLaterExplicitId() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LoansDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = RoomLoanRepository(db.loanDao())
            val persons = listOf(LoanPerson(id = 1L, name = "María"), LoanPerson(id = 2L, name = "Carlos"))
            val loans = listOf(
                Loan(
                    id = 10L,
                    personId = 1L,
                    personName = "María",
                    amountLent = 300.0,
                    amountToReceive = 300.0,
                    payments = listOf(
                        // id = 0L -> SQLite auto-generates id = 1L on fresh DB
                        LoanPayment(id = 0L, loanId = 10L, amount = 100.0, paidAt = "2026-11-20 10:00", savingCategory = "")
                    )
                ),
                Loan(
                    id = 20L,
                    personId = 2L,
                    personName = "Carlos",
                    amountLent = 500.0,
                    amountToReceive = 500.0,
                    payments = listOf(
                        // explicit id = 1L collides with auto-generated id = 1L and replaces it!
                        LoanPayment(id = 1L, loanId = 20L, amount = 200.0, paidAt = "2026-11-21 10:00", savingCategory = "")
                    )
                )
            )

            repo.replaceAllLoansAndPersons(persons, loans)
            val restored = repo.getAllLoans().first()
            val mariaLoan = restored.single { it.id == 10L }
            val carlosLoan = restored.single { it.id == 20L }

            assertEquals("María's payment (100.0) must NOT be silently overwritten by Carlos's payment", 1, mariaLoan.payments.size)
            assertEquals(100.0, mariaLoan.paidAmount, 0.001)
            assertEquals(1, carlosLoan.payments.size)
            assertEquals(200.0, carlosLoan.paidAmount, 0.001)
        } finally {
            db.close()
        }
    }

    /**
     * EXPOSES BUG-02A [HIGH — Silent Debt Reassignment on Duplicate Person IDs]:
     * In `LoansDatabase.kt`, when `persons` contains two distinct people sharing the same `id`
     * (e.g., corrupted/merged backup `[LoanPerson(1, "María"), LoanPerson(1, "Carlos")]`),
     * inserting Carlos overwrites `personIdByOldId[1] = 2`. Subsequently, María's loan
     * (`personId = 1, personName = "María"`) resolves via `personIdByOldId[1]` to Carlos (`id = 2`),
     * silently transferring María's debt to Carlos!
     */
    @Test
    fun adversarial_EXPOSES_BUG_replaceAllLoansAndPersons_duplicatePersonIdsSilentlyReassignLoansToWrongPerson() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LoansDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = RoomLoanRepository(db.loanDao())
            val persons = listOf(
                LoanPerson(id = 1L, name = "María"),
                LoanPerson(id = 1L, name = "Carlos")
            )
            val loans = listOf(
                Loan(id = 10L, personId = 1L, personName = "María", amountLent = 400.0, amountToReceive = 400.0)
            )

            repo.replaceAllLoansAndPersons(persons, loans)
            val restoredLoan = repo.getAllLoans().first().single { it.id == 10L }

            assertEquals(
                "Loan belonging to María must remain assigned to María, NOT silently reassigned to Carlos",
                "María",
                restoredLoan.personName
            )
        } finally {
            db.close()
        }
    }

    /**
     * EXPOSES BUG-02B [HIGH — Silent Debtor Rename when loan.personId conflicts with loan.personName]:
     * When a backup loan specifies `personId = 1` (María) alongside `personName = "Carlos"`,
     * `replaceAllLoansAndPersons` blindly resolves `personIdByOldId[1]` without checking that the
     * target person's normalized name matches `loan.personName`, silently renaming the debtor to María.
     */
    @Test
    fun adversarial_EXPOSES_BUG_replaceAllLoansAndPersons_mismatchedPersonIdAndNameSilentlyRenamesDebtor() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LoansDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = RoomLoanRepository(db.loanDao())
            val persons = listOf(LoanPerson(id = 1L, name = "María"))
            val loans = listOf(
                Loan(id = 10L, personId = 1L, personName = "Carlos", amountLent = 250.0, amountToReceive = 250.0)
            )

            repo.replaceAllLoansAndPersons(persons, loans)
            val restoredLoan = repo.getAllLoans().first().single { it.id == 10L }

            assertEquals(
                "Loan explicitly naming Carlos must NOT be silently reassigned to María due to stale personId",
                "Carlos",
                restoredLoan.personName
            )
        } finally {
            db.close()
        }
    }

    /**
     * EXPOSES BUG-07 [MEDIUM — BackupUseCase.parseBackupJson accepts invalid loan dates and overpaid installments]:
     * `parseLoansArray` does not validate ISO date format on `dueDate` (`"2026-02-31"` / `"not-a-date"`)
     * or `paidAt` (`"garbage"`), nor does it reject `installment.paymentAmount > installment.expectedAmount`.
     */
    @Test
    fun adversarial_EXPOSES_BUG_parseBackupJson_acceptsInvalidLoanDatesAndPaymentAmountExceedingExpected() {
        val backupUseCase = buildBackupUseCaseWithLoanRepo(InMemoryLoanRepo())

        val invalidDueDateJson = buildMinimalV2BackupJson(
            loans = JSONArray().put(
                JSONObject().apply {
                    put("id", 1L)
                    put("personName", "María")
                    put("amountLent", 100.0)
                    put("amountToReceive", 100.0)
                    put(
                        "installments",
                        JSONArray().put(
                            JSONObject().apply {
                                put("id", 1L)
                                put("dueDate", "2026-02-31")
                                put("expectedAmount", 100.0)
                                put("paymentAmount", 0.0)
                            }
                        )
                    )
                }
            )
        )
        assertTrue(
            "Backup with invalid calendar dueDate '2026-02-31' must be rejected as Invalid",
            backupUseCase.parseBackupJson(invalidDueDateJson) is RestoreParseResult.Invalid
        )

        val invalidPaidAtJson = buildMinimalV2BackupJson(
            loans = JSONArray().put(
                JSONObject().apply {
                    put("id", 1L)
                    put("personName", "María")
                    put("amountLent", 100.0)
                    put("amountToReceive", 100.0)
                    put(
                        "payments",
                        JSONArray().put(
                            JSONObject().apply {
                                put("id", 1L)
                                put("amount", 50.0)
                                put("paidAt", "not-a-timestamp")
                            }
                        )
                    )
                }
            )
        )
        assertTrue(
            "Backup with malformed payment paidAt 'not-a-timestamp' must be rejected as Invalid",
            backupUseCase.parseBackupJson(invalidPaidAtJson) is RestoreParseResult.Invalid
        )

        val overpaidInstallmentJson = buildMinimalV2BackupJson(
            loans = JSONArray().put(
                JSONObject().apply {
                    put("id", 1L)
                    put("personName", "María")
                    put("amountLent", 100.0)
                    put("amountToReceive", 100.0)
                    put(
                        "installments",
                        JSONArray().put(
                            JSONObject().apply {
                                put("id", 1L)
                                put("dueDate", "2026-12-01")
                                put("expectedAmount", 100.0)
                                put("paymentAmount", 9999.0)
                            }
                        )
                    )
                }
            )
        )
        assertTrue(
            "Backup with installment paymentAmount (9999.0) > expectedAmount (100.0) must be rejected as Invalid",
            backupUseCase.parseBackupJson(overpaidInstallmentJson) is RestoreParseResult.Invalid
        )
    }

    @Test
    fun adversarial_migration5To6_withForeignKeysAndDuplicateOrBlankNames_preservesAllData() = runBlocking {
        val dbName = "adv_migration_5_6_${System.nanoTime()}.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            sqlite.execSQL("PRAGMA foreign_keys = ON")
            sqlite.execSQL(
                """
                CREATE TABLE `loans` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `personName` TEXT NOT NULL,
                    `amountLent` REAL NOT NULL,
                    `amountToReceive` REAL NOT NULL,
                    `note` TEXT NOT NULL,
                    `savingCategory` TEXT,
                    `isReactivated` INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            sqlite.execSQL(
                """
                CREATE TABLE `loan_installments` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `loanId` INTEGER NOT NULL,
                    `dueDate` TEXT NOT NULL,
                    `expectedAmount` REAL NOT NULL,
                    `paymentAmount` REAL NOT NULL DEFAULT 0.0,
                    FOREIGN KEY(`loanId`) REFERENCES `loans`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            sqlite.execSQL("CREATE INDEX `index_loan_installments_loanId` ON `loan_installments` (`loanId`)")
            sqlite.execSQL(
                """
                CREATE TABLE `loan_payments` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `loanId` INTEGER NOT NULL,
                    `amount` REAL NOT NULL,
                    `paidAt` TEXT NOT NULL,
                    `savingCategory` TEXT NOT NULL,
                    `installmentId` INTEGER,
                    FOREIGN KEY(`loanId`) REFERENCES `loans`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            sqlite.execSQL("CREATE INDEX `index_loan_payments_loanId` ON `loan_payments` (`loanId`)")
            sqlite.execSQL("INSERT INTO `loans` VALUES (1, '  María   Castillo ', 500.0, 550.0, 'n1', 'Viajes', 1)")
            sqlite.execSQL("INSERT INTO `loans` VALUES (2, 'maría castillo', 200.0, 200.0, 'n2', NULL, 0)")
            sqlite.execSQL("INSERT INTO `loans` VALUES (3, '   ', 100.0, 100.0, 'blank', NULL, 0)")
            sqlite.execSQL("INSERT INTO `loan_installments` VALUES (10, 1, '2026-12-01', 550.0, 150.0)")
            sqlite.execSQL("INSERT INTO `loan_payments` VALUES (20, 1, 150.0, '2026-11-25 10:00', 'Viajes', 10)")
            sqlite.version = 5
        } finally {
            sqlite.close()
        }

        val migratedDb = Room.databaseBuilder(context, LoansDatabase::class.java, dbName)
            .addMigrations(LoansDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = RoomLoanRepository(migratedDb.loanDao())
            val persons = repo.getAllPersons().first()
            val loans = repo.getAllLoans().first()

            assertEquals("Duplicate names collapsed + blank -> Sin nombre = 2 persons", 2, persons.size)
            assertEquals(3, loans.size)
            val loan1 = loans.single { it.id == 1L }
            val loan2 = loans.single { it.id == 2L }
            val loan3 = loans.single { it.id == 3L }
            assertEquals(loan1.personId, loan2.personId)
            assertEquals("María Castillo", loan1.personName)
            assertEquals("Sin nombre", loan3.personName)
            assertTrue(loan1.isReactivated)
            assertEquals(1, loan1.installments.size)
            assertEquals(1, loan1.payments.size)
            assertEquals(10L, loan1.payments.single().installmentId)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun adversarial_manifestAndResources_disablesAutoBackupAndSetsAppNameMoneySaver() {
        val appInfo = context.applicationInfo
        assertEquals(
            "AndroidManifest must have android:allowBackup=\"false\"",
            0,
            appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP
        )
        assertEquals("Money Saver", context.getString(R.string.app_name))
    }

    // =========================================================================
    // SECTION 3: Adversarial Edge Cases & BUG EXPOSURES — Unicode, Concurrency & Domain
    // =========================================================================

    /**
     * EXPOSES BUG-03A [HIGH — Unicode NBSP & Zero-Width Space Bypass Blank Validation & Search]:
     * `normalizeLoanPersonName` uses `Char.isWhitespace()`, which returns `false` for Unicode
     * non-breaking spaces (`\u00A0`, `\u2007`, `\u202F`) and zero-width characters (`\u200B`, `\uFEFF`).
     * This allows:
     * 1. Creating invisible blank person names (`"\u00A0\u00A0"` or `"\u200B"`).
     * 2. Creating visually indistinguishable duplicates (`"María\u00A0Castillo"` alongside `"María Castillo"`).
     * 3. Search failure: `matchesLoanPersonSearch("María\u00A0Castillo", "María Castillo")` returns `false`.
     */
    @Test
    fun adversarial_EXPOSES_BUG_unicodeNonBreakingAndZeroWidthSpaces_createInvisibleBlankPersonsAndBreakSearch() = runBlocking {
        val repo = InMemoryLoanRepo()
        val useCase = LoanUseCase(repo, currentDateProvider = { "2026-11-30" })

        val nbspResult = useCase.addPerson("\u00A0\u00A0")
        assertTrue(
            "Non-breaking space only name '\\u00A0\\u00A0' must be rejected as blank",
            nbspResult is LoanResult.Error
        )

        val zwspResult = useCase.addPerson("\u200B")
        assertTrue(
            "Zero-width space only name '\\u200B' must be rejected as blank",
            zwspResult is LoanResult.Error
        )

        assertTrue(useCase.addPerson("María Castillo") is LoanResult.Success)
        val nbspDuplicate = useCase.addPerson("María\u00A0Castillo")
        assertTrue(
            "'María\\u00A0Castillo' must be rejected as duplicate of 'María Castillo'",
            nbspDuplicate is LoanResult.Error
        )
        assertTrue(
            "Search for 'María Castillo' must match 'María\\u00A0Castillo'",
            matchesLoanPersonSearch("María\u00A0Castillo", "María Castillo")
        )
    }

    /**
     * EXPOSES BUG-03B [HIGH — Unicode NFC vs NFD Accents Bypass Person Uniqueness]:
     * `normalizeLoanPersonKey` does not apply Unicode canonical normalization (`Normalizer.Form.NFC`),
     * so `"Mar\u00EDa"` (NFC) and `"Mari\u0301a"` (NFD) produce distinct `normalizedName` keys,
     * allowing two visually identical `"María"` rows to be created in `loan_persons`!
     */
    @Test
    fun adversarial_EXPOSES_BUG_unicodeNfcVsNfdAccents_bypassDuplicatePersonUniqueness() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LoansDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = RoomLoanRepository(db.loanDao())
            val useCase = LoanUseCase(repo, currentDateProvider = { "2026-11-30" })

            val nfcMaria = "Mar\u00EDa"
            val nfdMaria = "Mari\u0301a"
            assertTrue(useCase.addPerson(nfcMaria) is LoanResult.Success)
            val duplicateResult = useCase.addPerson(nfdMaria)

            assertTrue(
                "Canonically equivalent NFD 'Mari\\u0301a' must be rejected as duplicate of NFC 'Mar\\u00EDa'",
                duplicateResult is LoanResult.Error
            )
            assertEquals(1, repo.getAllPersons().first().size)
        } finally {
            db.close()
        }
    }

    /**
     * EXPOSES BUG-04A [HIGH — Missing Mutex Lock on Personal Loan Creation]:
     * `LoanUseCase.saveLoanReturningCreated` acquires `loanMutex` ONLY when `savingCategoryInput`
     * is non-empty, completely bypassing `loanMutex` for personal loans (`savingCategoryInput = ""`).
     * Therefore, a concurrent personal `saveLoan` can interleave with `BackupUseCase.restoreBackup`
     * or `deletePerson` while those operations hold the shared `loanMutex`!
     */
    @Test
    fun adversarial_EXPOSES_BUG_saveLoanPersonal_bypassesLoanMutexAndCanInterleaveWithRestoreOrDelete() = runBlocking {
        val sharedMutex = Mutex()
        val repo = InMemoryLoanRepo()
        val insertRanWhileMutexLocked = AtomicBoolean(false)
        repo.onInsertLoanHook = {
            if (sharedMutex.isLocked) {
                insertRanWhileMutexLocked.set(true)
            }
        }
        val useCase = LoanUseCase(repo, loanMutex = sharedMutex, currentDateProvider = { "2026-11-30" })

        val lockAcquired = CompletableDeferred<Unit>()
        val releaseLock = CompletableDeferred<Unit>()

        val holderJob = async {
            sharedMutex.lock()
            try {
                lockAcquired.complete(Unit)
                releaseLock.await()
            } finally {
                sharedMutex.unlock()
            }
        }
        lockAcquired.await()

        val saveJob = async {
            useCase.saveLoan(
                personNameInput = "María",
                amountLentInput = "100",
                amountToReceiveInput = "100",
                savingCategoryInput = ""
            )
        }
        repeat(5) { yield() }
        val completedWhileLocked = saveJob.isCompleted
        releaseLock.complete(Unit)
        holderJob.await()
        saveJob.await()

        assertFalse(
            "Personal saveLoan MUST wait for shared loanMutex instead of interleaving while mutex is held",
            completedWhileLocked || insertRanWhileMutexLocked.get()
        )
    }

    /**
     * EXPOSES BUG-04B [MEDIUM-HIGH — Stale personId=0L Returned by saveLoanReturningCreated]:
     * When creating a loan by person name (`personId = 0L`), `LoanRepository.insertLoan` resolves or
     * creates the person in `loan_persons`, assigning a positive `personId > 0L`.
     * However, `LoanUseCase.saveLoanReturningCreated` returns `draftLoan.copy(id = newId)` with
     * `personId = 0L` instead of the persisted `personId`.
     */
    @Test
    fun adversarial_EXPOSES_BUG_saveLoanReturningCreated_returnsZeroPersonIdForNewlyCreatedPerson() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LoansDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = RoomLoanRepository(db.loanDao())
            val useCase = LoanUseCase(repo, currentDateProvider = { "2026-11-30" })

            val (result, createdLoan) = useCase.saveLoanReturningCreated(
                personNameInput = "Sofía Méndez",
                amountLentInput = "300",
                amountToReceiveInput = "350"
            )
            assertTrue(result is LoanResult.Success)
            val persisted = repo.getAllLoans().first().single()

            assertTrue("Persisted loan has valid personId > 0", persisted.personId > 0L)
            assertEquals(
                "Returned createdLoan.personId must match persisted personId instead of stale 0L",
                persisted.personId,
                createdLoan?.personId
            )
        } finally {
            db.close()
        }
    }

    /**
     * EXPOSES BUG-06 [MEDIUM — Logical Inconsistency between buildPersonSummaries and deletePerson]:
     * `buildPersonSummaries` attributes unlinked loans (`personId <= 0L`) to a `LoanPerson` by
     * `normalizeLoanPersonKey(loan.personName)`, reporting `totalLoansCount == 1`.
     * Yet `deletePerson(personId)` ONLY checks `it.personId == personId`, allowing deletion of a
     * person that the UI explicitly displays as having active loans!
     */
    @Test
    fun adversarial_EXPOSES_BUG_deletePerson_allowsDeletingPersonWithUnlinkedLoansShownInSummary() = runBlocking {
        val repo = InMemoryLoanRepo()
        val mariaId = repo.insertPerson("María Castillo")
        // Inject an unlinked loan (personId = 0L) matching María by name
        repo.loansFlow.value = listOf(
            Loan(id = 99L, personId = 0L, personName = "María Castillo", amountLent = 500.0, amountToReceive = 550.0)
        )
        val useCase = LoanUseCase(repo, currentDateProvider = { "2026-11-30" })

        val summary = useCase.buildPersonSummaries(repo.personsFlow.value, repo.loansFlow.value).single()
        assertEquals("Summary attributes the unlinked loan to María", 1, summary.totalLoansCount)

        val deleteResult = useCase.deletePerson(mariaId)
        assertTrue(
            "deletePerson must NOT delete a person whose summary reports totalLoansCount == 1",
            deleteResult is LoanResult.Error
        )
    }

    // =========================================================================
    // SECTION 4: Adversarial Compose UI & Lifecycle Tests
    // =========================================================================

    /**
     * EXPOSES BUG-05A [MEDIUM-HIGH — Uncaught IllegalFormatException Crash in LoanPersonCardItem]:
     * `LoanPersonCardItem.kt:74` calls raw `String.format(t("loans.persons.loans_summary"), ...)`
     * without `runCatching`, crashing composition if a translation template has an invalid format
     * specifier (unlike `LoanCardItem.kt:233` and `SettingsView.kt:143` which guard `String.format`).
     */
    @Test
    fun adversarial_EXPOSES_BUG_loanPersonCardItem_malformedI18nTemplate_crashesWithIllegalFormatException() {
        val brokenI18n = I18nManager().apply {
            loadTranslation(
                "es",
                """
                {
                  "loans": {
                    "section": { "count_singular": "préstamo", "count_plural": "préstamos" },
                    "summary": { "total_lent": "Total prestado" },
                    "card": { "paid": "Pagado", "pending": "Pendiente" },
                    "options": { "options_content_desc": "Opciones" },
                    "persons": {
                      "no_loans": "Sin préstamos",
                      "active_singular": "activo",
                      "active_plural": "activos",
                      "loans_summary": "Corrupt %99${'$'}z %d",
                      "rename_option": "Renombrar",
                      "delete_option": "Eliminar"
                    }
                  }
                }
                """.trimIndent()
            )
            setLanguage("es")
        }
        val summary = LoanPersonSummary(
            person = LoanPerson(id = 1L, name = "María Castillo"),
            totalLent = 500.0,
            totalToReceive = 550.0,
            totalPaid = 100.0,
            totalPending = 450.0,
            activeLoansCount = 1,
            completedLoansCount = 0,
            totalLoansCount = 1
        )

        try {
            composeTestRule.setContent {
                CompositionLocalProvider(LocalI18nManager provides brokenI18n) {
                    LoanPersonCardItem(
                        summary = summary,
                        currency = usd,
                        onRenameClick = {},
                        onDeleteClick = {}
                    )
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("loan_person_card_1").assertIsDisplayed()
        } catch (e: Exception) {
            fail("LoanPersonCardItem must handle malformed i18n format string gracefully without crashing: $e")
        }
    }

    /**
     * EXPOSES BUG-05B [MEDIUM-HIGH — Uncaught IllegalFormatException Crash in AddLoanDialog]:
     * `AddLoanDialog.kt:514` calls raw `String.format(t("loans.add_dialog.person_create_option"), cleanInput)`
     * without `runCatching`, crashing composition when the translation template is malformed.
     */
    @Test
    fun adversarial_EXPOSES_BUG_addLoanDialog_malformedPersonCreateTemplate_crashesWithIllegalFormatException() {
        val brokenI18n = I18nManager().apply {
            loadTranslation(
                "es",
                """
                {
                  "loans": {
                    "add_dialog": {
                      "title": "Registrar préstamo",
                      "person_label": "Persona",
                      "person_placeholder": "Nombre",
                      "person_create_option": "Crear %99${'$'}z",
                      "amount_lent_label": "Prestado",
                      "amount_to_receive_label": "A recibir",
                      "saving_source_label": "Ahorro",
                      "saving_none": "Ninguna",
                      "note_label": "Nota",
                      "note_placeholder": "Nota",
                      "payment_plan_label": "Plan",
                      "payment_mode_none": "Sin fecha",
                      "payment_mode_single": "Una fecha",
                      "payment_mode_installments": "Cuotas",
                      "save_button": "Guardar"
                    }
                  }
                }
                """.trimIndent()
            )
            setLanguage("es")
        }

        try {
            composeTestRule.setContent {
                CompositionLocalProvider(LocalI18nManager provides brokenI18n) {
                    AddLoanDialog(
                        personName = "Nueva Persona",
                        amountLent = "",
                        amountToReceive = "",
                        note = "",
                        selectedSavingCategory = "",
                        savingsBalances = emptyList(),
                        availablePersons = emptyList(),
                        selectedPersonId = null,
                        errorMessage = null,
                        currency = usd,
                        onPersonNameChange = {},
                        onAmountLentChange = {},
                        onAmountToReceiveChange = {},
                        onNoteChange = {},
                        onSavingCategorySelected = {},
                        onSaveClick = {},
                        onCloseClick = {}
                    )
                }
            }
            composeTestRule.onNodeWithTag("btn_toggle_loan_person_dropdown").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("loan_person_option_create_new").assertIsDisplayed()
        } catch (e: Exception) {
            fail("AddLoanDialog must handle malformed person_create_option format string without crashing: $e")
        }
    }

    /**
     * EXPOSES BUG-08 [MEDIUM — Active Pending Search State Lost on ViewModel/Activity Recreation]:
     * `LoansView` preserves `savedTabName` across ViewModel recreation using `rememberSaveable`,
     * but does NOT preserve `isPendingSearchVisible` or `pendingSearchQuery` (and `MainActivity`
     * recreates `loansViewModel` via `by lazy` on every configuration change).
     * Consequently, rotating the phone while searching in Pending Loans silently closes the search
     * bar and wipes the user's filter query!
     */
    @Test
    fun adversarial_EXPOSES_BUG_loansView_searchStateLostAcrossViewModelRecreationWhileTabPersists() {
        val repo = InMemoryLoanRepo()
        runBlocking {
            repo.insertLoan(Loan(personName = "María Castillo", amountLent = 300.0, amountToReceive = 300.0))
            repo.insertLoan(Loan(personName = "Luis Gómez", amountLent = 500.0, amountToReceive = 500.0))
        }
        var currentVm by mutableStateOf(LoansViewModel(LoanUseCase(repo, currentDateProvider = { "2026-11-30" })))

        composeTestRule.setContent {
            CompositionLocalProvider(LocalI18nManager provides i18nManager) {
                LoansView(loansViewModel = currentVm, i18nManager = i18nManager, currency = usd)
            }
        }
        composeTestRule.waitForIdle()

        // Open search box and filter by "maria"
        composeTestRule.onNodeWithTag("btn_toggle_pending_loans_search").performClick()
        composeTestRule.onNodeWithTag("input_loans_pending_search").performTextInput("maria")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("text_loans_count").assertTextContains("1 préstamo")

        // Simulate Activity recreation creating a fresh lazy LoansViewModel instance
        currentVm = LoansViewModel(LoanUseCase(repo, currentDateProvider = { "2026-11-30" }))
        composeTestRule.waitForIdle()

        // Expected: search box stays open with query "maria" and filtered count "1 préstamo"
        composeTestRule.onNodeWithTag("input_loans_pending_search").assertIsDisplayed()
        composeTestRule.onNodeWithTag("text_loans_count").assertTextContains("1 préstamo")
    }

    @Test
    fun adversarial_floatingBottomNav_tabOrderAndLockedPeriodInvariants() {
        var selectedTab by mutableStateOf(AppTab.PERIOD)
        composeTestRule.setContent {
            FloatingBottomNavigationBar(
                activeTab = selectedTab,
                isPeriodLocked = true,
                i18nManager = i18nManager,
                onTabSelected = { tab ->
                    if (tab != AppTab.INCOMES) selectedTab = tab
                }
            )
        }
        composeTestRule.waitForIdle()

        val incomesBounds = composeTestRule.onNodeWithTag("tab_incomes").getUnclippedBoundsInRoot()
        val loansBounds = composeTestRule.onNodeWithTag("tab_loans").getUnclippedBoundsInRoot()
        val periodBounds = composeTestRule.onNodeWithTag("tab_period").getUnclippedBoundsInRoot()
        val settingsBounds = composeTestRule.onNodeWithTag("tab_settings").getUnclippedBoundsInRoot()

        assertTrue("Contabilidad must be left of Préstamos", incomesBounds.right <= loansBounds.left)
        assertTrue("Préstamos must be left of Período (3rd)", loansBounds.right <= periodBounds.left)
        assertTrue("Período (3rd) must be left of Configuración (4th/rightmost)", periodBounds.right <= settingsBounds.left)

        // Clicking locked Contabilidad must NOT switch away from Period
        composeTestRule.onNodeWithTag("tab_incomes").performClick()
        assertEquals(AppTab.PERIOD, selectedTab)

        // Clicking Configuración (4th) must remain allowed even when period is locked
        composeTestRule.onNodeWithTag("tab_settings").performClick()
        assertEquals(AppTab.SETTINGS, selectedTab)
    }
}
