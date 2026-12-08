package com.extrack.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.extrack.app.UserSession
import com.extrack.app.R
import com.extrack.app.model.BudgetSettings
import com.extrack.app.model.CategoryBudget
import com.extrack.app.model.Expense
import com.extrack.app.model.ExpenseCategory
import com.extrack.app.model.ExpenseCategories
import com.extrack.app.model.RecurringExpenseSchedule
import com.extrack.app.model.FinancialSnapshot
import com.extrack.app.model.RecurringExpenseTemplate
import com.extrack.app.util.DateRanges
import java.util.Calendar
import java.util.UUID

class ExtrackDatabase(
    context: Context,
    private val userId: String? = UserSession.activeUserId(context)
) : SQLiteOpenHelper(context, databaseNameFor(userId), null, DATABASE_VERSION) {
    private val appContext = context.applicationContext
    private val accountUserId = userId ?: UserSession.LEGACY_USER_ID
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE budget_settings (
                id INTEGER PRIMARY KEY CHECK(id = 1),
                monthly_limit_paise INTEGER NOT NULL DEFAULT 0,
                daily_limit_paise INTEGER NOT NULL DEFAULT 0,
                weekend_extra_percent INTEGER NOT NULL DEFAULT 25,
                travel_daily_paise INTEGER NOT NULL DEFAULT 0,
                travel_every_day INTEGER NOT NULL DEFAULT 1
            )""".trimIndent()
        )
        db.execSQL("INSERT INTO budget_settings(id, monthly_limit_paise, daily_limit_paise, weekend_extra_percent, travel_daily_paise, travel_every_day) VALUES (1, 0, 0, 25, 0, 1)")
        db.execSQL(
            """CREATE TABLE category_budgets (
                category_id TEXT PRIMARY KEY,
                monthly_limit_paise INTEGER NOT NULL DEFAULT 0
            )""".trimIndent()
        )
        createCustomCategoriesTable(db)
        createHiddenCategoriesTable(db)
        createRecurringCategoriesTable(db)
        seedHiddenBillCategories(db)
        db.execSQL(
            """CREATE TABLE expenses (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                amount_paise INTEGER NOT NULL,
                category_id TEXT NOT NULL,
                merchant TEXT NOT NULL DEFAULT '',
                occurred_at INTEGER NOT NULL,
                recurring_template_id INTEGER
            )""".trimIndent()
        )
        createRecurringExpensesTable(db)
        seedMissingCategoryBudgets(db)
        seedRecurringCategories(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE budget_settings ADD COLUMN weekend_extra_percent INTEGER NOT NULL DEFAULT 25")
        }
        if (oldVersion < 3) seedMissingCategoryBudgets(db)
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE budget_settings ADD COLUMN travel_daily_paise INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE budget_settings ADD COLUMN travel_every_day INTEGER NOT NULL DEFAULT 1")
        }
        if (oldVersion < 5) seedMissingCategoryBudgets(db)
        if (oldVersion < 6) {
            createCustomCategoriesTable(db)
            seedMissingCategoryBudgets(db)
        }
        if (oldVersion < 7) {
            createHiddenCategoriesTable(db)
            seedHiddenBillCategories(db)
        }
        if (oldVersion < 8) {
            createRecurringCategoriesTable(db)
            seedRecurringCategories(db)
        }
        if (oldVersion < 9) {
            db.execSQL("ALTER TABLE expenses ADD COLUMN recurring_template_id INTEGER")
            createRecurringExpensesTable(db)
        }
        if (oldVersion < 10) seedMissingCategoryBudgets(db)
    }

    private fun createCustomCategoriesTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS custom_categories (
                category_id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                emoji TEXT NOT NULL,
                parent_category_id TEXT
            )""".trimIndent()
        )
    }

    private fun createHiddenCategoriesTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS hidden_categories (
                category_id TEXT PRIMARY KEY
            )""".trimIndent()
        )
    }

    private fun seedHiddenBillCategories(db: SQLiteDatabase) {
        listOf("electricity", "internet_bill", "water_bill").forEach { categoryId ->
            val values = ContentValues().apply { put("category_id", categoryId) }
            db.insertWithOnConflict("hidden_categories", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    private fun createRecurringCategoriesTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS recurring_categories (
                category_id TEXT PRIMARY KEY
            )""".trimIndent()
        )
    }

    private fun createRecurringExpensesTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS recurring_expenses (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                amount_paise INTEGER NOT NULL,
                category_id TEXT NOT NULL,
                merchant TEXT NOT NULL DEFAULT '',
                day_of_month INTEGER NOT NULL,
                next_occurrence_at INTEGER NOT NULL,
                active INTEGER NOT NULL DEFAULT 1
            )""".trimIndent()
        )
    }

    private fun seedRecurringCategories(db: SQLiteDatabase) {
        val recurringIds = ExpenseCategories.recurringMonthlyPlanIds(ExpenseCategories.all).toMutableSet()
        val customParents = mutableMapOf<String, String?>()
        db.rawQuery("SELECT category_id, parent_category_id FROM custom_categories", null).use { cursor ->
            while (cursor.moveToNext()) {
                customParents[cursor.getString(0)] = if (cursor.isNull(1)) null else cursor.getString(1)
            }
        }
        var foundMore = true
        while (foundMore) {
            foundMore = false
            customParents.forEach { (id, parentId) ->
                if (parentId != null && parentId in recurringIds && recurringIds.add(id)) foundMore = true
            }
        }
        recurringIds.forEach { categoryId ->
            val values = ContentValues().apply { put("category_id", categoryId) }
            db.insertWithOnConflict("recurring_categories", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    private fun seedMissingCategoryBudgets(db: SQLiteDatabase) {
        ExpenseCategories.all.forEach { category ->
            val values = ContentValues().apply {
                put("category_id", category.id)
                put("monthly_limit_paise", 0L)
            }
            db.insertWithOnConflict("category_budgets", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    fun getBudgetSettings(): BudgetSettings {
        readableDatabase.rawQuery(
            "SELECT monthly_limit_paise, weekend_extra_percent, travel_daily_paise, travel_every_day FROM budget_settings WHERE id = 1",
            null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return BudgetSettings(
                    monthlyLimitPaise = cursor.getLong(0),
                    weekendExtraPercent = cursor.getInt(1),
                    travelDailyPaise = cursor.getLong(2),
                    travelEveryDay = cursor.getInt(3) == 1
                )
            }
        }
        return BudgetSettings(0L, 25, 0L, true)
    }

    fun saveBudgetSettings(
        monthlyLimitPaise: Long,
        weekendExtraPercent: Int,
        travelDailyPaise: Long,
        travelEveryDay: Boolean
    ) {
        val values = ContentValues().apply {
            put("monthly_limit_paise", monthlyLimitPaise.coerceAtLeast(0L))
            put("daily_limit_paise", 0L) // Legacy v1 column; the daily plan is calculated from the monthly budget now.
            put("weekend_extra_percent", weekendExtraPercent.coerceIn(0, 100))
            put("travel_daily_paise", travelDailyPaise.coerceAtLeast(0L))
            put("travel_every_day", if (travelEveryDay) 1 else 0)
        }
        writableDatabase.update("budget_settings", values, "id = 1", null)
        FirebaseDataSync.syncBudgetSettings(appContext, accountUserId, getBudgetSettings())
    }

    fun getCategoryBudgets(): Map<String, Long> {
        val result = mutableMapOf<String, Long>()
        readableDatabase.rawQuery(
            "SELECT category_id, monthly_limit_paise FROM category_budgets",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) result[cursor.getString(0)] = cursor.getLong(1)
        }
        return result
    }

    fun getExpenseCategories(includeHidden: Boolean = false): List<ExpenseCategory> {
        val result = ExpenseCategories.all.toMutableList()
        readableDatabase.rawQuery(
            "SELECT category_id, title, emoji, parent_category_id FROM custom_categories ORDER BY title COLLATE NOCASE",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val parentId = if (cursor.isNull(3)) null else cursor.getString(3)
                val parent = parentId?.let { id -> result.firstOrNull { it.id == id } }
                result += ExpenseCategory(
                    id = cursor.getString(0),
                    title = cursor.getString(1),
                    emoji = cursor.getString(2),
                    colorRes = parent?.colorRes ?: R.color.misc,
                    parentCategoryId = parentId,
                    isCustom = true
                )
            }
        }
        if (includeHidden) return result
        val hiddenIds = getHiddenCategoryIds()
        return result.filterNot { it.id in hiddenIds }
    }

    fun getHiddenCategoryIds(): Set<String> {
        val result = mutableSetOf<String>()
        readableDatabase.rawQuery("SELECT category_id FROM hidden_categories", null).use { cursor ->
            while (cursor.moveToNext()) result += cursor.getString(0)
        }
        return result
    }

    fun getRecurringCategoryIds(): Set<String> {
        val result = mutableSetOf<String>()
        readableDatabase.rawQuery("SELECT category_id FROM recurring_categories", null).use { cursor ->
            while (cursor.moveToNext()) result += cursor.getString(0)
        }
        return result
    }

    fun saveRecurringCategoryIds(categoryIds: Set<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("recurring_categories", null, null)
            categoryIds.forEach { categoryId ->
                val values = ContentValues().apply { put("category_id", categoryId) }
                db.insertWithOnConflict("recurring_categories", null, values, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        FirebaseDataSync.syncRecurringCategories(appContext, accountUserId, getRecurringCategoryIds())
    }

    fun hideCategory(categoryId: String) {
        require(categoryId !in ExpenseCategories.groupIds) { "Group categories cannot be removed" }
        val categories = getExpenseCategories(includeHidden = true)
        require(categories.any { it.id == categoryId }) { "Category not found" }
        val ids = listOf(categoryId) + ExpenseCategories.descendants(categoryId, categories).map { it.id }
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { id ->
                val values = ContentValues().apply { put("category_id", id) }
                db.insertWithOnConflict("hidden_categories", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        FirebaseDataSync.syncHiddenCategories(appContext, accountUserId, getHiddenCategoryIds())
    }

    fun restoreCategory(categoryId: String) {
        val categories = getExpenseCategories(includeHidden = true)
        var current = categories.firstOrNull { it.id == categoryId } ?: return
        val ids = (listOf(categoryId) + ExpenseCategories.descendants(categoryId, categories).map { it.id }).toMutableSet()
        while (current.parentCategoryId != null) {
            ids += current.parentCategoryId!!
            current = categories.firstOrNull { it.id == current.parentCategoryId } ?: break
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { id -> db.delete("hidden_categories", "category_id = ?", arrayOf(id)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        FirebaseDataSync.syncHiddenCategories(appContext, accountUserId, getHiddenCategoryIds())
    }

    fun hasCategoryName(title: String, parentCategoryId: String?): Boolean =
        getExpenseCategories().any {
            it.parentCategoryId == parentCategoryId && it.title.equals(title.trim(), ignoreCase = true)
        }

    fun addCustomCategory(title: String, parentCategoryId: String?): ExpenseCategory {
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty()) { "Category name cannot be empty" }
        require(!hasCategoryName(cleanTitle, parentCategoryId)) { "A category with this name already exists" }

        val parent = parentCategoryId?.let { id -> getExpenseCategories().firstOrNull { it.id == id } }
        val category = ExpenseCategory(
            id = "custom_${UUID.randomUUID().toString().replace("-", "")}",
            title = cleanTitle,
            emoji = when (parentCategoryId) {
                ExpenseCategories.BILLS_ID -> "🧾"
                ExpenseCategories.SUBSCRIPTIONS_ID -> "⭐"
                else -> "✨"
            },
            colorRes = parent?.colorRes ?: R.color.misc,
            parentCategoryId = parentCategoryId,
            isCustom = true
        )
        val db = writableDatabase
        db.beginTransaction()
        try {
            val categoryValues = ContentValues().apply {
                put("category_id", category.id)
                put("title", category.title)
                put("emoji", category.emoji)
                if (parentCategoryId == null) putNull("parent_category_id")
                else put("parent_category_id", parentCategoryId)
            }
            db.insertOrThrow("custom_categories", null, categoryValues)
            val budgetValues = ContentValues().apply {
                put("category_id", category.id)
                put("monthly_limit_paise", 0L)
            }
            db.insertOrThrow("category_budgets", null, budgetValues)
            if (parentCategoryId != null && parentCategoryId in getRecurringCategoryIds()) {
                val recurringValues = ContentValues().apply { put("category_id", category.id) }
                db.insertOrThrow("recurring_categories", null, recurringValues)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        FirebaseDataSync.syncCustomCategory(appContext, accountUserId, category)
        FirebaseDataSync.syncCategoryBudgets(
            appContext,
            accountUserId,
            mapOf(category.id to (getCategoryBudgets()[category.id] ?: 0L))
        )
        FirebaseDataSync.syncRecurringCategories(appContext, accountUserId, getRecurringCategoryIds())
        return category
    }

    fun saveCategoryBudgets(budgets: List<CategoryBudget>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            budgets.forEach { budget ->
                val values = ContentValues().apply {
                    put("category_id", budget.categoryId)
                    put("monthly_limit_paise", budget.monthlyLimitPaise.coerceAtLeast(0L))
                }
                db.insertWithOnConflict("category_budgets", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        FirebaseDataSync.syncCategoryBudgets(
            appContext,
            accountUserId,
            budgets.associate { it.categoryId to it.monthlyLimitPaise.coerceAtLeast(0L) }
        )
    }

    fun addExpense(
        amountPaise: Long,
        categoryId: String,
        merchant: String,
        occurredAt: Long,
        repeatMonthly: Boolean = false
    ): Long {
        val db = writableDatabase
        var expenseId = -1L
        var recurringTemplateId: Long? = null
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("amount_paise", amountPaise)
                put("category_id", categoryId)
                put("merchant", merchant.trim())
                put("occurred_at", occurredAt)
            }
            expenseId = db.insertOrThrow("expenses", null, values)
            if (repeatMonthly) {
                recurringTemplateId = createRecurringExpenseTemplate(
                    db, amountPaise, categoryId, merchant, occurredAt
                )
                db.execSQL(
                    "UPDATE expenses SET recurring_template_id = ? WHERE id = ?",
                    arrayOf(recurringTemplateId, expenseId)
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        getExpense(expenseId)?.let { FirebaseDataSync.syncExpense(appContext, accountUserId, it) }
        recurringTemplateId?.let { id -> getRecurringExpenseTemplate(id)?.let {
            FirebaseDataSync.syncRecurringTemplate(appContext, accountUserId, it)
        } }
        return expenseId
    }

    fun getExpense(id: Long): Expense? {
        readableDatabase.rawQuery(
            """SELECT e.id, e.amount_paise, e.category_id, e.merchant, e.occurred_at,
                e.recurring_template_id, COALESCE(r.active, 0)
                FROM expenses e LEFT JOIN recurring_expenses r ON r.id = e.recurring_template_id
                WHERE e.id = ?""",
            arrayOf(id.toString())
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return Expense(
                id = cursor.getLong(0),
                amountPaise = cursor.getLong(1),
                categoryId = cursor.getString(2),
                merchant = cursor.getString(3),
                occurredAt = cursor.getLong(4),
                recurringTemplateId = if (cursor.isNull(5)) null else cursor.getLong(5),
                repeatsMonthly = cursor.getInt(6) == 1
            )
        }
    }

    fun updateExpense(
        id: Long,
        amountPaise: Long,
        categoryId: String,
        merchant: String,
        occurredAt: Long,
        repeatMonthly: Boolean = false
    ): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            var templateId: Long? = null
            db.rawQuery(
                "SELECT recurring_template_id FROM expenses WHERE id = ?",
                arrayOf(id.toString())
            ).use { cursor ->
                if (!cursor.moveToFirst()) return false
                if (!cursor.isNull(0)) templateId = cursor.getLong(0)
            }

            if (repeatMonthly) {
                val existingTemplate = templateId?.let { recurringTemplateExists(db, it) } == true
                if (existingTemplate) {
                    val values = ContentValues().apply {
                        put("amount_paise", amountPaise)
                        put("category_id", categoryId)
                        put("merchant", merchant.trim())
                        put("day_of_month", dayOfMonth(occurredAt))
                    }
                    val active = recurringTemplateIsActive(db, templateId!!)
                    if (!active) {
                        values.put(
                            "next_occurrence_at",
                            nextMonthlyOccurrenceAfter(maxOf(occurredAt, System.currentTimeMillis()), dayOfMonth(occurredAt))
                        )
                    }
                    values.put("active", 1)
                    db.update("recurring_expenses", values, "id = ?", arrayOf(templateId.toString()))
                } else {
                    templateId = createRecurringExpenseTemplate(
                        db, amountPaise, categoryId, merchant, occurredAt
                    )
                }
            } else if (templateId != null) {
                val values = ContentValues().apply { put("active", 0) }
                db.update("recurring_expenses", values, "id = ?", arrayOf(templateId.toString()))
            }

            val values = ContentValues().apply {
                put("amount_paise", amountPaise)
                put("category_id", categoryId)
                put("merchant", merchant.trim())
                put("occurred_at", occurredAt)
                if (templateId == null) putNull("recurring_template_id")
                else put("recurring_template_id", templateId)
            }
            val updated = db.update("expenses", values, "id = ?", arrayOf(id.toString())) > 0
            if (updated) {
                db.setTransactionSuccessful()
                FirebaseDataSync.syncExpense(
                    appContext,
                    accountUserId,
                    Expense(id, amountPaise, categoryId, merchant.trim(), occurredAt, templateId, repeatMonthly)
                )
                templateId?.let { templateId -> getRecurringExpenseTemplate(templateId)?.let {
                    FirebaseDataSync.syncRecurringTemplate(appContext, accountUserId, it)
                } }
            }
            return updated
        } finally {
            db.endTransaction()
        }
    }

    fun materializeDueRecurringExpenses(now: Long = System.currentTimeMillis()) {
        val db = writableDatabase
        val createdExpenses = mutableListOf<Expense>()
        val updatedTemplates = mutableListOf<RecurringExpenseTemplate>()
        db.beginTransaction()
        try {
            data class DueTemplate(
                val id: Long,
                val amountPaise: Long,
                val categoryId: String,
                val merchant: String,
                val dayOfMonth: Int,
                val nextOccurrenceAt: Long
            )
            val due = mutableListOf<DueTemplate>()
            db.rawQuery(
                """SELECT id, amount_paise, category_id, merchant, day_of_month, next_occurrence_at
                    FROM recurring_expenses WHERE active = 1 AND next_occurrence_at <= ?""",
                arrayOf(now.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    due += DueTemplate(
                        id = cursor.getLong(0),
                        amountPaise = cursor.getLong(1),
                        categoryId = cursor.getString(2),
                        merchant = cursor.getString(3),
                        dayOfMonth = cursor.getInt(4),
                        nextOccurrenceAt = cursor.getLong(5)
                    )
                }
            }

            due.forEach { template ->
                var occurrenceAt = template.nextOccurrenceAt
                var count = 0
                while (occurrenceAt <= now && count < 1200) {
                    val values = ContentValues().apply {
                        put("amount_paise", template.amountPaise)
                        put("category_id", template.categoryId)
                        put("merchant", template.merchant)
                        put("occurred_at", occurrenceAt)
                        put("recurring_template_id", template.id)
                    }
                    val expenseId = db.insertOrThrow("expenses", null, values)
                    createdExpenses += Expense(
                        id = expenseId,
                        amountPaise = template.amountPaise,
                        categoryId = template.categoryId,
                        merchant = template.merchant,
                        occurredAt = occurrenceAt,
                        recurringTemplateId = template.id,
                        repeatsMonthly = true
                    )
                    occurrenceAt = nextMonthlyOccurrenceAfter(occurrenceAt, template.dayOfMonth)
                    count++
                }
                val values = ContentValues().apply { put("next_occurrence_at", occurrenceAt) }
                db.update("recurring_expenses", values, "id = ?", arrayOf(template.id.toString()))
                updatedTemplates += RecurringExpenseTemplate(
                    id = template.id,
                    amountPaise = template.amountPaise,
                    categoryId = template.categoryId,
                    merchant = template.merchant,
                    dayOfMonth = template.dayOfMonth,
                    nextOccurrenceAt = occurrenceAt,
                    active = true
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        createdExpenses.forEach { FirebaseDataSync.syncExpense(appContext, accountUserId, it) }
        updatedTemplates.forEach { FirebaseDataSync.syncRecurringTemplate(appContext, accountUserId, it) }
    }

    fun getRecurringExpenseSchedules(): List<RecurringExpenseSchedule> {
        val result = mutableListOf<RecurringExpenseSchedule>()
        readableDatabase.rawQuery(
            "SELECT id, next_occurrence_at, active FROM recurring_expenses",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += RecurringExpenseSchedule(
                    id = cursor.getLong(0),
                    nextOccurrenceAt = cursor.getLong(1),
                    active = cursor.getInt(2) == 1
                )
            }
        }
        return result
    }

    fun getRecurringExpenseTemplate(id: Long): RecurringExpenseTemplate? = readableDatabase.rawQuery(
        "SELECT id, amount_paise, category_id, merchant, day_of_month, next_occurrence_at, active FROM recurring_expenses WHERE id = ?",
        arrayOf(id.toString())
    ).use { cursor ->
        if (!cursor.moveToFirst()) null
        else RecurringExpenseTemplate(
            id = cursor.getLong(0),
            amountPaise = cursor.getLong(1),
            categoryId = cursor.getString(2),
            merchant = cursor.getString(3),
            dayOfMonth = cursor.getInt(4),
            nextOccurrenceAt = cursor.getLong(5),
            active = cursor.getInt(6) == 1
        )
    }

    private fun createRecurringExpenseTemplate(
        db: SQLiteDatabase,
        amountPaise: Long,
        categoryId: String,
        merchant: String,
        occurredAt: Long
    ): Long {
        val day = dayOfMonth(occurredAt)
        val values = ContentValues().apply {
            put("amount_paise", amountPaise)
            put("category_id", categoryId)
            put("merchant", merchant.trim())
            put("day_of_month", day)
            put("next_occurrence_at", nextMonthlyOccurrenceAfter(maxOf(occurredAt, System.currentTimeMillis()), day))
            put("active", 1)
        }
        return db.insertOrThrow("recurring_expenses", null, values)
    }

    private fun recurringTemplateExists(db: SQLiteDatabase, id: Long): Boolean =
        db.rawQuery("SELECT 1 FROM recurring_expenses WHERE id = ?", arrayOf(id.toString())).use {
            it.moveToFirst()
        }

    private fun recurringTemplateIsActive(db: SQLiteDatabase, id: Long): Boolean =
        db.rawQuery("SELECT active FROM recurring_expenses WHERE id = ?", arrayOf(id.toString())).use {
            it.moveToFirst() && it.getInt(0) == 1
        }

    private fun dayOfMonth(timestamp: Long): Int = Calendar.getInstance().apply {
        timeInMillis = timestamp
    }.get(Calendar.DAY_OF_MONTH)

    private fun nextMonthlyOccurrenceAfter(timestamp: Long, dayOfMonth: Int): Long =
        Calendar.getInstance().apply {
            timeInMillis = timestamp
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, 1)
            set(Calendar.DAY_OF_MONTH, dayOfMonth.coerceIn(1, getActualMaximum(Calendar.DAY_OF_MONTH)))
        }.timeInMillis

    fun deleteExpense(id: Long): Boolean {
        val deleted = writableDatabase.delete("expenses", "id = ?", arrayOf(id.toString())) > 0
        if (deleted) FirebaseDataSync.deleteExpense(appContext, accountUserId, id)
        return deleted
    }

    fun sumExpenses(startInclusive: Long, endExclusive: Long): Long {
        readableDatabase.rawQuery(
            "SELECT COALESCE(SUM(amount_paise), 0) FROM expenses WHERE occurred_at >= ? AND occurred_at < ? AND occurred_at < ?",
            arrayOf(startInclusive.toString(), endExclusive.toString(), DateRanges.tomorrowStart().toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }
    }

    fun sumUpcomingExpenses(startInclusive: Long, endExclusive: Long): Long {
        readableDatabase.rawQuery(
            "SELECT COALESCE(SUM(amount_paise), 0) FROM expenses WHERE occurred_at >= ? AND occurred_at < ? AND occurred_at >= ?",
            arrayOf(startInclusive.toString(), endExclusive.toString(), DateRanges.tomorrowStart().toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }
    }

    fun sumByCategory(startInclusive: Long, endExclusive: Long): Map<String, Long> {
        val result = mutableMapOf<String, Long>()
        readableDatabase.rawQuery(
            "SELECT category_id, COALESCE(SUM(amount_paise), 0) FROM expenses WHERE occurred_at >= ? AND occurred_at < ? AND occurred_at < ? GROUP BY category_id",
            arrayOf(startInclusive.toString(), endExclusive.toString(), DateRanges.tomorrowStart().toString())
        ).use { cursor ->
            while (cursor.moveToNext()) result[cursor.getString(0)] = cursor.getLong(1)
        }
        return result
    }

    fun getExpenseHistory(): List<Expense> {
        val result = mutableListOf<Expense>()
        readableDatabase.rawQuery(
            """SELECT e.id, e.amount_paise, e.category_id, e.merchant, e.occurred_at,
                e.recurring_template_id, COALESCE(r.active, 0)
                FROM expenses e LEFT JOIN recurring_expenses r ON r.id = e.recurring_template_id
                ORDER BY e.occurred_at DESC, e.id DESC""",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += Expense(
                    id = cursor.getLong(0),
                    amountPaise = cursor.getLong(1),
                    categoryId = cursor.getString(2),
                    merchant = cursor.getString(3),
                    occurredAt = cursor.getLong(4),
                    recurringTemplateId = if (cursor.isNull(5)) null else cursor.getLong(5),
                    repeatsMonthly = cursor.getInt(6) == 1
                )
            }
        }
        return result
    }

    fun exportSnapshot(): FinancialSnapshot {
        val expenses = mutableListOf<Expense>()
        readableDatabase.rawQuery(
            """SELECT e.id, e.amount_paise, e.category_id, e.merchant, e.occurred_at,
                e.recurring_template_id, COALESCE(r.active, 0)
                FROM expenses e LEFT JOIN recurring_expenses r ON r.id = e.recurring_template_id
                ORDER BY e.id""",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                expenses += Expense(
                    id = cursor.getLong(0),
                    amountPaise = cursor.getLong(1),
                    categoryId = cursor.getString(2),
                    merchant = cursor.getString(3),
                    occurredAt = cursor.getLong(4),
                    recurringTemplateId = if (cursor.isNull(5)) null else cursor.getLong(5),
                    repeatsMonthly = cursor.getInt(6) == 1
                )
            }
        }
        val templates = mutableListOf<RecurringExpenseTemplate>()
        readableDatabase.rawQuery(
            "SELECT id, amount_paise, category_id, merchant, day_of_month, next_occurrence_at, active FROM recurring_expenses",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                templates += RecurringExpenseTemplate(
                    id = cursor.getLong(0),
                    amountPaise = cursor.getLong(1),
                    categoryId = cursor.getString(2),
                    merchant = cursor.getString(3),
                    dayOfMonth = cursor.getInt(4),
                    nextOccurrenceAt = cursor.getLong(5),
                    active = cursor.getInt(6) == 1
                )
            }
        }
        return FinancialSnapshot(
            budgetSettings = getBudgetSettings(),
            categoryBudgets = getCategoryBudgets(),
            customCategories = getExpenseCategories(includeHidden = true).filter { it.isCustom },
            hiddenCategoryIds = getHiddenCategoryIds(),
            recurringCategoryIds = getRecurringCategoryIds(),
            expenses = expenses,
            recurringExpenseTemplates = templates
        )
    }

    /** Replaces one account's local cache with the snapshot read from that account's cloud path. */
    fun replaceWithSnapshot(snapshot: FinancialSnapshot) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("expenses", null, null)
            db.delete("recurring_expenses", null, null)
            db.delete("custom_categories", null, null)
            db.delete("hidden_categories", null, null)
            db.delete("recurring_categories", null, null)
            db.delete("category_budgets", null, null)

            val budgetValues = ContentValues().apply {
                put("monthly_limit_paise", snapshot.budgetSettings.monthlyLimitPaise)
                put("daily_limit_paise", 0L)
                put("weekend_extra_percent", snapshot.budgetSettings.weekendExtraPercent)
                put("travel_daily_paise", snapshot.budgetSettings.travelDailyPaise)
                put("travel_every_day", if (snapshot.budgetSettings.travelEveryDay) 1 else 0)
            }
            db.update("budget_settings", budgetValues, "id = 1", null)

            snapshot.categoryBudgets.forEach { (categoryId, amount) ->
                db.insertOrThrow("category_budgets", null, ContentValues().apply {
                    put("category_id", categoryId)
                    put("monthly_limit_paise", amount.coerceAtLeast(0L))
                })
            }
            seedMissingCategoryBudgets(db)

            snapshot.customCategories.forEach { category ->
                db.insertOrThrow("custom_categories", null, ContentValues().apply {
                    put("category_id", category.id)
                    put("title", category.title)
                    put("emoji", category.emoji)
                    if (category.parentCategoryId == null) putNull("parent_category_id")
                    else put("parent_category_id", category.parentCategoryId)
                })
            }
            snapshot.hiddenCategoryIds.forEach { id ->
                db.insertOrThrow("hidden_categories", null, ContentValues().apply { put("category_id", id) })
            }
            snapshot.recurringCategoryIds.forEach { id ->
                db.insertOrThrow("recurring_categories", null, ContentValues().apply { put("category_id", id) })
            }
            snapshot.recurringExpenseTemplates.forEach { template ->
                db.insertOrThrow("recurring_expenses", null, ContentValues().apply {
                    put("id", template.id)
                    put("amount_paise", template.amountPaise)
                    put("category_id", template.categoryId)
                    put("merchant", template.merchant)
                    put("day_of_month", template.dayOfMonth)
                    put("next_occurrence_at", template.nextOccurrenceAt)
                    put("active", if (template.active) 1 else 0)
                })
            }
            snapshot.expenses.forEach { expense ->
                db.insertOrThrow("expenses", null, ContentValues().apply {
                    put("id", expense.id)
                    put("amount_paise", expense.amountPaise)
                    put("category_id", expense.categoryId)
                    put("merchant", expense.merchant)
                    put("occurred_at", expense.occurredAt)
                    if (expense.recurringTemplateId == null) putNull("recurring_template_id")
                    else put("recurring_template_id", expense.recurringTemplateId)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        private const val LEGACY_DATABASE_NAME = "extrack_local.db"
        private const val DATABASE_VERSION = 10

        private fun databaseNameFor(userId: String?): String {
            val safeUserId = userId?.filter { it.isLetterOrDigit() || it == '-' }
                ?.takeIf { it.isNotEmpty() }
                ?: UserSession.LEGACY_USER_ID
            return if (safeUserId == UserSession.LEGACY_USER_ID) {
                LEGACY_DATABASE_NAME
            } else {
                "extrack_$safeUserId.db"
            }
        }
    }
}
