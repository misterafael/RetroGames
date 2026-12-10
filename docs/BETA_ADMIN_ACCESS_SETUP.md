# RetroGames — proteção do acesso administrativo beta

## Fluxo implementado no servidor

1. O administrador principal cria um convite para um endereço de e-mail.
2. O convite fica com estado `invited`; não concede acesso.
3. A pessoa entra com uma conta Firebase Authentication cujo e-mail esteja verificado.
4. A pessoa solicita acesso usando o identificador do convite; o servidor confere se o e-mail verificado corresponde ao convite e muda o estado para `pending`.
5. Somente o administrador principal pode aprovar ou rejeitar.
6. A aprovação cria o registro de acesso e define a custom claim `betaAdmin=true`.
7. O administrador principal pode revogar o acesso; o servidor remove a claim.

Estados previstos: `invited`, `pending`, `approved`, `rejected` e `revoked`.

## Envio do convite por e-mail

A função `createBetaInvite` agora gera um link de entrada do Firebase Authentication e grava a mensagem na coleção `mail`, no formato usado pela extensão oficial Trigger Email.

1. No Firebase Console, instale a extensão **Trigger Email** e configure o SMTP do provedor de e-mail que você controla.
2. Configure a coleção de mensagens como `mail`.
3. Defina o remetente autorizado na configuração da extensão e use o mesmo endereço em `RETROGAMES_MAIL_FROM`.
4. Configure `RETROGAMES_INVITE_CONTINUE_URL` com uma URL HTTPS que esteja autorizada em Authentication → Settings → Authorized domains e que seja capaz de encaminhar a pessoa de volta ao app.
5. A extensão deve ter permissão de leitura da coleção `mail`; clientes do app continuam sem permissão para ler ou escrever nessa coleção.
6. Se a extensão SMTP não estiver configurada, a função recusa criar o convite e informa que o envio não está disponível. Se o envio falhar após a criação, o convite recebe estado `email_failed`.

O link autentica o e-mail convidado, mas não concede `betaAdmin`. A pessoa ainda precisa solicitar acesso e aguardar sua aprovação.

## Configuração necessária no Firebase

Projeto Firebase: `retrogames-30f92`.

1. No Firebase Console, habilite Authentication e o provedor **Email/Password**, incluindo o fluxo de link de e-mail sem senha.
2. Crie o banco Cloud Firestore em modo de produção.
3. Instale Firebase CLI e execute `firebase login`.
4. Na raiz do repositório, execute `firebase use retrogames-30f92`.
5. Configure o parâmetro de Functions `RETROGAMES_OWNER_EMAIL` com o e-mail verificado do administrador principal.
6. Execute `firebase deploy --only firestore:rules,functions`.

## Integração Android e separação dos canais

- O painel administrativo foi colocado no source set `testChannel` e só é incluído quando o build usa `-PupdateChannel=test`.
- O source set `publicChannel` contém somente uma tela vazia de destino; o APK público não empacota a interface administrativa nem os textos do painel.
- O menu de administração também é condicionado a `BuildConfig.UPDATE_CHANNEL == "test"`.
- A workflow de validação compila separadamente os APKs debug dos canais público e de teste.
- A tela administrativa permite autenticação do proprietário, criar convites e aprovar, recusar ou revogar solicitações/acessos.

**Ainda não é uma implantação operacional completa:** o fluxo Android de abrir o link recebido pelo convidado, concluir autenticação por link e chamar `requestBetaAccess` precisa ser integrado, e o domínio de App Links/SHA-256 precisa ser configurado no Firebase. O backend, as regras e a extensão de e-mail também precisam ser implantados/configurados no projeto Firebase. Até essas etapas serem concluídas, não envie convites reais nem considere o beta ativo.

## Segurança

- As gravações nas coleções `betaInvitations` e `betaAccess` são negadas ao cliente; somente Admin SDK nas Functions altera esses documentos.
- O e-mail do convidado precisa estar verificado e corresponder ao endereço convidado.
- O convite por si só nunca atribui `betaAdmin`.
- A autorização é verificada no servidor, não apenas escondendo telas no app.
- O acesso público não recebe permissões beta.
