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

## Publicação da versão testada para o público

O painel administrativo do canal de teste consulta exclusivamente a release de teste correspondente ao versionCode instalado no aparelho do administrador. Assim, uma versão anterior ou posterior não será escolhida por engano. Ao confirmar **Publicar para todos**, a Cloud Function:

1. Confere novamente que a tag corresponde ao versionCode instalado, que a release ainda é uma versão de teste e que contém o `app-release.apk`.
2. Atualiza somente o estado da mesma release no GitHub de pré-lançamento para pública, sem compilar, substituir ou reenviar o APK.
3. Confere o SHA-256 do `app-release.apk` apresentado no painel antes da publicação e verifica novamente que o mesmo asset e digest continuam anexados depois da promoção. Mantém a mesma tag, arquivo APK, assinatura, código/nome de versão e notas da release.
4. Registra a publicação na coleção privada `publicReleases`.
5. Envia uma notificação FCM ao tópico `retrogames-public` logo após a publicação.

O app público consulta as releases estáveis ao abrir pelo aviso, portanto a notificação abre o aplicativo para buscar a mesma versão que acabou de ser liberada. A entrega do FCM depende da conectividade e das permissões de notificação de cada aparelho; o envio pelo servidor é imediato, mas a chegada pode variar.

### Permissão necessária para publicar

Crie um token do GitHub com acesso somente ao repositório `misterafael/RetroGames` e permissão **Contents: Read and write**. Configure-o como segredo do Firebase Functions:

```bash
firebase functions:secrets:set RETROGAMES_GITHUB_TOKEN
```

Informe o token no prompt seguro do Firebase CLI e depois implante as Functions:

```bash
firebase deploy --only functions
```

A Function `publishTestRelease` usa esse segredo para promover a release existente. Não coloque o token no aplicativo Android, no repositório ou em arquivos de configuração.

A publicação só ficará operacional depois que o segredo for configurado e as Functions forem implantadas. O botão do painel consulta a versão, mas não deve ser usado para publicação real antes dessa configuração.

## Configuração necessária no Firebase

Projeto Firebase: `retrogames-30f92`.

1. No Firebase Console, habilite Authentication e o provedor **Email/Password**, incluindo o fluxo de link de e-mail sem senha.
2. Crie o banco Cloud Firestore em modo de produção.
3. Instale Firebase CLI e execute `firebase login`.
4. Na raiz do repositório, execute `firebase use retrogames-30f92`.
5. Configure o parâmetro de Functions `RETROGAMES_OWNER_EMAIL` com o e-mail verificado do administrador principal.
6. Execute `firebase deploy --only firestore:rules,functions`.

## Integração Android e separação dos canais

- O painel administrativo é compilado no APK beta. Como o APK é promovido sem recompilação, o app consulta o estado da release correspondente ao seu próprio versionCode no GitHub e resolve o canal em tempo de execução: enquanto a release for pré-lançamento, usa o canal de teste; depois da promoção, usa o canal público. Se um APK assinado não conseguir confirmar seu canal, o app oculta a administração beta e não se inscreve em tópicos de atualização.
- O APK promovido mantém o mesmo binário beta, mas o canal é resolvido pela situação da release correspondente no GitHub. Usuários públicos não veem o menu de administração nem consultam o canal de teste.
- O menu de administração só é mostrado quando o canal confirmado em tempo de execução é `test`; após a promoção do mesmo APK para público, o menu e os detalhes de teste ficam ocultos para os usuários públicos.
- A workflow de validação compila separadamente os APKs debug dos canais público e de teste.
- A tela administrativa permite autenticação do proprietário, consultar e publicar a release de teste existente, criar convites e aprovar, recusar ou revogar solicitações/acessos.
- O envio de notificação pública ocorre pela Function após a promoção da release; o fluxo não recompila nem troca o APK.

**Ainda não é uma implantação operacional completa:** o fluxo Android de abrir o link recebido pelo convidado, concluir autenticação por link e chamar `requestBetaAccess` precisa ser integrado, e o domínio de App Links/SHA-256 precisa ser configurado no Firebase. O backend, as regras e a extensão de e-mail também precisam ser implantados/configurados no projeto Firebase. Até essas etapas serem concluídas, não envie convites reais nem considere o beta ativo.

## Segurança

- As gravações nas coleções `betaInvitations` e `betaAccess` são negadas ao cliente; somente Admin SDK nas Functions altera esses documentos.
- O e-mail do convidado precisa estar verificado e corresponder ao endereço convidado.
- O convite por si só nunca atribui `betaAdmin`.
- A autorização é verificada no servidor, não apenas escondendo telas no app.
- O acesso público não recebe permissões beta.

## Publicação pública pelo painel administrativo

O botão **Publicar versão pública** do canal de teste chama a função protegida `publishTestRelease`.
A função exige conta autenticada, e-mail verificado e correspondência exata com `RETROGAMES_OWNER_EMAIL`.
Ela valida a tag e o digest SHA-256 da release de teste e solicita ao GitHub Actions a execução manual do workflow `.github/workflows/promote-tested-release.yml`.

Configure o segredo do Firebase Functions:

- `RETROGAMES_GITHUB_TOKEN`: token fine-grained do GitHub para o repositório `misterafael/RetroGames`, com **Actions: write** e **Contents: read**. Não coloque esse token no APK nem no código Android.

O workflow só promove a release de teste que corresponde ao tag e SHA-256 confirmados no painel. Ele não compila nem substitui o APK. Depois de confirmar que o arquivo público mantém o mesmo SHA-256, tenta enviar a notificação ao tópico `retrogames-public`.

Para a notificação automática, mantenha o segredo de repositório `FIREBASE_SERVICE_ACCOUNT_JSON` configurado no GitHub Actions com permissão de envio pelo Firebase Cloud Messaging. Se esse segredo não estiver configurado, a publicação ainda poderá ser concluída, mas o workflow avisará que a notificação não foi enviada.

Antes de disponibilizar o botão em produção, implante a função atualizada no Firebase:
`firebase deploy --only functions:publishTestRelease`
