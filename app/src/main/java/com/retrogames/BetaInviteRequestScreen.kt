package com.retrogames

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore

@Composable
fun BetaInviteRequestScreen(onBack: () -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var verificationSent by remember { mutableStateOf(false) }
    var signedIn by remember { mutableStateOf(false) }

    fun sendVerification() {
        val user = RetroGamesAuth.currentUser()
        if (user == null) {
            message = "Entre ou crie sua conta primeiro."
            return
        }
        loading = true
        user.sendEmailVerification().addOnCompleteListener { task ->
            loading = false
            if (task.isSuccessful) {
                verificationSent = true
                signedIn = true
                message = "Enviamos um link de verificação. Abra seu e-mail e depois volte aqui."
            } else {
                message = task.exception?.localizedMessage ?: "Não foi possível enviar a verificação."
            }
        }
    }

    fun authenticate(create: Boolean) {
        val cleanEmail = email.trim().lowercase()
        val cleanCode = inviteCode.trim()
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches() ||
            password.length < 6 || cleanCode.isBlank()) {
            message = "Informe e-mail válido, senha com pelo menos 6 caracteres e código do convite."
            return
        }
        loading = true
        message = ""
        val task = if (create) RetroGamesAuth.createAccount(cleanEmail, password)
                   else RetroGamesAuth.signIn(cleanEmail, password)
        task.addOnCompleteListener { result ->
            if (!result.isSuccessful) {
                loading = false
                message = result.exception?.localizedMessage ?: "Não foi possível acessar a conta."
            } else {
                val user = RetroGamesAuth.currentUser()
                if (user?.isEmailVerified == true) {
                    signedIn = true
                    verificationSent = true
                    loading = false
                    message = "Conta verificada. Você já pode enviar sua solicitação."
                } else {
                    sendVerification()
                }
            }
        }
    }

    fun submitRequest() {
        val user = RetroGamesAuth.currentUser()
        val code = inviteCode.trim()
        if (user == null) {
            message = "Entre ou crie sua conta primeiro."
            return
        }
        if (!user.isEmailVerified) {
            message = "Verifique seu e-mail antes de solicitar acesso."
            return
        }
        if (code.isBlank()) {
            message = "Informe o código do convite."
            return
        }
        loading = true
        message = ""
        val request = mapOf(
            "inviteId" to code,
            "email" to user.email.orEmpty().lowercase(),
            "status" to "pending",
            "requestedAt" to FieldValue.serverTimestamp()
        )
        FirebaseFirestore.getInstance().collection("betaRequests")
            .document(user.uid).set(request)
            .addOnCompleteListener { task ->
                loading = false
                message = if (task.isSuccessful) {
                    "Solicitação enviada. O proprietário precisa aprovar seu acesso; o convite sozinho não libera o beta."
                } else {
                    "Não foi possível enviar. Confira se o código pertence a este e-mail e se o convite ainda está válido. Detalhe: ${task.exception?.localizedMessage ?: "acesso negado"}"
                }
            }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text("RETROGAMES", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(12.dp))
            Text("Solicitar acesso beta", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text("Use o mesmo e-mail que recebeu o convite. Depois de verificar sua conta, envie a solicitação. O acesso só será liberado quando o proprietário aprovar.")
            Spacer(Modifier.height(18.dp))
            OutlinedTextField(
                value = email, onValueChange = { email = it; message = "" },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("E-mail do convite") }, enabled = !loading && !signedIn
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it; message = "" },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Senha (mínimo 6 caracteres)") },
                visualTransformation = PasswordVisualTransformation(), enabled = !loading && !signedIn
            )
            OutlinedTextField(
                value = inviteCode, onValueChange = { inviteCode = it.trim(); message = "" },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Código do convite") }, enabled = !loading
            )
            Spacer(Modifier.height(14.dp))
            if (!signedIn) {
                Button(onClick = { authenticate(true) }, modifier = Modifier.fillMaxWidth(), enabled = !loading) {
                    Text("Criar conta e verificar e-mail")
                }
                TextButton(onClick = { authenticate(false) }, modifier = Modifier.fillMaxWidth(), enabled = !loading) {
                    Text("Já tenho conta: entrar")
                }
            } else {
                if (verificationSent) {
                    TextButton(onClick = { sendVerification() }, modifier = Modifier.fillMaxWidth(), enabled = !loading) {
                        Text("Enviar verificação novamente")
                    }
                    TextButton(
                        onClick = {
                            loading = true
                            RetroGamesAuth.refreshCurrentUser().addOnCompleteListener { result ->
                                loading = false
                                if (result.isSuccessful && RetroGamesAuth.isCurrentEmailVerified()) {
                                    message = "E-mail verificado. Agora envie sua solicitação."
                                } else {
                                    message = "A verificação ainda não foi confirmada. Abra o link recebido e tente novamente."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(), enabled = !loading
                    ) { Text("Já verifiquei meu e-mail") }
                    Button(
                        onClick = { submitRequest() }, modifier = Modifier.fillMaxWidth(),
                        enabled = !loading && RetroGamesAuth.isCurrentEmailVerified() && inviteCode.isNotBlank()
                    ) { Text("Enviar solicitação de acesso") }
                }
            }
            if (loading) {
                Spacer(Modifier.height(12.dp))
                CircularProgressIndicator()
            }
            if (message.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(message, color = MaterialTheme.colorScheme.secondary)
            }
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onBack, enabled = !loading) { Text("Voltar") }
        }
    }
}
