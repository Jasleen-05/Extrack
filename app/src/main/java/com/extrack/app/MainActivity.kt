package com.extrack.app

import android.content.Intent
import android.app.AlertDialog
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.CheckBox
import android.app.Activity
import com.extrack.app.data.ExtrackDatabase
import com.extrack.app.data.FirebaseDataSync
import com.extrack.app.model.Expense
import com.extrack.app.model.ExpenseCategories
import com.extrack.app.model.ExpenseCategory
import com.extrack.app.util.DateRanges
import com.extrack.app.util.DailyBudgetCalculator
import com.extrack.app.util.Money
import com.extrack.app.util.SystemBarInsets
import java.util.Calendar
import com.google.firebase.auth.FirebaseAuth

class MainActivity : Activity() {
    private lateinit var database: ExtrackDatabase
    private lateinit var firebaseUid: String
    private lateinit var tvGreeting: TextView
    private lateinit var tvDate: TextView
    private lateinit var tvTodayRemaining: TextView
    private lateinit var tvTodayLimit: TextView
    private lateinit var tvTodaySpent: TextView
    private lateinit var tvMonthlySpent: TextView
    private lateinit var tvMonthlyRemaining: TextView
    private lateinit var progressToday: ProgressBar
    private lateinit var budgetHint: View
    private lateinit var budgetHintText: TextView
    private lateinit var categoryContainer: LinearLayout
    private lateinit var recentScrollView: ScrollView
    private lateinit var recentContainer: LinearLayout
    private lateinit var tvRecentCount: TextView
    private lateinit var tvEmptyTransactions: TextView
    private lateinit var spendingPieChart: SpendPieChartView
    private var expenseCategories: List<ExpenseCategory> = emptyList()
    private var allExpenseCategories: List<ExpenseCategory> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val activeUserId = UserSession.activeUserId(this)
        val authUser = if (FirebaseDataSync.isConfigured(this)) FirebaseAuth.getInstance().currentUser else null
        if (authUser == null || activeUserId != authUser.uid) {
            UserSession.signOut(this)
            startActivity(
                Intent(this, AuthActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
            return
        }
        firebaseUid = authUser.uid

        setContentView(R.layout.activity_main)
        SystemBarInsets.apply(window, findViewById(android.R.id.content))

        database = ExtrackDatabase(this, firebaseUid)
        tvGreeting = findViewById(R.id.tvGreeting)
        tvDate = findViewById(R.id.tvDate)
        tvTodayRemaining = findViewById(R.id.tvTodayRemaining)
        tvTodayLimit = findViewById(R.id.tvTodayLimit)
        tvTodaySpent = findViewById(R.id.tvTodaySpent)
        tvMonthlySpent = findViewById(R.id.tvMonthlySpent)
        tvMonthlyRemaining = findViewById(R.id.tvMonthlyRemaining)
        progressToday = findViewById(R.id.progressToday)
        budgetHint = findViewById(R.id.budgetHint)
        budgetHintText = findViewById(R.id.tvBudgetHint)
        categoryContainer = findViewById(R.id.categoryContainer)
        recentScrollView = findViewById(R.id.recentScrollView)
        recentContainer = findViewById(R.id.recentContainer)
        tvRecentCount = findViewById(R.id.tvRecentCount)
        tvEmptyTransactions = findViewById(R.id.tvEmptyTransactions)
        spendingPieChart = findViewById(R.id.spendingPieChart)

        findViewById<View>(R.id.btnAccount).setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }
        findViewById<View>(R.id.btnBudgets).setOnClickListener { openBudgets() }
        findViewById<View>(R.id.btnAddCategory).setOnClickListener {
            showAddCategoryDialog(null) { showManageMainCategoriesDialog() }
        }
        findViewById<View>(R.id.btnManageCategories).setOnClickListener { showManageMainCategoriesDialog() }
        budgetHint.setOnClickListener { openBudgets() }
        refreshDashboard()
    }

    override fun onResume() {
        super.onResume()
        if (::database.isInitialized) refreshDashboard()
    }

    private fun openBudgets() {
        startActivity(Intent(this, BudgetActivity::class.java))
    }

    private fun refreshDashboard() {
        RecurringExpenseScheduler.scheduleAll(this, firebaseUid)
        val settings = database.getBudgetSettings()
        val monthStart = DateRanges.monthStart()
        val nextMonth = DateRanges.nextMonthStart()
        val todayStart = DateRanges.todayStart()
        val tomorrowStart = DateRanges.tomorrowStart()
        val monthSpent = database.sumExpenses(monthStart, nextMonth)
        val scheduledThisMonth = database.sumUpcomingExpenses(monthStart, nextMonth)
        val committedThisMonth = monthSpent + scheduledThisMonth
        val effectiveMonthlyLimit = (settings.monthlyLimitPaise - scheduledThisMonth).coerceAtLeast(0L)
        val todaySpent = database.sumExpenses(todayStart, tomorrowStart)
        val monthSpentBeforeToday = (monthSpent - todaySpent).coerceAtLeast(0L)
        val monthByCategory = database.sumByCategory(monthStart, nextMonth)
        val todayByCategory = database.sumByCategory(todayStart, tomorrowStart)
        val categoryBudgets = database.getCategoryBudgets()
        expenseCategories = database.getExpenseCategories()
        allExpenseCategories = database.getExpenseCategories(includeHidden = true)
        val recurringPlanIds = ExpenseCategories.recurringMonthlyPlanIds(expenseCategories)
            .intersect(database.getRecurringCategoryIds())
        val recurringMonthlyPlan = recurringPlanIds
            .associateWith { categoryBudgets[it] ?: 0L }
        val fixedSpentThisMonth = recurringPlanIds
            .associateWith { monthByCategory[it] ?: 0L }
        val fixedSpentToday = recurringPlanIds
            .associateWith { todayByCategory[it] ?: 0L }
        val travelIds = listOf(ExpenseCategories.TRAVEL_ID) +
            ExpenseCategories.descendants(ExpenseCategories.TRAVEL_ID, allExpenseCategories).map { it.id }
        val travelSpentToday = travelIds.sumOf { todayByCategory[it] ?: 0L }

        val plannedToday = DailyBudgetCalculator.todayAllowancePaise(
            monthlyLimitPaise = effectiveMonthlyLimit,
            spentBeforeTodayPaise = monthSpentBeforeToday,
            weekendExtraPercent = settings.weekendExtraPercent,
            fixedMonthlyPlansPaise = recurringMonthlyPlan,
            fixedSpentThisMonthPaise = fixedSpentThisMonth,
            fixedSpentTodayPaise = fixedSpentToday,
            travelDailyPlanPaise = settings.travelDailyPaise,
            travelEveryDay = settings.travelEveryDay,
            travelSpentTodayPaise = travelSpentToday
        )
        val remainingFlexiblePool = DailyBudgetCalculator.remainingFlexiblePoolPaise(
            monthlyLimitPaise = effectiveMonthlyLimit,
            spentBeforeTodayPaise = monthSpentBeforeToday,
            fixedMonthlyPlansPaise = recurringMonthlyPlan,
            fixedSpentThisMonthPaise = fixedSpentThisMonth,
            fixedSpentTodayPaise = fixedSpentToday,
            travelDailyPlanPaise = settings.travelDailyPaise,
            travelEveryDay = settings.travelEveryDay,
            travelSpentTodayPaise = travelSpentToday
        )
        val travelCoveredToday = DailyBudgetCalculator.travelPlanCoveredTodayPaise(
            settings.travelDailyPaise,
            settings.travelEveryDay,
            travelSpentToday
        )
        val plannedFixedSpentToday = fixedSpentToday.values.sum() + travelCoveredToday
        val flexibleSpentToday = (todaySpent - plannedFixedSpentToday).coerceAtLeast(0L)
        val todayLeft = (plannedToday - flexibleSpentToday).coerceAtLeast(0L)
        val monthlyLeft = (settings.monthlyLimitPaise - committedThisMonth).coerceAtLeast(0L)

        val currentUser = FirebaseAuth.getInstance().currentUser
        val greetingName = currentUser?.displayName?.substringBefore(' ')
            ?: currentUser?.email?.substringBefore('@')
            ?: "there"
        tvGreeting.text = "${greetingForHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))}, $greetingName"
        val daysLeft = DateRanges.daysRemainingIncludingToday()
        tvDate.text = "${DateRanges.monthLabel()} · $daysLeft ${if (daysLeft == 1) "day" else "days"} left"
        tvTodayRemaining.text = Money.format(todayLeft)
        tvTodayLimit.text = if (settings.monthlyLimitPaise > 0L && plannedToday > 0L) {
            if (flexibleSpentToday > plannedToday) {
                "Plan ${Money.format(plannedToday)} · ${Money.format(flexibleSpentToday - plannedToday)} over plan"
            } else {
                val weekendLabel = if (DailyBudgetCalculator.isWeekend() && settings.weekendExtraPercent > 0) {
                    " · weekend +${settings.weekendExtraPercent}%"
                } else ""
                "of ${Money.format(plannedToday)} flexible plan today$weekendLabel"
            }
        } else when {
            settings.monthlyLimitPaise <= 0L -> "Set a monthly limit to get started"
            committedThisMonth > settings.monthlyLimitPaise -> "${Money.format(committedThisMonth - settings.monthlyLimitPaise)} over your monthly limit including scheduled payments"
            committedThisMonth == settings.monthlyLimitPaise -> "Your monthly limit is fully used or scheduled"
            else -> "Your fixed plans leave no flexible amount today"
        }
        tvTodaySpent.text = "${Money.format(flexibleSpentToday)} flexible spent · ${Money.format(plannedFixedSpentToday)} in fixed plans"
        tvMonthlySpent.text = Money.format(monthSpent)
        tvMonthlyRemaining.text = if (settings.monthlyLimitPaise > 0L) Money.format(monthlyLeft) else "No limit"
        val upcomingPayments = findViewById<TextView>(R.id.tvUpcomingPayments)
        upcomingPayments.text = "${Money.format(scheduledThisMonth)} planned later this month · included in Monthly left"
        upcomingPayments.visibility = if (scheduledThisMonth > 0L) View.VISIBLE else View.GONE
        progressToday.max = 100
        progressToday.progress = if (plannedToday > 0L) {
            ((flexibleSpentToday * 100L) / plannedToday).toInt().coerceIn(0, 100)
        } else 0
        val budgetHintMessage = when {
            settings.monthlyLimitPaise <= 0L -> "Set your limits to get a personal daily spend plan."
            committedThisMonth > settings.monthlyLimitPaise -> "Spent and scheduled payments total ${Money.format(committedThisMonth)} against your ${Money.format(settings.monthlyLimitPaise)} monthly limit (${Money.format(committedThisMonth - settings.monthlyLimitPaise)} over). Daily spending stays at ₹0 until you adjust the plan or raise the limit."
            committedThisMonth == settings.monthlyLimitPaise -> "Spent and scheduled payments use this month's limit. Daily spending stays at ₹0 until you adjust the plan or raise the limit."
            plannedToday > 0L && flexibleSpentToday > plannedToday -> "Today's flexible plan was ${Money.format(plannedToday)}. You spent ${Money.format(flexibleSpentToday)}, which is ${Money.format(flexibleSpentToday - plannedToday)} over, so nothing remains to spend today. Your daily plan recalculates tomorrow; ${Money.format(monthlyLeft)} remains this month after scheduled payments."
            remainingFlexiblePool < 0L -> "Fixed plans exceed this month's remaining limit by ${Money.format(-remainingFlexiblePool)}. Reduce travel or monthly plans to free daily spending."
            remainingFlexiblePool == 0L -> "Fixed plans use the full remaining monthly limit. Adjust a plan to free daily spending."
            else -> ""
        }
        budgetHintText.text = budgetHintMessage
        budgetHint.visibility = if (budgetHintMessage.isNotEmpty()) View.VISIBLE else View.GONE

        renderSpendingPieChart(monthByCategory)
        renderCategoryBudgets(monthStart, nextMonth, categoryBudgets)
        renderRecentExpenses(database.getExpenseHistory())
    }

    private fun renderSpendingPieChart(spends: Map<String, Long>) {
        val slices = ExpenseCategories.rootCategories(expenseCategories).mapNotNull { category ->
            val spendIds = listOf(category.id) +
                ExpenseCategories.descendants(category.id, allExpenseCategories).map { it.id }
            val amount = spendIds.sumOf { spends[it] ?: 0L }
            if (amount > 0L) SpendingSlice(category.title, getColor(category.colorRes), amount) else null
        }
        spendingPieChart.setSlices(slices)
    }

    private fun renderCategoryBudgets(monthStart: Long, nextMonth: Long, budgets: Map<String, Long>) {
        categoryContainer.removeAllViews()
        val spends = database.sumByCategory(monthStart, nextMonth)
        ExpenseCategories.rootCategories(expenseCategories).forEach { category ->
            val spendIds = listOf(category.id) + ExpenseCategories.descendants(category.id, allExpenseCategories).map { it.id }
            val budgetIds = listOf(category.id) + ExpenseCategories.descendants(category.id, expenseCategories).map { it.id }
            val spent = spendIds.sumOf { spends[it] ?: 0L }
            val limit = budgetIds.sumOf { budgets[it] ?: 0L }
            val row = createCategoryRow(category.id, category.title, category.emoji, category.colorRes, spent, limit)
            row.isClickable = true
            row.isFocusable = true
            row.contentDescription = "Open ${category.title} subcategories and actions"
            row.setOnClickListener { showCategoryGroupDialog(category.id) }
            categoryContainer.addView(row)
        }
    }

    private fun showCategoryGroupDialog(parentId: String) {
        expenseCategories = database.getExpenseCategories()
        val parent = expenseCategories.firstOrNull { it.id == parentId } ?: return
        val categories = ExpenseCategories.children(parentId, expenseCategories)
        val spends = database.sumByCategory(DateRanges.monthStart(), DateRanges.nextMonthStart())
        val budgets = database.getCategoryBudgets()
        val canUseParent = parentId !in ExpenseCategories.fixedPlanGroupIds
        val labels = mutableListOf<String>()
        if (canUseParent) labels += "Use ${parent.title}"
        labels += categories.map { category ->
            val name = "${category.emoji}  ${category.title}"
            val spendIds = listOf(category.id) + ExpenseCategories.descendants(category.id, allExpenseCategories).map { it.id }
            val budgetIds = listOf(category.id) + ExpenseCategories.descendants(category.id, expenseCategories).map { it.id }
            val spent = spendIds.sumOf { spends[it] ?: 0L }
            val limit = budgetIds.sumOf { budgets[it] ?: 0L }
            if (limit > 0L) "$name  ·  ${Money.format(spent)} / ${Money.format(limit)}"
            else "$name  ·  ${Money.format(spent)} spent"
        }
        val categoryOffset = if (canUseParent) 1 else 0
        val addCategoryIndex = labels.size
        labels += "＋  Add subcategory"
        val manageCategoriesIndex = labels.size
        labels += "⚙  Manage ${parent.title} subcategories"

        AlertDialog.Builder(this)
            .setTitle(parent.title)
            .setItems(labels.toTypedArray()) { _, index ->
                if (canUseParent && index == 0) {
                    showQuickExpenseDialog(parent.id)
                } else if (index == addCategoryIndex) {
                    showAddCategoryDialog(parentId)
                } else if (index == manageCategoriesIndex) {
                    showManageSubcategoriesDialog(parentId)
                } else {
                    val category = categories.getOrNull(index - categoryOffset) ?: return@setItems
                    if (ExpenseCategories.children(category.id, expenseCategories).isNotEmpty()) {
                        showCategoryGroupDialog(category.id)
                        return@setItems
                    }
                    showQuickExpenseDialog(category.id)
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showQuickExpenseDialog(categoryId: String) {
        val categories = database.getExpenseCategories(includeHidden = true)
        val category = categories.firstOrNull { it.id == categoryId } ?: return
        val categoryPlan = if (categoryId in database.getRecurringCategoryIds()) {
            database.getCategoryBudgets()[categoryId] ?: 0L
        } else 0L
        val travelDailyPlan = if (categoryId == ExpenseCategories.TRAVEL_ID) {
            database.getBudgetSettings().travelDailyPaise
        } else 0L
        val plannedAmountPaise = categoryPlan.takeIf { it > 0L }
            ?: travelDailyPlan.takeIf { it > 0L }
            ?: 0L

        val amountInput = EditText(this).apply {
            hint = "₹0"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            textSize = 23f
            maxLines = 1
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = getDrawable(R.drawable.bg_input)
            if (plannedAmountPaise > 0L) setText(Money.inputValue(plannedAmountPaise))
        }
        val noteInput = EditText(this).apply {
            hint = "Merchant or note (optional)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 1
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = getDrawable(R.drawable.bg_input)
        }
        val repeatMonthly = CheckBox(this).apply {
            text = "Repeat this expense every month"
            buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.green_dark))
            setTextColor(getColor(R.color.ink))
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(4), dp(22), dp(2))
        }
        form.addView(TextView(this).apply {
            text = if (plannedAmountPaise > 0L) {
                "Saved amount ${Money.format(plannedAmountPaise)} is filled in."
            } else {
                "Enter the amount for ${category.title}."
            }
            textSize = 12f
            setTextColor(getColor(R.color.ink_muted))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        })
        form.addView(amountInput, LinearLayout.LayoutParams(-1, dp(58)))
        form.addView(noteInput, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) })
        form.addView(repeatMonthly, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(4) })

        val dialog = AlertDialog.Builder(this)
            .setTitle("${category.emoji}  Add to ${category.title}")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Add expense", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val enteredAmount = Money.parsePaise(amountInput.text.toString())
                val amountPaise = enteredAmount?.takeIf { it > 0L }
                    ?: plannedAmountPaise.takeIf { it > 0L }
                if (amountPaise == null) {
                    amountInput.error = "Enter an amount greater than ₹0"
                    amountInput.requestFocus()
                    return@setOnClickListener
                }
                database.addExpense(
                    amountPaise = amountPaise,
                    categoryId = categoryId,
                    merchant = noteInput.text.toString(),
                    occurredAt = System.currentTimeMillis(),
                    repeatMonthly = repeatMonthly.isChecked
                )
                RecurringExpenseScheduler.scheduleAll(this)
                dialog.dismiss()
                Toast.makeText(this, "Expense added to ${category.title}", Toast.LENGTH_SHORT).show()
                refreshDashboard()
            }
        }
        dialog.show()
    }

    private fun showManageMainCategoriesDialog() {
        val mainCategories = database.getExpenseCategories(includeHidden = true)
            .filter { it.parentCategoryId == null }
        val hiddenIds = database.getHiddenCategoryIds()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        mainCategories.forEach { category ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(6), dp(4), dp(6))
            }
            row.addView(TextView(this).apply {
                text = "${category.emoji}  ${category.title}"
                textSize = 13f
                setTextColor(getColor(R.color.ink))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            if (category.id in ExpenseCategories.groupIds) {
                row.addView(TextView(this).apply {
                    text = "Group"
                    textSize = 11f
                    setTextColor(getColor(R.color.ink_muted))
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                })
            } else {
                row.addView(TextView(this).apply {
                    text = if (category.id in hiddenIds) "Restore" else "Remove"
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(getColor(R.color.green_dark))
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = getDrawable(R.drawable.bg_button_soft)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        if (category.id in hiddenIds) {
                            database.restoreCategory(category.id)
                            Toast.makeText(this@MainActivity, "${category.title} restored", Toast.LENGTH_SHORT).show()
                            refreshDashboard()
                            reopenCategoryManager { showManageMainCategoriesDialog() }
                        } else {
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("Remove ${category.title}?")
                                .setMessage("Existing expenses will stay in your history. This main category and its subcategories can be restored later.")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Remove") { _, _ ->
                                    database.hideCategory(category.id)
                                    Toast.makeText(this@MainActivity, "${category.title} removed", Toast.LENGTH_SHORT).show()
                                    refreshDashboard()
                                    reopenCategoryManager { showManageMainCategoriesDialog() }
                                }
                                .show()
                        }
                    }
                })
            }
            content.addView(row)
        }
        content.addView(TextView(this).apply {
            text = "＋  Add a main category"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.green_dark))
            background = getDrawable(R.drawable.bg_button_soft)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(6) }
            setOnClickListener {
                showAddCategoryDialog(null) { reopenCategoryManager { showManageMainCategoriesDialog() } }
            }
        })
        showCategoryManagementDialog(
            title = "Manage main categories",
            message = "This list contains main categories only. Manage subcategories from inside each category.",
            content = content
        )
    }

    private fun showManageSubcategoriesDialog(parentId: String) {
        val allCategories = database.getExpenseCategories(includeHidden = true)
        val parent = allCategories.firstOrNull { it.id == parentId } ?: return
        val subcategories = allCategories.filter { it.parentCategoryId == parentId }
        val hiddenIds = database.getHiddenCategoryIds()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        if (subcategories.isEmpty()) {
            content.addView(TextView(this).apply {
                text = "No subcategories yet. Add one below."
                textSize = 13f
                setTextColor(getColor(R.color.ink_muted))
                setPadding(dp(8), dp(10), dp(8), dp(14))
            })
        }
        subcategories.forEach { category ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(6), dp(4), dp(6))
            }
            row.addView(TextView(this).apply {
                text = "${category.emoji}  ${category.title}"
                textSize = 13f
                setTextColor(getColor(R.color.ink))
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            row.addView(TextView(this).apply {
                text = if (category.id in hiddenIds) "Restore" else "Remove"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(getColor(R.color.green_dark))
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = getDrawable(R.drawable.bg_button_soft)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (category.id in hiddenIds) {
                        database.restoreCategory(category.id)
                        Toast.makeText(this@MainActivity, "${category.title} restored", Toast.LENGTH_SHORT).show()
                        refreshDashboard()
                        reopenCategoryManager { showManageSubcategoriesDialog(parentId) }
                    } else {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Remove ${category.title}?")
                            .setMessage("Existing expenses will stay in your history. You can restore this subcategory later.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Remove") { _, _ ->
                                database.hideCategory(category.id)
                                Toast.makeText(this@MainActivity, "${category.title} removed", Toast.LENGTH_SHORT).show()
                                refreshDashboard()
                                reopenCategoryManager { showManageSubcategoriesDialog(parentId) }
                            }
                            .show()
                    }
                }
            })
            content.addView(row)
        }
        content.addView(TextView(this).apply {
            text = "＋  Add a subcategory under ${parent.title}"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.green_dark))
            background = getDrawable(R.drawable.bg_button_soft)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(6) }
            setOnClickListener {
                showAddCategoryDialog(parentId) { reopenCategoryManager { showManageSubcategoriesDialog(parentId) } }
            }
        })
        showCategoryManagementDialog(
            title = "${parent.title} subcategories",
            message = "Only subcategories inside ${parent.title} appear here.",
            content = content
        )
    }

    private fun showCategoryManagementDialog(title: String, message: String, content: View) {
        val scroll = ScrollView(this).apply {
            addView(content)
            layoutParams = LinearLayout.LayoutParams(-1, dp(460))
        }
        categoryManagerDialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setView(scroll)
            .setPositiveButton("Done", null)
            .create()
        categoryManagerDialog?.show()
    }

    private var categoryManagerDialog: AlertDialog? = null

    private fun reopenCategoryManager(open: () -> Unit) {
        categoryManagerDialog?.dismiss()
        categoryManagerDialog = null
        open()
    }

    private fun showAddCategoryDialog(parentCategoryId: String?, onAdded: (() -> Unit)? = null) {
        val input = EditText(this).apply {
            hint = if (parentCategoryId == null) "e.g. Pets" else "Enter a subcategory name"
            maxLines = 1
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val parentTitle = parentCategoryId?.let { id ->
            database.getExpenseCategories(includeHidden = true).firstOrNull { it.id == id }?.title
        }
        val title = if (parentCategoryId == null) "Add a main category"
            else "Add a subcategory under $parentTitle"
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(if (parentCategoryId == null) {
                "Your category will be saved and available in Extrack."
            } else {
                "This subcategory will appear inside $parentTitle."
            })
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Add", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                when {
                    name.isEmpty() -> input.error = "Enter a category name"
                    database.hasCategoryName(name, parentCategoryId) -> input.error = "This category already exists here"
                    else -> {
                        val category = try {
                            database.addCustomCategory(name, parentCategoryId)
                        } catch (_: IllegalArgumentException) {
                            input.error = "This category already exists here"
                            return@setOnClickListener
                        }
                        Toast.makeText(this, "${category.title} added", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        refreshDashboard()
                        onAdded?.invoke()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun createCategoryRow(
        id: String,
        title: String,
        emoji: String,
        colorRes: Int,
        spent: Long,
        limit: Long
    ): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = getDrawable(R.drawable.bg_card)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) }
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val icon = TextView(this).apply {
            text = emoji
            textSize = 17f
            gravity = Gravity.CENTER
            background = roundedBackground(getColor(colorRes), dp(12))
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        }
        val name = TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(getColor(R.color.ink))
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) }
        }
        val amount = TextView(this).apply {
            text = if (limit > 0L) "${Money.format(spent)} / ${Money.format(limit)}" else "${Money.format(spent)} spent"
            textSize = 12f
            setTextColor(getColor(R.color.ink_muted))
        }
        header.addView(icon)
        header.addView(name)
        header.addView(amount)
        header.addView(TextView(this).apply {
            text = "＋"
            textSize = 19f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.green_dark))
            background = getDrawable(R.drawable.bg_button_soft)
            contentDescription = "Add expense to $title"
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginStart = dp(8) }
            setOnClickListener {
                if (id in ExpenseCategories.fixedPlanGroupIds) showCategoryGroupDialog(id)
                else showQuickExpenseDialog(id)
            }
        })
        card.addView(header)

        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = when {
                limit > 0L -> ((spent * 100L) / limit).toInt().coerceIn(0, 100)
                spent > 0L -> 100
                else -> 0
            }
            progressDrawable = getDrawable(R.drawable.progress_dark)
            contentDescription = when {
                limit > 0L -> "${Money.format(spent)} spent of ${Money.format(limit)} category budget"
                spent > 0L -> "Spending recorded; no category budget set"
                else -> "No spending recorded"
            }
            layoutParams = LinearLayout.LayoutParams(-1, dp(5)).apply { topMargin = dp(11) }
        }
        card.addView(bar)
        return card
    }

    private fun renderRecentExpenses(expenses: List<Expense>) {
        recentContainer.removeAllViews()
        tvRecentCount.text = "${expenses.size} total"
        tvEmptyTransactions.visibility = if (expenses.isEmpty()) View.VISIBLE else View.GONE
        recentScrollView.visibility = if (expenses.isEmpty()) View.GONE else View.VISIBLE
        if (expenses.isEmpty()) return

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = getDrawable(R.drawable.bg_card)
            setPadding(dp(14), dp(4), dp(14), dp(4))
        }
        expenses.forEachIndexed { index, expense ->
            card.addView(createExpenseRow(expense))
            if (index != expenses.lastIndex) {
                val divider = View(this).apply {
                    setBackgroundColor(getColor(R.color.line))
                    layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(2); bottomMargin = dp(2) }
                }
                card.addView(divider)
            }
        }
        recentContainer.addView(card)

        // Keep the history panel compact: it grows to fit up to six rows, then
        // scrolls internally so older expenses do not lengthen the dashboard.
        val visibleRows = expenses.size.coerceAtMost(6)
        val dividerSpace = (visibleRows - 1).coerceAtLeast(0) * 5
        recentScrollView.layoutParams = recentScrollView.layoutParams.apply {
            height = dp(8 + visibleRows * 62 + dividerSpace)
        }
    }

    private fun createExpenseRow(expense: Expense): View {
        val category = allExpenseCategories.firstOrNull { it.id == expense.categoryId }
            ?: ExpenseCategories.find(expense.categoryId)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(11), 0, dp(11))
            isClickable = true
            isFocusable = true
            contentDescription = "Edit ${expense.merchant.ifBlank { category.title }} expense"
            setOnClickListener {
                startActivity(
                    Intent(this@MainActivity, AddExpenseActivity::class.java)
                        .putExtra(AddExpenseActivity.EXTRA_EXPENSE_ID, expense.id)
                )
            }
        }
        val icon = TextView(this).apply {
            text = category.emoji
            textSize = 17f
            gravity = Gravity.CENTER
            background = roundedBackground(getColor(category.colorRes), dp(12))
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
        }
        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(11) }
        }
        val title = TextView(this).apply {
            text = expense.merchant.ifBlank { category.title }
            textSize = 14f
            setTextColor(getColor(R.color.ink))
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        }
        val subtitle = TextView(this).apply {
            val parentTitle = category.parentCategoryId?.let { parentId ->
                expenseCategories.firstOrNull { it.id == parentId }?.title
            }
            val categoryLabel = if (parentTitle != null) "$parentTitle · ${category.title}" else category.title
            val monthlyLabel = if (expense.repeatsMonthly) " · Repeats monthly" else ""
            val future = expense.occurredAt >= DateRanges.tomorrowStart()
            val dateLabel = DateRanges.transactionLabel(expense.occurredAt)
            text = "${if (future) "Planned · " else ""}$categoryLabel · $dateLabel$monthlyLabel"
            textSize = 11f
            setTextColor(getColor(R.color.ink_muted))
            maxLines = 1
        }
        textColumn.addView(title)
        textColumn.addView(subtitle)
        val value = TextView(this).apply {
            text = "−${Money.format(expense.amountPaise)}"
            textSize = 14f
            setTextColor(getColor(R.color.ink))
            typeface = Typeface.DEFAULT_BOLD
        }
        row.addView(icon)
        row.addView(textColumn)
        row.addView(value)
        return row
    }

    private fun greetingForHour(hour: Int): String = when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Welcome back"
    }

    private fun roundedBackground(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
