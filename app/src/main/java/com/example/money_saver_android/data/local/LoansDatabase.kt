package com.example.money_saver_android.data.local

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.money_saver_android.domain.model.normalizeLoanPersonKey
import com.example.money_saver_android.domain.model.normalizeLoanPersonName
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal

@Entity(
    tableName = "loan_persons",
    indices = [Index(value = ["normalizedName"], unique = true)]
)
data class LoanPersonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val normalizedName: String
)

@Entity(
    tableName = "loans",
    foreignKeys = [
        ForeignKey(
            entity = LoanPersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["personId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [Index(value = ["personId"])]
)
data class LoanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val personId: Long,
    val amountLent: Double,
    val amountToReceive: Double,
    val note: String = "",
    val savingCategory: String? = null,
    val isReactivated: Boolean = false
)

@Entity(
    tableName = "loan_installments",
    foreignKeys = [
        ForeignKey(
            entity = LoanEntity::class,
            parentColumns = ["id"],
            childColumns = ["loanId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["loanId"])]
)
data class LoanInstallmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val loanId: Long,
    val dueDate: String,
    val expectedAmount: Double,
    val paymentAmount: Double = 0.0
)

@Entity(
    tableName = "loan_payments",
    foreignKeys = [
        ForeignKey(
            entity = LoanEntity::class,
            parentColumns = ["id"],
            childColumns = ["loanId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["loanId"])]
)
data class LoanPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val loanId: Long,
    val amount: Double,
    val paidAt: String,
    val savingCategory: String,
    val installmentId: Long? = null
)

data class LoanWithDetails(
    @Embedded val loan: LoanEntity,
    @Relation(
        parentColumn = "personId",
        entityColumn = "id"
    )
    val person: LoanPersonEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "loanId"
    )
    val installments: List<LoanInstallmentEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "loanId"
    )
    val payments: List<LoanPaymentEntity>
)

data class LoanRestoreBundle(
    val loan: LoanEntity,
    val personName: String,
    val installments: List<LoanInstallmentEntity>,
    val payments: List<LoanPaymentEntity>
)

@Dao
interface LoanDao {
    @Query("SELECT * FROM loan_persons ORDER BY name COLLATE NOCASE ASC, id ASC")
    fun getAllPersons(): Flow<List<LoanPersonEntity>>

    @Query("SELECT * FROM loan_persons WHERE id = :personId LIMIT 1")
    suspend fun getPersonById(personId: Long): LoanPersonEntity?

    @Query("SELECT * FROM loan_persons WHERE normalizedName = :normalizedName LIMIT 1")
    suspend fun getPersonByNormalizedName(normalizedName: String): LoanPersonEntity?

    @Query("SELECT COUNT(*) FROM loans WHERE personId = :personId")
    suspend fun countLoansForPerson(personId: Long): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPerson(entity: LoanPersonEntity): Long

    @Update
    suspend fun updatePerson(entity: LoanPersonEntity)

    @Query("DELETE FROM loan_persons WHERE id = :personId")
    suspend fun deletePersonById(personId: Long)

    @Query("SELECT * FROM loans ORDER BY id DESC")
    fun getAllLoans(): Flow<List<LoanEntity>>

    @Transaction
    @Query("SELECT * FROM loans ORDER BY id DESC")
    fun getAllLoansWithDetails(): Flow<List<LoanWithDetails>>

    @Query("SELECT * FROM loan_installments WHERE loanId = :loanId")
    suspend fun getInstallmentsByLoanId(loanId: Long): List<LoanInstallmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: LoanEntity): Long

    @Update
    suspend fun update(entity: LoanEntity)

    @Query("DELETE FROM loans WHERE id = :loanId")
    suspend fun deleteById(loanId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInstallment(entity: LoanInstallmentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInstallments(entities: List<LoanInstallmentEntity>)

    @Update
    suspend fun updateInstallments(entities: List<LoanInstallmentEntity>)

    @Query("DELETE FROM loan_installments WHERE loanId = :loanId")
    suspend fun deleteInstallmentsByLoanId(loanId: Long)

    @Query("DELETE FROM loan_installments WHERE id IN (:ids)")
    suspend fun deleteInstallmentsByIds(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPayment(entity: LoanPaymentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPayments(entities: List<LoanPaymentEntity>)

    @Update
    suspend fun updatePayment(entity: LoanPaymentEntity)

    @Query("DELETE FROM loan_payments WHERE id = :paymentId")
    suspend fun deletePaymentById(paymentId: Long)

    @Query("DELETE FROM loan_payments")
    suspend fun deleteAllPayments()

    @Query("DELETE FROM loan_installments")
    suspend fun deleteAllInstallments()

    @Query("DELETE FROM loans")
    suspend fun deleteAllLoans()

    @Query("DELETE FROM loan_persons")
    suspend fun deleteAllPersons()

    @Transaction
    suspend fun replaceAllLoansAndPersons(
        persons: List<LoanPersonEntity>,
        loans: List<LoanRestoreBundle>
    ) {
        deleteAllPayments()
        deleteAllInstallments()
        deleteAllLoans()
        deleteAllPersons()

        val personIdByOldId = mutableMapOf<Long, Long>()
        val personIdByNormalizedName = mutableMapOf<String, Long>()
        val usedPersonIds = mutableSetOf<Long>()
        val usedLoanIds = mutableSetOf<Long>()
        val usedInstallmentIds = mutableSetOf<Long>()
        val usedPaymentIds = mutableSetOf<Long>()

        for (person in persons) {
            val cleanName = normalizeLoanPersonName(person.name)
            if (cleanName.isEmpty()) continue
            val key = normalizeLoanPersonKey(cleanName)
            val existingId = personIdByNormalizedName[key]
            if (existingId != null) {
                if (person.id > 0L) {
                    personIdByOldId[person.id] = existingId
                }
                continue
            }
            val requestedId = if (person.id > 0L && usedPersonIds.add(person.id)) person.id else 0L
            val insertedId = insertPerson(
                LoanPersonEntity(
                    id = requestedId,
                    name = cleanName,
                    normalizedName = key
                )
            )
            val finalId = if (requestedId > 0L) requestedId else insertedId
            usedPersonIds.add(finalId)
            personIdByNormalizedName[key] = finalId
            if (person.id > 0L) {
                personIdByOldId[person.id] = finalId
            }
        }

        for (bundle in loans) {
            val cleanName = normalizeLoanPersonName(bundle.personName).ifEmpty { "Sin nombre" }
            val key = normalizeLoanPersonKey(cleanName)
            val resolvedPersonId = personIdByOldId[bundle.loan.personId]
                ?: personIdByNormalizedName[key]
                ?: run {
                    val insertedId = insertPerson(
                        LoanPersonEntity(
                            name = cleanName,
                            normalizedName = key
                        )
                    )
                    usedPersonIds.add(insertedId)
                    personIdByNormalizedName[key] = insertedId
                    insertedId
                }

            val requestedLoanId = if (bundle.loan.id > 0L && usedLoanIds.add(bundle.loan.id)) bundle.loan.id else 0L
            val insertedLoanId = insert(
                bundle.loan.copy(
                    id = requestedLoanId,
                    personId = resolvedPersonId
                )
            )
            val finalLoanId = if (requestedLoanId > 0L) requestedLoanId else insertedLoanId
            usedLoanIds.add(finalLoanId)

            val installmentIdMap = mutableMapOf<Long, Long>()
            for (inst in bundle.installments) {
                val requestedInstId = if (inst.id > 0L && usedInstallmentIds.add(inst.id)) inst.id else 0L
                val insertedInstId = insertInstallment(
                    inst.copy(
                        id = requestedInstId,
                        loanId = finalLoanId
                    )
                )
                val finalInstId = if (requestedInstId > 0L) requestedInstId else insertedInstId
                usedInstallmentIds.add(finalInstId)
                if (inst.id > 0L) {
                    installmentIdMap[inst.id] = finalInstId
                }
            }

            if (bundle.payments.isNotEmpty()) {
                val mappedPayments = bundle.payments.map { payment ->
                    val requestedPaymentId = if (payment.id > 0L && usedPaymentIds.add(payment.id)) payment.id else 0L
                    val mappedInstallmentId = payment.installmentId?.let { oldInstId ->
                        installmentIdMap[oldInstId]
                    }
                    payment.copy(
                        id = requestedPaymentId,
                        loanId = finalLoanId,
                        installmentId = mappedInstallmentId
                    )
                }
                insertPayments(mappedPayments)
            }
        }
    }

    @Transaction
    suspend fun resolveOrCreatePersonId(preferredPersonId: Long, rawPersonName: String): Long {
        val cleanName = normalizeLoanPersonName(rawPersonName)
        require(cleanName.isNotEmpty()) { "Person name must not be blank" }
        val normalizedKey = normalizeLoanPersonKey(cleanName)
        if (preferredPersonId > 0L) {
            val preferred = getPersonById(preferredPersonId)
            if (preferred != null && preferred.normalizedName == normalizedKey) {
                return preferred.id
            }
        }
        val existing = getPersonByNormalizedName(normalizedKey)
        if (existing != null) {
            return existing.id
        }
        return insertPerson(
            LoanPersonEntity(
                name = cleanName,
                normalizedName = normalizedKey
            )
        )
    }

    @Transaction
    suspend fun insertLoanWithPersonAndInstallments(
        loan: LoanEntity,
        personName: String,
        installments: List<LoanInstallmentEntity>
    ): Long {
        val resolvedPersonId = resolveOrCreatePersonId(loan.personId, personName)
        val loanId = insert(loan.copy(personId = resolvedPersonId))
        if (installments.isNotEmpty()) {
            insertInstallments(installments.map { it.copy(id = 0, loanId = loanId) })
        }
        return loanId
    }

    @Transaction
    suspend fun updateLoanWithPersonAndInstallments(
        loan: LoanEntity,
        personName: String,
        installments: List<LoanInstallmentEntity>
    ) {
        val resolvedPersonId = resolveOrCreatePersonId(loan.personId, personName)
        update(loan.copy(personId = resolvedPersonId))
        syncInstallments(loan.id, installments)
    }

    @Transaction
    suspend fun insertLoanWithInstallments(
        loan: LoanEntity,
        installments: List<LoanInstallmentEntity>
    ): Long {
        val loanId = insert(loan)
        if (installments.isNotEmpty()) {
            insertInstallments(installments.map { it.copy(id = 0, loanId = loanId) })
        }
        return loanId
    }

    @Transaction
    suspend fun updateLoanWithInstallments(
        loan: LoanEntity,
        installments: List<LoanInstallmentEntity>
    ) {
        update(loan)
        syncInstallments(loan.id, installments)
    }

    @Transaction
    suspend fun replaceInstallments(loanId: Long, installments: List<LoanInstallmentEntity>) {
        syncInstallments(loanId, installments)
    }

    @Transaction
    suspend fun syncInstallments(loanId: Long, installments: List<LoanInstallmentEntity>) {
        val existingIds = getInstallmentsByLoanId(loanId).map { it.id }.toSet()
        val seenUpdateIds = mutableSetOf<Long>()
        val toUpdate = mutableListOf<LoanInstallmentEntity>()
        val toInsert = mutableListOf<LoanInstallmentEntity>()
        for (item in installments) {
            if (item.id > 0L && item.id in existingIds && seenUpdateIds.add(item.id)) {
                toUpdate.add(item.copy(loanId = loanId))
            } else {
                toInsert.add(item.copy(id = 0, loanId = loanId))
            }
        }
        val idsToDelete = existingIds.filterNot { it in seenUpdateIds }
        if (idsToDelete.isNotEmpty()) {
            deleteInstallmentsByIds(idsToDelete)
        }
        if (toUpdate.isNotEmpty()) {
            updateInstallments(toUpdate)
        }
        if (toInsert.isNotEmpty()) {
            insertInstallments(toInsert)
        }
    }

    @Query("UPDATE loans SET isReactivated = :isReactivated WHERE id = :loanId AND isReactivated != :isReactivated")
    suspend fun setLoanReactivated(loanId: Long, isReactivated: Boolean)

    @Transaction
    suspend fun recordPaymentAndReplaceInstallments(
        payment: LoanPaymentEntity,
        installments: List<LoanInstallmentEntity>
    ): Long {
        val paymentId = insertPayment(payment.copy(id = 0))
        syncInstallments(loanId = payment.loanId, installments = installments)
        setLoanReactivated(loanId = payment.loanId, isReactivated = false)
        return paymentId
    }

    @Transaction
    suspend fun updatePaymentAndSyncInstallments(
        payment: LoanPaymentEntity,
        installments: List<LoanInstallmentEntity>
    ) {
        updatePayment(payment)
        syncInstallments(loanId = payment.loanId, installments = installments)
        setLoanReactivated(loanId = payment.loanId, isReactivated = false)
    }

    @Transaction
    suspend fun deletePaymentAndSyncInstallments(
        loanId: Long,
        paymentId: Long,
        installments: List<LoanInstallmentEntity>
    ) {
        deletePaymentById(paymentId)
        syncInstallments(loanId = loanId, installments = installments)
        setLoanReactivated(loanId = loanId, isReactivated = false)
    }

    @Query("SELECT * FROM loans WHERE savingCategory IS NOT NULL AND TRIM(savingCategory) != ''")
    suspend fun getLoansWithSavingCategory(): List<LoanEntity>

    @Query("SELECT * FROM loan_payments WHERE TRIM(savingCategory) != ''")
    suspend fun getPaymentsWithSavingCategory(): List<LoanPaymentEntity>

    @Update
    suspend fun updateAll(entities: List<LoanEntity>)

    @Update
    suspend fun updateAllPayments(entities: List<LoanPaymentEntity>)

    /**
     * Reassigns linked loans and loan payments from [oldCategoryName] to [newCategoryName]
     * using Unicode-safe case-insensitive comparison while never modifying personal loans
     * (`savingCategory` null/blank).
     */
    @Transaction
    suspend fun reassignSavingCategory(oldCategoryName: String, newCategoryName: String) {
        val trimmedOld = oldCategoryName.trim { it.isWhitespace() }
        val trimmedNew = newCategoryName.trim { it.isWhitespace() }
        if (trimmedOld.isEmpty() || trimmedNew.isEmpty()) return
        val toUpdate = getLoansWithSavingCategory()
            .filter { it.savingCategory?.trim { ch -> ch.isWhitespace() }?.equals(trimmedOld, ignoreCase = true) == true }
            .map { it.copy(savingCategory = trimmedNew) }
        if (toUpdate.isNotEmpty()) {
            updateAll(toUpdate)
        }
        val paymentsToUpdate = getPaymentsWithSavingCategory()
            .filter { it.savingCategory.trim { ch -> ch.isWhitespace() }.equals(trimmedOld, ignoreCase = true) }
            .map { it.copy(savingCategory = trimmedNew) }
        if (paymentsToUpdate.isNotEmpty()) {
            updateAllPayments(paymentsToUpdate)
        }
    }
}

@Database(
    entities = [
        LoanPersonEntity::class,
        LoanEntity::class,
        LoanInstallmentEntity::class,
        LoanPaymentEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class LoansDatabase : RoomDatabase() {
    abstract fun loanDao(): LoanDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `loan_installments` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `loanId` INTEGER NOT NULL,
                        `dueDate` TEXT NOT NULL,
                        `expectedAmount` REAL NOT NULL,
                        FOREIGN KEY(`loanId`) REFERENCES `loans`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_loan_installments_loanId` ON `loan_installments` (`loanId`)"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `loan_payments` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `loanId` INTEGER NOT NULL,
                        `amount` REAL NOT NULL,
                        `paidAt` TEXT NOT NULL,
                        `savingCategory` TEXT NOT NULL,
                        FOREIGN KEY(`loanId`) REFERENCES `loans`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_loan_payments_loanId` ON `loan_payments` (`loanId`)"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `loan_installments` ADD COLUMN `paymentAmount` REAL NOT NULL DEFAULT 0.0"
                )
                db.execSQL(
                    "ALTER TABLE `loan_payments` ADD COLUMN `installmentId` INTEGER DEFAULT NULL"
                )

                val paidByLoanId = mutableMapOf<Long, BigDecimal>()
                db.query("SELECT `loanId`, `amount` FROM `loan_payments`").use { cursor ->
                    while (cursor.moveToNext()) {
                        val loanId = cursor.getLong(0)
                        val amount = cursor.getDouble(1)
                        if (amount.isFinite() && amount > 0.0) {
                            paidByLoanId[loanId] = (paidByLoanId[loanId] ?: BigDecimal.ZERO)
                                .add(BigDecimal.valueOf(amount))
                        }
                    }
                }

                val targetByLoanId = mutableMapOf<Long, BigDecimal>()
                if (paidByLoanId.isNotEmpty()) {
                    db.query("SELECT `id`, `amountToReceive` FROM `loans`").use { cursor ->
                        while (cursor.moveToNext()) {
                            val loanId = cursor.getLong(0)
                            val amountToReceive = cursor.getDouble(1)
                            if (amountToReceive.isFinite() && amountToReceive > 0.0) {
                                targetByLoanId[loanId] = BigDecimal.valueOf(amountToReceive)
                            }
                        }
                    }
                }

                for ((loanId, totalPaid) in paidByLoanId) {
                    if (totalPaid <= BigDecimal.ZERO) continue
                    val installments = mutableListOf<Pair<Long, BigDecimal>>()
                    var totalExpected = BigDecimal.ZERO
                    db.query(
                        "SELECT `id`, `expectedAmount` FROM `loan_installments` WHERE `loanId` = ? ORDER BY `dueDate` ASC, `id` ASC",
                        arrayOf(loanId.toString())
                    ).use { cursor ->
                        while (cursor.moveToNext()) {
                            val instId = cursor.getLong(0)
                            val expected = cursor.getDouble(1)
                            if (expected.isFinite() && expected > 0.0) {
                                val expectedDec = BigDecimal.valueOf(expected)
                                installments.add(instId to expectedDec)
                                totalExpected = totalExpected.add(expectedDec)
                            }
                        }
                    }
                    if (installments.isEmpty()) continue

                    val loanTarget = targetByLoanId[loanId] ?: totalExpected
                    val pendingTarget = loanTarget.subtract(totalPaid).max(BigDecimal.ZERO)
                    var remainingToBackfill = totalExpected.subtract(pendingTarget).max(BigDecimal.ZERO)
                    if (remainingToBackfill <= BigDecimal.ZERO) continue

                    for ((instId, expectedDec) in installments) {
                        if (remainingToBackfill <= BigDecimal.ZERO) break
                        val applied = remainingToBackfill.min(expectedDec)
                        if (applied > BigDecimal.ZERO) {
                            db.execSQL(
                                "UPDATE `loan_installments` SET `paymentAmount` = ? WHERE `id` = ?",
                                arrayOf<Any>(applied.toDouble(), instId)
                            )
                            remainingToBackfill = remainingToBackfill.subtract(applied)
                        }
                    }
                }
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `loans` ADD COLUMN `isReactivated` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `loan_persons` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `normalizedName` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_loan_persons_normalizedName` ON `loan_persons` (`normalizedName`)"
                )

                val personIdByKey = mutableMapOf<String, Long>()
                val loansBackup = mutableListOf<Array<Any?>>()
                db.query(
                    "SELECT `id`, `personName`, `amountLent`, `amountToReceive`, `note`, `savingCategory`, `isReactivated` FROM `loans` ORDER BY `id` ASC"
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val loanId = cursor.getLong(0)
                        val rawName = cursor.getString(1) ?: ""
                        val cleanName = normalizeLoanPersonName(rawName).ifEmpty { "Sin nombre" }
                        val key = normalizeLoanPersonKey(cleanName)
                        val personId = personIdByKey[key] ?: run {
                            val personValues = ContentValues().apply {
                                put("name", cleanName)
                                put("normalizedName", key)
                            }
                            val insertedId = db.insert("loan_persons", SQLiteDatabase.CONFLICT_ABORT, personValues)
                            personIdByKey[key] = insertedId
                            insertedId
                        }
                        val amountLent = cursor.getDouble(2)
                        val amountToReceive = cursor.getDouble(3)
                        val note = cursor.getString(4) ?: ""
                        val savingCategory = if (cursor.isNull(5)) null else cursor.getString(5)
                        val isReactivated = cursor.getInt(6)
                        loansBackup.add(
                            arrayOf(loanId, personId, amountLent, amountToReceive, note, savingCategory, isReactivated)
                        )
                    }
                }

                val installmentsBackup = mutableListOf<Array<Any>>()
                db.query(
                    "SELECT `id`, `loanId`, `dueDate`, `expectedAmount`, `paymentAmount` FROM `loan_installments` ORDER BY `id` ASC"
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        installmentsBackup.add(
                            arrayOf(
                                cursor.getLong(0),
                                cursor.getLong(1),
                                cursor.getString(2),
                                cursor.getDouble(3),
                                cursor.getDouble(4)
                            )
                        )
                    }
                }

                val paymentsBackup = mutableListOf<Array<Any?>>()
                db.query(
                    "SELECT `id`, `loanId`, `amount`, `paidAt`, `savingCategory`, `installmentId` FROM `loan_payments` ORDER BY `id` ASC"
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        paymentsBackup.add(
                            arrayOf(
                                cursor.getLong(0),
                                cursor.getLong(1),
                                cursor.getDouble(2),
                                cursor.getString(3),
                                cursor.getString(4),
                                if (cursor.isNull(5)) null else cursor.getLong(5)
                            )
                        )
                    }
                }

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `loans_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `personId` INTEGER NOT NULL,
                        `amountLent` REAL NOT NULL,
                        `amountToReceive` REAL NOT NULL,
                        `note` TEXT NOT NULL,
                        `savingCategory` TEXT,
                        `isReactivated` INTEGER NOT NULL,
                        FOREIGN KEY(`personId`) REFERENCES `loan_persons`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT
                    )
                    """.trimIndent()
                )

                for (row in loansBackup) {
                    val values = ContentValues().apply {
                        put("id", row[0] as Long)
                        put("personId", row[1] as Long)
                        put("amountLent", row[2] as Double)
                        put("amountToReceive", row[3] as Double)
                        put("note", row[4] as String)
                        val savingCat = row[5] as String?
                        if (savingCat == null) putNull("savingCategory") else put("savingCategory", savingCat)
                        put("isReactivated", row[6] as Int)
                    }
                    db.insert("loans_new", SQLiteDatabase.CONFLICT_ABORT, values)
                }

                db.execSQL("DROP TABLE `loans`")
                db.execSQL("ALTER TABLE `loans_new` RENAME TO `loans`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_loans_personId` ON `loans` (`personId`)")

                if (installmentsBackup.isNotEmpty()) {
                    var currentInstallmentCount = 0
                    db.query("SELECT COUNT(*) FROM `loan_installments`").use { cursor ->
                        if (cursor.moveToFirst()) currentInstallmentCount = cursor.getInt(0)
                    }
                    if (currentInstallmentCount < installmentsBackup.size) {
                        for (row in installmentsBackup) {
                            val values = ContentValues().apply {
                                put("id", row[0] as Long)
                                put("loanId", row[1] as Long)
                                put("dueDate", row[2] as String)
                                put("expectedAmount", row[3] as Double)
                                put("paymentAmount", row[4] as Double)
                            }
                            db.insert("loan_installments", SQLiteDatabase.CONFLICT_IGNORE, values)
                        }
                    }
                }

                if (paymentsBackup.isNotEmpty()) {
                    var currentPaymentCount = 0
                    db.query("SELECT COUNT(*) FROM `loan_payments`").use { cursor ->
                        if (cursor.moveToFirst()) currentPaymentCount = cursor.getInt(0)
                    }
                    if (currentPaymentCount < paymentsBackup.size) {
                        for (row in paymentsBackup) {
                            val values = ContentValues().apply {
                                put("id", row[0] as Long)
                                put("loanId", row[1] as Long)
                                put("amount", row[2] as Double)
                                put("paidAt", row[3] as String)
                                put("savingCategory", row[4] as String)
                                val instId = row[5] as Long?
                                if (instId == null) putNull("installmentId") else put("installmentId", instId)
                            }
                            db.insert("loan_payments", SQLiteDatabase.CONFLICT_IGNORE, values)
                        }
                    }
                }
            }
        }
    }
}
