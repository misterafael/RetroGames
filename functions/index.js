const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { defineString, defineSecret } = require("firebase-functions/params");
const { onCall, HttpsError } = require("firebase-functions/v2/https");

initializeApp();

const db = getFirestore();
const ownerEmail = defineString("RETROGAMES_OWNER_EMAIL");
const inviteContinueUrl = defineString("RETROGAMES_INVITE_CONTINUE_URL");
const mailFrom = defineString("RETROGAMES_MAIL_FROM");
const githubReleaseToken = defineSecret("RETROGAMES_GITHUB_TOKEN");
const githubRepository = "misterafael/RetroGames";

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


// Consulta somente a release de teste correspondente ao versionCode
// do APK que está instalado no aparelho do administrador.
async function fetchInstalledTestRelease(versionCode) {
  const tagName = `v${versionCode}`;
  const response = await fetch(
    `https://api.github.com/repos/${githubRepository}/releases/tags/${encodeURIComponent(tagName)}`,
    {
      headers: {
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "RetroGames-Publisher"
      }
    }
  );
  if (response.status === 404) return null;
  if (!response.ok) {
    throw new HttpsError("unavailable", "Não foi possível consultar a versão instalada no GitHub.");
  }
  const release = await response.json();
  if (release.draft || release.prerelease !== true || release.tag_name !== tagName) return null;
  const apk = (release.assets || []).find((asset) => asset.name === "app-release.apk");
  if (!apk) return null;
  return {
    tagName: release.tag_name,
    versionName: String(release.name || release.tag_name).replace(/^RetroGames\s+/i, ""),
    notes: String(release.body || "").slice(0, 1200),
    assetName: apk.name,
    assetDigest: apk.digest || "",
    downloadUrl: apk.browser_download_url,
    releaseUrl: release.html_url
  };
}

exports.getInstalledTestRelease = onCall(async (request) => {
  requireOwner(request);
  const versionCode = Number(request.data && request.data.versionCode);
  if (!Number.isSafeInteger(versionCode) || versionCode < 1) {
    throw new HttpsError("invalid-argument", "Código da versão instalada inválido.");
  }
  return { release: await fetchInstalledTestRelease(versionCode) };
});

// Promove a release de teste já existente. O APK não é recompilado,
// substituído nem reenviado: somente o estado prerelease da mesma release muda.
exports.publishTestRelease = onCall(
  { secrets: [githubReleaseToken] },
  async (request) => {
    requireOwner(request);
    const tagName = String(request.data && request.data.tagName || "").trim();
    const installedVersionCode = Number(request.data && request.data.versionCode);
    const expectedAssetDigest = String(request.data && request.data.assetDigest || "").trim();
    if (!/^v\\d+$/.test(tagName) ||
        !Number.isSafeInteger(installedVersionCode) ||
        installedVersionCode < 1 ||
        tagName !== `v${installedVersionCode}` ||
        !/^sha256:[a-f0-9]{64}$/.test(expectedAssetDigest)) {
      throw new HttpsError("invalid-argument", "A publicação precisa corresponder à versão instalada e ao SHA-256 apresentado.");
    }

    const token = githubReleaseToken.value();
    if (!token) {
      throw new HttpsError("failed-precondition", "Configure RETROGAMES_GITHUB_TOKEN no Firebase com permissão Actions: write.");
    }

    const headers = {
      "Accept": "application/vnd.github+json",
      "Authorization": `Bearer ${token}`,
      "X-GitHub-Api-Version": "2022-11-28",
      "User-Agent": "RetroGames-Publisher"
    };
    const releaseEndpoint = `https://api.github.com/repos/${githubRepository}/releases/tags/${encodeURIComponent(tagName)}`;
    const releaseResponse = await fetch(releaseEndpoint, { headers });
    if (releaseResponse.status === 404) {
      throw new HttpsError("not-found", "A versão de teste selecionada não foi encontrada.");
    }
    if (!releaseResponse.ok) {
      throw new HttpsError("unavailable", "Não foi possível validar a versão no GitHub.");
    }

    const release = await releaseResponse.json();
    const apk = (release.assets || []).find((asset) => asset.name === "app-release.apk");
    if (release.draft || release.prerelease !== true || release.tag_name !== tagName ||
        !apk || apk.digest !== expectedAssetDigest) {
      throw new HttpsError("failed-precondition", "A versão de teste ou o SHA-256 do APK mudou. Atualize a consulta antes de publicar.");
    }

    const dispatchEndpoint = `https://api.github.com/repos/${githubRepository}/actions/workflows/promote-tested-release.yml/dispatches`;
    const dispatchResponse = await fetch(dispatchEndpoint, {
      method: "POST",
      headers: { ...headers, "Content-Type": "application/json" },
      body: JSON.stringify({
        ref: "main",
        inputs: {
          test_tag: tagName,
          expected_digest: expectedAssetDigest,
          confirm_publication: "PUBLICAR"
        }
      })
    });
    if (dispatchResponse.status !== 204) {
      const detail = await dispatchResponse.text();
      console.error("GitHub release workflow dispatch failed", dispatchResponse.status, detail.slice(0, 500));
      throw new HttpsError("unavailable", "O GitHub não conseguiu iniciar o fluxo de publicação. Verifique a permissão Actions: write do token.");
    }

    return {
      status: "queued",
      tagName,
      assetName: apk.name,
      assetDigest: apk.digest,
      workflow: "promote-tested-release"
    };
  }
);
