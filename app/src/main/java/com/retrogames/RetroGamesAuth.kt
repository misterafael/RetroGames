package com.retrogames

import com.google.android.gms.tasks.Task
import com.google.firebase.auth.AuthResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser

/**
 * Firebase Authentication entry points for the owner/admin flow.
 *
 * This class intentionally does not decide who is an administrator.
 * Firestore Security Rules remain the authority and validate the owner's UID.
 */
object RetroGamesAuth {
    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }

    fun currentUser(): FirebaseUser? = auth.currentUser

    fun isSignedIn(): Boolean = auth.currentUser != null

    fun isCurrentEmailVerified(): Boolean =
        auth.currentUser?.isEmailVerified == true

    // UI convenience check only; Firestore Rules remain the security boundary.
    fun isConfiguredOwner(): Boolean =
        auth.currentUser?.uid == "BACzp7P0sBaQ6uzhxaVsPUAsbw33"

    fun signIn(email: String, password: String): Task<AuthResult> =
        auth.signInWithEmailAndPassword(email.trim(), password)

    fun createAccount(email: String, password: String): Task<AuthResult> =
        auth.createUserWithEmailAndPassword(email.trim().lowercase(), password)

    fun sendVerificationEmail(): Task<Void> {
        val user = auth.currentUser
            ?: throw IllegalStateException("Entre na sua conta antes de solicitar a verificação.")
        return user.sendEmailVerification()
    }

    fun refreshCurrentUser(): Task<Void> {
        val user = auth.currentUser
            ?: throw IllegalStateException("Nenhuma conta está conectada.")
        return user.reload()
    }

    fun signOut() {
        auth.signOut()
    }

    fun addAuthStateListener(listener: FirebaseAuth.AuthStateListener) {
        auth.addAuthStateListener(listener)
    }

    fun removeAuthStateListener(listener: FirebaseAuth.AuthStateListener) {
        auth.removeAuthStateListener(listener)
    }
}
