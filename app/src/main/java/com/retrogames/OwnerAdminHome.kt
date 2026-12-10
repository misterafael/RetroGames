package com.retrogames

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore

private data class BetaRequestItem(
    val uid: String,
    val email: String,
    val inviteId: String,
    val requestedAt: String
)

@Composable
fun OwnerAdminHome(onSignOut: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val db = remember { FirebaseFirestore.getInstance() }
    var inviteEmail by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var requests by remember { mutableStateOf<List<BetaRequestItem>>(emptyList()) }

    DisposableEffect(db) {
        val registration = db.collection("betaRequests")
            .whereEqualTo("status", "pending")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    message = "Não foi possível carregar solicitações: ${error.localizedMessage ?: "erro"}"
                } else {
                    requests = snapshot?.documents.orEmpty().map { doc ->
                        BetaRequestItem(
                            uid = doc.id,
                            email = doc.getString("email").orEmpty(),
                            inviteId = doc.getString("inviteId").orEmpty(),
                            requestedAt = doc.getTimestamp("requestedAt")?.toDate()?.toString().orEmpty()
                        )
                    }
                }
            }
        onDispose { registration.remove() }
    }

    fun createInvite() {
        val email = inviteEmail.trim().lowercase()
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            message = "Informe um endereço de e-mail válido."
            return
        }
        busy = true
        message = ""
        val inviteRef = db.collection("betaInvites").document()
        val inviteId = inviteRef.id
        val inviteData = mapOf(
            "email" to email,
            "status" to "invited",
            "createdAt" to FieldValue.serverTimestamp(),
            "createdBy" to (RetroGamesAuth.currentUser()?.uid ?: "")
        )
        inviteRef.set(inviteData).addOnCompleteListener { task ->
            busy = false
            if (!task.isSuccessful) {
                message = task.exception?.localizedMessage ?: "Não foi possível criar o convite."
                return@addOnCompleteListener
            }
            val subject = "Convite para testar o RetroGames"
            val body = "Você foi convidado para solicitar acesso ao beta do RetroGames.\n\nCódigo do convite: $inviteId\n\nAbra o aplicativo RetroGames e use esse código na solicitação de acesso beta. O convite não libera acesso automaticamente; o proprietário precisa aprovar a solicitação."
            val mailIntent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:$email?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}")
            }
            runCatching { context.startActivity(mailIntent) }
            inviteEmail = ""
            message = "Convite registrado. O aplicativo abriu seu e-mail para você enviar a mensagem. O envio não é automático."
        }
    }

    fun decide(request: BetaRequestItem, approve: Boolean) {
        busy = true
        message = ""
        val requestRef = db.collection("betaRequests").document(request.uid)
        val batch = db.batch()
        batch.update(requestRef, mapOf(
            "status" to if (approve) "approved" else "rejected",
            "reviewedAt" to FieldValue.serverTimestamp(),
            "reviewedBy" to (RetroGamesAuth.currentUser()?.uid ?: "")
        ))
        if (approve) {
            val adminRef = db.collection("betaAdmins").document(request.uid)
            batch.set(adminRef, mapOf(
                "uid" to request.uid,
                "email" to request.email,
                "inviteId" to request.inviteId,
                "status" to "approved",
                "approvedAt" to FieldValue.serverTimestamp(),
                "approvedBy" to (RetroGamesAuth.currentUser()?.uid ?: "")
            ))
        }
        batch.commit().addOnCompleteListener { task ->
            busy = false
            message = if (task.isSuccessful) {
                if (approve) "Solicitação aprovada. O acesso beta foi concedido." else "Solicitação rejeitada."
            } else {
                task.exception?.localizedMessage ?: "Não foi possível atualizar a solicitação."
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text("RETROGAMES · ADMINISTRAÇÃO", style = MaterialTheme.typography.titleMedium)
                Text("Convide pessoas e aprove cada solicitação antes de liberar o beta.")
            }
            item {
                OutlinedTextField(
                    value = inviteEmail,
                    onValueChange = { inviteEmail = it; message = "" },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("E-mail do convidado") },
                    enabled = !busy
                )
                Button(
                    onClick = { createInvite() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && inviteEmail.isNotBlank()
                ) { Text("Criar convite por e-mail") }
            }
            item {
                Text("Solicitações pendentes (${requests.size})", style = MaterialTheme.typography.titleMedium)
            }
            if (requests.isEmpty()) {
                item { Text("Nenhuma solicitação pendente.") }
            } else {
                items(requests, key = { it.uid }) { request ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(request.email, style = MaterialTheme.typography.titleSmall)
                            Text("Código: ${request.inviteId}", style = MaterialTheme.typography.bodySmall)
                            if (request.requestedAt.isNotBlank()) {
                                Text("Solicitado em: ${request.requestedAt}", style = MaterialTheme.typography.bodySmall)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { decide(request, true) }, enabled = !busy) { Text("Aprovar") }
                                TextButton(onClick = { decide(request, false) }, enabled = !busy) { Text("Rejeitar") }
                            }
                        }
                    }
                }
            }
            if (busy) item { CircularProgressIndicator() }
            if (message.isNotBlank()) item { Text(message, color = MaterialTheme.colorScheme.secondary) }
            item {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Voltar") }
                TextButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Sair da conta administrativa") }
            }
        }
    }
}
