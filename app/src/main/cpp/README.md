# Camada nativa SameBoy

O CMake baixa o SameBoy no commit fixado `ea667ad79aa28409f034b1fd6da7304e1844750d` e compila somente os arquivos do núcleo e o frontend Libretro do próprio SameBoy. Não são incluídos os diretórios iOS, SDL ou HexFiend.

O bridge JNI implementa a fronteira inicial para carregar ROM em memória, executar um frame, receber imagem e enviar botões. Áudio ainda não é encaminhado para o Android; a saída de áudio está temporariamente descartada. A camada Kotlin/tela, SAF para leitura das ROMs e persistência dos saves ainda precisam ser implementados antes de declarar o sistema jogável.

O formato de pixel solicitado é XRGB8888. A camada Java/Kotlin deve tratar as dimensões retornadas por `nativeGetFrameWidth/Height` e executar `nativeClose` ao sair da sessão.

A ROM é passada como bytes; o código não procura, baixa, move ou altera ROMs no armazenamento do usuário.
