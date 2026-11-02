package com.extrack.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.util.Patterns
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.extrack.app.data.FirebaseDataSync
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AuthActivity : Activity() {
    private lateinit var auth: FirebaseAuth
    private lateinit var nameInput: EditText
    private lateinit var emailInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var confirmInput: EditText
    private lateinit var showPassword: CheckBox
    private lateinit var errorText: TextView
    private lateinit var titleText: TextView
    private lateinit var descriptionText: TextView
    private lateinit var submitButton: TextView
    private lateinit var modeButton: TextView
    private lateinit var googleSignInButton: LinearLayout
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val credentialManager by lazy { CredentialManager.create(this) }
    private var isRegisterMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!FirebaseDataSync.isConfigured(this)) {
            showAuthScreen()
            showError("Connect Extrack to your Firebase project to enable sign-in.", emailInput)
            return
        }

        auth = FirebaseAuth.getInstance()
        auth.currentUser?.let { user ->
            if (UserSession.activeUserId(this) == user.uid) {
                // Firebase persists the login. Reuse this account's local cache and open immediately;
                // a normal app launch should not wait for a full Firestore download.
                openHome()
            } else {
                showStartupScreen()
                completeSignIn(user, user.displayName ?: user.email.orEmpty().substringBefore('@'), startup = true)
            }
            return
        }

        showAuthScreen()
    }

    private fun showAuthScreen() {
        setContentView(R.layout.activity_auth)
        com.extrack.app.util.SystemBarInsets.apply(window, findViewById(android.R.id.content))
        nameInput = findViewById(R.id.etAuthName)
        emailInput = findViewById(R.id.etAuthEmail)
        passwordInput = findViewById(R.id.etAuthPassword)
        confirmInput = findViewById(R.id.etAuthConfirmPassword)
        showPassword = findViewById(R.id.cbShowPassword)
        errorText = findViewById(R.id.tvAuthError)
        titleText = findViewById(R.id.tvAuthTitle)
        descriptionText = findViewById(R.id.tvAuthDescription)
        submitButton = findViewById(R.id.btnAuthSubmit)
        modeButton = findViewById(R.id.btnAuthMode)
        googleSignInButton = findViewById(R.id.btnGoogleSignIn)

        submitButton.setOnClickListener { submit() }
        modeButton.setOnClickListener { setRegisterMode(!isRegisterMode) }
        googleSignInButton.setOnClickListener { signInWithGoogle() }
        showPassword.setOnCheckedChangeListener { _, checked -> setPasswordVisibility(checked) }
    }

    private fun showStartupScreen() {
        setContentView(R.layout.activity_startup)
        com.extrack.app.util.SystemBarInsets.apply(window, findViewById(android.R.id.content))
    }

    override fun onDestroy() {
        activityScope.cancel()
        super.onDestroy()
    }

    private fun setRegisterMode(register: Boolean) {
        isRegisterMode = register
        nameInput.visibility = if (register) View.VISIBLE else View.GONE
        confirmInput.visibility = if (register) View.VISIBLE else View.GONE
        titleText.text = if (register) "Create your account" else "Welcome back"
        descriptionText.text = if (register) {
            "Your Extrack profile and spending data will sync with your account."
        } else {
            "Sign in to open your personal spending plan."
        }
        submitButton.text = if (register) "Create account" else "Sign in"
        modeButton.text = if (register) "I already have an account · Sign in" else "Create an account"
        errorText.visibility = View.GONE
    }

    private fun submit() {
        if (!FirebaseDataSync.isConfigured(this)) {
            showError("Firebase setup is not finished yet. Add google-services.json to the app module, then sync Gradle.", emailInput)
            return
        }
        val email = emailInput.text.toString().trim()
        val password = passwordInput.text.toString()
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            showError("Enter a valid email address.", emailInput)
            return
        }
        if (password.isEmpty()) {
            showError("Enter your password.", passwordInput)
            return
        }

        if (isRegisterMode) {
            val name = nameInput.text.toString().trim()
            val confirmation = confirmInput.text.toString()
            when {
                name.length < 2 -> return showError("Enter your name (at least 2 characters).", nameInput)
                password.length < 8 -> return showError("Use a password with at least 8 characters.", passwordInput)
                password != confirmation -> return showError("The passwords do not match.", confirmInput)
            }
            setLoading(true)
            auth.createUserWithEmailAndPassword(email, password)
                .addOnSuccessListener { result ->
                    val user = result.user
                    if (user == null) {
                        setLoading(false)
                        showError("Firebase could not create the account. Try again.", emailInput)
                        return@addOnSuccessListener
                    }
                    val request = com.google.firebase.auth.UserProfileChangeRequest.Builder()
                        .setDisplayName(name)
                        .build()
                    user.updateProfile(request).addOnCompleteListener {
                        completeSignIn(user, name)
                    }
                }
                .addOnFailureListener { error ->
                    setLoading(false)
                    showError(authError(error), emailInput)
                }
        } else {
            setLoading(true)
            auth.signInWithEmailAndPassword(email, password)
                .addOnSuccessListener { result ->
                    val user = result.user
                    if (user == null) {
                        setLoading(false)
                        showError("Firebase could not sign you in. Try again.", emailInput)
                    } else {
                        completeSignIn(user, user.displayName ?: email.substringBefore('@'))
                    }
                }
                .addOnFailureListener { error ->
                    setLoading(false)
                    showError(authError(error), passwordInput)
                }
        }
    }

    private fun signInWithGoogle() {
        if (!FirebaseDataSync.isConfigured(this)) {
            showError("Connect Extrack to your Firebase project before signing in.", emailInput)
            return
        }
        val webClientIdResource = resources.getIdentifier("default_web_client_id", "string", packageName)
        if (webClientIdResource == 0) {
            showError(
                "Refresh google-services.json after enabling Google sign-in, then sync Gradle.",
                emailInput
            )
            return
        }

        setLoading(true)
        activityScope.launch {
            try {
                val googleOption = GetGoogleIdOption.Builder()
                    .setServerClientId(getString(webClientIdResource))
                    .setFilterByAuthorizedAccounts(false)
                    .build()
                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleOption)
                    .build()
                val response = credentialManager.getCredential(this@AuthActivity, request)
                val googleCredential = response.credential
                if (googleCredential !is CustomCredential ||
                    googleCredential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    setLoading(false)
                    showError("Google didn't return a sign-in account. Please try again.", emailInput)
                    return@launch
                }

                val googleIdToken = GoogleIdTokenCredential.createFrom(googleCredential.data).idToken
                val firebaseCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
                auth.signInWithCredential(firebaseCredential)
                    .addOnSuccessListener { result ->
                        val user = result.user
                        if (user == null) {
                            setLoading(false)
                            showError("Firebase couldn't sign you in with Google. Try again.", emailInput)
                        } else {
                            completeSignIn(user, user.displayName ?: user.email.orEmpty().substringBefore('@'))
                        }
                    }
                    .addOnFailureListener { error ->
                        setLoading(false)
                        showError(authError(error), emailInput)
                    }
            } catch (_: GetCredentialCancellationException) {
                setLoading(false)
            } catch (error: GetCredentialException) {
                setLoading(false)
                showError("Google sign-in couldn't start. Check your Google account and try again.", emailInput)
            } catch (_: Exception) {
                setLoading(false)
                showError("Google sign-in failed. Refresh your Firebase app configuration and try again.", emailInput)
            }
        }
    }

    private fun completeSignIn(user: FirebaseUser, fallbackName: String, startup: Boolean = false) {
        if (startup) showStartupScreen() else setLoading(true)
        val uid = user.uid
        val name = user.displayName?.takeIf { it.isNotBlank() } ?: fallbackName
        val email = user.email.orEmpty()
        val createdAt = user.metadata?.creationTimestamp ?: System.currentTimeMillis()
        Thread {
            try {
                FirebaseDataSync.prepareAccount(this, uid, name, email, createdAt)
                runOnUiThread {
                    UserSession.signIn(this, uid)
                    RecurringExpenseScheduler.scheduleAll(this, uid)
                    DailyReminderScheduler.rescheduleIfEnabled(this, uid)
                    openHome()
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (startup) {
                        // Keep the saved Firebase login usable offline; local data remains available.
                        UserSession.signIn(this, uid)
                        openHome()
                    } else {
                        setLoading(false)
                        showError("We couldn't sync your account data. Check your connection and try again.", emailInput)
                    }
                }
            }
        }.start()
    }

    private fun authError(error: Exception): String = when (error) {
        is FirebaseAuthUserCollisionException -> "An account already uses this email. Sign in instead."
        is FirebaseAuthInvalidCredentialsException -> "Email or password is incorrect."
        else -> "Couldn't connect to Firebase. Check your connection and try again."
    }

    private fun setLoading(loading: Boolean) {
        submitButton.isEnabled = !loading
        modeButton.isEnabled = !loading
        googleSignInButton.isEnabled = !loading
        submitButton.alpha = if (loading) 0.65f else 1f
        googleSignInButton.alpha = if (loading) 0.65f else 1f
        submitButton.text = if (loading) "Connecting…" else if (isRegisterMode) "Create account" else "Sign in"
    }

    private fun showError(message: String, field: EditText) {
        errorText.text = message
        errorText.visibility = View.VISIBLE
        field.requestFocus()
    }

    private fun setPasswordVisibility(visible: Boolean) {
        val transform = if (visible) HideReturnsTransformationMethod.getInstance()
        else PasswordTransformationMethod.getInstance()
        listOf(passwordInput, confirmInput).forEach { input ->
            val selection = input.selectionStart.coerceAtLeast(0)
            input.transformationMethod = transform
            input.setSelection(selection.coerceAtMost(input.text.length))
        }
    }

    private fun openHome() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}
