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

/**
 * Reusable administrator sign-in screen.
 * It is intentionally separate from the public game-search screen.
 * The caller must only grant admin navigation after [onVerifiedOwner] is called.
 */
@Composable
fun AdminLoginScreen(
    onVerifiedOwner: () -> Unit,
    onOpenBetaRequest: () -> Unit,
    onBack: () -> Unit
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var verificationPending by remember { mutableStateOf(false) }

    fun checkVerifiedOwner() {
        val user = RetroGamesAuth.currentUser()
        if (user == null) {
            message = "Entre com seu e-mail e senha."
            return
        }
        loading = true
        user.reload().addOnCompleteListener { task ->
            loading = false
            if (!task.isSuccessful) {
                message = task.exception?.localizedMessage ?: "Não foi possível atualizar a conta."
            } else if (!RetroGamesAuth.isConfiguredOwner()) {
                message = "Esta conta não é a conta proprietária autorizada."
            } else if (RetroGamesAuth.isCurrentEmailVerified()) {
                message = ""
                onVerifiedOwner()
            } else {
                verificationPending = true
                message = "Seu e-mail ainda não foi verificado. Abra a mensagem enviada para sua caixa de entrada e depois toque em Já verifiquei."
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text("RETROGAMES", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(12.dp))
            Text("Acesso do administrador", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text("Entre com a conta autorizada. Jogadores não precisam fazer login para pesquisar ou jogar.")
            Spacer(Modifier.height(22.dp))

            OutlinedTextField(
                value = email,
                onValueChange = { email = it; message = "" },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("E-mail") },
                enabled = !loading
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it; message = "" },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("Senha") },
                visualTransformation = PasswordVisualTransformation(),
                enabled = !loading
            )
            Spacer(Modifier.height(18.dp))

            Button(
                onClick = {
                    if (email.isBlank() || password.isBlank()) {
                        message = "Informe seu e-mail e sua senha."
                    } else {
                        loading = true
                        message = ""
                        RetroGamesAuth.signIn(email, password).addOnCompleteListener { task ->
                            loading = false
                            if (!task.isSuccessful) {
                                message = task.exception?.localizedMessage
                                    ?: "Não foi possível entrar. Confira os dados."
                            } else {
                                checkVerifiedOwner()
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !loading
            ) { Text("Entrar") }

            if (verificationPending) {
                TextButton(
                    onClick = {
                        val user = RetroGamesAuth.currentUser()
                        if (user == null) {
                            message = "Entre novamente para solicitar a verificação."
                        } else {
                            loading = true
                            user.sendEmailVerification().addOnCompleteListener { task ->
                                loading = false
                                message = if (task.isSuccessful) {
                                    "E-mail de verificação enviado. Confira também a pasta de spam."
                                } else {
                                    task.exception?.localizedMessage ?: "Não foi possível enviar o e-mail."
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loading
                ) { Text("Enviar e-mail de verificação novamente") }

                TextButton(
                    onClick = { checkVerifiedOwner() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !loading
                ) { Text("Já verifiquei meu e-mail") }
            }

            if (loading) {
                Spacer(Modifier.height(12.dp))
                CircularProgressIndicator()
            }
            if (message.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(message, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = onOpenBetaRequest, enabled = !loading) { Text("Tenho um convite para o beta") }
            TextButton(onClick = onBack, enabled = !loading) { Text("Voltar") }
        }
    }
}
