# Configuração da assinatura de lançamento do RetroGames

O APK de lançamento deve sempre usar a mesma chave de assinatura. Não perca o arquivo JKS nem as senhas. Sem a chave original, o Android não permite atualizar a instalação existente por cima.

## Criar uma chave de assinatura

Em um computador com Java 17 (JDK), execute:

```bash
keytool -genkeypair -v -keystore retrogames-release.jks -alias retrogames -keyalg RSA -keysize 2048 -validity 10000
```

Guarde o arquivo `retrogames-release.jks`, a senha do keystore e a senha da chave em local seguro. Não envie o JKS ao GitHub nem compartilhe as senhas no chat.

## Cadastrar os GitHub Actions secrets

No repositório, abra Settings → Secrets and variables → Actions → New repository secret e crie:

- `ANDROID_KEYSTORE_BASE64`: conteúdo Base64 do arquivo JKS (no Linux/macOS: `base64 -w 0 retrogames-release.jks`; no PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("retrogames-release.jks"))`).
- `ANDROID_KEYSTORE_PASSWORD`: senha do keystore.
- `ANDROID_KEY_ALIAS`: `retrogames`.
- `ANDROID_KEY_PASSWORD`: senha da chave.

Nunca coloque esses valores em arquivos versionados, logs ou mensagens.

## Publicar

Depois de cadastrar os quatro secrets, execute o workflow “Publish signed Android release” em Actions ou publique uma tag de versão. O workflow cria um GitHub Release com o APK assinado. O atualizador interno verifica Releases publicados e procura o APK anexado.

A primeira instalação e todas as atualizações seguintes precisam ser assinadas com exatamente a mesma chave.
