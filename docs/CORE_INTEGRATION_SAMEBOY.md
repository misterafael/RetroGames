# Primeira integração nativa: SameBoy (Game Boy / Game Boy Color)

## Objetivo desta etapa

Começar a integração de um núcleo real dentro do processo Android do RetroGames, sem abrir outro aplicativo. O primeiro alvo é Game Boy e Game Boy Color. Esta etapa é uma preparação técnica rastreável; **não declara o emulador integrado nem habilita esses sistemas para execução**.

## Fonte e licença

- Projeto upstream: https://github.com/LIJI32/SameBoy
- Commit fixado para avaliação: `ea667ad79aa28409f034b1fd6da7304e1844750d`
- Licença upstream consultada: Expat/MIT, conforme o arquivo `LICENSE` do projeto.
- A licença exige preservar o aviso de copyright e o texto da licença nas cópias ou partes substanciais.
- Não copiar a pasta `iOS/` para o aplicativo Android; ela possui uma condição adicional específica para distribuição em lojas digitais.
- A licença do núcleo não substitui a revisão das licenças de ferramentas, arquivos gerados, bibliotecas auxiliares e demais componentes que vierem a ser empacotados.

Referências:
- https://github.com/LIJI32/SameBoy
- https://github.com/LIJI32/SameBoy/blob/ea667ad79aa28409f034b1fd6da7304e1844750d/LICENSE
- https://github.com/LIJI32/SameBoy/wiki (API do núcleo)

## Estratégia Android

1. Obter somente a árvore necessária do commit fixado, sem frontends Cocoa, SDL ou iOS.
2. Compilar o núcleo C para Android com Android NDK/CMake para as ABIs efetivamente suportadas pelo projeto.
3. Criar uma camada JNI pequena e própria para:
   - criar e destruir uma instância do Game Boy;
   - carregar ROM a partir de bytes lidos pelo Storage Access Framework;
   - executar frames e devolver imagem em buffer de pixels;
   - receber botões e direções;
   - ler/gravar RAM de bateria e estados de jogo.
4. Criar uma tela Compose com superfície de vídeo e controles virtuais; ocultar controles virtuais quando um controle físico compatível estiver conectado.
5. Guardar saves e configurações somente nas pastas escolhidas pelo usuário. Nunca mover, apagar ou sobrescrever ROMs, saves ou backups existentes automaticamente.
6. Registrar o motor em `InAppEngineRegistry` somente depois que JNI, renderização, áudio, entrada, saves e ciclo de vida Android estiverem implementados e testados.

## Critérios para declarar suporte real

- O núcleo carrega uma ROM legalmente fornecida pelo usuário, sem depender de outro aplicativo.
- A tela apresenta frames reais do núcleo; não basta abrir uma tela ou mostrar o nome do sistema.
- Entrada por toque e controle físico funciona e pode ser remapeada.
- Áudio funciona com pausa/retomada sem deixar recursos presos.
- Save RAM persiste e é reaberta corretamente após reiniciar o app.
- Suspender, retomar e fechar a atividade libera os recursos nativos.
- Testes em Android arm64-v8a e em qualquer ABI adicional que seja anunciada como suportada.
- A distribuição inclui os avisos MIT e o inventário de terceiros.

## Fora do escopo desta primeira integração

- Game Boy Advance, Nintendo DS ou qualquer outro sistema.
- Baixar ROMs, BIOS proprietárias ou jogos da internet.
- Prometer compatibilidade total com todos os jogos.
- Incorporar frontends ou bibliotecas GPL ao aplicativo proprietário sem análise jurídica específica.

## Estado

- [x] Identificar um núcleo C com licença permissiva adequada como candidato.
- [x] Fixar um commit upstream para revisão reproduzível.
- [x] Documentar a exceção da pasta iOS e a obrigação de avisos MIT.
- [ ] Trazer e auditar os arquivos-fonte exatos do núcleo e dependências.
- [ ] Implementar e compilar a biblioteca Android via NDK.
- [ ] Implementar JNI, vídeo, áudio, controles e persistência.
- [ ] Testar ROMs homebrew/teste e conteúdo legalmente fornecido pelo usuário.
- [ ] Registrar o motor somente após todos os critérios acima passarem.
