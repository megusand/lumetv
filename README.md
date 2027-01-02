# LumeTV

Player M3U para celular Android, com foco em legenda.

- Visual navy + lima, cards de canal com logo (tvg-logo da lista, com
  letra de reserva), categorias e chips de filtro
- Canais: busca rápida mesmo com lista gigante; filtros Todos /
  Brasil/Português (idioma, país, grupo e nome do canal) / Favoritos /
  Com sinal; estrela pra favoritar direto no card
- Saúde do canal: quem toca ganha ● com sinal, quem falha ganha
  ● sem sinal (fica salvo), e o botão "Testar sinal" confere os canais
  da tela em segundo plano, com progresso e parada
- Player Media3/ExoPlayer (HLS e progressivo, http e https, redirects
  entre protocolos, cabeçalhos de navegador, nova tentativa automática)
  com faixa de legenda, seleção de faixa, tamanho de letra ajustável,
  canal anterior/próximo e nome do canal sobre o vídeo
- Aba Lista: carregar lista por URL, colar conteúdo ou abrir arquivo
  .m3u (importações somam à biblioteca, sem duplicar o mesmo link)
- Atualização pelo versao.json no GitHub (megusand/lumetv), igual ao
  Constela, com botão manual "Procurar atualizações" na aba Lista
- Aba Logs: registro de importação/player/filtros/teste de sinal com
  copiar/compartilhar (senhas mascaradas)

Sem nenhuma lista de canais embutida: os links são do usuário e ficam
salvos só no aparelho. Sem guia de programação (EPG): a lista M3U
comum não traz grade; o app mostra o que a lista informa.

Build: `bash build.sh` (baixa Media3 1.4.1 do Google Maven na primeira
vez para `libs/`, que fica fora do repositório).

## v1.7 (31/12/2026)
- Layout compacto p/ fonte grande: header curto, navegação inferior, chips em rolagem horizontal, controles do player em ícones numa linha (≥48dp, sem quebra de palavra).
- Legenda via SubtitleView (Media3 UI) + reserva, log de cues.
- Excluir canais sem sinal (botão com contagem/confirmação; favoritos protegidos) + opção automática após teste.

## v1.8 (31/12/2026)
- Legenda: PlayerView oficial do Media3 (vídeo+SubtitleView empilhados), faixa de texto ligada automaticamente, reserva em texto puro e log de cues (texto/vazia/sem cue em 20s).
- Apagar canais: botão "Apagar tudo" com dupla confirmação (favoritos incluídos), excluir sem sinal (favoritos protegidos) e seleção em lote com checkboxes.
- Exportar .m3u (todos/tela/favoritos/Brasil/com sinal) pela folha de compartilhamento.
- Botão 🔄 de atualização sempre visível no topo; rótulos da navegação inferior sem corte.
- Sem varredura geral: teste de sinal só nos canais da tela.

## v1.9 (31/12/2026)
- Biblioteca de canais no SQLite (framework Android): importação em fluxo
  gravando em lotes transacionais com dedupe por URL; lista paginada por
  consultas SQL (busca/grupo/Brasil/favoritos/saúde), sem carregar a lista
  inteira na memória. Favoritos e saúde em tabelas próprias.
- Importação cancelável com parcial preservado; migração única da lista
  antiga (playlist.m3u), favoritos e health.tsv para o banco.

## v2.0 (31/12/2026)
- Importação filtrada por nomes: preset "Grade Brasil (189 canais)"
  (Claro TV+ + SKY TOP + Vivo Completo, só nomes embutidos) ou lista
  própria de nomes (colar um por linha ou escolher .txt). Com o filtro
  ligado, só entram canais cujo nome casa (normalização de acento/caixa,
  qualidade HD/SD e sufixos removidos, contenção de tokens preferindo o
  mais específico); todas as variantes do mesmo canal ficam, dedupe só
  por URL exata. Resultado mostra importados de lidos e nomes sem match;
  log traz casados (nome=variantes) e nomes sem match.
- "Limpar biblioteca mantendo só grade/nomes": confere a biblioteca,
  mostra quantos ficam/saem (favoritos incluídos no aviso) e só apaga
  após confirmação.

## v3.0 (31/12/2026)
- Ao vivo x On Demand: classificação automática por link/grupo/nome
  (/series/, S01E01 = série; /movie/, .mp4/.mkv = filme; resto = ao vivo),
  gravada no SQLite (migração em segundo plano da biblioteca antiga).
  Chips Tudo / Ao vivo / On Demand / Filmes / Séries; séries agrupadas
  por título -> episódios ordenados por temporada/episódio.
- Canais ao vivo unificados: variantes HD/SD/servidores do mesmo canal
  viram uma entrada ("N fontes/qualidades"); no player, botão Qualidade
  lista as fontes e troca. Ao abrir, prefere fonte com sinal confirmado.
- Player: tela cheia (paisagem, imersivo, botão de sair + voltar) e
  PiP (botão e ao sair do app tocando).
- On demand: barra de progresso com tempo atual/restante, −10s/+10s
  (botões e toque duplo nos lados), pausar/continuar com posição salva
  no banco (retoma de onde parou; badge "continuar em" na lista).
- Legendas: menu completo — faixa embutida, busca no OpenSubtitles
  (API atual exige chave gratuita de consumidor; campo pra colar a
  chave, salva só no aparelho; busca PT-BR/PT/EN por título e
  temporada/episódio), .srt/.vtt do celular, aparência (tamanho, cor,
  fundo, posição) e ajuste de sincronia (+/− segundos), tudo persistido.
- Transcrição automática: NÃO embutida (reconhecedor do Android ouve o
  microfone, não o áudio interno; Whisper local é pesado demais).
  Botão Transcrição explica e abre Acessibilidade/Legenda Instantânea
  (Live Caption) do sistema, que é o caminho real pra canal ao vivo.

## v3.1 (31/12/2026)
- Layout refeito a partir das galerias de referência do Gus, escolhidas
  pelo que combina com player de TV: navbar.gallery (poucos destinos,
  navegação enxuta), styles.refero.design (tokens/hierarquia: um acento
  lima, superfícies quietas), neaticons (ícone consistente, estado
  line/solid), cta.gallery (um CTA primário claro), recent.design e
  affectui (componente limpo com estado visível). Princípios aplicados
  ao Android nativo, sem copiar asset/marca. Landing pages, animação de
  scroll e componentes React (landingfolio, scrolltide, reactbits,
  modulify etc.) não combinam com lista de 290 mil itens: fora.
- Tela de canais: UMA fileira de filtro visível (Tudo/Ao vivo/On
  Demand/Filmes/Séries), busca + botão Filtros (grupo, Brasil/Português,
  favoritos, com sinal numa folha; filtro ativo aparece em linha fina
  tocável) e menu ⋮ com testar sinal, excluir sem sinal, selecionar,
  exportar e apagar tudo. Sem fileiras de chips/botões comendo a tela
  nem rótulo truncado; fonte dos controles em DIP pra não estourar com
  a fonte grande do sistema; lista fica com quase toda a tela.
- Variantes unificadas de verdade: a normalização agora remove
  H.265/H 265/x265/HEVC/AV1/FHD/Full HD/1080p etc. (antes "H.265" virava
  "h"+"265" e GLOBO RJ H.265 ficava separado do GLOBO RJ FHD). Nome na
  lista sai limpo ("GLOBO RJ", "N fontes"); biblioteca existente é
  reclassificada uma vez em segundo plano na abertura.
- Performance com lista gigante: índices compostos (type+base_key,
  grupo+tipo, Brasil+tipo, nome), agrupar/ordenar pelo índice (página
  agrupada ~275ms -> <1ms em simulação com 290.222 linhas), contagens
  em cache invalidado só quando os dados mudam, busca com debounce de
  400ms, logos com pool menor, dedupe de pedidos, cache LRU, memória
  negativa e decode reduzido.

## v3.2 (31/12/2026)
- Player refeito como streaming: controles DENTRO do vídeo com gradiente
  (título no topo, centro anterior/play-pause/próximo ou -10/+10 no VOD,
  seek embaixo no VOD, ícones de favorito/qualidade/legenda/transcrição/
  PiP/tela cheia). Toque no vídeo mostra/some; somem sozinhos em 3s
  tocando. Sem fileiras de botões embaixo do vídeo; status é pílula
  mínima sobre o vídeo que some sozinha.
- PiP consertado: sourceRectHint no retângulo do vídeo +
  onPictureInPictureModeChanged esconde header/abas/overlay — a
  janelinha mostra só o vídeo (antes mostrava a navegação cortada).
- Cabeçalho honesto: "Biblioteca" com itens agrupados e quebra
  (ao vivo/filmes/séries); cada filtro mostra seu rótulo e sua
  contagem agrupada. Nada de "Canais (30k)" somando tudo.
- Ícone adaptativo próprio (play lima em navy) e ícones vetoriais na
  interface, sem emoji.

## v3.3 (31/12/2026)
- Ao vivo que "para do nada" dizendo fim da transmissão: STATE_ENDED/
  erro em canal ao vivo agora reconecta sozinho (espera 1/2/4/8/15s,
  até 12 tentativas, trocando de fonte a cada 3 quedas), com pílula
  "Reconectando…" e log. Buffer do ExoPlayer maior (30-120s, 64MB).
- Botão de tela cheia sumido: o selo AO VIVO empurrava o último ícone
  pra fora da tela. Selo foi pro topo (ao lado do título) e os ícones
  dividem a largura com peso (nenhum cortado em 320dp+, alvo 52dp de
  altura; em paisagem a fileira não estica).
- Unificação de variantes recomeçava do zero a cada abertura (flag só
  no fim; fechar no meio = minutos de novo nos 290 mil). Agora tem
  checkpoint por rowid com commit síncrono a cada lote de 20 mil, só
  grava linha que mudou e retoma de onde parou.

## v3.4 (31/12/2026)
- BUG GRAVE corrigido: a unificação incremental relia pra sempre as
  linhas com nome vazio (base_key continuava '' após classificar;
  log "400000/20 itens"), queimando CPU/IO durante o vídeo e
  derrubando o ao vivo. Agora: chave reserva única por URL pra nome
  vazio, cursor por rowid em todo modo (cada linha uma vez, termina),
  lote menor, prioridade mínima e PAUSA enquanto vídeo toca.
- Ao vivo: buffer de volta aos valores estáveis pré-v3.3 (o gigante
  30s/120s/64MB derrubava .ts em STATE_ENDED); contador de reconexão
  só zera após 30s estável (sem churn); ENDED+erro não duplicam;
  prefere variante HLS (.m3u8) e troca pra melhor fonte, não pra próxima.
- Tela cheia preenche a tela (cover, sem barras laterais) e o overlay
  encolhe em paisagem (ícones menores, margens seguras).

## v3.5 (31/12/2026)
- Tela não apaga enquanto toca (FLAG_KEEP_SCREEN_ON tocando/buffer/
  reconectando; limpa ao pausar/parar).
- Proporção padrão **Ajustar** (vídeo inteiro, nada cortado — o cover
  da v3.4 cortava). Botão no overlay alterna Ajustar/Preencher/
  Esticar, persistido.
- Ao vivo: diagnóstico no log a cada queda (buffer, banda estimada,
  formato, tempo tocando e entre quedas); começa em FHD em vez de 4K
  quando há variante; queda repetida desce um degrau de qualidade;
  reconexão mais espaçada (2/3/5/8/12/15s), keep-alive e UA
  alternativo nas tentativas avançadas.

## v3.6 (31/12/2026)
- Redesign premium (identidade própria preto #080808/branco/vermelho
  #E50914, charcoal #141414, graphite #202020, cinza #A0A0A0; sem
  copiar marca/asset de streaming nenhum): navegação inferior em 5
  seções — Home (Continuar assistindo + atalhos de categoria),
  Biblioteca, Ao vivo (diretório em lista), Minha Lista (favoritos) e
  Configurações (playlist/importação/atualizações/logs dentro).
  Filme/série/on demand em grade de pôsteres responsiva (colunas pela
  largura da tela, tablet/rotação inclusos; arte = tvg-logo da lista ou
  letra de reserva, nada de conteúdo falso). Busca, filtros, categorias,
  seleção/exportação e demais funções mantidas. Cantos discretos, sem
  botão oval gigante, fade curto ao trocar de seção.
- Tela cheia corrigida: janela ocupa o display inteiro
  (decorFitsSystemWindows off + cutout shortEdges + flags LAYOUT_*),
  container do vídeo = display (sem margem/canto), superfície
  recalculada a cada mudança de layout do container (rotação/PiP) e
  log com container/vídeo/superfície/modo. Proporção
  Ajustar/Preencher/Esticar com matemática testada (2400x1080 tela,
  1920x1080 vídeo: 1920x1080 / 2400x1350 / 2400x1080) e aviso na
  pílula única do player (toast empilhava).
- Ao vivo: diag mostrava servidor fechando .ts com banda alta e buffer
  0; na 2ª queda seguida tenta a saída HLS (.m3u8) do mesmo canal
  (painéis Xtream costumam servir os dois) antes de descer qualidade.
- VERSION_CODE interno corrigido (estava 18 com manifesto 19).

## v3.8/v3.9 (31/12/2026)
- v3.8: player em retrato com altura da proporção do vídeo (não estica
  pra tela toda); tela cheia mantida.
- v3.9: Chromecast com SDK oficial (play-services-cast-framework
  22.0.0 + AndroidX/mediarouter declarados no POM dele; recursos dos
  AARs deduplicados em tools/dedupe_res.py). Receiver padrão
  CC1AD845 (sem registro no Cast Developer Console). Botão Cast no
  topo e no player, seletor de TV na mesma rede, enviar URL real
  (não espelha tela), título/capa (tvg-logo), play/pause/seek/volume,
  posição sincronizada ao conectar/desconectar. Ao vivo .ts tenta a
  saída HLS (.m3u8) do painel; MKV/token/cabeçalho especial pode ser
  recusado pelo receiver — erro explicado na tela e no log.

## v3.13 — Addons + design catálogo
- Addons genéricos no protocolo Stremio: o usuário cola a URL do
  `manifest.json`; o app lê catálogos, busca (`search=`), episódios
  (`/meta`) e fontes (`/stream`) e toca a URL no player/Cast.
  Nenhum addon vem embutido ou indicado. Fontes torrent (infoHash)
  não são tocadas.
- Home em fileiras horizontais de pôsteres (Continuar assistindo,
  Filmes, Séries, Ao vivo no Brasil, Minha Lista), ícones vetoriais
  na navegação inferior, wordmark LumeTV, pôsteres maiores.

## v3.14 — URL de addon do jeito que circula
- Aceita `stremio://host/.../manifest.json` (convertido pra https),
  URL sem `/manifest.json`, sem esquema e com espaços/aspas em volta.
- Visual aprovado pelo Gus no Estúdio Visual: destaque #E50914,
  fundo #080808, pôster 104, player da Home 300 (retrato),
  espaçamento 12, canto 14, fonte base 16, densidade espaçosa.

## v3.16 — sem addons, listas que se atualizam
- Addons removidos por decisão do usuário (página, atalho, busca de
  fontes e segurar pôster). Nada de addon embutido/indicado.
- Listas importadas por URL ficam guardadas no aparelho; botão
  "Atualizar listas salvas" em Configurações e checagem automática
  1x/dia ao abrir reimportam somando e deduplicando por link do
  canal, sem apagar favoritos. Log mostra lidos/novos/já existiam
  por lista (link mascarado).

## v3.17 — watchdog do Cast ao vivo
- Canal ao vivo na TV que fica em buffering/idle (ou com a posição
  congelada) por mais de 10s é recarregado sozinho (mesmo HLS), até
  5 vezes; se não firmar, desce de qualidade/fonte variante sem
  repetir fonte tentada. Pausa do usuário nunca dispara; tocando
  estável por 30s zera os contadores. Cada recarga/descida vai pro log.

## v3.18 — Guia de programação (EPG/XMLTV) + layout de TV
- EPG configurável pelo usuário em Configurações: cola o link XMLTV
  do provedor (.xml ou .xml.gz); se a lista M3U trouxer o guia no
  cabeçalho (`url-tvg`/`x-tvg-url`), ele é guardado e atualizado
  sozinho. Nenhum guia vem embutido ou indicado.
- Programas de hoje/amanhã guardados no SQLite (tabela `epg`,
  índice por chave); canal casa pelo `tvg-id` da lista (agora
  gravado na importação) ou pelo nome normalizado. Lista ao vivo
  mostra "Agora HH:MM–HH:MM título", barra vermelha de progresso
  do programa e "A seguir HH:MM título"; o player mostra o
  programa atual no meta. Atualização automática 1x/dia ao abrir
  (guia com mais de 12h) e botão manual; guia que falha não apaga
  o anterior (parse em tabela temporária, troca só no sucesso).
- Layout inspirado em player de TV: linha ao vivo estilo guia
  (logo, canal, agora/a seguir, progresso), destino ativo da
  navegação em pílula discreta com borda vermelha, cards com canto
  14 e borda sutil, seção de EPG em card nas Configurações.
  Identidade mantida: preto #080808/branco/vermelho #E50914 e os
  tokens aprovados no Estúdio Visual.
- Crédito/inspiração: a ideia de guia XMLTV com agora/a seguir na
  lista ao vivo foi inspirada no StreamVault
  (github.com/Davidona/StreamVault-IPTV). Nenhum código, asset ou
  marca foi copiado — a implementação do LumeTV é original.
  Correção importante: a licença do StreamVault NÃO é MIT; desde
  abril/2026 é a StreamVault Source-Available License
  (Non-Commercial), conforme o README/LICENSE do projeto.

## v3.19 — provedores, backup, timeshift e legenda no Cast
- Provedores organizados: cada lista salva por link vira um provedor
  com nome (renomeável), liga/desliga pra atualização automática,
  última atualização, atualizar só ele e remover (canais ficam).
  Formato antigo de listas salvas é migrado sem perder nada.
- Backup/sincronização por arquivo JSON (exportar/importar em
  Configurações): provedores, favoritos, progresso e ajustes.
  Importar soma, nunca apaga. O arquivo contém os links das listas
  (com senha se tiver) — o app avisa antes de exportar.
- Timeshift no ao vivo: canal HLS com janela seekable ganha barra
  da janela, indicador de atraso ("-02:30" / "AO VIVO") e botão
  pra voltar à borda do vivo; pausar continua de onde parou
  enquanto a fonte guardar a janela. Na TV, a janela do receiver
  aparece do mesmo jeito. Fonte sem janela = sem barra, sem fingir.
- Chromecast: legenda externa (.srt/.vtt/OpenSubtitles) agora vai
  pra TV como faixa de texto WebVTT servida pelo próprio celular
  na rede local (receiver busca daí; nada sobe pra internet), com
  estilo legível e liga/desliga no diálogo do Cast, que ganhou
  também tocar/pausar e −10s/+10s. Carregar legenda já transmitindo
  recarrega na TV anexando a faixa.
- Crédito/inspiração: conceitos de vários provedores organizados,
  sincronização/backup e pausar o ao vivo inspirados no OpenTV
  (github.com/opentvproject/opentv), projeto de código aberto sob
  GPL-3.0 (verificado no repositório). Nenhum código foi copiado —
  a implementação do LumeTV é original, escrita a partir do
  comportamento/conceito; o crédito fica registrado aqui conforme
  o espírito da GPL.

## v3.20 — provedor GitHub genérico
- Em Configurações, cola o link de um repositório, pasta ou arquivo
  .m3u/.m3u8 do GitHub (github.com ou raw.githubusercontent.com).
  O app lista os arquivos de lista pela API pública do GitHub,
  importa e guarda como provedor.
- Na atualização das listas salvas (manual ou automática 1x/dia),
  compara o sha de cada arquivo: só baixa de novo o que mudou lá.
  Arquivo sem mudança é pulado (log registra).
- Nenhum repositório vem embutido ou indicado; só o que o usuário
  cola. Repositório precisa ser público (API sem login, com limite
  de consultas do GitHub). Teto de 50 arquivos de lista por provedor.

## v3.21 — redesign aprovado + listas em segundo plano
- Grade do guia na aba Ao vivo (Lista | Grade do guia): canais x horários
  (agora-30min até +3h), blocos proporcionais, linha vermelha do agora,
  toca no canal pra assistir e no programa pra ver detalhe. Sem EPG
  configurado, explica e mantém a lista. Conceito inspirado no OpenTV
  (GPL-3.0, verificado no repositório); implementação original, sem
  copiar código/asset, identidade preto/branco/vermelho do Estúdio.
- Detalhe de filme/série ao tocar no pôster (Home e Biblioteca): capa,
  meta, Assistir/Ver episódios, Minha Lista. Sem sinopse inventada.
- Atualização de listas por link/GitHub com serviço em primeiro plano
  (ListSyncService, notificação de progresso + wake lock parcial):
  sair do app não para mais a atualização no meio.
- Importação mais rápida: padrões de atributo/URL pré-compilados,
  UPDATE só quando algo mudou, lote transacional de 5 mil.

## v3.22 — design completo da prévia + área reservada + gestos
- Design aprovado aplicado em TODAS as telas (a v3.21 tinha aplicado
  só grade do guia + detalhe): tokens fundo #080808, cartão #161616,
  borda #262626, vermelho #E50914, raio 14, respiro de 28 acima dos
  títulos de fileira. Topbar com wordmark LumeTV, relógio e Cast
  circular; barra inferior Início/Guia/Filmes/Minha Lista/Ajustes
  com ícone linear (ativo branco com ícone vermelho).
- Início: hero tocável é o player (300dp) com selos AO VIVO/CC/HD
  só quando conhecidos, rodapé com canal/programa/horário/progresso;
  Continuar assistindo (miniatura, faltam X min, progresso), Ao vivo
  agora (toque leva ao Guia com o canal na prévia) e Filmes e séries
  em alta em pôsteres.
- Guia: prévia do canal selecionado no topo (programa, horário,
  progresso; Assistir/Favoritar/Pausar ao vivo funcionais), busca em
  pílula, chips, lista de cartões agora/a seguir e a grade do guia
  da v3.21 restilizada. Filmes e séries: grade de pôsteres 2:3 com
  selo de tipo/CC; toque abre o detalhe, não toca direto.
- Minha Lista: favoritos (canais e pôsteres) com vazio orientando.
  Ajustes agrupados em cartões: Provedores (ponto de status,
  interruptor), Listas e guia, Legenda (sempre ligada, tamanho
  P/M/G, fundo atrás do texto), Backup e sincronização, Sistema.
  Nenhuma função removida.
- Detalhe de filme/série em folha inferior: backdrop 16:8 com véu,
  título sobre a arte, metadados reais (sem sinopse inventada),
  Assistir/+Minha Lista/TV, episódios tocáveis e parecidos.
- Área reservada discreta (+18): conteúdo adulto detectado por
  nome/grupo (tokens inteiros — "sexta"/"Essex" não casam) fica fora
  de Início, busca, Guia, grade, favoritos normais, contagens, zap,
  parecidos, continuar e exportação normal. Entrada discreta em
  Minha Lista e Ajustes, PIN opcional (hash guardado, sessão até
  bloquear/fechar), favoritos de lá só aparecem lá, log sem nomes.
- Player: toque único alterna mostrar/esconder os controles de
  verdade; somem sozinhos em ~3,5s sem toque mesmo pausado (menu/
  diálogo aberto segura); pinça dá zoom na imagem com arrasto pra
  mover (legenda e controles não escalam) e duplo toque alterna
  zoom 1x/1,8x. Voltar, selos e Cast no topo; seek vermelho com
  bolinha, −10s/+10s, tempo, CC, qualidade e tela cheia na base.

## v3.23 — topo encolhível, episódios acháveis, sem toast de seek
- Início e Guia: o topo grande (hero/player e prévia do canal)
  encolhe ao deslizar pra baixo e só volta grande tocando nele;
  deslizar pra cima navegando não expande. Tocar pra assistir
  também expande o hero.
- Série sempre abre o detalhe com episódios agrupados por
  temporada (inclusive tocando na aba Filmes ou no Continuar
  assistindo — antes, na aba Filmes, tocava o episódio direto).
  Player de série ganhou botão de próximo episódio.
- Sem toast/alerta de −10s/+10s ao avançar/voltar.
- Ajustes organizado em categorias (Provedores, Listas e guia,
  Legenda, Backup e sincronização, Sistema), todas minimizadas
  por padrão; tocar na categoria expande. Importação em andamento
  abre Listas e guia sozinha pra mostrar progresso/cancelar.
- Controles do player somem de verdade: a causa era o tick de
  progresso chamando pokeControls a cada 500ms via
  onProgressChanged programático, resetando o prazo de sumir pra
  sempre em VOD. Agora só toque do usuário renova; buffering/
  pronto/tocando não ressuscitam controle escondido. Toque único
  esconde/mostra e some sozinho em ~3,5s sem toque.
