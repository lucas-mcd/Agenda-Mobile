package br.app.nyx.presentation

import android.app.KeyguardManager
import android.os.Build
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.*
import androidx.biometric.BiometricManager.Authenticators.*
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

abstract class SecureActivity : FragmentActivity() {
    private var afterPin: (() -> Unit)? = null
    private val pin =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val callback = afterPin
            afterPin = null
            if (r.resultCode == RESULT_OK) callback?.invoke()
        }

    @Suppress("DEPRECATION")
    private fun credential(success: () -> Unit) {
        val intent =
            getSystemService(KeyguardManager::class.java)
                .createConfirmDeviceCredentialIntent("Cereon Agenda", "Confirme o bloqueio do aparelho")
        if (intent != null) {
            afterPin = success
            pin.launch(intent)
        } else toast("Configure uma biometria ou um bloqueio de tela nos ajustes do aparelho.")
    }

    fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    fun authenticate(success: () -> Unit) {
        val modes =
            if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_STRONG or DEVICE_CREDENTIAL
            else BIOMETRIC_STRONG
        if (
            BiometricManager.from(this).canAuthenticate(modes) != BiometricManager.BIOMETRIC_SUCCESS
        ) {
            credential(success)
            return
        }
        val prompt =
            BiometricPrompt(
                this,
                ContextCompat.getMainExecutor(this),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        result: BiometricPrompt.AuthenticationResult
                    ) {
                        success()
                    }

                    override fun onAuthenticationError(code: Int, msg: CharSequence) {
                        if (
                            code == BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                                Build.VERSION.SDK_INT < 30
                        )
                            credential(success)
                        else toast(msg.toString())
                    }
                },
            )
        val info =
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Abrir cofre Cereon")
                .setSubtitle("Confirme sua identidade")
                .setAllowedAuthenticators(modes)
        if (Build.VERSION.SDK_INT < 30) info.setNegativeButtonText("Usar PIN ou senha")
        prompt.authenticate(info.build())
    }
}
