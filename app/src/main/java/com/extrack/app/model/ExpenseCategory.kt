package com.extrack.app.model

import com.extrack.app.R

data class ExpenseCategory(
    val id: String,
    val title: String,
    val emoji: String,
    val colorRes: Int,
    val parentCategoryId: String? = null,
    val isCustom: Boolean = false
)

object ExpenseCategories {
    const val BILLS_ID = "bills"
    const val SUBSCRIPTIONS_ID = "subscriptions"
    const val TRAVEL_ID = "travel"
    const val ENTERTAINMENT_ID = "entertainment"
    const val SAVING_ID = "saving"

    val groupIds = setOf(BILLS_ID, SUBSCRIPTIONS_ID, TRAVEL_ID, ENTERTAINMENT_ID, SAVING_ID)
    val fixedPlanGroupIds = setOf(BILLS_ID, SUBSCRIPTIONS_ID)
    val fixedPlanRootIds = fixedPlanGroupIds + "rent"

    val all = listOf(
        ExpenseCategory("food", "Food & dining", "🍜", R.color.food),
        ExpenseCategory("groceries", "Groceries", "🥦", R.color.groceries),
        ExpenseCategory("blinkit", "Blinkit", "🛵", R.color.blinkit),
        ExpenseCategory(TRAVEL_ID, "Travel", "🚌", R.color.travel),
        ExpenseCategory("petrol", "Petrol", "⛽", R.color.travel, TRAVEL_ID),
        ExpenseCategory("rent", "Rent", "🏠", R.color.rent),
        ExpenseCategory(BILLS_ID, "Bills & utilities", "💡", R.color.bills),
        ExpenseCategory("mobile_recharge", "Mobile recharge", "📲", R.color.bills, BILLS_ID),
        ExpenseCategory("electricity", "Electricity", "⚡", R.color.bills, BILLS_ID),
        ExpenseCategory("internet_bill", "Internet", "🌐", R.color.bills, BILLS_ID),
        ExpenseCategory("water_bill", "Water", "💧", R.color.bills, BILLS_ID),
        ExpenseCategory(SUBSCRIPTIONS_ID, "Subscriptions", "📱", R.color.subscriptions),
        ExpenseCategory("spotify", "Spotify", "🎵", R.color.subscriptions, SUBSCRIPTIONS_ID),
        ExpenseCategory("youtube_premium", "YouTube Premium", "▶️", R.color.subscriptions, SUBSCRIPTIONS_ID),
        ExpenseCategory("netflix", "Netflix", "🎬", R.color.subscriptions, SUBSCRIPTIONS_ID),
        ExpenseCategory("amazon_prime", "Amazon Prime", "📦", R.color.subscriptions, SUBSCRIPTIONS_ID),
        ExpenseCategory("jiohotstar", "JioHotstar", "⭐", R.color.subscriptions, SUBSCRIPTIONS_ID),
        ExpenseCategory("health", "Health", "💊", R.color.health),
        ExpenseCategory("misc", "Miscellaneous", "🛍️", R.color.misc),
        ExpenseCategory("buffer", "Buffer", "🧺", R.color.buffer),
        ExpenseCategory(ENTERTAINMENT_ID, "Fun & outings", "🎟️", R.color.entertainment),
        ExpenseCategory("movies", "Movies", "🎬", R.color.entertainment, ENTERTAINMENT_ID),
        ExpenseCategory(SAVING_ID, "Saving", "💰", R.color.saving),
        ExpenseCategory("stocks", "Stocks", "📈", R.color.saving, SAVING_ID)
    )

    fun rootCategories(categories: List<ExpenseCategory>): List<ExpenseCategory> =
        categories.filter { it.parentCategoryId == null }

    fun children(parentId: String, categories: List<ExpenseCategory>): List<ExpenseCategory> =
        categories.filter { it.parentCategoryId == parentId }

    fun descendants(parentId: String, categories: List<ExpenseCategory>): List<ExpenseCategory> {
        val result = mutableListOf<ExpenseCategory>()
        fun collect(id: String) {
            children(id, categories).forEach { child ->
                result += child
                collect(child.id)
            }
        }
        collect(parentId)
        return result
    }

    fun recurringMonthlyPlanIds(categories: List<ExpenseCategory>): Set<String> {
        return (fixedPlanRootIds.flatMap { descendants(it, categories) } + categories.filter {
            it.id in fixedPlanRootIds
        }).mapTo(mutableSetOf()) { it.id }
    }

    fun isRecurringPlanCategory(categoryId: String, categories: List<ExpenseCategory>): Boolean {
        var category = categories.firstOrNull { it.id == categoryId } ?: return false
        if (category.id in fixedPlanRootIds) return true
        while (category.parentCategoryId != null) {
            category = categories.firstOrNull { it.id == category.parentCategoryId } ?: return false
            if (category.id in fixedPlanRootIds) return true
        }
        return false
    }

    fun find(id: String): ExpenseCategory = all.firstOrNull { it.id == id } ?: all.first()
}
