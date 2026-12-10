const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { defineString } = require("firebase-functions/params");
const { onCall, HttpsError } = require("firebase-functions/v2/https");

initializeApp();

const db = getFirestore();
const ownerEmail = defineString("RETROGAMES_OWNER_EMAIL");
const inviteContinueUrl = defineString("RETROGAMES_INVITE_CONTINUE_URL");
const mailFrom = defineString("RETROGAMES_MAIL_FROM");

function requireVerifiedUser(request) {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Entre na sua conta para continuar.");
  }
  if (request.auth.token.email_verified !== true || !request.auth.token.email) {
    throw new HttpsError("permission-denied", "Confirme o e-mail da sua conta.");
  }
  return {
    uid: request.auth.uid,
    email: String(request.auth.token.email).trim().toLowerCase()
  };
}

function requireOwner(request) {
  const user = requireVerifiedUser(request);
  const configuredOwner = String(ownerEmail.value() || "").trim().toLowerCase();
  if (!configuredOwner || user.email !== configuredOwner) {
    throw new HttpsError("permission-denied", "Somente o administrador principal pode executar esta ação.");
  }
  return user;
}

function requireInvitationId(data) {
  const id = String(data && data.invitationId || "").trim();
  if (!id || id.length > 128) {
    throw new HttpsError("invalid-argument", "Convite inválido.");
  }
  return id;
}

// Registra um convite pendente de aceite. O envio do e-mail com link
// de autenticação será conectado ao provedor de e-mail na etapa de interface.
exports.createBetaInvite = onCall(async (request) => {
  requireOwner(request);
  const email = String(request.data && request.data.email || "").trim().toLowerCase();
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || email.length > 254) {
    throw new HttpsError("invalid-argument", "Informe um e-mail válido.");
  }

  const existing = await db.collection("betaInvitations")
    .where("email", "==", email)
    .where("status", "in", ["invited", "pending", "approved"])
    .limit(1).get();

  if (!existing.empty) {
    throw new HttpsError("already-exists", "Já existe um convite ou acesso ativo para este e-mail.");
  }

  const continueUrl = String(inviteContinueUrl.value() || "").trim();
  const from = String(mailFrom.value() || "").trim();
  if (!continueUrl || !/^https:\/\//i.test(continueUrl) || !from) {
    throw new HttpsError(
      "failed-precondition",
      "Configure RETROGAMES_INVITE_CONTINUE_URL e RETROGAMES_MAIL_FROM antes de enviar convites."
    );
  }

  const invitation = await db.collection("betaInvitations").add({
    email,
    status: "invited",
    invitedBy: request.auth.uid,
    createdAt: FieldValue.serverTimestamp(),
    requestedBy: null,
    requestedAt: null,
    reviewedBy: null,
    reviewedAt: null
  });

  try {
    const actionLink = await getAuth().generateSignInWithEmailLink(email, {
      url: new URL(`?invitationId=${encodeURIComponent(invitation.id)}`, continueUrl).toString(),
      handleCodeInApp: true,
      android: {
        packageName: "com.retrogames",
        installApp: true,
        minimumVersion: "1"
      }
    });
    const safeLink = actionLink.replace(/&/g, "&amp;").replace(/"/g, "&quot;");
    await db.collection("mail").add({
      to: [email],
      from,
      message: {
        subject: "Seu convite para testar o RetroGames",
        text: `Você recebeu um convite para participar dos testes administrativos do RetroGames. Abra este link, entre com o e-mail convidado e solicite autorização do administrador principal: ${actionLink} O convite não libera acesso automaticamente.`,
        html: `<p>Você recebeu um convite para participar dos testes administrativos do RetroGames.</p><p><a href="${safeLink}">Abrir convite do RetroGames</a></p><p>Depois de confirmar seu e-mail, solicite autorização. O convite não libera acesso automaticamente.</p>`
      }
    });
  } catch (error) {
    await invitation.ref.update({
      status: "email_failed",
      emailError: String(error && error.message || error).slice(0, 300)
    });
    throw new HttpsError("internal", "Não foi possível enviar o convite por e-mail. Verifique a configuração de envio.");
  }

  return { invitationId: invitation.id, status: "invited", emailQueued: true };
});

// O link/convite não concede acesso. A pessoa precisa entrar com o mesmo
// e-mail verificado e solicitar aprovação explicitamente.
exports.requestBetaAccess = onCall(async (request) => {
  const user = requireVerifiedUser(request);
  const invitationId = requireInvitationId(request.data);
  const ref = db.collection("betaInvitations").doc(invitationId);

  await db.runTransaction(async (transaction) => {
    const snapshot = await transaction.get(ref);
    if (!snapshot.exists) {
      throw new HttpsError("not-found", "Convite não encontrado.");
    }
    const invitation = snapshot.data();
    if (invitation.email !== user.email) {
      throw new HttpsError("permission-denied", "Este convite foi enviado para outro e-mail.");
    }
    if (invitation.status !== "invited") {
      throw new HttpsError("failed-precondition", "Este convite não está aguardando uma solicitação.");
    }
    transaction.update(ref, {
      status: "pending",
      requestedBy: user.uid,
      requestedAt: FieldValue.serverTimestamp()
    });
  });

  return { status: "pending" };
});

exports.approveBetaAccess = onCall(async (request) => {
  const owner = requireOwner(request);
  const invitationId = requireInvitationId(request.data);
  const ref = db.collection("betaInvitations").doc(invitationId);

  const approvedUser = await db.runTransaction(async (transaction) => {
    const snapshot = await transaction.get(ref);
    if (!snapshot.exists || snapshot.data().status !== "pending") {
      throw new HttpsError("failed-precondition", "A solicitação não está pendente.");
    }
    const invitation = snapshot.data();
    if (!invitation.requestedBy) {
      throw new HttpsError("failed-precondition", "A solicitação não possui uma conta vinculada.");
    }
    const userRecord = await getAuth().getUser(invitation.requestedBy);
    if (!userRecord.email || userRecord.email.toLowerCase() !== invitation.email ||
        userRecord.emailVerified !== true) {
      throw new HttpsError("permission-denied", "A conta não corresponde ao e-mail verificado do convite.");
    }

    transaction.update(ref, {
      status: "approved",
      reviewedBy: owner.uid,
      reviewedAt: FieldValue.serverTimestamp()
    });
    transaction.set(db.collection("betaAccess").doc(userRecord.uid), {
      email: invitation.email,
      status: "approved",
      invitationId,
      approvedBy: owner.uid,
      approvedAt: FieldValue.serverTimestamp()
    });
    return userRecord;
  });

  const claims = { ...(approvedUser.customClaims || {}), betaAdmin: true };
  await getAuth().setCustomUserClaims(approvedUser.uid, claims);
  return { status: "approved" };
});

exports.rejectBetaAccess = onCall(async (request) => {
  const owner = requireOwner(request);
  const invitationId = requireInvitationId(request.data);
  const ref = db.collection("betaInvitations").doc(invitationId);

  await db.runTransaction(async (transaction) => {
    const snapshot = await transaction.get(ref);
    if (!snapshot.exists || snapshot.data().status !== "pending") {
      throw new HttpsError("failed-precondition", "A solicitação não está pendente.");
    }
    transaction.update(ref, {
      status: "rejected",
      reviewedBy: owner.uid,
      reviewedAt: FieldValue.serverTimestamp()
    });
  });
  return { status: "rejected" };
});

exports.revokeBetaAccess = onCall(async (request) => {
  const owner = requireOwner(request);
  const invitationId = requireInvitationId(request.data);
  const ref = db.collection("betaInvitations").doc(invitationId);

  const uid = await db.runTransaction(async (transaction) => {
    const snapshot = await transaction.get(ref);
    if (!snapshot.exists || snapshot.data().status !== "approved") {
      throw new HttpsError("failed-precondition", "Não há acesso aprovado para revogar.");
    }
    const invitation = snapshot.data();
    if (!invitation.requestedBy) {
      throw new HttpsError("failed-precondition", "O convite não está associado a uma conta.");
    }
    transaction.update(ref, {
      status: "revoked",
      reviewedBy: owner.uid,
      reviewedAt: FieldValue.serverTimestamp()
    });
    transaction.set(db.collection("betaAccess").doc(invitation.requestedBy), {
      email: invitation.email,
      status: "revoked",
      invitationId,
      revokedBy: owner.uid,
      revokedAt: FieldValue.serverTimestamp()
    });
    return invitation.requestedBy;
  });

  const userRecord = await getAuth().getUser(uid);
  const claims = { ...(userRecord.customClaims || {}), betaAdmin: false };
  await getAuth().setCustomUserClaims(uid, claims);
  return { status: "revoked" };
});
