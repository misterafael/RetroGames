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

## Configuração necessária no Firebase

Projeto Firebase: `retrogames-30f92`.

1. No Firebase Console, habilite Authentication e o método de entrada por e-mail que será usado pelo app.
2. Crie o banco Cloud Firestore em modo de produção.
3. Instale Firebase CLI e execute `firebase login`.
4. Na raiz do repositório, execute `firebase use retrogames-30f92`.
5. Configure o parâmetro de Functions `RETROGAMES_OWNER_EMAIL` com o e-mail verificado do administrador principal.
6. Execute `firebase deploy --only firestore:rules,functions`.

## Importante: etapa ainda necessária para completar o convite por e-mail

As Cloud Functions deste commit registram e validam o ciclo de convite/aprovação, mas ainda não enviam a mensagem de convite. A entrega do e-mail com link de autenticação depende da configuração do fluxo de e-mail no app ou de um provedor de envio. Não foi criada uma falsa confirmação de envio.

A interface Android para criar convites, mostrar solicitações pendentes e aprovar/rejeitar também será conectada numa etapa seguinte. Até que as regras e Functions sejam implantadas no projeto Firebase e a interface seja integrada, o fluxo não está ativo no aplicativo.

## Segurança

- As gravações nas coleções `betaInvitations` e `betaAccess` são negadas ao cliente; somente Admin SDK nas Functions altera esses documentos.
- O e-mail do convidado precisa estar verificado e corresponder ao endereço convidado.
- O convite por si só nunca atribui `betaAdmin`.
- A autorização é verificada no servidor, não apenas escondendo telas no app.
- O acesso público não recebe permissões beta.
