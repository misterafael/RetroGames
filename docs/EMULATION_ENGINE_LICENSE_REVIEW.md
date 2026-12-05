# Revisão inicial de licenças dos motores de emulação

Este documento registra a triagem técnica e de licenças para manter o aplicativo RetroGames sob sua licença própria. Não constitui parecer jurídico. Nenhum núcleo listado aqui está integrado apenas por aparecer nesta tabela.

## Critérios obrigatórios

- Verificar a licença do código principal, dependências, ports Android, bibliotecas nativas e recursos distribuídos.
- Manter avisos de copyright e textos de licença exigidos.
- Não incorporar código GPL no aplicativo proprietário sem uma análise jurídica específica da forma de distribuição e da arquitetura.
- Não usar componentes com restrição não comercial.
- Não incluir ROMs, BIOS ou jogos protegidos por direitos autorais.
- Não alterar nem migrar automaticamente os URIs e diretórios de jogos, saves e arquivos externos já escolhidos pelo usuário.
- Só marcar uma plataforma como integrada depois de compilar o núcleo para Android, abrir um jogo de teste legal e verificar controles, áudio, vídeo e persistência de saves.

## Primeiros candidatos

| Plataforma | Projeto / núcleo candidato | Licença identificada | Situação |
|---|---|---|---|
| Game Boy / Game Boy Color | SameBoy | MIT | Primeiro candidato para integração. Ainda exige port nativo Android/JNI, revisão do LICENSE da versão exata e testes. |
| Game Boy Advance | mGBA | MPL-2.0 | Candidato condicionado à revisão das obrigações da MPL e da forma de distribuição dos arquivos modificados. |
| Mega Drive / Genesis | DGen | BSD (referência secundária; confirmar LICENSE no commit exato) | Candidato de pesquisa; verificar manutenção, compatibilidade e port Android antes de aprovar. |
| Master System / Game Gear | SMS Plus GX | GPL-2.0 | Não integrar na arquitetura proprietária sem análise jurídica específica. |
| Nintendo DS | melonDS | GPL-3.0-or-later | Não integrar na arquitetura proprietária sem análise jurídica específica. |
| Multi-sistema Android | Lemuroid / LibretroDroid | GPL-3.0 / GPL-3.0 | Não incorporar como frontend/biblioteca do app proprietário. Cada núcleo Libretro também exige revisão individual. |
| Arcade / MAME | MAME | GPL-2.0-or-later | Não incorporar diretamente sem análise jurídica específica. |

## Fontes consultadas

- SameBoy (licença MIT do núcleo): https://docs.libretro.com/library/sameboy/
- SameBoy (projeto oficial): https://sameboy.github.io/
- Lemuroid (repositório e licença GPL-3.0): https://github.com/Swordfish90/Lemuroid
- SMS Plus GX (documentação do núcleo e licença GPL-2.0): https://docs.libretro.com/library/smsplus/
- PlayAgain (inventário de licenças de SameBoy, melonDS e mGBA): https://playagain.app/licenses
- DGen (lista de projetos/licenças, requer confirmação no código-fonte exato): https://emulation.gametechwiki.com/index.php/Emulators_on_BSD

## Próxima sequência técnica

1. Fechar a revisão da versão exata do SameBoy e suas dependências.
2. Criar um módulo Android nativo isolado (C/C++ + NDK/CMake + JNI), sem substituir o armazenamento atual.
3. Implementar leitura do jogo por URI/SAF, sem exigir caminho de arquivo físico.
4. Mapear saída de vídeo, áudio, controles físicos/virtuais e saves.
5. Compilar e testar em Android antes de habilitar Game Boy e Game Boy Color no catálogo como suportados.
6. Repetir a triagem para os demais sistemas. A lista de plataformas desejadas permanece no escopo; nenhuma plataforma será declarada concluída sem motor funcional.

## Limitação conhecida

A licença permissiva de um núcleo não garante, por si só, que exista um port Android pronto, que todas as dependências sejam compatíveis ou que a integração seja simples. A aprovação final depende da revisão dos arquivos de licença do commit exato e da validação técnica.
