package com.extrack.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import com.extrack.app.data.ExtrackDatabase
import com.extrack.app.data.FirebaseDataSync
import com.extrack.app.util.DateRanges
import com.extrack.app.util.Money
import com.extrack.app.util.SystemBarInsets
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ProfileActivity : Activity() {
    private lateinit var userId: String
    private lateinit var nameView: TextView
    private lateinit var avatarView: TextView
    private lateinit var emailStatusView: TextView
    private lateinit var verifyButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val user = FirebaseAuth.getInstance().currentUser
        val activeId = UserSession.activeUserId(this)
        if (user == null || activeId != user.uid) {
            openSignIn()
            return
        }
        userId = user.uid
        setContentView(R.layout.activity_profile)
        SystemBarInsets.apply(window, findViewById(android.R.id.content))

        nameView = findViewById(R.id.tvProfileName)
        avatarView = findViewById(R.id.tvProfileAvatar)
        emailStatusView = findViewById(R.id.tvProfileEmailStatus)
        verifyButton = findViewById(R.id.btnVerifyEmail)

        findViewById<View>(R.id.btnProfileBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnEditProfile).setOnClickListener { showEditName() }
        findViewById<View>(R.id.btnProfileSignOut).setOnClickListener { confirmSignOut() }
        findViewById<View>(R.id.tvProfileUid).setOnLongClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Extrack account ID", userId))
            Toast.makeText(this, "Account ID copied", Toast.LENGTH_SHORT).show()
            true
        }
        verifyButton.setOnClickListener { sendVerificationEmail() }
        populate(user)
    }

    override fun onResume() {
        super.onResume()
        FirebaseAuth.getInstance().currentUser?.reload()?.addOnCompleteListener {
            FirebaseAuth.getInstance().currentUser?.let(::populate)
        }
    }

    private fun populate(user: com.google.firebase.auth.FirebaseUser) {
        val displayName = user.displayName?.takeIf { it.isNotBlank() }
            ?: user.email?.substringBefore('@')
            ?: "Extrack user"
        nameView.text = displayName
        avatarView.text = displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "E"
        avatarView.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(getColor(R.color.green))
        }
        findViewById<TextView>(R.id.tvProfileEmail).text = user.email.orEmpty()
        emailStatusView.text = if (user.isEmailVerified) "✓  Email address verified" else "○  Email address not verified"
        emailStatusView.setTextColor(getColor(if (user.isEmailVerified) R.color.green_dark else R.color.orange))
        verifyButton.visibility = if (user.isEmailVerified) View.GONE else View.VISIBLE
        val createdAt = user.metadata?.creationTimestamp ?: 0L
        findViewById<TextView>(R.id.tvProfileMemberSince).text = if (createdAt > 0L) {
            "Member since  ${SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(Date(createdAt))}"
        } else "Member since  —"
        findViewById<TextView>(R.id.tvProfileUid).text = "Extrack account ID  ·  $userId"

        val database = ExtrackDatabase(this, userId)
        val monthStart = DateRanges.monthStart()
        val nextMonth = DateRanges.nextMonthStart()
        val spent = database.sumExpenses(monthStart, nextMonth)
        val settings = database.getBudgetSettings()
        val totalExpenseCount = database.exportSnapshot().expenses.size
        findViewById<TextView>(R.id.tvProfileMonth).text = DateRanges.monthLabel()
        findViewById<TextView>(R.id.tvProfileMonthlySpent).text = Money.format(spent)
        findViewById<TextView>(R.id.tvProfileMonthlyLimit).text = settings.monthlyLimitPaise
            .takeIf { it > 0L }?.let(Money::format) ?: "Not set"
        findViewById<TextView>(R.id.tvProfileExpenseCount).text =
            "$totalExpenseCount recorded ${if (totalExpenseCount == 1) "expense" else "expenses"}"
    }

    private fun showEditName() {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val input = EditText(this).apply {
            hint = "Your name"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine(true)
            setText(user.displayName.orEmpty())
            setSelection(text.length)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = getDrawable(R.drawable.bg_input)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Edit your name")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                if (name.length < 2) {
                    input.error = "Enter at least 2 characters"
                    return@setOnClickListener
                }
                val request = UserProfileChangeRequest.Builder().setDisplayName(name).build()
                user.updateProfile(request).addOnCompleteListener { result ->
                    if (!result.isSuccessful) {
                        Toast.makeText(this, "Couldn't update your name. Try again.", Toast.LENGTH_LONG).show()
                    } else {
                        FirebaseDataSync.updateProfileName(user.uid, name)
                        populate(user)
                        Toast.makeText(this, "Profile updated", Toast.LENGTH_SHORT).show()
                    }
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun sendVerificationEmail() {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        verifyButton.isEnabled = false
        user.sendEmailVerification().addOnCompleteListener { result ->
            verifyButton.isEnabled = true
            Toast.makeText(
                this,
                if (result.isSuccessful) "Verification email sent" else "Couldn't send the email. Try again.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun confirmSignOut() {
        AlertDialog.Builder(this)
            .setTitle("Sign out of Extrack?")
            .setMessage("Your synced profile and expenses will be here when you sign in again.")
            .setNegativeButton("Stay", null)
            .setPositiveButton("Sign out") { _, _ ->
                DailyReminderScheduler.cancelForAccount(this, userId)
                RecurringExpenseScheduler.cancelAll(this, userId)
                FirebaseAuth.getInstance().signOut()
                UserSession.signOut(this)
                openSignIn()
            }
            .show()
    }

    private fun openSignIn() {
        startActivity(
            Intent(this, AuthActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
