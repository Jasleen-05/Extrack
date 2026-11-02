package com.extrack.app.data

import android.content.Context
import com.extrack.app.R
import com.extrack.app.model.BudgetSettings
import com.extrack.app.model.Expense
import com.extrack.app.model.ExpenseCategory
import com.extrack.app.model.FinancialSnapshot
import com.extrack.app.model.RecurringExpenseTemplate
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import java.util.concurrent.TimeUnit

/** Firestore paths are always nested beneath the authenticated user's UID. */
object FirebaseDataSync {
    private const val USERS = "users"
    private const val SETTINGS = "settings"
    private const val SYNC_STATE = "syncState"

    fun isConfigured(context: Context): Boolean = FirebaseApp.getApps(context.applicationContext).isNotEmpty()

    fun isSignedInAs(userId: String): Boolean =
        runCatching { FirebaseAuth.getInstance().currentUser?.uid == userId }.getOrDefault(false)

    fun saveProfile(uid: String, name: String, email: String, createdAtMillis: Long) =
        userRef(uid).set(
            mapOf(
                "uid" to uid,
                "displayName" to name,
                "email" to email,
                "createdAtMillis" to createdAtMillis,
                "updatedAtMillis" to System.currentTimeMillis()
            ),
            com.google.firebase.firestore.SetOptions.merge()
        )

    fun updateProfileName(uid: String, name: String) {
        userRef(uid).set(
            mapOf("displayName" to name.trim(), "updatedAtMillis" to System.currentTimeMillis()),
            com.google.firebase.firestore.SetOptions.merge()
        )
    }

    /** Must be called off the main thread after Firebase sign-in has completed. */
    fun prepareAccount(context: Context, uid: String, name: String, email: String, createdAtMillis: Long) {
        val appContext = context.applicationContext
        val targetDatabase = ExtrackDatabase(appContext, uid)
        val syncState = userRef(uid).collection(SETTINGS).document(SYNC_STATE)
        val initialized = Tasks.await(syncState.get(), 30, TimeUnit.SECONDS).exists()

        if (initialized) {
            targetDatabase.replaceWithSnapshot(downloadSnapshot(uid))
        } else {
            val accounts = LocalAccountStore(appContext)
            val previousProfile = try {
                accounts.getProfileByEmail(email)
            } finally {
                accounts.close()
            }
            val source = previousProfile?.let { ExtrackDatabase(appContext, it.id) } ?: targetDatabase
            val initialSnapshot = source.exportSnapshot()
            targetDatabase.replaceWithSnapshot(initialSnapshot)
            uploadSnapshot(uid, initialSnapshot)
        }

        Tasks.await(saveProfile(uid, name, email, createdAtMillis), 30, TimeUnit.SECONDS)
        Tasks.await(syncState.set(mapOf("initialized" to true, "updatedAtMillis" to System.currentTimeMillis())), 30, TimeUnit.SECONDS)
        targetDatabase.close()
    }

    fun syncBudgetSettings(context: Context, uid: String, settings: BudgetSettings) = ifSignedIn(context, uid) {
        userRef(uid).collection("budgetSettings").document("main").set(
            mapOf(
                "monthlyLimitPaise" to settings.monthlyLimitPaise,
                "weekendExtraPercent" to settings.weekendExtraPercent,
                "travelDailyPaise" to settings.travelDailyPaise,
                "travelEveryDay" to settings.travelEveryDay
            )
        )
    }

    fun syncCategoryBudgets(context: Context, uid: String, budgets: Map<String, Long>) = ifSignedIn(context, uid) {
        val batch = firestore().batch()
        budgets.forEach { (categoryId, amount) ->
            batch.set(userRef(uid).collection("categoryBudgets").document(categoryId), mapOf("monthlyLimitPaise" to amount))
        }
        batch.commit()
    }

    fun syncCustomCategory(context: Context, uid: String, category: ExpenseCategory) = ifSignedIn(context, uid) {
        userRef(uid).collection("customCategories").document(category.id).set(
            mapOf(
                "title" to category.title,
                "emoji" to category.emoji,
                "parentCategoryId" to category.parentCategoryId
            )
        )
    }

    fun syncHiddenCategories(context: Context, uid: String, ids: Set<String>) = ifSignedIn(context, uid) {
        userRef(uid).collection("settings").document("hiddenCategories").set(mapOf("ids" to ids.toList()))
    }

    fun syncRecurringCategories(context: Context, uid: String, ids: Set<String>) = ifSignedIn(context, uid) {
        userRef(uid).collection("settings").document("recurringCategories").set(mapOf("ids" to ids.toList()))
    }

    fun syncExpense(context: Context, uid: String, expense: Expense) = ifSignedIn(context, uid) {
        userRef(uid).collection("expenses").document(expense.id.toString()).set(expense.toCloudMap())
    }

    fun deleteExpense(context: Context, uid: String, expenseId: Long) = ifSignedIn(context, uid) {
        userRef(uid).collection("expenses").document(expenseId.toString()).delete()
    }

    fun syncRecurringTemplate(context: Context, uid: String, template: RecurringExpenseTemplate) = ifSignedIn(context, uid) {
        userRef(uid).collection("recurringExpenseTemplates").document(template.id.toString()).set(template.toCloudMap())
    }

    /** Uploads an initial local snapshot when the Firebase account has no existing cloud data. */
    private fun uploadSnapshot(uid: String, snapshot: FinancialSnapshot) {
        val user = userRef(uid)
        Tasks.await(
            user.collection("budgetSettings").document("main").set(
                mapOf(
                    "monthlyLimitPaise" to snapshot.budgetSettings.monthlyLimitPaise,
                    "weekendExtraPercent" to snapshot.budgetSettings.weekendExtraPercent,
                    "travelDailyPaise" to snapshot.budgetSettings.travelDailyPaise,
                    "travelEveryDay" to snapshot.budgetSettings.travelEveryDay
                )
            ), 30, TimeUnit.SECONDS
        )
        Tasks.await(user.collection(SETTINGS).document("hiddenCategories").set(mapOf("ids" to snapshot.hiddenCategoryIds.toList())), 30, TimeUnit.SECONDS)
        Tasks.await(user.collection(SETTINGS).document("recurringCategories").set(mapOf("ids" to snapshot.recurringCategoryIds.toList())), 30, TimeUnit.SECONDS)
        replaceCollection(uid, "categoryBudgets", snapshot.categoryBudgets.mapValues { mapOf("monthlyLimitPaise" to it.value) })
        replaceCollection(uid, "customCategories", snapshot.customCategories.associate { category ->
            category.id to mapOf(
                "title" to category.title,
                "emoji" to category.emoji,
                "parentCategoryId" to category.parentCategoryId
            )
        })
        replaceCollection(uid, "expenses", snapshot.expenses.associate { it.id.toString() to it.toCloudMap() })
        replaceCollection(uid, "recurringExpenseTemplates", snapshot.recurringExpenseTemplates.associate {
            it.id.toString() to it.toCloudMap()
        })
    }

    private fun replaceCollection(uid: String, name: String, localDocuments: Map<String, Map<String, Any?>>) {
        val collection = userRef(uid).collection(name)
        val remoteDocuments = Tasks.await(collection.get(), 30, TimeUnit.SECONDS).documents
        data class PendingWrite(val ref: DocumentReference, val data: Map<String, Any?>?)
        val writes = buildList {
            remoteDocuments.filterNot { it.id in localDocuments }.forEach { add(PendingWrite(it.reference, null)) }
            localDocuments.forEach { (id, data) -> add(PendingWrite(collection.document(id), data)) }
        }
        // Keep batches below Firestore's 500-write maximum and wait before declaring migration complete.
        writes.chunked(400).forEach { chunk ->
            val batch = firestore().batch()
            chunk.forEach { write ->
                if (write.data == null) batch.delete(write.ref) else batch.set(write.ref, write.data)
            }
            Tasks.await(batch.commit(), 30, TimeUnit.SECONDS)
        }
        Tasks.await(firestore().waitForPendingWrites(), 30, TimeUnit.SECONDS)
    }

    private fun downloadSnapshot(uid: String): FinancialSnapshot {
        val user = userRef(uid)
        val settings = Tasks.await(user.collection("budgetSettings").document("main").get(), 30, TimeUnit.SECONDS)
        val hidden = Tasks.await(user.collection(SETTINGS).document("hiddenCategories").get(), 30, TimeUnit.SECONDS)
        val recurringCategories = Tasks.await(user.collection(SETTINGS).document("recurringCategories").get(), 30, TimeUnit.SECONDS)
        val categoryBudgets = Tasks.await(user.collection("categoryBudgets").get(), 30, TimeUnit.SECONDS)
            .documents.associate { it.id to (it.getLong("monthlyLimitPaise") ?: 0L) }
        val customCategories = Tasks.await(user.collection("customCategories").get(), 30, TimeUnit.SECONDS)
            .documents.map { document ->
                ExpenseCategory(
                    id = document.id,
                    title = document.getString("title").orEmpty(),
                    emoji = document.getString("emoji") ?: "✨",
                    colorRes = R.color.misc,
                    parentCategoryId = document.getString("parentCategoryId"),
                    isCustom = true
                )
            }
        val expenses = Tasks.await(user.collection("expenses").get(), 30, TimeUnit.SECONDS)
            .documents.mapNotNull { it.toExpenseOrNull() }
        val templates = Tasks.await(user.collection("recurringExpenseTemplates").get(), 30, TimeUnit.SECONDS)
            .documents.mapNotNull { it.toRecurringTemplateOrNull() }

        return FinancialSnapshot(
            budgetSettings = BudgetSettings(
                monthlyLimitPaise = settings.getLong("monthlyLimitPaise") ?: 0L,
                weekendExtraPercent = settings.getLong("weekendExtraPercent")?.toInt() ?: 25,
                travelDailyPaise = settings.getLong("travelDailyPaise") ?: 0L,
                travelEveryDay = settings.getBoolean("travelEveryDay") ?: true
            ),
            categoryBudgets = categoryBudgets,
            customCategories = customCategories,
            hiddenCategoryIds = (hidden.get("ids") as? List<*>)?.filterIsInstance<String>()?.toSet().orEmpty(),
            recurringCategoryIds = (recurringCategories.get("ids") as? List<*>)?.filterIsInstance<String>()?.toSet().orEmpty(),
            expenses = expenses,
            recurringExpenseTemplates = templates
        )
    }

    private fun Expense.toCloudMap(): Map<String, Any?> = mapOf(
        "amountPaise" to amountPaise,
        "categoryId" to categoryId,
        "merchant" to merchant,
        "occurredAt" to occurredAt,
        "recurringTemplateId" to recurringTemplateId,
        "repeatsMonthly" to repeatsMonthly
    )

    private fun com.google.firebase.firestore.DocumentSnapshot.toExpenseOrNull(): Expense? {
        val amount = getLong("amountPaise") ?: return null
        val categoryId = getString("categoryId") ?: return null
        return Expense(
            id = id.toLongOrNull() ?: return null,
            amountPaise = amount,
            categoryId = categoryId,
            merchant = getString("merchant").orEmpty(),
            occurredAt = getLong("occurredAt") ?: 0L,
            recurringTemplateId = getLong("recurringTemplateId"),
            repeatsMonthly = getBoolean("repeatsMonthly") ?: false
        )
    }

    private fun RecurringExpenseTemplate.toCloudMap(): Map<String, Any> = mapOf(
        "amountPaise" to amountPaise,
        "categoryId" to categoryId,
        "merchant" to merchant,
        "dayOfMonth" to dayOfMonth,
        "nextOccurrenceAt" to nextOccurrenceAt,
        "active" to active
    )

    private fun com.google.firebase.firestore.DocumentSnapshot.toRecurringTemplateOrNull(): RecurringExpenseTemplate? {
        val templateId = id.toLongOrNull() ?: return null
        return RecurringExpenseTemplate(
            id = templateId,
            amountPaise = getLong("amountPaise") ?: return null,
            categoryId = getString("categoryId") ?: return null,
            merchant = getString("merchant").orEmpty(),
            dayOfMonth = getLong("dayOfMonth")?.toInt() ?: 1,
            nextOccurrenceAt = getLong("nextOccurrenceAt") ?: 0L,
            active = getBoolean("active") ?: false
        )
    }

    private fun userRef(uid: String): DocumentReference = firestore().collection(USERS).document(uid)
    private fun firestore(): FirebaseFirestore = FirebaseFirestore.getInstance()

    private inline fun ifSignedIn(context: Context, uid: String, action: () -> Unit) {
        if (!isConfigured(context) || !isSignedInAs(uid)) return
        runCatching(action)
    }
}
