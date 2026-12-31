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
