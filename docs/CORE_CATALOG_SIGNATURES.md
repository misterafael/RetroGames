# Assinatura do catálogo de núcleos

## Estado atual: bloqueado por segurança

O aplicativo possui um verificador Ed25519 em modo fail-closed, usando a API leve do Bouncy Castle (`bcprov-jdk15to18`) para manter compatibilidade com Android API 23–27. Como ainda não foi fornecida uma chave pública oficial e verificada do publicador, a lista de chaves confiáveis está vazia e **nenhum catálogo é aceito**. Isso é intencional: SHA-256 isoladamente não prova autoria.

## Envelope validado

Antes de interpretar o payload, o cliente valida:
- versão do catálogo maior que zero;
- prazo de validade posterior ao horário atual;
- payload não vazio;
- assinatura Ed25519 dos bytes exatos do payload;
- identificador de chave presente na lista de chaves confiáveis.

Não parsear e serializar novamente o JSON antes da verificação: a assinatura deve ser calculada sobre os bytes originais, sem alterações.

O payload assinado deve incluir todos os campos de cada pacote: ID, versão, plataformas, ABI, licença, URL, SHA-256 e tamanho. Foi adicionado um cliente HTTP de catálogo que aceita apenas HTTPS, host explicitamente permitido, sem credenciais, query string, fragmento ou porta não padrão; não segue redirects e limita o envelope a 2 MiB e o payload a 1 MiB. Ele verifica a assinatura antes de devolver os bytes do payload. A lista de hosts continua vazia/não configurada até o responsável definir a origem oficial.

## Formato do payload assinado

Depois da verificação Ed25519 do envelope, `CoreCatalogParser` interpreta o payload sem alterar os bytes assinados. O formato atual é JSON com `schemaVersion` igual a 1, `catalogVersion` igual à versão do envelope e uma lista `packages`. Cada item contém exatamente `coreId`, `version`, `platformIds`, `abi`, `license`, `downloadUrl`, `sha256` e `sizeBytes`. Campos desconhecidos, IDs repetidos, plataformas duplicadas, versão divergente, ABI incompatível, licença não aprovada ou manifesto inválido rejeitam o catálogo inteiro. O parser aceita no máximo 256 pacotes e 1 MiB de payload.

O parser somente produz metadados validados. Ele não baixa, extrai, grava ou carrega bibliotecas. A chave pública continua não configurada e o parser não deve ser usado como substituto da verificação criptográfica do envelope.

## Ativação de um publicador

1. Gerar a chave privada Ed25519 offline, em ambiente controlado.
2. Manter a chave privada fora do repositório, GitHub Actions, APK e serviços públicos.
3. Verificar o fingerprint da chave pública por canal independente.
4. Adicionar somente a chave pública Ed25519 bruta de 32 bytes, codificada em Base64, ao mapa `TRUSTED_PUBLIC_KEYS`, associada a um `keyId` estável.
5. Testar vetores válidos e inválidos antes de habilitar qualquer download.

Não gerar nem inventar uma chave de produção neste projeto. A verificação Ed25519 agora usa o mecanismo leve do Bouncy Castle 1.87, sem depender da disponibilidade do algoritmo no provider JCA do sistema. O teste de referência RFC 8032 valida o vetor conhecido em JVM. Ainda é necessário testar em aparelhos/emuladores API 23, 24, 25, 26 e 27 antes de liberar downloads.

## Transporte implementado

`CoreCatalogHttpClient` realiza uma requisição síncrona e deve ser chamado em thread de background. O chamador fornece o endpoint e a allowlist de hosts; allowlist vazia rejeita tudo. O envelope JSON esperado contém `payloadBase64`, `signatureBase64`, `keyId`, `catalogVersion` e `expiresAtEpochSeconds`. O payload é autenticado como bytes exatos e ainda não é interpretado nem instalado pelo cliente.

## Próximas etapas após provisionar a chave e definir a origem oficial

- Buscar o catálogo de uma origem oficial configurada.
- Verificar assinatura e validade antes de interpretar os manifestos.
- Validar manifesto, ABI, licença, tamanho e checksum.
- Baixar por HTTPS com política explícita de redirects e hosts permitidos.
- Persistir em staging e promover atomicamente somente após todas as verificações.
- Manter a versão anterior até a nova estar íntegra; nunca tocar nos saves.


## Coordenador de descoberta

`CoreCatalogDiscovery` conecta o cliente HTTP ao parser. O uso de produção deve fornecer `CoreCatalogHttpClient::fetch` como função de busca e as ABIs retornadas pelo Android. O coordenador só entrega `Available` quando o cliente retorna `Verified` e o parser aceita integralmente o payload; respostas rejeitadas, exceções, ABI ausente ou JSON inválido resultam em `Rejected`. Ele não inicia downloads, não grava pacotes e não carrega bibliotecas.

Os testes cobrem a interrupção após rejeição do transporte/assinatura, parsing somente do resultado marcado como verificado, payload inválido, ausência de ABI e exceções. O coordenador é uma camada de domínio testável; ainda não está ligado a um agendador ou à interface do aplicativo.

A ativação de downloads continua bloqueada até provisionar a chave pública real e definir o host oficial. Depois disso, a próxima etapa será ligar a descoberta a um fluxo em segundo plano e implementar download com staging, checksum e promoção atômica.


## Verificação periódica em segundo plano

O app agora possui uma base de execução com WorkManager. Quando configurados o endpoint HTTPS oficial, a allowlist de hosts e o identificador de uma chave Ed25519 realmente pinada, `CoreCatalogBackgroundSync` agenda uma verificação periódica única a cada 24 horas, somente em rede não tarifada (Wi-Fi ou conexão equivalente) e quando a bateria não está baixa. O worker usa o cliente HTTP autenticador e o parser estrito; registra apenas a versão do catálogo validado. Ele não baixa, extrai, grava nem carrega núcleos.

A configuração de produção permanece vazia por segurança. Portanto, nesta versão, a chamada de inicialização não agenda tráfego nem executa verificações remotas. O worker também verifica a configuração antes de qualquer acesso à rede. O teste garante que a rotina permanece desativada enquanto o endpoint e a chave confiável não forem provisionados.

Esta etapa prepara a execução em segundo plano, mas ainda não habilita atualização automática dos núcleos. O próximo passo, após definir a origem oficial e a chave pública, será implementar o downloader com limites, SHA-256, staging, promoção atômica e integração com o armazenamento `Emuladores`, sem alterar `Jogos` ou `Saves`.
