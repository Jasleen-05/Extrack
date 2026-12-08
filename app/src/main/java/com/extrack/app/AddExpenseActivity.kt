package com.extrack.app

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.GridLayout
import android.widget.TextView
import android.widget.Toast
import com.extrack.app.data.ExtrackDatabase
import com.extrack.app.model.Expense
import com.extrack.app.model.ExpenseCategories
import com.extrack.app.model.ExpenseCategory
import com.extrack.app.util.Money
import com.extrack.app.util.SystemBarInsets
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class AddExpenseActivity : Activity() {
    private lateinit var inputAmount: EditText
    private lateinit var inputMerchant: EditText
    private lateinit var datePickerButton: TextView
    private lateinit var checkRepeatMonthly: CheckBox
    private lateinit var database: ExtrackDatabase
    private lateinit var titleExpense: TextView
    private lateinit var subtitleExpense: TextView
    private lateinit var saveButton: TextView
    private lateinit var deleteButton: TextView
    private lateinit var billsGroupButton: TextView
    private lateinit var subscriptionsGroupButton: TextView
    private lateinit var travelGroupButton: TextView
    private lateinit var entertainmentGroupButton: TextView
    private lateinit var savingGroupButton: TextView
    private var editingExpense: Expense? = null
    private var selectedOccurredAt = System.currentTimeMillis()
    private var selectedCategoryId = "food"
    private var expenseCategories: List<ExpenseCategory> = emptyList()
    private val categoryTiles = mutableMapOf<String, TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_add_expense)
        SystemBarInsets.apply(window, findViewById(android.R.id.content))
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        database = ExtrackDatabase(this)
        inputAmount = findViewById(R.id.inputAmount)
        inputMerchant = findViewById(R.id.inputMerchant)
        datePickerButton = findViewById(R.id.btnExpenseDate)
        checkRepeatMonthly = findViewById(R.id.checkRepeatMonthly)
        titleExpense = findViewById(R.id.tvExpenseTitle)
        subtitleExpense = findViewById(R.id.tvExpenseSubtitle)
        saveButton = findViewById(R.id.btnSaveExpense)
        deleteButton = findViewById(R.id.btnDeleteExpense)
        billsGroupButton = findViewById(R.id.btnBillsGroup)
        subscriptionsGroupButton = findViewById(R.id.btnSubscriptionsGroup)
        travelGroupButton = findViewById(R.id.btnTravelGroup)
        entertainmentGroupButton = findViewById(R.id.btnEntertainmentGroup)
        savingGroupButton = findViewById(R.id.btnSavingGroup)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        datePickerButton.setOnClickListener { showExpenseDatePicker() }
        updateExpenseDateButton()
        saveButton.setOnClickListener { saveExpense() }
        deleteButton.setOnClickListener { confirmDeleteExpense() }
        billsGroupButton.setOnClickListener { showCategoryGroupDialog(ExpenseCategories.BILLS_ID) }
        subscriptionsGroupButton.setOnClickListener { showCategoryGroupDialog(ExpenseCategories.SUBSCRIPTIONS_ID) }
        travelGroupButton.setOnClickListener { showCategoryGroupDialog(ExpenseCategories.TRAVEL_ID) }
        entertainmentGroupButton.setOnClickListener { showCategoryGroupDialog(ExpenseCategories.ENTERTAINMENT_ID) }
        savingGroupButton.setOnClickListener { showCategoryGroupDialog(ExpenseCategories.SAVING_ID) }
        findViewById<TextView>(R.id.quick50).setOnClickListener { setAmount("50") }
        findViewById<TextView>(R.id.quick100).setOnClickListener { setAmount("100") }
        findViewById<TextView>(R.id.quick200).setOnClickListener { setAmount("200") }
        findViewById<TextView>(R.id.quick500).setOnClickListener { setAmount("500") }

        expenseCategories = database.getExpenseCategories()
        RecurringExpenseScheduler.scheduleAll(this)
        renderCategoryTiles(findViewById(R.id.categoryGrid))
        updateGroupButtonStyles()

        val requestedCategoryId = intent.getStringExtra(EXTRA_CATEGORY_ID)
            ?.takeIf { requestedId -> expenseCategories.any { it.id == requestedId } }
        selectCategory(requestedCategoryId ?: selectedCategoryId, refreshAmount = true)
        intent.getLongExtra(EXTRA_EXPENSE_ID, NO_EXPENSE_ID)
            .takeIf { it != NO_EXPENSE_ID }
            ?.let(::loadExpenseForEditing)
    }

    private fun renderCategoryTiles(grid: GridLayout) {
        grid.removeAllViews()
        categoryTiles.clear()
        val rootCategories = ExpenseCategories.rootCategories(expenseCategories)
            .filterNot { it.id in ExpenseCategories.groupIds }
        rootCategories.forEach { category ->
            val tile = TextView(this).apply {
                text = "${category.emoji}  ${category.title}  ▾"
                gravity = Gravity.CENTER
                textSize = 12f
                maxLines = 1
                typeface = Typeface.DEFAULT_BOLD
                isClickable = true
                isFocusable = true
                setPadding(dp(7), 0, dp(7), 0)
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    height = dp(48)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(0, 0, dp(8), dp(8))
                }
                setOnClickListener {
                    showCategoryGroupDialog(category.id)
                }
            }
            categoryTiles[category.id] = tile
            grid.addView(tile)
        }
        updateTileStyles()
    }

    private fun updateTileStyles() {
        val rootCategories = ExpenseCategories.rootCategories(expenseCategories)
            .filterNot { it.id in ExpenseCategories.groupIds }
        val selectedRootId = rootCategoryId(selectedCategoryId)
        rootCategories.forEach { category ->
            val tile = categoryTiles[category.id] ?: return@forEach
            val selected = category.id == selectedRootId
            tile.background = GradientDrawable().apply {
                setColor(if (selected) getColor(R.color.mint) else Color.WHITE)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(if (selected) 2 else 1), getColor(if (selected) R.color.green else R.color.line))
            }
            tile.setTextColor(getColor(if (selected) R.color.green_dark else R.color.ink))
        }
    }

    private fun updateGroupButtonStyles() {
        val selectedParent = rootCategoryId(selectedCategoryId)
        listOf(
            billsGroupButton to ExpenseCategories.BILLS_ID,
            subscriptionsGroupButton to ExpenseCategories.SUBSCRIPTIONS_ID,
            travelGroupButton to ExpenseCategories.TRAVEL_ID,
            entertainmentGroupButton to ExpenseCategories.ENTERTAINMENT_ID,
            savingGroupButton to ExpenseCategories.SAVING_ID
        ).forEach { (button, groupId) ->
            button.background = getDrawable(
                if (selectedParent == groupId) R.drawable.bg_button_soft else R.drawable.bg_card
            )
        }
    }

    private fun rootCategoryId(categoryId: String): String? {
        var category = expenseCategories.firstOrNull { it.id == categoryId } ?: return null
        while (category.parentCategoryId != null) {
            category = expenseCategories.firstOrNull { it.id == category.parentCategoryId } ?: return null
        }
        return category.id
    }

    private fun selectCategory(categoryId: String, refreshAmount: Boolean = false) {
        val categoryChanged = categoryId != selectedCategoryId
        selectedCategoryId = categoryId
        if (categoryChanged || refreshAmount) {
            val plannedAmount = database.getCategoryBudgets()[categoryId] ?: 0L
            if (plannedAmount > 0L) {
                setAmount(Money.inputValue(plannedAmount))
            } else {
                // No preset for this category: clear the previous value so the
                // amount field returns to its ₹0 hint.
                inputAmount.text.clear()
            }
        }
        updateTileStyles()
        updateGroupButtonStyles()
    }

    private fun showCategoryGroupDialog(parentId: String) {
        expenseCategories = database.getExpenseCategories()
        val parent = expenseCategories.firstOrNull { it.id == parentId } ?: return
        val children = ExpenseCategories.children(parentId, expenseCategories)
        val canUseParent = parentId !in ExpenseCategories.fixedPlanGroupIds
        val labels = mutableListOf<String>()
        if (canUseParent) labels += "Use ${parent.title}"
        labels += children.map { category ->
            val label = "${category.emoji}  ${category.title}"
            val monthlyPlan = database.getCategoryBudgets()[category.id] ?: 0L
            if (monthlyPlan > 0L) "$label  ·  ${Money.format(monthlyPlan)}/month" else label
        }
        AlertDialog.Builder(this)
            .setTitle(parent.title)
            .setItems(labels.toTypedArray()) { _, index ->
                if (canUseParent && index == 0) {
                    selectCategory(parent.id)
                } else {
                    val childIndex = index - if (canUseParent) 1 else 0
                    val child = children.getOrNull(childIndex) ?: return@setItems
                    if (ExpenseCategories.children(child.id, expenseCategories).isNotEmpty()) {
                        showCategoryGroupDialog(child.id)
                    } else {
                        selectCategory(child.id)
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setAmount(value: String) {
        inputAmount.setText(value)
        inputAmount.setSelection(inputAmount.text.length)
    }

    private fun saveExpense() {
        val enteredAmountPaise = Money.parsePaise(inputAmount.text.toString())
        val plannedAmountPaise = if (checkRepeatMonthly.isChecked) {
            database.getCategoryBudgets()[selectedCategoryId]
        } else {
            null
        }
        val amountPaise = enteredAmountPaise?.takeIf { it > 0L }
            ?: plannedAmountPaise?.takeIf { it > 0L }
        if (amountPaise == null) {
            val message = if (checkRepeatMonthly.isChecked) {
                "Enter an amount or set a monthly plan for this category"
            } else {
                "Enter an amount greater than ₹0"
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            inputAmount.requestFocus()
            return
        }
        val current = editingExpense
        val saved = if (current == null) {
            database.addExpense(
                amountPaise = amountPaise,
                categoryId = selectedCategoryId,
                merchant = inputMerchant.text.toString(),
                occurredAt = selectedOccurredAt,
                repeatMonthly = checkRepeatMonthly.isChecked
            )
            true
        } else {
            database.updateExpense(
                id = current.id,
                amountPaise = amountPaise,
                categoryId = selectedCategoryId,
                merchant = inputMerchant.text.toString(),
                occurredAt = selectedOccurredAt,
                repeatMonthly = checkRepeatMonthly.isChecked
            )
        }
        if (!saved) {
            Toast.makeText(this, "This expense is no longer available", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        RecurringExpenseScheduler.scheduleAll(this)
        val message = when {
            current == null && checkRepeatMonthly.isChecked -> "Expense saved and set to repeat monthly"
            current != null && checkRepeatMonthly.isChecked -> "Expense updated; monthly repeats are on"
            current != null && current.repeatsMonthly -> "Expense updated; future monthly repeats stopped"
            current != null -> "Expense updated"
            else -> getString(R.string.expense_saved)
        }
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
        finish()
    }

    private fun loadExpenseForEditing(id: Long) {
        val expense = database.getExpense(id)
        if (expense == null) {
            Toast.makeText(this, "This expense is no longer available", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        expenseCategories = database.getExpenseCategories()
        editingExpense = expense
        selectedCategoryId = expense.categoryId
        selectedOccurredAt = expense.occurredAt
        updateExpenseDateButton()
        inputAmount.setText(Money.inputValue(expense.amountPaise))
        inputMerchant.setText(expense.merchant)
        checkRepeatMonthly.isChecked = expense.repeatsMonthly
        titleExpense.text = "Edit expense"
        subtitleExpense.text = "Update the details or delete this expense."
        saveButton.text = "Save changes"
        deleteButton.visibility = View.VISIBLE
        renderCategoryTiles(findViewById(R.id.categoryGrid))
        updateGroupButtonStyles()
    }

    private fun confirmDeleteExpense() {
        val expense = editingExpense ?: return
        AlertDialog.Builder(this)
            .setTitle("Delete this expense?")
            .setMessage(if (expense.repeatsMonthly) {
                "This removes only this month’s entry. Future monthly repeats will continue. To stop them, edit an entry and uncheck Repeat this expense every month."
            } else {
                "This will remove it from your history and update your budget totals."
            })
            .setNegativeButton("Keep expense", null)
            .setPositiveButton("Delete") { _, _ ->
                if (database.deleteExpense(expense.id)) {
                    Toast.makeText(this, "Expense deleted", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "This expense is no longer available", Toast.LENGTH_SHORT).show()
                }
                finish()
            }
            .show()
    }

    private fun showExpenseDatePicker() {
        val selected = Calendar.getInstance().apply { timeInMillis = selectedOccurredAt }
        DatePickerDialog(
            this,
            { _, year, month, dayOfMonth ->
                selected.set(Calendar.YEAR, year)
                selected.set(Calendar.MONTH, month)
                selected.set(Calendar.DAY_OF_MONTH, dayOfMonth)
                selected.set(Calendar.SECOND, 0)
                selected.set(Calendar.MILLISECOND, 0)
                selectedOccurredAt = selected.timeInMillis
                updateExpenseDateButton()
            },
            selected.get(Calendar.YEAR),
            selected.get(Calendar.MONTH),
            selected.get(Calendar.DAY_OF_MONTH)
        ).apply {
            val lastDayOfCurrentMonth = Calendar.getInstance().apply {
                set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }.timeInMillis
            datePicker.maxDate = lastDayOfCurrentMonth
        }.show()
    }

    private fun updateExpenseDateButton() {
        val selected = Calendar.getInstance().apply { timeInMillis = selectedOccurredAt }
        val today = Calendar.getInstance()
        val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val dateText = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(selectedOccurredAt))
        val dayLabel = when {
            sameDay(selected, today) -> "Today · $dateText"
            sameDay(selected, yesterday) -> "Yesterday · $dateText"
            else -> SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(Date(selectedOccurredAt))
        }
        datePickerButton.text = "📅   $dayLabel   · Change"
        datePickerButton.contentDescription = "Expense date: $dayLabel. Tap to change the date."
    }

    private fun sameDay(first: Calendar, second: Calendar): Boolean =
        first.get(Calendar.YEAR) == second.get(Calendar.YEAR) &&
            first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR)

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_EXPENSE_ID = "com.extrack.app.EXTRA_EXPENSE_ID"
        const val EXTRA_CATEGORY_ID = "com.extrack.app.EXTRA_CATEGORY_ID"
        private const val NO_EXPENSE_ID = -1L
    }
}
