package com.example.money_saver_android.data.repository

import com.example.money_saver_android.data.local.LoanDao
import com.example.money_saver_android.data.local.LoanEntity
import com.example.money_saver_android.data.local.LoanInstallmentEntity
import com.example.money_saver_android.data.local.LoanPaymentEntity
import com.example.money_saver_android.data.local.LoanPersonEntity
import com.example.money_saver_android.data.local.LoanRestoreBundle
import com.example.money_saver_android.data.local.LoanWithDetails
import com.example.money_saver_android.domain.model.Loan
import com.example.money_saver_android.domain.model.LoanInstallment
import com.example.money_saver_android.domain.model.LoanPayment
import com.example.money_saver_android.domain.model.LoanPerson
import com.example.money_saver_android.domain.model.normalizeLoanPersonKey
import com.example.money_saver_android.domain.model.normalizeLoanPersonName
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import java.util.Locale

interface LoanRepository {
    fun getAllLoans(): Flow<List<Loan>>
    fun getAllPersons(): Flow<List<LoanPerson>> = emptyFlow()
    suspend fun insertPerson(name: String): Long = 0L
    suspend fun updatePerson(person: LoanPerson) {}
    suspend fun deletePerson(personId: Long) {}
    suspend fun countLoansForPerson(personId: Long): Int = 0
    suspend fun insertLoan(loan: Loan): Long
    suspend fun updateLoan(loan: Loan) {}
    suspend fun deleteLoan(loanId: Long) {}
    suspend fun replaceInstallments(loanId: Long, installments: List<LoanInstallment>) {}
    suspend fun recordPayment(payment: LoanPayment, updatedInstallments: List<LoanInstallment>) {}
    suspend fun updatePayment(payment: LoanPayment, updatedInstallments: List<LoanInstallment>) {}
    suspend fun deletePayment(loanId: Long, paymentId: Long, updatedInstallments: List<LoanInstallment>) {}
    suspend fun setLoanReactivated(loanId: Long, isReactivated: Boolean) {}
    suspend fun reassignSavingCategory(oldName: String, newName: String) {}
    suspend fun replaceAllLoansAndPersons(persons: List<LoanPerson>, loans: List<Loan>) {}
}

class RoomLoanRepository(
    private val dao: LoanDao
) : LoanRepository {

    override fun getAllLoans(): Flow<List<Loan>> {
        return dao.getAllLoansWithDetails().map { entities -> entities.map { it.toDomain() } }
    }

    override fun getAllPersons(): Flow<List<LoanPerson>> {
        return dao.getAllPersons().map { entities ->
            entities.map { it.toDomain() }
                .sortedWith(compareBy<LoanPerson> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id })
        }
    }

    override suspend fun insertPerson(name: String): Long {
        val cleanName = normalizeLoanPersonName(name)
        return dao.insertPerson(
            LoanPersonEntity(
                name = cleanName,
                normalizedName = normalizeLoanPersonKey(cleanName)
            )
        )
    }

    override suspend fun updatePerson(person: LoanPerson) {
        val cleanName = normalizeLoanPersonName(person.name)
        dao.updatePerson(
            LoanPersonEntity(
                id = person.id,
                name = cleanName,
                normalizedName = normalizeLoanPersonKey(cleanName)
            )
        )
    }

    override suspend fun deletePerson(personId: Long) {
        dao.deletePersonById(personId)
    }

    override suspend fun countLoansForPerson(personId: Long): Int {
        return dao.countLoansForPerson(personId)
    }

    override suspend fun insertLoan(loan: Loan): Long {
        return dao.insertLoanWithPersonAndInstallments(
            loan = loan.toEntity(),
            personName = loan.personName,
            installments = loan.installments.map { it.toEntity(loanId = loan.id) }
        )
    }

    override suspend fun updateLoan(loan: Loan) {
        dao.updateLoanWithPersonAndInstallments(
            loan = loan.toEntity(),
            personName = loan.personName,
            installments = loan.installments.map { it.toEntity(loanId = loan.id) }
        )
    }

    override suspend fun deleteLoan(loanId: Long) {
        dao.deleteById(loanId)
    }

    override suspend fun replaceInstallments(loanId: Long, installments: List<LoanInstallment>) {
        dao.replaceInstallments(
            loanId = loanId,
            installments = installments.map { it.toEntity(loanId = loanId) }
        )
    }

    override suspend fun recordPayment(payment: LoanPayment, updatedInstallments: List<LoanInstallment>) {
        dao.recordPaymentAndReplaceInstallments(
            payment = payment.toEntity(),
            installments = updatedInstallments.map { it.toEntity(loanId = payment.loanId) }
        )
    }

    override suspend fun updatePayment(payment: LoanPayment, updatedInstallments: List<LoanInstallment>) {
        dao.updatePaymentAndSyncInstallments(
            payment = payment.toEntity(),
            installments = updatedInstallments.map { it.toEntity(loanId = payment.loanId) }
        )
    }

    override suspend fun deletePayment(loanId: Long, paymentId: Long, updatedInstallments: List<LoanInstallment>) {
        dao.deletePaymentAndSyncInstallments(
            loanId = loanId,
            paymentId = paymentId,
            installments = updatedInstallments.map { it.toEntity(loanId = loanId) }
        )
    }

    override suspend fun setLoanReactivated(loanId: Long, isReactivated: Boolean) {
        dao.setLoanReactivated(loanId = loanId, isReactivated = isReactivated)
    }

    override suspend fun reassignSavingCategory(oldName: String, newName: String) {
        dao.reassignSavingCategory(oldCategoryName = oldName, newCategoryName = newName)
    }

    override suspend fun replaceAllLoansAndPersons(persons: List<LoanPerson>, loans: List<Loan>) {
        val personEntities = persons.mapNotNull { person ->
            val cleanName = normalizeLoanPersonName(person.name)
            if (cleanName.isEmpty()) {
                null
            } else {
                LoanPersonEntity(
                    id = person.id,
                    name = cleanName,
                    normalizedName = normalizeLoanPersonKey(cleanName)
                )
            }
        }
        val bundles = loans.map { loan ->
            LoanRestoreBundle(
                loan = loan.toEntity(),
                personName = loan.personName,
                installments = loan.installments.map { it.toEntity(loanId = loan.id) },
                payments = loan.payments.map { it.toEntity(loanId = loan.id) }
            )
        }
        dao.replaceAllLoansAndPersons(persons = personEntities, loans = bundles)
    }
}

fun LoanPersonEntity.toDomain(): LoanPerson = LoanPerson(
    id = id,
    name = name
)

fun LoanInstallmentEntity.toDomain(): LoanInstallment = LoanInstallment(
    id = id,
    loanId = loanId,
    dueDate = dueDate,
    expectedAmount = expectedAmount,
    paymentAmount = paymentAmount
)

fun LoanPaymentEntity.toDomain(): LoanPayment = LoanPayment(
    id = id,
    loanId = loanId,
    amount = amount,
    paidAt = paidAt,
    savingCategory = savingCategory,
    installmentId = installmentId
)

fun LoanWithDetails.toDomain(): Loan = Loan(
    id = loan.id,
    personName = person.name,
    amountLent = loan.amountLent,
    amountToReceive = loan.amountToReceive,
    note = loan.note,
    savingCategory = loan.savingCategory.orEmpty(),
    installments = installments
        .sortedWith(compareBy<LoanInstallmentEntity> { it.dueDate }.thenBy { it.id })
        .map { it.toDomain() },
    payments = payments
        .sortedWith(compareBy<LoanPaymentEntity> { it.paidAt }.thenBy { it.id })
        .map { it.toDomain() },
    isReactivated = loan.isReactivated,
    personId = person.id
)

fun Loan.toEntity(): LoanEntity = LoanEntity(
    id = id,
    personId = personId,
    amountLent = amountLent,
    amountToReceive = amountToReceive,
    note = note,
    savingCategory = savingCategory.takeIf { it.isNotBlank() },
    isReactivated = isReactivated
)

fun LoanInstallment.toEntity(loanId: Long = this.loanId): LoanInstallmentEntity = LoanInstallmentEntity(
    id = id,
    loanId = loanId,
    dueDate = dueDate,
    expectedAmount = expectedAmount,
    paymentAmount = paymentAmount
)

fun LoanPayment.toEntity(loanId: Long = this.loanId): LoanPaymentEntity = LoanPaymentEntity(
    id = id,
    loanId = loanId,
    amount = amount,
    paidAt = paidAt,
    savingCategory = savingCategory,
    installmentId = installmentId
)
