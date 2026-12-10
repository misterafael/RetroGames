package com.retrogames

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions

private data class BetaInvitationRow(
    val id: String,
    val email: String,
    val status: String
)

private data class BetaTestRelease(
    val tagName: String,
    val versionName: String,
    val notes: String,
    val assetName: String,
    val assetDigest: String
)

@Composable
internal fun BetaAdminScreen(onBack: () -> Unit) {
    val auth = remember { FirebaseAuth.getInstance() }
    val db = remember { FirebaseFirestore.getInstance() }
    val functions = remember { FirebaseFunctions.getInstance() }
    var email by remember { mutableStateOf("trock.rafael@gmail.com") }
    var password by remember { mutableStateOf("") }
    var inviteEmail by remember { mutableStateOf("") }
    var signedIn by remember { mutableStateOf(auth.currentUser != null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Área restrita da versão de teste.") }
    var latestTestRelease by remember { mutableStateOf<BetaTestRelease?>(null) }
    var loadingTestRelease by remember { mutableStateOf(false) }
    var publishingTestRelease by remember { mutableStateOf(false) }
    var publishQueued by remember { mutableStateOf(false) }
    var confirmPublish by remember { mutableStateOf(false) }
    var publishMessage by remember { mutableStateOf("") }
    val invitations = remember { mutableStateListOf<BetaInvitationRow>() }

    fun loadLatestTestRelease() {
        loadingTestRelease = true
        functions.getHttpsCallable("getInstalledTestRelease").call(mapOf("versionCode" to BuildConfig.VERSION_CODE))
            .addOnCompleteListener { task ->
                loadingTestRelease = false
                if (task.isSuccessful) {
                    val payload = task.result?.getData() as? Map<*, *>
                    val release = payload?.get("release") as? Map<*, *>
                    latestTestRelease = release?.let {
                        BetaTestRelease(
                            tagName = it["tagName"]?.toString().orEmpty(),
                            versionName = it["versionName"]?.toString().orEmpty(),
                            notes = it["notes"]?.toString().orEmpty(),
                            assetName = it["assetName"]?.toString().orEmpty(),
                            assetDigest = it["assetDigest"]?.toString().orEmpty()
                        )
                    }
                    if (latestTestRelease == null) {
                        publishMessage = "A versão instalada não está disponível como teste para publicação."
                    }
                } else {
                    publishMessage = "Não foi possível consultar a versão de teste. Verifique a implantação do Firebase."
                }
            }
    }

    LaunchedEffect(signedIn) {
        if (signedIn && BuildConfig.BUILD_TYPE == "release") loadLatestTestRelease()
        else if (signedIn) publishMessage = "A publicação só pode ser feita pela versão de teste assinada."
        val user = auth.currentUser
        if (signedIn && user != null) {
            user.reload().addOnCompleteListener { result ->
                val current = auth.currentUser
                if (!result.isSuccessful || current?.isEmailVerified != true ||
                    current.email?.equals("trock.rafael@gmail.com", ignoreCase = true) != true) {
                    auth.signOut()
                    signedIn = false
                    message = "Acesso restrito ao administrador principal com e-mail verificado."
                }
            }
        }
    }

    DisposableEffect(signedIn) {
        val user = auth.currentUser
        if (signedIn && user?.isEmailVerified == true &&
            user.email?.equals("trock.rafael@gmail.com", ignoreCase = true) == true) {
            val registration = db.collection("betaInvitations")
                .whereIn("status", listOf("pending", "approved"))
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        message = "Não foi possível carregar as solicitações: ${error.localizedMessage}"
                    } else {
                        invitations.clear()
                        snapshot?.documents?.forEach { document ->
                            invitations.add(
                                BetaInvitationRow(
                                    id = document.id,
                                    email = document.getString("email").orEmpty(),
                                    status = document.getString("status").orEmpty()
                                )
                            )
                        }
                    }
                }
            onDispose { registration.remove() }
        } else {
            onDispose { }
        }
    }

    Surface(Modifier.fillMaxSize(), color = Color(0xFF10131C)) {
        LazyColumn(
            Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("ADMINISTRAÇÃO — TESTE", color = Color(0xFF72E0B5), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onBack) { Text("Voltar") }
                }
                Text("Esta área existe somente no canal de teste.", color = Color.LightGray)
            }
            if (!signedIn) {
                item {
                    OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), label = { Text("E-mail do administrador") }, singleLine = true)
                    OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth(), label = { Text("Senha") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    Button(
                        enabled = !busy && email.isNotBlank() && password.isNotBlank(),
                        onClick = {
                            busy = true
                            auth.signInWithEmailAndPassword(email.trim(), password)
                                .addOnCompleteListener { task ->
                                    busy = false
                                    val user = auth.currentUser
                                    if (task.isSuccessful && user?.isEmailVerified == true &&
                                        user.email?.equals("trock.rafael@gmail.com", ignoreCase = true) == true) {
                                        signedIn = true
                                        message = "Administrador autenticado."
                                    } else {
                                        auth.signOut()
                                        signedIn = false
                                        message = "Não autorizado. Use a conta principal verificada."
                                    }
                                }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (busy) "Entrando..." else "Entrar como administrador") }
                }
            } else {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text("PUBLICAR VERSÃO PÚBLICA", color = Color(0xFF72E0B5), style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Publique exatamente o APK de teste instalado neste aparelho. O sistema não escolherá uma versão anterior ou posterior, nem recompilará ou substituirá o arquivo.",
                                color = Color.LightGray
                            )
                            if (BuildConfig.BUILD_TYPE != "release") {
                                Text("A publicação fica disponível somente na versão de teste assinada, não na compilação de desenvolvimento.", color = Color(0xFFFFC857))
                            } else if (loadingTestRelease) {
                                Text("Consultando a versão de teste instalada neste aparelho...", color = Color.LightGray)
                            } else {
                                val release = latestTestRelease
                                if (release != null) {
                                    Text("Versão instalada e testada: ${release.versionName} (${release.tagName})", color = Color.White)
                                    Text("Arquivo: ${release.assetName}", color = Color.LightGray)
                                    if (release.assetDigest.isNotBlank()) {
                                        Text("SHA-256: ${release.assetDigest}", color = Color.LightGray)
                                    } else {
                                        Text("SHA-256 indisponível. A publicação fica bloqueada para proteger o APK testado.", color = Color(0xFFFFC857))
                                    }
                                    if (release.notes.isNotBlank()) {
                                        Text(release.notes.take(500), color = Color.LightGray)
                                    }
                                    Button(
                                        enabled = !busy && !publishingTestRelease && !publishQueued && release.assetDigest.startsWith("sha256:"),
                                        onClick = { confirmPublish = true },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(if (publishingTestRelease) "Iniciando publicação..." else "Publicar versão pública")
                                    }
                                    if (confirmPublish) {
                                        AlertDialog(
                                            onDismissRequest = { if (!publishingTestRelease) confirmPublish = false },
                                            title = { Text("Confirmar publicação") },
                                            text = {
                                                Text("Você vai liberar a versão ${release.versionName} (${release.tagName}) para todos os usuários públicos. O mesmo APK testado será publicado, sem recompilação. Deseja continuar?")
                                            },
                                            confirmButton = {
                                                TextButton(
                                                    enabled = !publishingTestRelease,
                                                    onClick = {
                                                        confirmPublish = false
                                                        publishingTestRelease = true
                                                        publishMessage = "Publicando a versão testada..."
                                                        functions.getHttpsCallable("publishTestRelease")
                                                            .call(mapOf("tagName" to release.tagName, "versionCode" to BuildConfig.VERSION_CODE, "assetDigest" to release.assetDigest))
                                                            .addOnCompleteListener { task ->
                                                                publishingTestRelease = false
                                                                if (task.isSuccessful) {
                                                                    val result = task.result?.getData() as? Map<*, *>
                                                                    val status = result?.get("status")?.toString()
                                                                    publishMessage = if (status == "queued") {
                                                                        publishQueued = true
                                                                        "Solicitação enviada ao GitHub Actions. A versão pública só será liberada após a validação do APK e a conclusão do fluxo."
                                                                    } else {
                                                                        "O GitHub recebeu uma resposta inesperada. Confira o histórico do GitHub Actions antes de tentar novamente."
                                                                    }
                                                                } else {
                                                                    publishMessage = "Não foi possível publicar: ${task.exception?.localizedMessage ?: "verifique o Firebase"}"
                                                                }
                                                            }
                                                    }
                                                ) { Text("Confirmar publicação") }
                                            },
                                            dismissButton = {
                                                TextButton(
                                                    enabled = !publishingTestRelease,
                                                    onClick = { confirmPublish = false }
                                                ) { Text("Cancelar") }
                                            }
                                        )
                                    }
                                } else {
                                    Text("A versão instalada não está disponível como teste para publicação.", color = Color.LightGray)
                                }
                            }
                            TextButton(
                                enabled = !loadingTestRelease && !publishingTestRelease,
                                onClick = {
                                    publishQueued = false
                                    loadLatestTestRelease()
                                }
                            ) { Text("Atualizar versão instalada") }
                            if (publishQueued) {
                                Text("Publicação em andamento no GitHub Actions. Aguarde a confirmação antes de tentar novamente.", color = Color(0xFFFFC857))
                            }
                            if (publishMessage.isNotBlank()) {
                                Text(publishMessage, color = Color(0xFFFFC857))
                            }
                        }
                    }
                }
                item {
                    Text("CONVITES DE ADMINISTRADORES DE TESTE", color = Color.White, style = MaterialTheme.typography.titleSmall)
                }
                item {
                    Text("Enviar convite por e-mail", color = Color.White, style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(inviteEmail, { inviteEmail = it }, Modifier.fillMaxWidth(), label = { Text("E-mail do convidado") }, singleLine = true)
                    Button(
                        enabled = !busy && inviteEmail.isNotBlank(),
                        onClick = {
                            busy = true
                            functions.getHttpsCallable("createBetaInvite")
                                .call(mapOf("email" to inviteEmail.trim()))
                                .addOnCompleteListener { task ->
                                    busy = false
                                    if (task.isSuccessful) {
                                        inviteEmail = ""
                                        message = "Convite colocado na fila de envio. A pessoa ainda precisa solicitar aprovação."
                                    } else {
                                        message = "Falha ao criar convite: ${task.exception?.localizedMessage ?: "verifique o Firebase"}"
                                    }
                                }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Enviar convite") }
                }
                item {
                    Text("Solicitações e acessos", color = Color.White, style = MaterialTheme.typography.titleSmall)
                }
                items(invitations, key = { it.id }) { invitation ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2030))
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(invitation.email, color = Color.White)
                            Text("Estado: ${invitation.status}", color = Color(0xFF72E0B5))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (invitation.status == "pending") {
                                    Button(enabled = !busy, onClick = {
                                        busy = true
                                        functions.getHttpsCallable("approveBetaAccess").call(mapOf("invitationId" to invitation.id))
                                            .addOnCompleteListener { task ->
                                                busy = false
                                                message = if (task.isSuccessful) "Acesso autorizado." else "Falha ao autorizar: ${task.exception?.localizedMessage}"
                                            }
                                    }) { Text("Autorizar") }
                                    TextButton(enabled = !busy, onClick = {
                                        busy = true
                                        functions.getHttpsCallable("rejectBetaAccess").call(mapOf("invitationId" to invitation.id))
                                            .addOnCompleteListener { task ->
                                                busy = false
                                                message = if (task.isSuccessful) "Solicitação recusada." else "Falha ao recusar: ${task.exception?.localizedMessage}"
                                            }
                                    }) { Text("Recusar") }
                                } else if (invitation.status == "approved") {
                                    TextButton(enabled = !busy, onClick = {
                                        busy = true
                                        functions.getHttpsCallable("revokeBetaAccess").call(mapOf("invitationId" to invitation.id))
                                            .addOnCompleteListener { task ->
                                                busy = false
                                                message = if (task.isSuccessful) "Acesso revogado." else "Falha ao revogar: ${task.exception?.localizedMessage}"
                                            }
                                    }) { Text("Revogar acesso") }
                                }
                            }
                        }
                    }
                }
                item {
                    TextButton(onClick = { auth.signOut(); signedIn = false; password = "" }) {
                        Text("Sair da administração")
                    }
                }
            }
            item { Text(message, color = Color(0xFFFFC857)) }
        }
    }
}
