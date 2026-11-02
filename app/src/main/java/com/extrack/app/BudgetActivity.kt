package com.extrack.app

import android.app.Activity
import android.app.AlertDialog
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ArrayAdapter
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.extrack.app.data.ExtrackDatabase
import com.extrack.app.model.CategoryBudget
import com.extrack.app.model.ExpenseCategories
import com.extrack.app.model.ExpenseCategory
import com.extrack.app.util.Money
import com.extrack.app.util.SystemBarInsets

class BudgetActivity : Activity() {
    private lateinit var database: ExtrackDatabase
    private lateinit var inputMonthlyLimit: EditText
    private lateinit var inputWeekendExtra: EditText
    private lateinit var inputTravelDaily: EditText
    private lateinit var inputTravelFrequency: Spinner
    private lateinit var categoryBudgetContainer: LinearLayout
    private var expenseCategories: List<ExpenseCategory> = emptyList()
    private val categoryInputs = mutableMapOf<String, EditText>()
    private val categoryRecurringInputs = mutableMapOf<String, CheckBox>()
    private var recurringCategoryIds: Set<String> = emptySet()
    private val notificationRequestCode = 4101

    private data class BudgetInputRow(
        val view: View,
        val amount: EditText,
        val recurringCheckbox: CheckBox?
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_budget)
        SystemBarInsets.apply(window, findViewById(android.R.id.content))

        database = ExtrackDatabase(this)
        inputMonthlyLimit = findViewById(R.id.inputMonthlyLimit)
        inputWeekendExtra = findViewById(R.id.inputWeekendExtra)
        inputTravelDaily = findViewById(R.id.inputTravelDaily)
        inputTravelFrequency = findViewById(R.id.inputTravelFrequency)
        categoryBudgetContainer = findViewById(R.id.categoryBudgetContainer)
        inputTravelFrequency.adapter = ArrayAdapter.createFromResource(
            this,
            R.array.travel_frequency_options,
            android.R.layout.simple_spinner_item
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnSaveBudget).setOnClickListener { saveBudgets() }

        val settings = database.getBudgetSettings()
        inputMonthlyLimit.setText(Money.inputValue(settings.monthlyLimitPaise))
        inputWeekendExtra.setText(settings.weekendExtraPercent.toString())
        inputTravelDaily.setText(Money.inputValue(settings.travelDailyPaise))
        inputTravelFrequency.setSelection(if (settings.travelEveryDay) 0 else 1)
        refreshCategoryInputs()
    }

    private fun refreshCategoryInputs() {
        expenseCategories = database.getExpenseCategories()
        recurringCategoryIds = database.getRecurringCategoryIds()
        categoryBudgetContainer.removeAllViews()
        categoryInputs.clear()
        categoryRecurringInputs.clear()
        val budgets = database.getCategoryBudgets()
        ExpenseCategories.rootCategories(expenseCategories).forEach { category ->
            if (category.id in ExpenseCategories.groupIds ||
                ExpenseCategories.children(category.id, expenseCategories).isNotEmpty()
            ) {
                categoryBudgetContainer.addView(createGroupBudgetRow(category))
            } else {
                val row = createBudgetInputRow(category, budgets[category.id] ?: 0L)
                categoryInputs[category.id] = row.amount
                row.recurringCheckbox?.let { categoryRecurringInputs[category.id] = it }
                categoryBudgetContainer.addView(row.view)
            }
        }
    }

    private fun createGroupBudgetRow(category: ExpenseCategory): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = getDrawable(R.drawable.bg_card)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        layoutParams = LinearLayout.LayoutParams(-1, dp(58)).apply { bottomMargin = dp(8) }
        isClickable = true
        isFocusable = true
        setOnClickListener { showCategoryBudgetDialog(category.id) }

        addView(TextView(this@BudgetActivity).apply {
            text = "${category.emoji}  ${category.title}"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.ink))
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })
        addView(TextView(this@BudgetActivity).apply {
            text = "Set items  ▾"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.green_dark))
        })
    }

    private fun createBudgetInputRow(category: ExpenseCategory, budgetPaise: Long): BudgetInputRow {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = getDrawable(R.drawable.bg_card)
                setPadding(dp(13), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(8)
                    if (category.parentCategoryId != null) marginStart = dp(16)
                }
            }
            val nameColumn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            val name = TextView(this).apply {
                text = "${category.emoji}  ${category.title}"
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(getColor(R.color.ink))
            }
            nameColumn.addView(name)
            val recurringCheckbox = if (ExpenseCategories.isRecurringPlanCategory(category.id, expenseCategories)) {
                CheckBox(this).apply {
                    text = "Reserve this budget monthly"
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(getColor(R.color.ink))
                    buttonTintList = android.content.res.ColorStateList.valueOf(getColor(R.color.green_dark))
                    isChecked = category.id in recurringCategoryIds
                    minHeight = dp(42)
                    setPadding(dp(6), 0, dp(8), 0)
                    background = getDrawable(R.drawable.bg_button_soft)
                    contentDescription = "Reserve ${category.title} budget monthly"
                    layoutParams = LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(5) }
                }
            } else null
            recurringCheckbox?.let { nameColumn.addView(it) }
            val amount = EditText(this).apply {
                setText(Money.inputValue(budgetPaise))
                hint = "0"
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                textSize = 14f
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setTextColor(getColor(R.color.ink))
                setHintTextColor(getColor(R.color.ink_muted))
                setPadding(dp(8), 0, dp(8), 0)
                background = GradientDrawable().apply {
                    setColor(getColor(R.color.canvas))
                    cornerRadius = dp(10).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(dp(116), dp(42))
                setSingleLine(true)
            }
            row.addView(nameColumn)
            row.addView(amount)
        return BudgetInputRow(row, amount, recurringCheckbox)
    }

    private fun showCategoryBudgetDialog(parentId: String) {
        expenseCategories = database.getExpenseCategories()
        val parent = expenseCategories.firstOrNull { it.id == parentId } ?: return
        val descendants = ExpenseCategories.descendants(parentId, expenseCategories)
        val members = if (parentId in ExpenseCategories.fixedPlanGroupIds) {
            descendants
        } else {
            listOf(parent) + descendants
        }
        val budgets = database.getCategoryBudgets()
        val inputs = mutableMapOf<String, EditText>()
        val recurringInputs = mutableMapOf<String, CheckBox>()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        members.forEach { category ->
            val row = createBudgetInputRow(category, budgets[category.id] ?: 0L)
            inputs[category.id] = row.amount
            row.recurringCheckbox?.let { recurringInputs[category.id] = it }
            content.addView(row.view)
        }
        val scroll = ScrollView(this).apply {
            addView(content)
            layoutParams = LinearLayout.LayoutParams(-1, dp(470))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (parentId in ExpenseCategories.fixedPlanGroupIds) {
                "${parent.title} monthly plans"
            } else {
                "${parent.title} monthly limits"
            })
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save amounts", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val values = readCategoryBudgets(members, inputs) ?: return@setOnClickListener
                database.saveCategoryBudgets(values)
                saveRecurringInputs(recurringInputs)
                val savedAs = if (parentId in ExpenseCategories.fixedPlanGroupIds) "plans" else "limits"
                Toast.makeText(this, "${parent.title} $savedAs saved", Toast.LENGTH_SHORT).show()
                refreshCategoryInputs()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun readCategoryBudgets(
        categories: List<ExpenseCategory>,
        inputs: Map<String, EditText>
    ): List<CategoryBudget>? {
        val values = mutableListOf<CategoryBudget>()
        for (category in categories) {
            val input = inputs[category.id] ?: continue
            val amount = Money.parsePaise(input.text.toString())
            if (amount == null) {
                input.error = "Enter a valid amount"
                return null
            }
            values += CategoryBudget(category.id, amount)
        }
        return values
    }

    private fun saveRecurringInputs(inputs: Map<String, CheckBox>) {
        val recurringIds = database.getRecurringCategoryIds().toMutableSet()
        inputs.forEach { (categoryId, checkbox) ->
            if (checkbox.isChecked) recurringIds += categoryId else recurringIds -= categoryId
        }
        database.saveRecurringCategoryIds(recurringIds)
        recurringCategoryIds = recurringIds
    }

    private fun saveBudgets() {
        val monthly = Money.parsePaise(inputMonthlyLimit.text.toString())
        if (monthly == null) {
            inputMonthlyLimit.error = "Enter a valid amount"
            return
        }
        val weekendExtra = inputWeekendExtra.text.toString().trim().toIntOrNull()
        if (weekendExtra == null || weekendExtra !in 0..100) {
            inputWeekendExtra.error = "Enter a percentage from 0 to 100"
            return
        }
        val travelDaily = Money.parsePaise(inputTravelDaily.text.toString())
        if (travelDaily == null) {
            inputTravelDaily.error = "Enter a valid amount"
            return
        }

        val categoryBudgets = categoryInputs.map { (categoryId, input) ->
            val amount = Money.parsePaise(input.text.toString())
            if (amount == null) {
                input.error = "Enter a valid amount"
                return
            }
            CategoryBudget(categoryId, amount)
        }

        database.saveBudgetSettings(
            monthly,
            weekendExtra,
            travelDaily,
            inputTravelFrequency.selectedItemPosition == 0
        )
        database.saveCategoryBudgets(categoryBudgets)
        saveRecurringInputs(categoryRecurringInputs)
        Toast.makeText(this, "Limits saved", Toast.LENGTH_SHORT).show()
        if (monthly > 0L) askAboutDailyReminder() else finish()
    }

    private fun askAboutDailyReminder() {
        if (DailyReminderScheduler.isEnabled(this)) {
            DailyReminderScheduler.rescheduleIfEnabled(this)
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Get a daily spend reminder?")
            .setMessage("Extrack can remind you around 9 AM with your suggested amount for the day. You can turn it off in Android notification settings.")
            .setPositiveButton("Enable reminder") { _, _ -> enableDailyReminder() }
            .setNegativeButton("Not now") { _, _ -> finish() }
            .show()
    }

    private fun enableDailyReminder() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), notificationRequestCode)
        } else {
            DailyReminderScheduler.enable(this)
            Toast.makeText(this, "Daily reminder set for around 9 AM", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    @Deprecated("Use Activity Result APIs in a future iteration")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != notificationRequestCode) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            DailyReminderScheduler.enable(this)
            Toast.makeText(this, "Daily reminder set for around 9 AM", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "You can enable reminders later in Settings", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
