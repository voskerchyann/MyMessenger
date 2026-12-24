
package com.example.mymessenger

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.CustomCredential
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import io.github.jan.supabase.auth.auth

import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.providers.Google
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put


class MainActivity : AppCompatActivity() {

    private lateinit var edtName: EditText
    private lateinit var edtSurname: EditText
    private lateinit var edtEmail: EditText
    private lateinit var edtPassword: EditText

    private lateinit var nameLayout: View
    private lateinit var surnameLayout: View

    private lateinit var btnLogin: Button
    private lateinit var btnSwitchMode: Button
    private lateinit var btnGoogle: Button

    private lateinit var txtTitle: TextView
    private lateinit var txtDescription: TextView
    private lateinit var btnForgotPassword: Button

    private var isRegisterMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        lifecycleScope.launch {
            SupabaseClient.client.auth.awaitInitialization()

            val user = SupabaseClient.client.auth.currentUserOrNull()

            if (user != null) {
                startActivity(
                    Intent(this@MainActivity, ChatActivity::class.java)
                )
                finish()
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())

            v.setPadding(
                systemBars.left,
                systemBars.top,
                systemBars.right,
                systemBars.bottom
            )

            insets
        }

        edtName = findViewById(R.id.edtName)
        edtSurname = findViewById(R.id.edtSurname)
        edtEmail = findViewById(R.id.edtEmail)
        edtPassword = findViewById(R.id.edtPassword)

        nameLayout = findViewById(R.id.nameLayout)
        surnameLayout = findViewById(R.id.surnameLayout)

        btnLogin = findViewById(R.id.btnLogin)
        btnSwitchMode = findViewById(R.id.btnSwitchMode)
        btnGoogle = findViewById(R.id.btnGoogle)
        btnForgotPassword = findViewById(R.id.btnForgotPassword)


        txtTitle = findViewById(R.id.txtTitle)
        txtDescription = findViewById(R.id.txtDescription)

        btnSwitchMode.setOnClickListener {

            isRegisterMode = !isRegisterMode

            if (isRegisterMode) {

                txtTitle.text = "Create account"
                txtDescription.text = "Join MyMessenger today"

                nameLayout.visibility = View.VISIBLE
                surnameLayout.visibility = View.VISIBLE
                btnForgotPassword.visibility= View.GONE

                edtEmail.setText("")
                edtPassword.setText("")

                btnLogin.text = "Sign Up"
                btnSwitchMode.text = "Already have an account? Sign In"

            } else {
                btnForgotPassword.visibility= View.VISIBLE
                txtTitle.text = "Welcome !"
                surnameLayout.visibility = View.GONE
                nameLayout.visibility = View.GONE
                txtDescription.text="Sign in to continue"

                btnLogin.text = "Sign In"
                btnSwitchMode.text = "Create an account"
            }
        }

        btnLogin.setOnClickListener {

            val name = edtName.text.toString().trim()
            val surname = edtSurname.text.toString().trim()
            val email = edtEmail.text.toString().trim()
            val password = edtPassword.text.toString()

            if (email.isEmpty() || password.isEmpty()) {
                Toast.makeText(
                    this,
                    "Fill in all fields",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            if (isRegisterMode && (name.isEmpty() || surname.isEmpty())) {
                Toast.makeText(
                    this,
                    "Enter your first name and surname",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            if (password.length < 6) {
                Toast.makeText(
                    this,
                    "Password must contain at least 6 characters",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            lifecycleScope.launch {

                btnLogin.isEnabled = false

                try {

                    if (isRegisterMode) {

                        SupabaseClient.client.auth.signUpWith(Email) {

                            this.email = email
                            this.password = password

                            data = buildJsonObject {
                                put("display_name", "$name $surname")
                            }
                        }

                        Toast.makeText(
                            this@MainActivity,
                            "Registration successful!",
                            Toast.LENGTH_LONG
                        ).show()

                        val intent = Intent(
                            this@MainActivity,
                            ChatActivity::class.java
                        )

                        startActivity(intent)
                        finish()

                    } else {

                        SupabaseClient.client.auth.signInWith(Email) {

                            this.email = email
                            this.password = password
                        }

                        Toast.makeText(
                            this@MainActivity,
                            "Login successful!",
                            Toast.LENGTH_SHORT
                        ).show()

                        val intent = Intent(
                            this@MainActivity,
                            ChatActivity::class.java
                        )

                        startActivity(intent)
                        finish()
                    }

                } catch (e: Exception) {

                    Toast.makeText(
                        this@MainActivity,
                        e.message ?: "Something went wrong",
                        Toast.LENGTH_LONG
                    ).show()

                } finally {

                    btnLogin.isEnabled = true
                }
            }
        }

        btnForgotPassword.setOnClickListener {

            val email = edtEmail.text.toString().trim()

            if (email.isEmpty() || !email.contains("@")) {
                Toast.makeText(
                    this,
                    "Enter a valid email address",
                    Toast.LENGTH_SHORT
                ).show()

                return@setOnClickListener
            }

            lifecycleScope.launch {

                btnForgotPassword.isEnabled = false

                try {

                    SupabaseClient.client.auth.resetPasswordForEmail(
                        email = email
                    )

                    Toast.makeText(
                        this@MainActivity,
                        "Recovery email sent. Check your inbox.",
                        Toast.LENGTH_LONG
                    ).show()

                } catch (e: Exception) {

                    Toast.makeText(
                        this@MainActivity,
                        e.message ?: "Could not send recovery email",
                        Toast.LENGTH_LONG
                    ).show()

                } finally {
                    btnForgotPassword.isEnabled = true
                }
            }
        }

        btnGoogle.setOnClickListener {
            signInWithGoogle()
        }
    }

    private fun signInWithGoogle() {

        lifecycleScope.launch {

            btnGoogle.isEnabled = false

            try {

                val credentialManager =
                    CredentialManager.create(this@MainActivity)

                val googleIdOption = GetGoogleIdOption.Builder()
                    .setServerClientId(
                        getString(R.string.google_web_client_id)
                    )
                    .setFilterByAuthorizedAccounts(false)
                    .setAutoSelectEnabled(false)
                    .build()

                val request = GetCredentialRequest.Builder()
                    .addCredentialOption(googleIdOption)
                    .build()

                val result = credentialManager.getCredential(
                    context = this@MainActivity,
                    request = request
                )

                val credential = result.credential

                if (
                    credential is CustomCredential &&
                    credential.type ==
                    GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {

                    val googleCredential =
                        GoogleIdTokenCredential.createFrom(credential.data)

                    SupabaseClient.client.auth.signInWith(IDToken) {

                        idToken = googleCredential.idToken
                        provider = Google
                    }

                    Toast.makeText(
                        this@MainActivity,
                        "Google login successful!",
                        Toast.LENGTH_SHORT
                    ).show()

                    val intent = Intent(
                        this@MainActivity,
                        ChatActivity::class.java
                    )

                    startActivity(intent)
                    finish()

                } else {

                    Toast.makeText(
                        this@MainActivity,
                        "Google account not found",
                        Toast.LENGTH_SHORT
                    ).show()
                }

            } catch (e: Exception) {

                Toast.makeText(
                    this@MainActivity,
                    e.message ?: "Google sign-in failed",
                    Toast.LENGTH_LONG
                ).show()

            } finally {

                btnGoogle.isEnabled = true
            }
        }
    }
}
