# LumeTV

Player M3U para celular Android, com foco em legenda.

- Aba Lista: carregar lista por URL, colar conteúdo ou abrir arquivo .m3u
  (importações somam à biblioteca, sem duplicar o mesmo link)
- Canais: busca rápida mesmo com lista gigante, filtros Todos /
  Brasil/Português (pelo idioma/país que a própria lista informa) /
  Favoritos, e grupos mais frequentes
- Player Media3/ExoPlayer (HLS e progressivo, http e https, redirects
  entre protocolos, cabeçalhos de navegador, nova tentativa automática)
  com faixa de legenda, seleção de faixa e tamanho de letra ajustável
- Atualização pelo versao.json no GitHub (megusand/lumetv), igual ao
  Constela, com botão manual "Procurar atualizações" na aba Lista
- Aba Logs: registro de importação/player com copiar/compartilhar
  (senhas mascaradas)

Sem nenhuma lista de canais embutida: os links são do usuário e ficam
salvos só no aparelho.

Build: `bash build.sh` (baixa Media3 1.4.1 do Google Maven na primeira
vez para `libs/`, que fica fora do repositório).
