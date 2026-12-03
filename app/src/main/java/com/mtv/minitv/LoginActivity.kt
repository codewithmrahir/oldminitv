package com.mtv.minitv

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class LoginActivity : AppCompatActivity() {

    private lateinit var sharedPreferences: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // SharedPreferences initialize (Auto backed-up by Android)
        sharedPreferences = getSharedPreferences("MiniTvAuthPrefs", Context.MODE_PRIVATE)

        // Agar user pehle se logged-in ya guest hai (ya reinstall par cloud restore hua hai)
        val isLoggedIn = sharedPreferences.getBoolean("is_logged_in", false)
        if (isLoggedIn) {
            goToMainActivity()
            return
        }

        window.statusBarColor = Color.parseColor("#0D131D")
        setContentView(R.layout.activity_login)

        val etEmail = findViewById<EditText>(R.id.etEmail)
        val etPassword = findViewById<EditText>(R.id.etPassword)
        val btnLogin = findViewById<Button>(R.id.btnLogin)
        val btnGoogle = findViewById<LinearLayout>(R.id.btnGoogleLogin)
        val tvGuest = findViewById<TextView>(R.id.tvGuest)
        val tvSignUp = findViewById<TextView>(R.id.tvSignUp)
        val tvForgotPassword = findViewById<TextView>(R.id.tvForgotPassword)

        // Continue as Guest
        tvGuest.setOnClickListener {
            saveLoginSession(userType = "GUEST", userEmail = "guest@minitv.local")
            goToMainActivity()
        }

        // Email / Password Login
        btnLogin.setOnClickListener {
            val email = etEmail.text.toString().trim()
            val password = etPassword.text.toString().trim()

            if (email.isEmpty() || password.isEmpty()) {
                Toast.makeText(this, "Please enter email and password", Toast.LENGTH_SHORT).show()
            } else {
                saveLoginSession(userType = "EMAIL_USER", userEmail = email)
                goToMainActivity()
            }
        }

        // Google Sign-In Click
        btnGoogle.setOnClickListener {
            saveLoginSession(userType = "GOOGLE_USER", userEmail = "google_user@gmail.com")
            goToMainActivity()
        }

        tvSignUp.setOnClickListener {
            Toast.makeText(this, "Sign up feature coming soon", Toast.LENGTH_SHORT).show()
        }

        tvForgotPassword.setOnClickListener {
            Toast.makeText(this, "Forgot password feature coming soon", Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveLoginSession(userType: String, userEmail: String) {
        sharedPreferences.edit().apply {
            putBoolean("is_logged_in", true)
            putString("user_type", userType)
            putString("user_email", userEmail)
            putLong("login_time", System.currentTimeMillis())
            apply()
        }
    }

    private fun goToMainActivity() {
        val intent = Intent(this, MainActivity::class.java)
        startActivity(intent)
        finish() // Login activity ko backstack se remove karega
    }
}