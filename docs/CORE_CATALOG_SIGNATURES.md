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

O payload assinado deve incluir todos os campos de cada pacote: ID, versão, plataformas, ABI, licença, URL, SHA-256 e tamanho. A etapa de download ainda deverá validar redirects, hosts HTTPS permitidos, tamanho e checksum.

## Ativação de um publicador

1. Gerar a chave privada Ed25519 offline, em ambiente controlado.
2. Manter a chave privada fora do repositório, GitHub Actions, APK e serviços públicos.
3. Verificar o fingerprint da chave pública por canal independente.
4. Adicionar somente a chave pública Ed25519 bruta de 32 bytes, codificada em Base64, ao mapa `TRUSTED_PUBLIC_KEYS`, associada a um `keyId` estável.
5. Testar vetores válidos e inválidos antes de habilitar qualquer download.

Não gerar nem inventar uma chave de produção neste projeto. A verificação Ed25519 agora usa o mecanismo leve do Bouncy Castle 1.87, sem depender da disponibilidade do algoritmo no provider JCA do sistema. O teste de referência RFC 8032 valida o vetor conhecido em JVM. Ainda é necessário testar em aparelhos/emuladores API 23, 24, 25, 26 e 27 antes de liberar downloads.

## Próximas etapas após provisionar a chave

- Buscar o catálogo de uma origem oficial configurada.
- Verificar assinatura e validade antes de interpretar os manifestos.
- Validar manifesto, ABI, licença, tamanho e checksum.
- Baixar por HTTPS com política explícita de redirects e hosts permitidos.
- Persistir em staging e promover atomicamente somente após todas as verificações.
- Manter a versão anterior até a nova estar íntegra; nunca tocar nos saves.
