package com.extrack.app.model

data class Expense(
    val id: Long,
    val amountPaise: Long,
    val categoryId: String,
    val merchant: String,
    val occurredAt: Long,
    val recurringTemplateId: Long? = null,
    val repeatsMonthly: Boolean = false
)

data class RecurringExpenseSchedule(
    val id: Long,
    val nextOccurrenceAt: Long,
    val active: Boolean
)

data class RecurringExpenseTemplate(
    val id: Long,
    val amountPaise: Long,
    val categoryId: String,
    val merchant: String,
    val dayOfMonth: Int,
    val nextOccurrenceAt: Long,
    val active: Boolean
)

data class BudgetSettings(
    val monthlyLimitPaise: Long,
    val weekendExtraPercent: Int,
    val travelDailyPaise: Long,
    val travelEveryDay: Boolean
)

data class CategoryBudget(
    val categoryId: String,
    val monthlyLimitPaise: Long
)

data class FinancialSnapshot(
    val budgetSettings: BudgetSettings,
    val categoryBudgets: Map<String, Long>,
    val customCategories: List<ExpenseCategory>,
    val hiddenCategoryIds: Set<String>,
    val recurringCategoryIds: Set<String>,
    val expenses: List<Expense>,
    val recurringExpenseTemplates: List<RecurringExpenseTemplate>
)
