package br.gus.playerm3u;

import android.app.*;
import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import android.app.PictureInPictureParams;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.util.Rational;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;
import androidx.media3.common.*;
import androidx.media3.common.text.*;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter;
import androidx.media3.ui.CaptionStyleCompat;
import androidx.media3.ui.SubtitleView;
import androidx.mediarouter.media.MediaRouteSelector;
import androidx.mediarouter.media.MediaRouter;
import com.google.android.gms.cast.CastDevice;
import com.google.android.gms.cast.CastMediaControlIntent;
import com.google.android.gms.cast.MediaInfo;
import com.google.android.gms.cast.MediaLoadRequestData;
import com.google.android.gms.cast.MediaMetadata;
import com.google.android.gms.cast.MediaTrack;
import com.google.android.gms.cast.TextTrackStyle;
import com.google.android.gms.cast.MediaSeekOptions;
import com.google.android.gms.cast.MediaStatus;
import com.google.android.gms.cast.framework.CastContext;
import com.google.android.gms.cast.framework.CastSession;
import com.google.android.gms.cast.framework.SessionManagerListener;
import com.google.android.gms.cast.framework.media.RemoteMediaClient;
import com.google.android.gms.common.images.WebImage;

/**
 * LumeTV v3.3 — player M3U pessoal, foco em legenda.
 * Redesign: navy profundo + lima, cards com logo, saúde do canal visível.
 * Sem lista embutida: os links são do usuário e ficam só no aparelho.
 * Interface e estados seguem design_interface_aprendizado.py (checklist LumeTV).
 */
public class MainActivity extends Activity {
    static final String VERSION = "3.21";
    static final int VERSION_CODE = 35;

    // Paleta v3.6 premium (pedido do Gus, linguagem de streaming sem
    // copiar marca/asset de ninguém): preto #080808, vermelho #E50914,
    // branco, charcoal #141414, graphite #202020, cinza #A0A0A0.
    // Vermelho só no que importa: ação primária, seleção, ao vivo.
    static final int BG = Color.rgb(8, 8, 8);
    static final int SURFACE = Color.rgb(20, 20, 20);
    static final int SURFACE2 = Color.rgb(32, 32, 32);
    static final int ACCENT = Color.rgb(229, 9, 20);
    static final int ACCENT_SOFT = Color.rgb(255, 77, 85);
    static final int ON_ACCENT = Color.WHITE;
    static final int TEXT = Color.WHITE;
    static final int MUTED = Color.rgb(160, 160, 160);
    static final int OK = Color.rgb(74, 222, 128);
    static final int ERR = Color.rgb(248, 113, 113);
    static final int WARN = Color.rgb(251, 191, 36);
    // Tokens aprovados pelo Gus no Estúdio Visual (v3.14): destaque
    // #E50914, fundo #080808, pôster 104, player Home 300, espaçamento
    // 12, canto 14, fonte base 16, densidade espaçosa.
    static final int POSTER_W_DP = 104;
    static final int HOME_PLAYER_H_DP = 300;
    static final int SPACE_DP = 12;
    static final int CORNER_DP = 14;
    static final int BASE_FONT_SP = 16;

    static final Pattern MARKS_PAT = Pattern.compile("\\p{M}");
    static final Pattern BR_TOKEN_PAT = Pattern.compile(".*[\\(\\[\\s]br[\\)\\]\\s].*");
    static class Ch {
        String name, group, url, lang = "", country = "", logo = "", searchKey = "", tvgId = "";
        String epgNow = "", epgNext = ""; long epgStart = 0, epgStop = 0, epgNextStart = 0;
        int health = 0; // 0=não testado, 1=com sinal, 2=sem sinal
        int type = 0; // 0=ao vivo 1=filme 2=série
        String baseKey = "";
        int variants = 1, season = 0, episode = 0;
        long progPos = 0, progDur = 0;
        long healthTs = 0;
        boolean fav = false;
        Ch(String n, String g, String u) { name = n; group = g; url = u; }
        void refreshKey() {
            searchKey = norm(name + " " + group + " " + lang + " " + country);
        }
        static String norm(String t) {
            if (t == null) return "";
            String n = MARKS_PAT.matcher(java.text.Normalizer.normalize(
                    t, java.text.Normalizer.Form.NFD)).replaceAll("")
                    .toLowerCase(Locale.ROOT);
            return n;
        }
        // Listas tipo iptv-org: tvg-language costuma vir vazio; o país aparece
        // no group-title ("Brazil"), no tvg-country ("BR") ou no nome
        // ("ESPN (Brazil)", "TV Globo Brasilia"). Olhar TUDO, sem acento.
        boolean isBrazilPortuguese() {
            String l = " " + norm(lang + " " + country + " " + group + " " + name) + " ";
            if (l.contains("brazil") || l.contains("brasil") || l.contains("portuguese")
                    || l.contains("portugues") || l.contains("pt-br") || l.contains("pt_br"))
                return true;
            String lg = norm(lang).trim(), ct = norm(country).trim();
            if (lg.equals("por") || lg.equals("pt") || lg.startsWith("pt-") || lg.startsWith("pt_"))
                return true;
            if (ct.equals("br") || ct.equals("bra")) return true;
            // "(BR)" / "[BR]" / " BR " solto no nome ou grupo, sem casar dentro de palavra
            return BR_TOKEN_PAT.matcher(l).matches();
        }
    }

    // ---------- v3.0: ao vivo x on demand ----------
    static final int TYPE_LIVE = 0, TYPE_MOVIE = 1, TYPE_SERIES = 2;
    static final Pattern EP_PAT = Pattern.compile(
            "(?i)(?:S(\\d{1,2})\\s*E(\\d{1,3})|(\\d{1,2})x(\\d{1,3})|temporada\\s*(\\d{1,2}).{0,12}?episodio\\s*(\\d{1,3}))");
    static int[] seasonEpisode(String name) {
        Matcher m = EP_PAT.matcher(name == null ? "" : Ch.norm(name));
        if (!m.find()) return new int[]{0, 0};
        for (int i = 1; i <= 5; i += 2)
            if (m.group(i) != null)
                return new int[]{Integer.parseInt(m.group(i)), Integer.parseInt(m.group(i + 1))};
        return new int[]{0, 0};
    }
    static String seriesTitle(String name) {
        String n = name == null ? "" : name;
        Matcher m = Pattern.compile("(?i)\\bS\\d{1,2}\\s*E\\d{1,3}\\b|\\b\\d{1,2}x\\d{1,3}\\b").matcher(n);
        if (m.find()) n = n.substring(0, m.start());
        return n.replaceAll("[\\-–—:|]+\\s*$", "").trim();
    }
    static int classify(Ch c) {
        String url = (c.url == null ? "" : c.url).toLowerCase(Locale.ROOT);
        String path = url.split("\\?")[0];
        String grp = Ch.norm(c.group);
        int[] se = seasonEpisode(c.name);
        if (url.contains("/series/") || url.contains("/serie/") || se[1] > 0
                || grp.contains("serie") || grp.contains("novela") || grp.contains("temporada"))
            return TYPE_SERIES;
        boolean vodExt = path.endsWith(".mp4") || path.endsWith(".mkv") || path.endsWith(".avi")
                || path.endsWith(".mov") || path.endsWith(".webm");
        if (url.contains("/movie/") || url.contains("/movies/") || url.contains("/filme")
                || grp.contains("filme") || grp.contains("movie") || grp.contains("vod")
                || vodExt)
            return TYPE_MOVIE;
        return TYPE_LIVE;
    }
    static void classifyInto(Ch c) {
        c.type = classify(c);
        int[] se = seasonEpisode(c.name);
        c.season = se[0]; c.episode = se[1];
        String base = c.type == TYPE_SERIES ? seriesTitle(c.name) : c.name;
        c.baseKey = NameFilter.normalizeName(base);
        if (c.baseKey.isEmpty()) c.baseKey = Ch.norm(base).trim();
        // v3.4: nome vazio/só símbolos gerava base_key='' e essas linhas
        // voltavam pra fila da unificação pra sempre (loop 400000/20 no
        // log do Gus, queimando CPU/IO durante o vídeo). Chave única
        // estável por URL: nunca vazia, nunca agrupa estranhos.
        if (c.baseKey.isEmpty())
            c.baseKey = "sem-nome-" + Integer.toHexString(
                    (c.url == null ? "" : c.url).hashCode());
    }
    static String typeLabel(int t) {
        return t == TYPE_MOVIE ? "Filme" : t == TYPE_SERIES ? "Série" : "Ao vivo";
    }
    /** Nome limpo pra lista unificada: sem H.265/FHD/HD/SD no fim. */
    static String displayName(Ch c) {
        if (c == null || c.name == null) return "";
        if (c.type == TYPE_SERIES) return seriesTitle(c.name);
        String n = c.name.replaceAll("(?i)\\s*[\\(\\[|:\\-]?\\s*(h\\.?\\s?26[45]|x26[45]|hevc|av1|fhd|full\\s*hd|uhd|qhd|hd|sd|4k|8k|2160p|1440p|1080p|720p|480p|360p|60fps|30fps)\\s*[\\)\\]]?\\s*$", "").trim();
        return n.isEmpty() ? c.name : n;
    }

    static class ParseResult {
        int parsed;
        int lines, extinf, urls, skipped, groups, duplicates, hlsVariants, hlsSegments;
        boolean hlsStream;
        long bytes;
        String firstContent = "";
        String epgUrl = "";
    }

    /**
     * Filtro de importação por nomes (v2.0): só entram canais cujo nome
     * casa com um nome querido (grade preset ou lista do usuário), mantendo
     * TODAS as variantes (HD/SD/servidores) — dedupe continua só por URL.
     * Casamento: base normalizada exata > forma compacta > contenção de
     * tokens, sempre preferindo o nome mais específico (ESPN 2 não vira
     * ESPN; GloboNews não vira Globo). Empate ambíguo não casa.
     */
    static class NameFilter {
        static class Alias {
            String norm, compact;
            Set<String> tokens;
            int wantedIdx;
            boolean primary;
        }
        final List<String> wanted = new ArrayList<>();
        final int[] counts;
        final List<Alias> aliases = new ArrayList<>();
        final Map<String, List<Alias>> byNorm = new HashMap<>();
        final Map<String, List<Alias>> byCompact = new HashMap<>();
        final Map<String, List<Alias>> byToken = new HashMap<>();
        final Map<String, Integer> cache = new HashMap<>();
        final String label;
        long read = 0, matched = 0;

        NameFilter(List<String> names, String label) {
            this.label = label;
            Set<String> seen = new HashSet<>();
            for (String n : names) {
                String t = n == null ? "" : n.trim();
                if (t.isEmpty() || !seen.add(Ch.norm(t))) continue;
                wanted.add(t);
            }
            counts = new int[wanted.size()];
            for (int i = 0; i < wanted.size(); i++) addAliases(wanted.get(i), i);
        }

        void addAliases(String original, int idx) {
            Set<String> forms = new LinkedHashSet<>();
            forms.add(original);
            for (String part : original.split("/")) {
                String p = part.trim();
                if (p.isEmpty()) continue;
                forms.add(p);
                String main = p.replaceAll("\\([^)]*\\)", " ").trim();
                if (!main.isEmpty()) forms.add(main);
                Matcher m = Pattern.compile("\\(([^)]*)\\)").matcher(p);
                while (m.find()) if (!m.group(1).trim().isEmpty()) forms.add(m.group(1).trim());
            }
            boolean first = true;
            for (String form : forms) {
                String norm = normalizeName(form);
                if (norm.isEmpty()) continue;
                Alias a = new Alias();
                a.norm = norm;
                a.compact = norm.replace(" ", "");
                a.tokens = new LinkedHashSet<>(Arrays.asList(norm.split(" ")));
                a.wantedIdx = idx;
                a.primary = first;
                first = false;
                aliases.add(a);
                byNorm.computeIfAbsent(norm, k -> new ArrayList<>()).add(a);
                byCompact.computeIfAbsent(a.compact, k -> new ArrayList<>()).add(a);
                for (String tok : a.tokens)
                    byToken.computeIfAbsent(tok, k -> new ArrayList<>()).add(a);
            }
        }

        static final Set<String> DROP_TOKENS = new HashSet<>(Arrays.asList(
                "hd", "sd", "fhd", "uhd", "qhd", "4k", "8k", "1080p", "720p", "480p",
                "360p", "240p", "2160p", "1440p", "1080", "720", "480", "2160",
                "hevc", "h264", "h265", "x264", "x265", "av1", "vp9", "60fps", "30fps",
                "fullhd", "full", "ultra", "qualidade", "quality", "dolby", "atmos",
                "backup", "alt", "alternativo", "reserva", "servidor", "server",
                "fonte", "source", "channel", "network", "pt", "br"));

        static String normalizeName(String t) {
            if (t == null) return "";
            String n = Ch.norm(t);
            // v3.1: "H.265"/"H 265"/"x265" viram um token só removível —
            // antes viravam "h"+"265" e GLOBO RJ H.265 não unificava com FHD.
            n = n.replaceAll("\\bh\\.?\\s?26[45]\\b", " h265 ");
            n = n.replaceAll("\\bx\\.?\\s?26[45]\\b", " x265 ");
            n = n.replaceAll("\\bfull\\s*hd\\b", " fhd ");
            n = n.replaceAll("\\[[^]]*\\]", " ");
            n = n.replaceAll("\\([^)]*\\)", " ");
            n = n.replace("&", " e ").replace("+", " plus ");
            n = " " + n.replaceAll("[^a-z0-9]+", " ").trim() + " ";
            n = n.replace(" latin america ", " ").replace(" latino america ", " ")
                 .replace(" america latina ", " ").replace(" pt br ", " ");
            List<String> out = new ArrayList<>();
            for (String tok : n.trim().split("\\s+")) {
                if (tok.isEmpty() || DROP_TOKENS.contains(tok)) continue;
                out.add(tok);
            }
            return String.join(" ", out);
        }

        /** Índice do nome querido que casou, ou -1. Conta a variante. */
        int match(String channelName) {
            read++;
            String norm = normalizeName(channelName);
            Integer cached = cache.get(norm);
            int idx;
            if (cached != null) idx = cached;
            else {
                idx = matchUncached(norm);
                if (cache.size() < 200000) cache.put(norm, idx);
            }
            if (idx >= 0) { counts[idx]++; matched++; }
            return idx;
        }

        int matchUncached(String norm) {
            if (norm.isEmpty()) return -1;
            int best = bestOf(byNorm.get(norm), 10000);
            if (best >= 0) return best;
            best = bestOf(byCompact.get(norm.replace(" ", "")), 9900);
            if (best >= 0) return best;
            Set<String> found = new LinkedHashSet<>(Arrays.asList(norm.split(" ")));
            Set<Alias> candidates = new HashSet<>();
            for (String tok : found) {
                List<Alias> l = byToken.get(tok);
                if (l != null) candidates.addAll(l);
            }
            int bestScore = -1, bestIdx = -1;
            boolean tie = false;
            for (Alias a : candidates) {
                int score = containmentScore(a, found);
                if (score < 0) continue;
                if (score > bestScore) { bestScore = score; bestIdx = a.wantedIdx; tie = false; }
                else if (score == bestScore && a.wantedIdx != bestIdx) tie = true;
            }
            return tie ? -1 : bestIdx;
        }

        int bestOf(List<Alias> list, int base) {
            if (list == null || list.isEmpty()) return -1;
            int bestScore = -1, bestIdx = -1;
            boolean tie = false;
            for (Alias a : list) {
                int score = base + a.tokens.size() * 100 + (a.primary ? 1 : 0);
                if (score > bestScore) { bestScore = score; bestIdx = a.wantedIdx; tie = false; }
                else if (score == bestScore && a.wantedIdx != bestIdx) tie = true;
            }
            return tie ? -1 : bestIdx;
        }

        int containmentScore(Alias a, Set<String> found) {
            if (found.containsAll(a.tokens)) {
                Set<String> extraToks = new HashSet<>(found);
                extraToks.removeAll(a.tokens);
                int extra = extraToks.size();
                if (extra == 0) return 9000 + a.tokens.size() * 100;
                if (extra > 3) return -1;
                // Token extra que distingue canal irmão barra o casamento:
                // ESPN 7 não é ESPN, HBO Max não é HBO, TNT Novelas não é TNT.
                Set<String> distinguishing = new HashSet<>(Arrays.asList(
                        "max", "extra", "plus", "prime", "kids", "news", "sports",
                        "esporte", "esportes", "series", "movies", "family", "pop",
                        "signature", "xtreme", "mundi", "cult", "fun", "touch",
                        "pipoca", "premium", "action", "junior", "jr", "money",
                        "novelas", "live", "2000"));
                for (String t : extraToks)
                    if (t.matches("\\d+") || distinguishing.contains(t)) return -1;
                // Nome querido de um token só e curtinho (E!, OFF) só casa
                // exato ou com descritor óbvio — "Kenan & Kel" não é E!.
                if (a.tokens.size() == 1) {
                    String only = a.tokens.iterator().next();
                    Set<String> okExtra = new HashSet<>(Arrays.asList(
                            "tv", "ao", "vivo", "brasil", "brazil", "portugues",
                            "portuguese", "br", "pt"));
                    if (only.length() <= 2 && !okExtra.containsAll(extraToks)) return -1;
                }
                return a.tokens.size() * 100 - extra * 10;
            }
            if (a.tokens.containsAll(found)) {
                // Nome achado é pedaço do querido: só aceita se o que falta
                // é descritor genérico (TV/Rede/Canal), pra "Vida" não virar
                // qualquer coisa nem "Nick" virar Nick Jr.
                Set<String> missing = new HashSet<>(a.tokens);
                missing.removeAll(found);
                Set<String> generic = new HashSet<>(Arrays.asList("tv", "rede", "canal"));
                if (!generic.containsAll(missing)) return -1;
                return found.size() * 100 - missing.size() * 15;
            }
            return -1;
        }

        int notFoundCount() {
            int n = 0;
            for (int c : counts) if (c == 0) n++;
            return n;
        }

        List<String> notFound() {
            List<String> out = new ArrayList<>();
            for (int i = 0; i < wanted.size(); i++) if (counts[i] == 0) out.add(wanted.get(i));
            return out;
        }

        String matchedSummary() {
            List<String> parts = new ArrayList<>();
            for (int i = 0; i < wanted.size(); i++)
                if (counts[i] > 0) parts.add(wanted.get(i) + "=" + counts[i]);
            return String.join(", ", parts);
        }
    }

    /** Nomes de um txt colado/escolhido: um por linha, aceita "- Nome [..]". */
    static List<String> parseNameList(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\\R")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("==") || t.startsWith("#")) continue;
            if (t.startsWith("- ")) t = t.substring(2).trim();
            t = t.replaceAll("\\s*\\[[^]]*\\]\\s*$", "").trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    // v1.9: biblioteca no SQLite; memória só guarda a página visível.
    SQLiteDatabase db;
    long totalChannels = 0, shownTotal = 0;
    static final int PAGE = 200;
    final Map<Integer, List<Ch>> pageCache = new HashMap<>();
    volatile boolean importCancelled = false;
    Button cancelImportBtn;
    boolean selectAllFiltered = false;
    long selectAllTotal = 0;
    String selGroup = "Todos", selQuery = "";
    boolean selBr = false, selFav = false, selSignal = false;
    Runnable searchTask;
    int currentPos = -1;
    String group = "Todos";
    boolean favOnly = false;
    boolean brOnly = false;
    boolean signalOnly = false;
    volatile boolean testing = false;
    final Map<String, Bitmap> logoCache = Collections.synchronizedMap(
            new LinkedHashMap<String, Bitmap>(128, 0.75f, true) {
                protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) {
                    return size() > 120;
                }
            });
    final Set<String> logoInFlight = Collections.synchronizedSet(new HashSet<>());
    final Set<String> logoFailed = Collections.synchronizedSet(new HashSet<>());
    final java.util.concurrent.ExecutorService logoPool =
            java.util.concurrent.Executors.newFixedThreadPool(2);
    String groupBarSignature = "";
    // v3.1 performance: contagens em cache (290 mil linhas não podem
    // pagar COUNT agrupado a cada tecla/refresh)
    final Map<String, Long> countCache = new HashMap<>();
    boolean totalDirty = true;
    Button filterBtn, overflowBtn;
    TextView activeFilterText;
    BaseAdapter channelAdapter;
    SharedPreferences prefs;

    LinearLayout root, content, pageChannels, pageInsert, pagePlayer, pageLogs;
    Button refreshListsBtn; TextView savedListsStatus; boolean refreshingLists=false;
    LinearLayout providersBox; // v3.19 provedores organizados
    int reqBackupExport = 11, reqBackupImport = 12;
    Button liveEdgeBtn; boolean liveSeekableUi = false;
    java.net.ServerSocket subServer; int subServerPort = 0; // v3.19 legenda externa pro Cast
    boolean castSubsOn = true;
    EditText epgUrlIn; TextView epgStatus; Button epgRefreshBtn; boolean refreshingEpg=false; long epgCount=-1;
    ScrollView homeRowsScroll; LinearLayout homeRows; long homeRowsAt = 0;
    Button tabPlayer, tabChannels, tabInsert, tabLogs, tabLive, tabMyList;
    int navDest = 1; // v3.6: 0 Home 1 Biblioteca 2 Ao vivo 3 Minha Lista 4 Configurações
    GridView list;
    EditText search, urlIn, pasteIn;
    TextView status, nowPlaying, caption, insertStatus, channelsHeader, channelsSub, emptyText, logView;
    Button headerUpdateBtn, emptyBtn, favBtn, brBtn, allBtn, signalBtn, testBtn, fetchBtn, resumeBtn, retryBtn, replaceBtn, updateBtn, removeBadBtn;
    ImageButton playPauseBtn, prevBtn, nextBtn, favPlayerBtn;
    FrameLayout overlayControls; LinearLayout overlayTop, overlayBottom, overlayCenter;
    boolean controlsVisible = true, inPip = false;
    final Runnable hideControlsTask = () -> setControlsVisible(false);
    final Runnable hideStatusTask = () -> { if (status != null) status.setVisibility(View.GONE); };
    CheckBox autoRemoveBox;
    CheckBox nameFilterBox;
    Button nameSourceBtn, pickNamesBtn, cleanGradeBtn;
    EditText customNamesIn;
    boolean nameFilterOn = false, useCustomNames = false;
    int selType = -1; // -1 tudo 0 ao vivo 1 filmes 2 séries 3 on demand
    String seriesKey = null, seriesName = null;
    Button typeAllBtn, typeLiveBtn, typeVodBtn, typeMovieBtn, typeSeriesBtn, seriesBackBtn;
    LinearLayout headerBar, tabsBar, playerRow, playerRow2, seekRow, iconRowView;
    ImageButton[] overlayIconBtns;
    ImageButton fsBtn, pipBtn, qualityBtn, subMenuBtn, liveCapBtn, aspectBtn, castBtn, headerCastBtn;
    // v3.9 Chromecast (SDK oficial, Default Media Receiver CC1AD845)
    CastContext castContext; MediaRouter mediaRouter; MediaRouteSelector castSelector;
    CastSession castSession; String castDeviceName = ""; boolean castLoading = false;
    MediaRouter.Callback castRouteCb; // v3.10: criado preguiçoso no initCast, nunca no construtor
    // v3.12: confiabilidade do Cast ao vivo
    boolean castUserDisconnect = false; // só o botão Desconectar marca true
    int castReconnectAttempts = 0; String castLastDeviceName = "";
    Runnable castReconnectTask; PowerManager.WakeLock castWakeLock;
    String lastCastStatusLog = "";
    // v3.17: watchdog do Cast ao vivo — receiver em buffering/idle (ou
    // posição congelada) por >10s recarrega o mesmo canal HLS, até 5x;
    // depois desce de qualidade/fonte variante. No celular a reconexão
    // já voltava sozinha; na TV ninguém recarregava (relato do Theus).
    long castStallSince = 0, castPlayingSince = 0;
    long castLastPos = -1, castLastPosChangeAt = 0;
    int castWatchdogReloads = 0, castWatchdogDescents = 0;
    String castWatchdogUrl = "", castWatchdogGaveUpUrl = "";
    final java.util.Set<String> castWatchdogTried = new java.util.HashSet<>();
    int aspectMode = 0; // v3.5: 0=Ajustar (nada cortado) 1=Preencher 2=Esticar
    Button fsExitBtn;
    SeekBar seekBar; TextView timeCur, timeLeft; boolean seeking = false;
    boolean fullscreen = false;
    String lastSurfaceLog = "";
    View homeTitleView, homeSubView, homeScrollView;
    boolean hlsSwapTried = false; // v3.6: fallback .ts -> .m3u8 uma vez por canal
    static class SubCue { long start, end; String text; }
    final List<SubCue> extSubs = new ArrayList<>();
    String extSubLabel = "";
    long subOffsetMs = 0;
    int subColor = Color.WHITE, subBgAlpha = 190, subPos = 0;
    int reqSrt = 9;
    final Runnable tickTask = new Runnable() {
        public void run() { tick(); handler.postDelayed(this, 500); }
    };
    long lastProgSave = 0;
    int reqNames = 8;
    SubtitleView subtitleView;
    long lastCueLog = 0; int cueEvents = 0; int emptyCueEvents = 0; int cueSamplesLogged = 0;
    String lastTrackLogSig = "";
    boolean selectMode = false;
    final Set<String> selectedUrls = new HashSet<>();
    Button selectBtn, exportBtn, selAllBtn, selDeleteBtn, selCancelBtn, deleteAllBtn;
    LinearLayout selBar;
    TextView selCount;
    long lastHealthSave = 0;
    TextView playerTitle, playerMeta, testStatus;
    TextView updateStatus;
    boolean replaceMode = false;
    Ch currentCh;
    int retryCount = 0;
    int liveReconnects = 0; // v3.3: reconexões seguidas do ao vivo
    boolean reconnectPending = false; // v3.4: ENDED+erro não duplicam
    long readySince = 0; // v3.4: só zera contador após tocar estável
    // v3.5 diagnóstico do ao vivo
    long lastDropAt = 0, playStartAt = 0; int dropCountSession = 0;
    DefaultBandwidthMeter bandwidthMeter;
    boolean backfillRunning = false;
    final Handler handler = new Handler(Looper.getMainLooper());
    Runnable retryTask;
    ProgressBar progress;
    HorizontalScrollView groupScroll;
    LinearLayout groupBar, emptyBox;
    ScrollView insertScroll, logScroll;
    SurfaceView videoSurface;
    FrameLayout videoFrame;
    ExoPlayer player;
    int videoW = 0, videoH = 0;
    float capSize = 22;
    int reqFile = 7;
    StringBuilder logBuf = new StringBuilder();

    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    Button btn(String t, boolean primary) {
        Button b = new Button(this);
        b.setText(t);
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, BASE_FONT_SP);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setIncludeFontPadding(false);
        b.setTextColor(primary ? ON_ACCENT : TEXT);
        b.setTypeface(null, primary ? Typeface.BOLD : Typeface.NORMAL);
        b.setAllCaps(false);
        b.setBackground(rounded(primary ? ACCENT : SURFACE2, CORNER_DP));
        b.setLetterSpacing(0.02f);
        b.setPadding(dp(SPACE_DP), dp(SPACE_DP), dp(SPACE_DP), dp(SPACE_DP));
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        return b;
    }

    TextView tv(String t, float s, int color) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(s);
        v.setTextColor(color);
        v.setPadding(dp(4), dp(6), dp(4), dp(6));
        return v;
    }

    EditText et(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Color.rgb(125, 125, 125));
        e.setTextColor(TEXT);
        e.setTextSize(17);
        e.setBackground(rounded(SURFACE, 10));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        return e;
    }

    LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    LinearLayout.LayoutParams lpW(int w, int h, float weight) { return new LinearLayout.LayoutParams(w, h, weight); }
    LinearLayout.LayoutParams lpM(int w, int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = dp(top);
        return p;
    }

    // ---------- Logs (persistidos, com senha mascarada) ----------
    synchronized void log(String msg) {
        String ts = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(new Date());
        logBuf.append("[").append(ts).append("] ").append(msg).append("\n");
        if (logBuf.length() > 60000) logBuf.delete(0, logBuf.length() - 60000);
        if (prefs != null) prefs.edit().putString("logs", logBuf.toString()).apply();
        if (logView != null) runOnUiThread(() -> logView.setText(logBuf.toString()));
    }

    static String maskUrl(String u) {
        if (u == null) return "";
        return u.replaceAll("(?i)(username|password|pass|token|auth)=[^&\\s]*", "$1=•••");
    }


    void installCrashHandler() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                String trace = "v" + VERSION + " thread=" + t.getName() + "\n" + sw;
                if (trace.length() > 8000) trace = trace.substring(0, 8000);
                getSharedPreferences("p", 0).edit().putString("lastCrash", trace).commit();
                try (FileOutputStream fos = openFileOutput("crash.txt", MODE_PRIVATE)) {
                    fos.write(trace.getBytes("UTF-8"));
                }
            } catch (Exception ignored) {}
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("p", 0);
        installCrashHandler();
        initDb();
        capSize = prefs.getFloat("capSize", 22);
        aspectMode = prefs.getInt("aspectMode", 0);
        logBuf.append(prefs.getString("logs", ""));
        String prevCrash = prefs.getString("lastCrash", "");
        if (!prevCrash.isEmpty()) {
            prefs.edit().remove("lastCrash").apply();
            // log() ainda sem logView: grava direto no buffer+prefs
            log("CRASH anterior registrado:\n" + prevCrash);
        }

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(14), dp(8), dp(14), dp(4));
        setContentView(root);

        // Header compacto (fonte grande do sistema não pode comer a tela)
        LinearLayout header = new LinearLayout(this);
        headerBar = header;
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView mark = tv("▶", 15, ON_ACCENT);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(rounded(ACCENT, 8));
        mark.setPadding(dp(8), dp(2), dp(8), dp(2));
        header.addView(mark);
        TextView title = tv("", 24, TEXT);
        title.setText(android.text.Html.fromHtml("&nbsp;Lume<font color=\"#E50914\">TV</font>"));
        title.setTypeface(null, Typeface.BOLD);
        title.setLetterSpacing(-0.02f);
        title.setSingleLine(true);
        header.addView(title);
        TextView ver = tv("  v" + VERSION, 12, ACCENT_SOFT);
        ver.setSingleLine(true);
        header.addView(ver);
        View spacer = new View(this);
        header.addView(spacer, lpW(0, 1, 1));
        headerCastBtn = new ImageButton(this);
        headerCastBtn.setImageResource(R.drawable.ic_cast);
        headerCastBtn.setContentDescription("Transmitir para TV (Chromecast)");
        headerCastBtn.setColorFilter(Color.WHITE);
        headerCastBtn.setBackground(rounded(SURFACE2, 6));
        headerCastBtn.setPadding(dp(10), dp(8), dp(10), dp(8));
        headerCastBtn.setOnClickListener(v -> castDialog());
        header.addView(headerCastBtn, lp(dp(52), dp(40)));
        headerUpdateBtn = btn("↻", false);
        headerUpdateBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 17);
        headerUpdateBtn.setPadding(dp(10), dp(2), dp(10), dp(2));
        headerUpdateBtn.setContentDescription("Procurar atualizações");
        headerUpdateBtn.setOnClickListener(v -> checkUpdates(true));
        header.addView(headerUpdateBtn, lp(dp(52), dp(40)));
        root.addView(header, lp(-1, dp(40)));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, lpW(-1, 0, 1));

        buildPlayer();
        buildChannels();
        buildInsert();
        buildLogs();
        // Navegação inferior fixa: ícone+rótulo curto, uma linha, altura fixa
        LinearLayout tabs = new LinearLayout(this);
        tabsBar = tabs;
        tabs.setPadding(0, dp(4), 0, dp(2));
        // v3.6 navegação premium em 5 seções (logs/playlist vivem em
        // Configurações; nenhuma função removida)
        tabPlayer = btn("Home", false);
        tabChannels = btn("Biblioteca", false);
        tabLive = btn("Ao vivo", false);
        tabMyList = btn("Minha Lista", false);
        tabInsert = btn("Configurações", false);
        tabLogs = btn("Logs", false); // acessado dentro de Configurações
        Button[] allTabs = {tabPlayer, tabChannels, tabLive, tabMyList, tabInsert};
        int[] navIcons = {R.drawable.ic_home, R.drawable.ic_library, R.drawable.ic_live,
                R.drawable.ic_list, R.drawable.ic_settings};
        for (int i = 0; i < allTabs.length; i++) {
            allTabs[i].setCompoundDrawablesWithIntrinsicBounds(0, navIcons[i], 0, 0);
            allTabs[i].setCompoundDrawablePadding(dp(2));
        }
        tabs.setBackgroundColor(Color.BLACK);
        tabs.setPadding(0, dp(6), 0, dp(6));
        for (int i = 0; i < allTabs.length; i++) {
            allTabs[i].setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 11);
            allTabs[i].setEllipsize(null);
            allTabs[i].setPadding(dp(1), dp(2), dp(1), dp(2));
            allTabs[i].setMinHeight(dp(60));
            allTabs[i].setBackgroundColor(Color.TRANSPARENT);
            LinearLayout.LayoutParams p = lpW(0, dp(60), 1);
            tabs.addView(allTabs[i], p);
        }
        View navDivider = new View(this);
        navDivider.setBackgroundColor(SURFACE2);
        root.addView(navDivider, lp(-1, 1));
        root.addView(tabs);
        tabPlayer.setOnClickListener(v -> goNav(0));
        tabChannels.setOnClickListener(v -> goNav(1));
        tabLive.setOnClickListener(v -> goNav(2));
        tabMyList.setOnClickListener(v -> goNav(3));
        tabInsert.setOnClickListener(v -> goNav(4));
        tabLogs.setOnClickListener(v -> { show(pageLogs); logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN)); });

        subOffsetMs = prefs.getLong("subOffsetMs", 0);
        subColor = prefs.getInt("subColor", Color.WHITE);
        subBgAlpha = prefs.getInt("subBgAlpha", 190);
        subPos = prefs.getInt("subPos", 0);
        applyCaptionStyle();
        handler.postDelayed(tickTask, 600);
        log("LumeTV v" + VERSION + " aberto (Android " + Build.VERSION.RELEASE + ")");
        // v3.7 abertura defensiva: nenhum passo secundário derruba o app
        try { migrateLegacyAsync(); } catch (Exception e) { log("Abertura: migração falhou: " + e); }
        try { logFilterCounts("abertura"); } catch (Exception e) { log("Abertura: contagens falharam: " + e); }
        try { if (totalChannels == 0) goNav(4); else goNav(0); }
        catch (Exception e) { log("Abertura: navegação inicial falhou: " + e); try { show(pageChannels); } catch (Exception ignored) {} }
        try { refresh(); } catch (Exception e) { log("Abertura: refresh falhou: " + e); }
        // v3.10: Cast NÃO inicia na abertura (quebrou a v3.9); só ao tocar no botão Cast
        try { checkUpdates(false); } catch (Exception e) { log("Abertura: checagem de atualização falhou: " + e); }
        try { maybeAutoRefreshLists(); } catch (Exception e) { log("Abertura: listas salvas falhou: " + e); }
        try { maybeAutoRefreshEpg(); } catch (Exception e) { log("Abertura: EPG falhou: " + e); }
    }

    /** v3.6: navegação nas 5 seções; cada destino configura o filtro
     *  real da biblioteca (nada de tela falsa). */
    void goNav(int dest) {
        navDest = dest;
        if (dest == 1) { selType = -1; favOnly = false; seriesKey = null; seriesName = null; }
        else if (dest == 2) { selType = 0; favOnly = false; seriesKey = null; seriesName = null; }
        else if (dest == 3) { selType = -1; favOnly = true; seriesKey = null; seriesName = null; }
        if (dest == 0) { show(pagePlayer); refreshHomeRows(false); }
        else if (dest == 4) show(pageInsert);
        else { show(pageChannels); syncChips(); refresh(); }
    }

    void show(View p) {
        pagePlayer.setVisibility(p == pagePlayer ? View.VISIBLE : View.GONE);
        pageChannels.setVisibility(p == pageChannels ? View.VISIBLE : View.GONE);
        insertScroll.setVisibility(p == pageInsert ? View.VISIBLE : View.GONE);
        pageLogs.setVisibility(p == pageLogs ? View.VISIBLE : View.GONE);
        // microinteração sutil: fade curto da página que entra
        View entering = p == pagePlayer ? pagePlayer : p == pageChannels ? pageChannels
                : p == pageInsert ? insertScroll : pageLogs;
        if (entering != null && !fullscreen) {
            entering.setAlpha(0.35f);
            entering.animate().alpha(1f).setDuration(160).start();
        }
        Button[] tabs = {tabPlayer, tabChannels, tabLive, tabMyList, tabInsert};
        for (int i = 0; i < tabs.length; i++) {
            if (tabs[i] == null) continue;
            boolean sel = i == navDest && p != pageLogs;
            // selecionado: texto branco + sublinhado vermelho (sem oval gigante)
            // v3.18: destino ativo em pílula discreta com borda vermelha
            // (inspirado na navegação de TV do StreamVault, sem copiar asset)
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(sel ? SURFACE2 : Color.TRANSPARENT);
            bg.setCornerRadius(dp(CORNER_DP));
            if (sel) bg.setStroke(dp(1), ACCENT);
            tabs[i].setBackground(bg);
            tabs[i].setTextColor(sel ? TEXT : MUTED);
            tabs[i].setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
            tabs[i].setCompoundDrawableTintList(
                    android.content.res.ColorStateList.valueOf(sel ? ACCENT : MUTED));
        }
    }

    // ---------- Player (Media3/ExoPlayer) ----------
    void buildPlayer() {
        pagePlayer = new LinearLayout(this);
        pagePlayer.setOrientation(LinearLayout.VERTICAL);
        content.addView(pagePlayer, lpW(-1, 0, 1));

        nowPlaying = tv("Nenhum canal tocando ainda.", 17, TEXT);
        nowPlaying.setSingleLine(true);
        nowPlaying.setEllipsize(TextUtils.TruncateAt.END);
        nowPlaying.setTypeface(null, Typeface.BOLD);
        // título vive no overlay do vídeo (v3.2)

        String lastName = prefs.getString("lastName", "");
        String lastUrl = prefs.getString("lastUrl", "");
        long resumePos = lastUrl.isEmpty() ? 0 : savedProgress(lastUrl);
        // Sem último, procura o on demand assistido mais recente
        if (lastUrl.isEmpty()) {
            try (Cursor cur = db.rawQuery(
                    "SELECT c.name,c.url,p.pos FROM progress p JOIN channels c ON c.url=p.url "
                    + "WHERE p.pos>10000 ORDER BY p.ts DESC LIMIT 1", null)) {
                if (cur.moveToFirst()) {
                    lastName = cur.getString(0); lastUrl = cur.getString(1);
                    resumePos = cur.getLong(2);
                }
            } catch (Exception ignored) {}
        }
        final String resumeName = lastName, resumeUrl = lastUrl;
        resumeBtn = btn("↩ Continuar: " + lastName
                + (resumePos > 0 ? " (" + fmtTime(resumePos) + ")" : ""), true);
        resumeBtn.setVisibility(lastUrl.isEmpty() ? View.GONE : View.VISIBLE);
        resumeBtn.setOnClickListener(v -> {
            Ch rc = null;
            try (Cursor cur = db.rawQuery(
                    "SELECT name,grp,url,type,base_key,season,episode FROM channels WHERE url=?",
                    new String[]{resumeUrl})) {
                if (cur.moveToFirst()) {
                    rc = new Ch(cur.getString(0), cur.getString(1), cur.getString(2));
                    rc.type = cur.getInt(3);
                    rc.baseKey = cur.getString(4) == null ? "" : cur.getString(4);
                    rc.season = cur.getInt(5); rc.episode = cur.getInt(6);
                }
            } catch (Exception ignored) {}
            play(rc != null ? rc : new Ch(resumeName, "", resumeUrl));
        });
        // v3.6 Home: continuar assistindo + atalhos reais de categoria
        TextView homeTitle = tv("Continuar assistindo", 22, TEXT);
        homeTitleView = homeTitle;
        homeTitle.setTypeface(null, Typeface.BOLD);
        homeTitle.setPadding(0, dp(6), 0, 0);
        pagePlayer.addView(homeTitle);
        TextView homeSub = tv("Teu último canal ou episódio, direto ao ponto.", 13, MUTED);
        homeSubView = homeSub;
        homeSub.setPadding(0, 0, 0, dp(2));
        pagePlayer.addView(homeSub);
        pagePlayer.addView(resumeBtn, lpM(-1, -2, 6));
        HorizontalScrollView homeScroll = new HorizontalScrollView(this);
        homeScrollView = homeScroll;
        homeScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout homeRow = new LinearLayout(this);
        String[][] shortcuts = {{"Ao vivo", "2"}, {"Filmes", "5"}, {"Séries", "6"},
                {"On Demand", "7"}, {"Minha Lista", "3"}, {"Biblioteca", "1"}};
        for (String[] sc : shortcuts) {
            Button b = btn(sc[0], false);
            b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 13);
            b.setEllipsize(null);
            final int code = Integer.parseInt(sc[1]);
            b.setOnClickListener(v -> {
                if (code <= 3) { goNav(code); return; }
                navDest = 1; favOnly = false; seriesKey = null; seriesName = null;
                selType = code == 5 ? 1 : code == 6 ? 2 : 3;
                show(pageChannels); syncChips(); refresh();
            });
            LinearLayout.LayoutParams bp = lp(-2, dp(40));
            bp.rightMargin = dp(8);
            homeRow.addView(b, bp);
        }
        homeScroll.addView(homeRow);
        pagePlayer.addView(homeScroll, lpM(-1, dp(44), 6));
        videoFrame = new FrameLayout(this);
        // v3.6: recalcula a superfície a CADA mudança de tamanho do
        // container (rotação/tela cheia/PiP) — antes só postDelayed e a
        // superfície ficava com o tamanho do retrato em paisagem.
        // v3.7: listener DEPOIS de criar o videoFrame (na v3.6 ele era
        // adicionado antes do new e o app crashava na abertura com NPE).
        videoFrame.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            if (r - l != orr - ol || b - t != ob - ot) adjustVideoSize();
        });
        videoFrame.setBackground(rounded(Color.BLACK, CORNER_DP));
        videoFrame.setClipToOutline(true);
        // SurfaceView + SubtitleView por cima (PlayerView puxa AndroidX ausente)
        videoSurface = new SurfaceView(this);
        videoFrame.addView(videoSurface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        subtitleView = new SubtitleView(this);
        subtitleView.setApplyEmbeddedStyles(false);
        subtitleView.setApplyEmbeddedFontSizes(false);
        CaptionStyleCompat style = new CaptionStyleCompat(Color.WHITE,
                Color.argb(200, 0, 0, 0), Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, Typeface.DEFAULT_BOLD);
        subtitleView.setStyle(style);
        subtitleView.setFractionalTextSize(Math.max(0.035f, capSize / 420f), false);
        subtitleView.setBottomPaddingFraction(0.14f);
        videoFrame.addView(subtitleView, new FrameLayout.LayoutParams(-1, -1));
        caption = tv("", capSize, TEXT);
        caption.setGravity(Gravity.CENTER);
        caption.setTypeface(null, Typeface.BOLD);
        caption.setShadowLayer(4, 0, 2, Color.BLACK);
        caption.setBackgroundColor(Color.argb(190, 0, 0, 0));
        caption.setPadding(dp(10), dp(5), dp(10), dp(5));
        caption.setVisibility(View.GONE);
        FrameLayout.LayoutParams capLp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        capLp.bottomMargin = dp(76); capLp.leftMargin = dp(12); capLp.rightMargin = dp(12);
        videoFrame.addView(caption, capLp);

        // ---- v3.2: controles DENTRO do vídeo, como streaming de verdade ----
        overlayControls = new FrameLayout(this);
        // gradiente topo/baixo pra legibilidade sobre qualquer cena
        View shade = new View(this);
        GradientDrawable grad = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(190,0,0,0), Color.TRANSPARENT,
                          Color.TRANSPARENT, Color.argb(210,0,0,0)});
        grad.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        shade.setBackground(grad);
        overlayControls.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        overlayTop = new LinearLayout(this);
        overlayTop.setOrientation(LinearLayout.VERTICAL);
        overlayTop.setPadding(dp(16), dp(12), dp(16), dp(8));
        playerTitle = tv("Nenhum canal", 18, TEXT);
        playerTitle.setTypeface(null, Typeface.BOLD);
        playerTitle.setSingleLine(true);
        playerTitle.setEllipsize(TextUtils.TruncateAt.END);
        playerTitle.setPadding(0,0,0,0);
        playerMeta = tv("", 13, ACCENT_SOFT);
        playerMeta.setSingleLine(true);
        playerMeta.setEllipsize(TextUtils.TruncateAt.END);
        playerMeta.setPadding(0, dp(2), 0, 0);
        overlayTop.addView(playerTitle);
        overlayTop.addView(playerMeta);
        overlayControls.addView(overlayTop,
                new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        // centro: anterior/-10s, play-pause grande, próximo/+10s
        overlayCenter = new LinearLayout(this);
        overlayCenter.setGravity(Gravity.CENTER);
        prevBtn = iconBtn(R.drawable.ic_prev, "Canal anterior", 52, false);
        playPauseBtn = iconBtn(R.drawable.ic_play, "Tocar ou pausar", 72, true);
        nextBtn = iconBtn(R.drawable.ic_next, "Próximo canal", 52, false);
        prevBtn.setOnClickListener(v -> { pokeControls();
            if (currentCh != null && currentCh.type != TYPE_LIVE) { seekBy(-10000); toast("−10s"); }
            else zap(-1); });
        nextBtn.setOnClickListener(v -> { pokeControls();
            if (currentCh != null && currentCh.type != TYPE_LIVE) { seekBy(10000); toast("+10s"); }
            else zap(1); });
        playPauseBtn.setOnClickListener(v -> {
            if (isCasting()) { remoteToggle(); pokeControls(); return; }
            if (player == null || currentCh == null) { toast("Escolhe um canal na Biblioteca"); return; }
            if (player.isPlaying()) {
                player.pause();
                if (currentCh.type == TYPE_LIVE)
                    showStatus("Pausado — continua de onde parou se a fonte guardar a janela", TEXT, true);
            } else player.play();
            pokeControls();
        });
        LinearLayout.LayoutParams cLp = lp(dp(56), dp(56)); cLp.rightMargin = dp(28);
        overlayCenter.addView(prevBtn, cLp);
        LinearLayout.LayoutParams pLp = lp(dp(76), dp(76)); pLp.rightMargin = dp(28);
        overlayCenter.addView(playPauseBtn, pLp);
        overlayCenter.addView(nextBtn, lp(dp(56), dp(56)));
        overlayControls.addView(overlayCenter,
                new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        // status mínimo: pílula sobre o vídeo, some sozinha
        status = tv("", 13, TEXT);
        status.setGravity(Gravity.CENTER);
        status.setSingleLine(true);
        status.setEllipsize(TextUtils.TruncateAt.END);
        status.setBackground(rounded(Color.argb(190, 5, 10, 20), 999));
        status.setPadding(dp(14), dp(6), dp(14), dp(6));
        status.setVisibility(View.GONE);
        FrameLayout.LayoutParams stLp = new FrameLayout.LayoutParams(-2, -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        stLp.bottomMargin = dp(118);
        overlayControls.addView(status, stLp);

        retryBtn = btn("Tentar de novo", true);
        retryBtn.setVisibility(View.GONE);
        retryBtn.setOnClickListener(v -> { if (currentCh != null) { retryCount = 0; liveReconnects = 0; startPlayback(); } });
        FrameLayout.LayoutParams rtLp = new FrameLayout.LayoutParams(-2, dp(48),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        rtLp.bottomMargin = dp(150);
        overlayControls.addView(retryBtn, rtLp);

        // baixo: seek (VOD) + fileira de ícones
        overlayBottom = new LinearLayout(this);
        overlayBottom.setOrientation(LinearLayout.VERTICAL);
        overlayBottom.setPadding(dp(14), dp(6), dp(14), dp(10));
        seekRow = new LinearLayout(this);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        timeCur = tv("0:00", 12, TEXT); timeCur.setSingleLine(true); timeCur.setPadding(0,0,dp(6),0);
        timeLeft = tv("-0:00", 12, TEXT); timeLeft.setSingleLine(true); timeLeft.setPadding(dp(6),0,0,0);
        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        seekBar.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                pokeControls();
                if (fromUser && player != null && player.getDuration() > 0)
                    timeCur.setText(fmtTime(player.getDuration() * prog / 1000));
            }
            public void onStartTrackingTouch(SeekBar sb) { seeking = true; pokeControls(); }
            public void onStopTrackingTouch(SeekBar sb) {
                seeking = false;
                if (isCasting()) {
                    long dur = remoteDuration();
                    if (dur > 0) remoteSeek(dur * sb.getProgress() / 1000);
                } else if (player != null && liveSeekableUi) {
                    // v3.19 timeshift: barra = janela que a fonte guarda
                    Timeline.Window w = new Timeline.Window();
                    player.getCurrentTimeline().getWindow(player.getCurrentMediaItemIndex(), w);
                    long start = w.getPositionInFirstPeriodMs();
                    long target = start + (w.getDurationMs() - start) * sb.getProgress() / 1000;
                    player.seekTo(target);
                    log("Player: timeshift pra " + fmtTime(Math.max(0,
                            w.getDefaultPositionMs() - target)) + " atrás do vivo");
                } else if (player != null && player.getDuration() > 0) {
                    player.seekTo(player.getDuration() * sb.getProgress() / 1000);
                    saveProgress(true);
                }
                pokeControls();
            }
        });
        seekRow.addView(timeCur);
        seekRow.addView(seekBar, lpW(0, -2, 1));
        seekRow.addView(timeLeft);
        liveEdgeBtn = btn("● Ao vivo", true);
        liveEdgeBtn.setTextSize(13);
        liveEdgeBtn.setVisibility(View.GONE);
        liveEdgeBtn.setOnClickListener(v -> {
            pokeControls();
            if (isCasting()) {
                try { RemoteMediaClient r = castSession.getRemoteMediaClient();
                    if (r != null) r.seek(r.getApproximateLiveSeekableRangeEnd());
                } catch (Exception e) { log("Cast: voltar ao vivo falhou: " + e); }
            } else if (player != null) {
                player.seekToDefaultPosition();
                player.play();
                showStatus("Ao vivo", OK, true);
                log("Player: voltou pra borda do ao vivo (timeshift)");
            }
        });
        seekRow.addView(liveEdgeBtn, lpW(-2, dp(44), 0));
        seekRow.setVisibility(View.GONE);
        overlayBottom.addView(seekRow);

        LinearLayout iconRow = new LinearLayout(this);
        iconRow.setGravity(Gravity.CENTER_VERTICAL);
        favPlayerBtn = iconBtn(R.drawable.ic_star_outline, "Favoritar", 44, false);
        qualityBtn = iconBtn(R.drawable.ic_quality, "Qualidade e fonte", 44, false);
        subMenuBtn = iconBtn(R.drawable.ic_subtitles, "Legendas", 44, false);
        liveCapBtn = iconBtn(R.drawable.ic_transcribe, "Transcrição", 44, false);
        pipBtn = iconBtn(R.drawable.ic_pip, "Picture in picture", 44, false);
        aspectBtn = iconBtn(R.drawable.ic_aspect, "Proporção da imagem", 44, false);
        fsBtn = iconBtn(R.drawable.ic_fullscreen, "Tela cheia", 44, false);
        castBtn = iconBtn(R.drawable.ic_cast, "Transmitir para TV (Chromecast)", 44, false);
        favPlayerBtn.setOnClickListener(v -> { pokeControls();
            if (currentCh == null) { toast("Toca algo primeiro"); return; }
            toggleFav(currentCh); syncFavIcon();
            toast(currentCh.fav ? "Favoritado" : "Removido dos favoritos"); refresh(); });
        qualityBtn.setOnClickListener(v -> { pokeControls(); pickVariant(); });
        subMenuBtn.setOnClickListener(v -> { pokeControls(); subtitleMenu(); });
        liveCapBtn.setOnClickListener(v -> { pokeControls(); transcriptionDialog(); });
        aspectBtn.setOnClickListener(v -> { pokeControls(); cycleAspect(); });
        pipBtn.setOnClickListener(v -> enterPip());
        fsBtn.setOnClickListener(v -> toggleFullscreen());
        castBtn.setOnClickListener(v -> { pokeControls(); castDialog(); });
        TextView liveBadge = tv("", 12, ON_ACCENT);
        liveBadge.setTypeface(null, Typeface.BOLD);
        liveBadge.setBackground(rounded(ACCENT, 999));
        liveBadge.setPadding(dp(10), dp(3), dp(10), dp(3));
        liveBadge.setText("AO VIVO");
        liveBadge.setVisibility(View.GONE);
        liveBadge.setTag("liveBadge");
        // v3.3: selo AO VIVO fora da fileira de ícones — ele empurrava o
        // botão de tela cheia (último) pra fora da tela e o Gus não achava.
        // Selo vai no topo, ao lado do título.
        LinearLayout topRow = new LinearLayout(this);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        overlayTop.removeView(playerTitle);
        topRow.addView(playerTitle, lpW(0, -2, 1));
        LinearLayout.LayoutParams badgeLp = lp(-2, -2); badgeLp.leftMargin = dp(8);
        topRow.addView(liveBadge, badgeLp);
        overlayTop.addView(topRow, 0);
        // Botões com peso: dividem a largura disponível em qualquer tela/
        // fonte, alvo de toque >=48dp em telas comuns e NENHUM cortado.
        overlayIconBtns = new ImageButton[]{favPlayerBtn, qualityBtn, subMenuBtn,
                liveCapBtn, aspectBtn, castBtn, pipBtn, fsBtn};
        for (ImageButton b : overlayIconBtns) {
            LinearLayout.LayoutParams bp = lpW(0, dp(52), 1); bp.leftMargin = dp(2);
            b.setMinimumWidth(dp(44)); b.setMinimumHeight(dp(52));
            iconRow.addView(b, bp);
        }
        playerRow = iconRow;
        iconRowView = iconRow;
        overlayBottom.addView(iconRow);
        overlayControls.addView(overlayBottom,
                new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        videoFrame.addView(overlayControls, new FrameLayout.LayoutParams(-1, -1));
        fsExitBtn = btn("Sair da tela cheia", true);
        fsExitBtn.setVisibility(View.GONE);
        fsExitBtn.setOnClickListener(v -> toggleFullscreen());
        if (subtitleView != null) subtitleView.bringToFront();
        caption.bringToFront();
        overlayControls.bringToFront();

        final GestureDetector gd = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (player == null || currentCh == null) return true;
                boolean left = e.getX() < videoFrame.getWidth() / 2f;
                if (currentCh.type != TYPE_LIVE) {
                    seekBy(left ? -10000 : 10000);
                    toast(left ? "−10s" : "+10s");
                } else zap(left ? -1 : 1);
                pokeControls();
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                setControlsVisible(!controlsVisible);
                if (controlsVisible) pokeControls();
                return true;
            }
        });
        videoFrame.setOnTouchListener((v, e) -> gd.onTouchEvent(e));
        // v3.8: em retrato o player tem altura da proporção do vídeo
        // (16:9 até saber o tamanho real), não estica pra tela toda.
        pagePlayer.addView(videoFrame, lpM(-1, dp(HOME_PLAYER_H_DP), SPACE_DP));
        // v3.13 Home em fileiras horizontais de pôsteres (vibe catálogo)
        homeRows = new LinearLayout(this);
        homeRows.setOrientation(LinearLayout.VERTICAL);
        homeRowsScroll = new ScrollView(this);
        homeRowsScroll.setVerticalScrollBarEnabled(false);
        homeRowsScroll.addView(homeRows);
        pagePlayer.addView(homeRowsScroll, lpW(-1, 0, 1));
    }

    ImageButton iconBtn(int res, String desc, int sizeDp, boolean primary) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(res);
        b.setContentDescription(desc);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int pad = dp(primary ? 18 : 11);
        b.setPadding(pad, pad, pad, pad);
        b.setColorFilter(primary ? ON_ACCENT : Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(primary ? ACCENT : Color.argb(90, 0, 0, 0));
        b.setBackground(bg);
        return b;
    }

    void setControlsVisible(boolean vis) {
        controlsVisible = vis;
        if (overlayControls == null) return;
        overlayControls.animate().cancel();
        if (vis) {
            overlayControls.setVisibility(View.VISIBLE);
            overlayControls.animate().alpha(1f).setDuration(180).start();
        } else {
            overlayControls.animate().alpha(0f).setDuration(250)
                    .withEndAction(() -> {
                        if (!controlsVisible) overlayControls.setVisibility(View.INVISIBLE);
                    }).start();
        }
    }

    /** Mostra controles e agenda sumir em 3s se estiver tocando. */
    void pokeControls() {
        if (inPip) return;
        setControlsVisible(true);
        handler.removeCallbacks(hideControlsTask);
        if (player != null && player.isPlaying())
            handler.postDelayed(hideControlsTask, 3000);
    }

    void showStatus(String text, int color, boolean autoHide) {
        if (status == null) return;
        handler.removeCallbacks(hideStatusTask);
        if (text == null || text.isEmpty()) { status.setVisibility(View.GONE); return; }
        status.setText(text);
        status.setTextColor(color);
        status.setVisibility(View.VISIBLE);
        status.bringToFront();
        if (autoHide) handler.postDelayed(hideStatusTask, 3500);
    }

    void syncFavIcon() {
        if (favPlayerBtn == null) return;
        boolean fav = currentCh != null && currentCh.fav;
        favPlayerBtn.setImageResource(fav ? R.drawable.ic_star : R.drawable.ic_star_outline);
        favPlayerBtn.setColorFilter(fav ? WARN : Color.WHITE);
    }

    void syncPlayerMode() {
        boolean vod = currentCh != null && currentCh.type != TYPE_LIVE;
        if (prevBtn != null) {
            prevBtn.setImageResource(vod ? R.drawable.ic_replay10 : R.drawable.ic_prev);
            prevBtn.setContentDescription(vod ? "Voltar 10 segundos" : "Canal anterior");
        }
        if (nextBtn != null) {
            nextBtn.setImageResource(vod ? R.drawable.ic_forward10 : R.drawable.ic_next);
            nextBtn.setContentDescription(vod ? "Avançar 10 segundos" : "Próximo canal");
        }
        if (seekRow != null && !vod) seekRow.setVisibility(View.GONE);
        if (overlayTop != null) {
            View badge = overlayTop.findViewWithTag("liveBadge");
            if (badge != null) badge.setVisibility(
                    currentCh != null && !vod ? View.VISIBLE : View.GONE);
        }
        syncFavIcon();
    }

    /** v3.5: tela não apaga enquanto toca (nem em buffer/reconexão). */
    void updateKeepScreenOn() {
        boolean on = currentCh != null && (isCasting() || castReconnectTask != null
                || (player != null && (player.isPlaying()
                    || player.getPlaybackState() == Player.STATE_BUFFERING
                    || reconnectPending)));
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (videoFrame != null) videoFrame.setKeepScreenOn(on);
    }

    String aspectLabel() {
        return aspectMode == 1 ? "Preencher" : aspectMode == 2 ? "Esticar" : "Ajustar";
    }

    void cycleAspect() {
        aspectMode = (aspectMode + 1) % 3;
        prefs.edit().putInt("aspectMode", aspectMode).apply();
        // pílula única do player (toast empilhava no print do Gus)
        showStatus("Imagem: " + aspectLabel()
                + (aspectMode == 0 ? " (nada cortado)" : aspectMode == 1 ? " (corta as bordas)" : " (deforma)"),
                TEXT, true);
        log("Player: proporção=" + aspectLabel());
        adjustVideoSize();
    }

    /** v3.5: qualidade estimada pelo nome da variante (4=4K … 1=SD). */
    int qualityRank(Ch c) {
        String n = c == null || c.name == null ? "" : c.name.toLowerCase(Locale.ROOT);
        if (n.contains("4k") || n.contains("2160") || n.contains("uhd")) return 4;
        if (n.contains("fhd") || n.contains("1080") || n.contains("full hd")) return 3;
        if (n.contains("sd") || n.contains("480") || n.contains("360")) return 1;
        return 2; // HD/720/sem marca
    }

    String diagLive(String motivo) {
        long now = System.currentTimeMillis();
        long bufferedMs = -1; String fmt = "?";
        if (player != null) {
            try { bufferedMs = Math.max(0, player.getBufferedPosition() - player.getCurrentPosition()); }
            catch (Exception ignored) {}
            try {
                Format vf = player.getVideoFormat();
                if (vf != null) fmt = vf.width + "x" + vf.height
                        + (vf.bitrate > 0 ? " " + (vf.bitrate / 1000) + "kbps" : "");
            } catch (Exception ignored) {}
        }
        long bw = bandwidthMeter != null ? bandwidthMeter.getBitrateEstimate() : 0;
        return "Diag ao vivo: motivo=" + motivo
                + " canal=" + (currentCh != null ? currentCh.name : "?")
                + " qualidadeRank=" + qualityRank(currentCh)
                + " formato=" + fmt
                + " bufferMs=" + bufferedMs
                + " bandaEstimadaKbps=" + (bw > 0 ? bw / 1000 : -1)
                + " tocouMs=" + (readySince > 0 ? now - readySince : -1)
                + " desdeUltimaQuedaMs=" + (lastDropAt > 0 ? now - lastDropAt : -1)
                + " quedasSessao=" + dropCountSession
                + " reconexoesSeguidas=" + liveReconnects;
    }

    void ensurePlayer() {
        if (player != null) return;
        DefaultTrackSelector selector = new DefaultTrackSelector(this);
        selector.setParameters(selector.buildUponParameters()
                .setPreferredTextLanguage("por")
                .setPreferredTextRoleFlags(C.ROLE_FLAG_CAPTION | C.ROLE_FLAG_SUBTITLE)
                .setIgnoredTextSelectionFlags(0)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setSelectUndeterminedTextLanguage(true));
        // v3.4: volta aos valores estáveis pré-v3.3 (perto do padrão do
        // Media3). O buffer gigante da v3.3 (30s/120s, 64MB priorizando
        // tempo) fazia o player sugar a fonte .ts e a conexão caía em
        // STATE_ENDED a cada poucos segundos no log do Gus.
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(15000, 50000, 2500, 5000)
                .build();
        bandwidthMeter = new DefaultBandwidthMeter.Builder(this).build();
        player = new ExoPlayer.Builder(this)
                .setTrackSelector(selector)
                .setLoadControl(loadControl)
                .setBandwidthMeter(bandwidthMeter)
                .build();
        if (videoSurface != null) player.setVideoSurfaceView(videoSurface);
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) {
                updateKeepScreenOn();
                if (state == Player.STATE_BUFFERING) {
                    showStatus("Carregando…", TEXT, false);
                    pokeControls();
                } else if (state == Player.STATE_READY) {
                    // v3.4: tocar 2s e cair não zera o contador — senão o
                    // backoff nunca cresce e vira churn de reconexão.
                    // Só zera após 30s tocando estável no mesmo canal.
                    readySince = System.currentTimeMillis();
                    final Ch readyCh = currentCh;
                    final int recs = liveReconnects;
                    handler.postDelayed(() -> {
                        if (currentCh == readyCh && player != null && player.isPlaying()
                                && System.currentTimeMillis() - readySince >= 29000) {
                            if (recs > 0) log("Player: transmissão estável há 30s após "
                                    + recs + " reconexão(ões); contador zerado");
                            retryCount = 0; liveReconnects = 0;
                        }
                    }, 30000);
                    if (retryBtn != null) retryBtn.setVisibility(View.GONE);
                    int subs = countTextTracks();
                    showStatus(subs > 0
                            ? "Legenda disponível (" + subs + (subs == 1 ? " faixa" : " faixas") + ")"
                            : "Sem faixa de legenda neste canal",
                            subs > 0 ? OK : WARN, true);
                    pokeControls();
                    log("Player: tocando (ExoPlayer), faixas de legenda=" + subs);
                    markHealth(currentCh, 1);
                } else if (state == Player.STATE_ENDED) {
                    // v3.3: .ts ao vivo "termina" do nada quando a fonte
                    // fecha a conexão — isso não é fim, é queda. Reconecta.
                    if (currentCh != null && currentCh.type == TYPE_LIVE)
                        scheduleLiveReconnect("fim da transmissão (STATE_ENDED)");
                    else {
                        showStatus("Fim da transmissão", TEXT, false);
                        setControlsVisible(true);
                    }
                }
            }
            @Override public void onIsPlayingChanged(boolean isPlaying) {
                updateKeepScreenOn();
                playPauseBtn.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
                if (isPlaying) pokeControls(); else { handler.removeCallbacks(hideControlsTask); setControlsVisible(true); }
                if (!isPlaying) saveProgress(true);
            }
            @Override public void onPlayerError(PlaybackException error) {
                log("Player: ERRO ExoPlayer code=" + error.errorCode
                        + " (" + error.getErrorCodeName() + ") " + error.getMessage()
                        + " (tentativa " + (retryCount + 1) + ")");
                if (currentCh != null && currentCh.type == TYPE_LIVE) {
                    scheduleLiveReconnect("erro " + error.getErrorCodeName());
                } else if (currentCh != null && retryCount < 3) {
                    retryCount++;
                    int wait = retryCount * 2;
                    showStatus("Conexão falhou. Tentando de novo em "
                            + wait + "s (" + retryCount + "/3)…", WARN, false);
                    setControlsVisible(true);
                    log("Player: nova tentativa " + retryCount + "/3 em " + wait + "s");
                    retryTask = () -> startPlayback();
                    handler.postDelayed(retryTask, wait * 1000L);
                } else {
                    markHealth(currentCh, 2);
                    showStatus("Não deu play. " + humanPlayerError(error), ERR, false);
                    setControlsVisible(true);
                    if (retryBtn != null) retryBtn.setVisibility(View.VISIBLE);
                }
            }
            @Override public void onCues(CueGroup cueGroup) {
                if (!extSubs.isEmpty()) return; // legenda externa manda na tela
                if (subtitleView != null) {
                    subtitleView.setCues(cueGroup.cues);
                    subtitleView.bringToFront();
                }
                StringBuilder sb = new StringBuilder();
                for (Cue cue : cueGroup.cues) {
                    if (cue.text != null) {
                        if (sb.length() > 0) sb.append("\n");
                        sb.append(cue.text);
                    }
                }
                String txt = sb.toString().trim();
                caption.setText(txt);
                caption.setVisibility(txt.isEmpty() ? View.GONE : View.VISIBLE);
                if (!txt.isEmpty()) caption.bringToFront();
                cueEvents++;
                long now = System.currentTimeMillis();
                if (txt.isEmpty()) {
                    emptyCueEvents++;
                    if (emptyCueEvents <= 3 || now - lastCueLog > 30000) {
                        lastCueLog = now;
                        log("Legenda: cue chegou VAZIA (cues=" + cueGroup.cues.size()
                                + ", vazias=" + emptyCueEvents + ", evento nº " + cueEvents
                                + ") — a fonte manda faixa sem texto neste trecho");
                    }
                } else if (cueSamplesLogged < 3) {
                    cueSamplesLogged++;
                    lastCueLog = now;
                    log("Legenda: cue com texto (" + txt.length() + " chars): \""
                            + (txt.length() > 80 ? txt.substring(0, 80) + "…" : txt) + "\"");
                } else if (now - lastCueLog > 30000) {
                    lastCueLog = now;
                    log("Legenda: cues chegando (" + cueGroup.cues.size()
                            + " na tela, evento nº " + cueEvents + ", vazias=" + emptyCueEvents + ")");
                }
            }
            @Override public void onVideoSizeChanged(VideoSize size) {
                videoW = size.width;
                videoH = size.height;
                adjustVideoSize();
            }
            @Override public void onTracksChanged(Tracks tracks) {
                StringBuilder sig = new StringBuilder();
                Tracks.Group firstText = null; int firstTextIdx = -1; boolean anyTextSelected = false;
                for (Tracks.Group g : tracks.getGroups()) {
                    if (g.getType() != C.TRACK_TYPE_TEXT) continue;
                    for (int i = 0; i < g.length; i++) {
                        Format f = g.getTrackFormat(i);
                        sig.append(f.sampleMimeType).append("/").append(f.language)
                           .append("/").append(f.label).append("/sel=").append(g.isTrackSelected(i))
                           .append("/sup=").append(g.isTrackSupported(i)).append(";");
                        if (firstText == null && g.isTrackSupported(i)) { firstText = g; firstTextIdx = i; }
                        if (g.isTrackSelected(i)) anyTextSelected = true;
                    }
                }
                if (!sig.toString().equals(lastTrackLogSig)) {
                    lastTrackLogSig = sig.toString();
                    log("Player: faixas de legenda=" + countTextTracks()
                            + (sig.length() == 0 ? " (nenhuma)" : " [" + sig + "]"));
                }
                // CEA-608/708 muitas vezes vem sem idioma/role e o seletor não
                // escolhe sozinho: se há faixa de texto suportada e nenhuma
                // selecionada, liga a primeira (legenda é o coração do app).
                if (firstText != null && !anyTextSelected && player != null
                        && !player.getTrackSelectionParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) {
                    try {
                        player.setTrackSelectionParameters(player.getTrackSelectionParameters()
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .setOverrideForType(new TrackSelectionOverride(
                                        firstText.getMediaTrackGroup(), firstTextIdx))
                                .build());
                        log("Legenda: faixa de texto ligada automaticamente (nenhuma estava selecionada)");
                    } catch (Exception e) { log("Legenda: erro ao ligar automática " + e); }
                }
            }
        });
    }

    String humanPlayerError(PlaybackException e) {
        String n = e.getErrorCodeName();
        if (n.contains("NETWORK") || n.contains("TIMEOUT") || n.contains("CONNECTION"))
            return "O servidor não respondeu ou recusou a conexão (link vencido, token expirado ou rede instável).";
        if (n.contains("PARSING") || n.contains("FORMAT"))
            return "O formato deste canal não foi reconhecido pelo player.";
        if (n.contains("DECODER") || n.contains("DECODING"))
            return "Este aparelho não conseguiu decodificar o vídeo deste canal.";
        return "O servidor recusou o canal ou o link não está mais válido.";
    }

    int countTextTracks() {
        if (player == null) return 0;
        int subs = 0;
        for (Tracks.Group g : player.getCurrentTracks().getGroups())
            if (g.getType() == C.TRACK_TYPE_TEXT) subs += g.length;
        return subs;
    }

    /** Matemática da superfície (testável): Ajustar=fita inteira,
     *  Preencher=cover, Esticar=container inteiro. */
    static int[] videoSurfaceSize(int fw, int fh, int vw, int vh, int mode) {
        if (fw <= 0 || fh <= 0 || vw <= 0 || vh <= 0) return new int[]{fw, fh};
        if (mode == 2) return new int[]{fw, fh};
        float scale = mode == 1
                ? Math.max((float) fw / vw, (float) fh / vh)
                : Math.min((float) fw / vw, (float) fh / vh);
        return new int[]{Math.max(1, Math.round(vw * scale)),
                         Math.max(1, Math.round(vh * scale))};
    }

    void adjustVideoSize() {
        if (videoFrame == null) return;
        if (videoFrame.getWidth() <= 0 || videoFrame.getHeight() <= 0) {
            videoFrame.post(this::adjustVideoSize);
            return;
        }
        int fw = videoFrame.getWidth(), fh = videoFrame.getHeight();
        int vw = videoW > 0 ? videoW : 16, vh = videoH > 0 ? videoH : 9;
        if (!fullscreen && !inPip) {
            float ratio = Math.max(0.5f, Math.min(2.4f, (float) vw / vh));
            // Estúdio Visual: player da Home em retrato = 300dp aprovados
            boolean portrait = getResources().getConfiguration().orientation
                    == android.content.res.Configuration.ORIENTATION_PORTRAIT;
            int wantH = portrait ? dp(HOME_PLAYER_H_DP) : Math.round(fw / ratio);
            LinearLayout.LayoutParams clp =
                    (LinearLayout.LayoutParams) videoFrame.getLayoutParams();
            if (clp != null && (clp.weight != 0 || Math.abs(fh - wantH) > 2)) {
                clp.weight = 0; clp.height = wantH; clp.width = -1;
                videoFrame.setLayoutParams(clp);
                fh = wantH;
            }
        }
        int[] sz = videoSurfaceSize(fw, fh, vw, vh, aspectMode);
        if (videoSurface != null) {
            FrameLayout.LayoutParams cur =
                    (FrameLayout.LayoutParams) videoSurface.getLayoutParams();
            if (cur == null || cur.width != sz[0] || cur.height != sz[1]) {
                videoSurface.setLayoutParams(
                        new FrameLayout.LayoutParams(sz[0], sz[1], Gravity.CENTER));
            }
        }
        String sig = fw + "x" + fh + " video=" + vw + "x" + vh
                + " surface=" + sz[0] + "x" + sz[1] + " modo=" + aspectLabel()
                + " fullscreen=" + fullscreen;
        if (!sig.equals(lastSurfaceLog)) {
            lastSurfaceLog = sig;
            log("Player: tamanho container=" + sig);
        }
        if (subtitleView != null) subtitleView.bringToFront();
        if (caption != null) caption.bringToFront();
        if (overlayControls != null && !inPip) overlayControls.bringToFront();
    }

    /** v3.3: ao vivo caiu (ENDED/erro) — reconecta sozinho com espera
     *  crescente; a cada 3 quedas seguidas troca pra próxima fonte do
     *  mesmo canal. Só desiste depois de 12 tentativas seguidas. */
    void scheduleLiveReconnect(String motivo) {
        if (currentCh == null || currentCh.type != TYPE_LIVE) return;
        if (reconnectPending) return; // ENDED e erro juntos = uma reconexão só
        reconnectPending = true;
        if (retryTask != null) handler.removeCallbacks(retryTask);
        liveReconnects++;
        dropCountSession++;
        log(diagLive(motivo));
        lastDropAt = System.currentTimeMillis();
        updateKeepScreenOn();
        if (liveReconnects > 12) {
            reconnectPending = false;
            markHealth(currentCh, 2);
            showStatus("Transmissão caiu e não voltou. Tenta de novo ou troca a fonte em Qualidade.", ERR, false);
            setControlsVisible(true);
            if (retryBtn != null) retryBtn.setVisibility(View.VISIBLE);
            log("Player: ao vivo desistiu após 12 reconexões (" + motivo + ")");
            liveReconnects = 0;
            return;
        }
        int wait = new int[]{2,3,5,8,12,15}[Math.min(5, liveReconnects - 1)]; // v3.5: sem martelar o servidor
        boolean trocaFonte = liveReconnects >= 2; // v3.5: tenta fonte mais leve cedo
        showStatus("Reconectando… (" + liveReconnects + ")", WARN, false);
        log("Player: ao vivo caiu (" + motivo + "), reconectando em " + wait
                + "s (tentativa " + liveReconnects + "/12"
                + (trocaFonte ? ", trocando de fonte" : "") + ")");
        final Ch alvo = currentCh;
        retryTask = () -> {
            reconnectPending = false;
            if (currentCh != alvo) return;
            // v3.6: servidor fecha .ts após ~10-25s (diag: banda alta,
            // buffer 0). Muitos painéis Xtream servem o MESMO canal em
            // HLS trocando a extensão — tenta .m3u8 uma vez antes de
            // descer qualidade/trocar de fonte.
            String pathOnly = alvo.url == null ? "" : alvo.url.split("\\?")[0]
                    .toLowerCase(Locale.ROOT);
            if (liveReconnects >= 2 && !hlsSwapTried && pathOnly.endsWith(".ts")) {
                hlsSwapTried = true;
                String hlsUrl = alvo.url.replaceFirst("(?i)\\.ts(?=\\?|$)", ".m3u8");
                Ch hls = new Ch(alvo.name + " (HLS)", alvo.group, hlsUrl);
                hls.type = alvo.type; hls.baseKey = alvo.baseKey;
                hls.variants = alvo.variants; hls.fav = alvo.fav;
                hls.lang = alvo.lang; hls.country = alvo.country; hls.logo = alvo.logo;
                currentCh = hls;
                if (playerTitle != null) playerTitle.setText(hls.name);
                log("Player: tentando saída HLS do mesmo canal (.ts -> .m3u8): "
                        + maskUrl(hlsUrl));
                startPlayback();
                return;
            }
            if (trocaFonte) {
                // variantsOf já ordena: com sinal > HLS (.m3u8) > resto.
                // Troca pra melhor fonte diferente da atual, não pra próxima
                // da fila (que podia ser justamente a pior).
                List<Ch> vars = variantsOf(alvo);
                if (vars.size() > 1) {
                    // v3.5: queda repetida em 4K/FHD costuma ser banda —
                    // desce um degrau de qualidade antes de insistir.
                    int curRank = qualityRank(alvo);
                    Ch next = null;
                    if (curRank > 1) {
                        int bestRank = 0;
                        for (Ch v : vars) {
                            int r = qualityRank(v);
                            if (!v.url.equals(alvo.url) && r < curRank && r > bestRank
                                    && v.health != 2) { next = v; bestRank = r; }
                        }
                        if (next != null) log("Player: descendo qualidade rank "
                                + curRank + " -> " + bestRank + " (" + next.name + ")");
                    }
                    if (next == null && liveReconnects % 3 == 0)
                        for (Ch v : vars) if (!v.url.equals(alvo.url)
                                && qualityRank(v) <= curRank) { next = v; break; }
                    if (next == null) next = alvo;
                    next.variants = vars.size();
                    next.fav = alvo.fav;
                    currentCh = next;
                    if (playerTitle != null) playerTitle.setText(next.name);
                    prefs.edit().putString("lastName", next.name)
                            .putString("lastUrl", next.url).apply();
                    log("Player: trocando pra outra fonte do canal: " + next.name);
                }
            }
            startPlayback();
        };
        handler.postDelayed(retryTask, wait * 1000L);
    }

    void stopPlayback(boolean byUser) {
        resetCastWatchdog();
        saveProgress(true);
        if (retryTask != null) handler.removeCallbacks(retryTask);
        currentCh = null;
        retryCount = 0;
        liveReconnects = 0;
        reconnectPending = false;
        if (retryBtn != null) retryBtn.setVisibility(View.GONE);
        if (player != null) player.stop();
        updateKeepScreenOn();
        caption.setText(""); caption.setVisibility(View.GONE); if (subtitleView != null) subtitleView.setCues(null);
        if (byUser) {
            nowPlaying.setText("Parado.");
            showStatus("", TEXT, false);
            playPauseBtn.setImageResource(R.drawable.ic_play);
            setControlsVisible(true);
            log("Player: parado pelo usuário");
        }
    }

    @Override protected void onDestroy() {
        saveProgress(true);
        handler.removeCallbacks(tickTask);
        if (retryTask != null) handler.removeCallbacks(retryTask);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        try { if (mediaRouter != null) mediaRouter.removeCallback(castRouteCb); } catch (Exception ignored) {}
        if (castReconnectTask != null) handler.removeCallbacks(castReconnectTask);
        releaseCastWake();
        if (player != null) { player.release(); player = null; }
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // layout ainda não refeito aqui: o listener de layout corrige,
        // e estes posts são cinto de segurança pós-rotação.
        if (videoFrame != null) videoFrame.requestLayout();
        handler.postDelayed(this::adjustVideoSize, 120);
        handler.postDelayed(this::adjustVideoSize, 400);
        adjustIconRow();
        applyOverlayScale();
        refresh(); // colunas da grade conforme nova largura (tablet/rotação)
    }

    /** v3.4: em paisagem/tela cheia o overlay encolhe — no print do Gus
     *  os círculos dos ícones estavam enormes sobre o vídeo. */
    void applyOverlayScale() {
        boolean land = fullscreen || getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        int center = land ? 44 : 56, play = land ? 60 : 76, iconH = land ? 44 : 52;
        if (prevBtn != null) prevBtn.setLayoutParams(lp(dp(center), dp(center)));
        if (nextBtn != null) nextBtn.setLayoutParams(lp(dp(center), dp(center)));
        if (playPauseBtn != null) {
            LinearLayout.LayoutParams p = lp(dp(play), dp(play));
            p.leftMargin = dp(land ? 20 : 28); p.rightMargin = dp(land ? 20 : 28);
            playPauseBtn.setLayoutParams(p);
        }
        if (overlayIconBtns != null)
            for (ImageButton b : overlayIconBtns) {
                LinearLayout.LayoutParams bp = lpW(0, dp(iconH), 1);
                bp.leftMargin = dp(2);
                b.setLayoutParams(bp);
                b.setMinimumHeight(dp(iconH));
            }
        if (overlayTop != null)
            overlayTop.setPadding(dp(land ? 20 : 16), dp(land ? 8 : 12),
                    dp(land ? 20 : 16), dp(4));
        if (overlayBottom != null)
            overlayBottom.setPadding(dp(land ? 20 : 14), dp(2), dp(land ? 20 : 14), dp(land ? 6 : 10));
        if (playerTitle != null) playerTitle.setTextSize(land ? 16 : 18);
    }

    /** Fileira de ícones: em paisagem/tela larga não estica os botões;
     *  em retrato estreito os pesos garantem que nenhum é cortado. */
    void adjustIconRow() {
        if (iconRowView == null) return;
        iconRowView.post(() -> {
            int wDp = (int) (iconRowView.getWidth()
                    / getResources().getDisplayMetrics().density);
            int pad = Math.max(0, (wDp - 490) / 2);
            iconRowView.setPadding(dp(pad), 0, dp(pad), 0);
        });
    }

    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (player != null && player.isPlaying() && currentCh != null) enterPip();
    }

    @Override public void onPictureInPictureModeChanged(boolean isInPip,
            Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPip, newConfig);
        inPip = isInPip;
        // Na janelinha só o vídeo: some header, abas, overlay e legenda reserva
        int vis = isInPip ? View.GONE : View.VISIBLE;
        if (headerBar != null) headerBar.setVisibility(vis);
        if (tabsBar != null) tabsBar.setVisibility(vis);
        if (resumeBtn != null && isInPip) resumeBtn.setVisibility(View.GONE);
        if (homeTitleView != null) homeTitleView.setVisibility(vis);
        if (homeSubView != null) homeSubView.setVisibility(vis);
        if (homeScrollView != null) homeScrollView.setVisibility(vis);
        if (homeRowsScroll != null) homeRowsScroll.setVisibility(vis);
        if (overlayControls != null)
            overlayControls.setVisibility(isInPip ? View.GONE : View.VISIBLE);
        if (caption != null && isInPip) caption.setVisibility(View.GONE);
        root.setPadding(isInPip ? 0 : dp(14), isInPip ? 0 : dp(8),
                isInPip ? 0 : dp(14), isInPip ? 0 : dp(4));
        if (isInPip) {
            show(pagePlayer);
            handler.removeCallbacks(hideControlsTask);
        } else {
            overlayControls.setAlpha(1f);
            controlsVisible = true;
            pokeControls();
        }
        handler.postDelayed(this::adjustVideoSize, 200);
        log("Player: PiP " + (isInPip ? "janela só com vídeo" : "voltou pra tela cheia do app"));
    }

    @Override public void onBackPressed() {
        if (fullscreen) { toggleFullscreen(); return; }
        if (seriesKey != null && pageChannels.getVisibility() == View.VISIBLE) {
            seriesKey = null; seriesName = null; selType = 2; syncChips(); refresh(); return;
        }
        super.onBackPressed();
    }

    static String fmtTime(long ms) {
        if (ms < 0) ms = 0;
        long sec = ms / 1000, h = sec / 3600, m = (sec % 3600) / 60, ss = sec % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, ss)
                     : String.format(Locale.ROOT, "%d:%02d", m, ss);
    }

    void tick() {
        if (isCasting() && currentCh != null) { tickCast(); return; }
        if (player == null || currentCh == null) return;
        long pos = player.getCurrentPosition();
        long dur = player.getDuration();
        boolean vod = currentCh.type != TYPE_LIVE && dur > 0;
        // v3.19 timeshift: ao vivo HLS com janela seekable ganha barra
        liveSeekableUi = false;
        if (!vod && currentCh.type == TYPE_LIVE && player.isCurrentMediaItemLive()
                && player.isCurrentMediaItemSeekable()) {
            try {
                Timeline.Window w = new Timeline.Window();
                player.getCurrentTimeline().getWindow(player.getCurrentMediaItemIndex(), w);
                long start = w.getPositionInFirstPeriodMs();
                long span = w.getDurationMs() - start;
                if (span > 30000) {
                    liveSeekableUi = true;
                    if (seekRow != null) seekRow.setVisibility(View.VISIBLE);
                    if (!seeking) {
                        seekBar.setProgress((int) (1000 * Math.max(0, pos - start) / span));
                        long behind = Math.max(0, w.getDefaultPositionMs() - pos);
                        timeCur.setText(behind < 8000 ? "AO VIVO" : "-" + fmtTime(behind));
                        timeLeft.setText(fmtTime(span));
                    }
                    if (liveEdgeBtn != null) liveEdgeBtn.setVisibility(
                            w.getDefaultPositionMs() - pos > 8000 ? View.VISIBLE : View.GONE);
                }
            } catch (Exception ignored) {}
        }
        if (!liveSeekableUi && liveEdgeBtn != null) liveEdgeBtn.setVisibility(View.GONE);
        if (seekRow != null && !liveSeekableUi) seekRow.setVisibility(vod ? View.VISIBLE : View.GONE);
        if (vod && !seeking) {
            seekBar.setProgress((int) (1000 * pos / Math.max(1, dur)));
            timeCur.setText(fmtTime(pos));
            timeLeft.setText("-" + fmtTime(Math.max(0, dur - pos)));
        }
        if (!extSubs.isEmpty()) showExtSubAt(pos + subOffsetMs);
        if (vod && player.isPlaying()
                && System.currentTimeMillis() - lastProgSave > 5000) saveProgress(false);
    }

    void seekBy(long delta) {
        if (currentCh == null || currentCh.type == TYPE_LIVE) return;
        if (isCasting()) { remoteSeek(Math.max(0, remotePosition() + delta)); return; }
        if (player == null) return;
        long dur = player.getDuration();
        long target = Math.max(0, player.getCurrentPosition() + delta);
        if (dur > 0) target = Math.min(target, dur - 1000);
        player.seekTo(target);
        saveProgress(true);
    }

    void saveProgress(boolean force) {
        if (player == null || currentCh == null || currentCh.type == TYPE_LIVE || db == null) return;
        long pos = player.getCurrentPosition(), dur = player.getDuration();
        if (pos < 3000 || dur <= 0) return;
        lastProgSave = System.currentTimeMillis();
        ContentValues v = new ContentValues();
        v.put("url", currentCh.url); v.put("pos", pos); v.put("dur", dur);
        v.put("ts", lastProgSave);
        try { db.insertWithOnConflict("progress", null, v, SQLiteDatabase.CONFLICT_REPLACE); }
        catch (Exception e) { log("Progresso: erro ao salvar " + e); }
        currentCh.progPos = pos; currentCh.progDur = dur;
    }

    long savedProgress(String url) {
        try (Cursor c = db.rawQuery("SELECT pos,dur FROM progress WHERE url=?",
                new String[]{url})) {
            if (c.moveToFirst()) {
                long pos = c.getLong(0), dur = c.getLong(1);
                if (pos > 10000 && (dur <= 0 || pos < dur - 30000)) return pos;
            }
        } catch (Exception ignored) {}
        return 0;
    }

    void toggleFullscreen() {
        fullscreen = !fullscreen;
        int vis = fullscreen ? View.GONE : View.VISIBLE;
        if (headerBar != null) headerBar.setVisibility(vis);
        if (tabsBar != null) tabsBar.setVisibility(vis);
        if (resumeBtn != null && fullscreen) resumeBtn.setVisibility(View.GONE);
        if (homeTitleView != null) homeTitleView.setVisibility(vis);
        if (homeSubView != null) homeSubView.setVisibility(vis);
        if (homeScrollView != null) homeScrollView.setVisibility(vis);
        if (homeRowsScroll != null) homeRowsScroll.setVisibility(vis);
        setRequestedOrientation(fullscreen
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        // v3.6: tela cheia DE VERDADE — janela ocupa o display inteiro
        // (sem inset de status/nav/cutout comendo altura), container do
        // vídeo = display, sem margem/canto arredondado.
        android.view.Window win = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            win.setDecorFitsSystemWindows(!fullscreen);
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.layoutInDisplayCutoutMode = fullscreen
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
            win.setAttributes(lp);
        }
        View decor = win.getDecorView();
        decor.setSystemUiVisibility(fullscreen
                ? View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                  | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                  | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                  | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                  | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                : View.SYSTEM_UI_FLAG_VISIBLE);
        if (fsBtn != null) {
            fsBtn.setImageResource(fullscreen ? R.drawable.ic_fullscreen_exit
                    : R.drawable.ic_fullscreen);
            fsBtn.setContentDescription(fullscreen ? "Sair da tela cheia" : "Tela cheia");
        }
        pokeControls();
        root.setBackgroundColor(fullscreen ? Color.BLACK : BG);
        root.setPadding(fullscreen ? 0 : dp(10), fullscreen ? 0 : dp(6),
                fullscreen ? 0 : dp(10), fullscreen ? 0 : dp(4));
        if (content != null) content.setPadding(0, 0, 0, 0);
        if (pagePlayer != null) pagePlayer.setPadding(0, 0, 0, 0);
        if (videoFrame != null) {
            videoFrame.setBackgroundColor(Color.BLACK);
            videoFrame.setClipToOutline(!fullscreen);
            LinearLayout.LayoutParams flp =
                    (LinearLayout.LayoutParams) videoFrame.getLayoutParams();
            if (flp != null) {
                flp.topMargin = fullscreen ? 0 : dp(6);
                flp.width = -1; flp.height = fullscreen ? 0 : dp(220); flp.weight = fullscreen ? 1 : 0;
                videoFrame.setLayoutParams(flp);
            }
            videoFrame.requestLayout();
        }
        applyOverlayScale();
        handler.postDelayed(this::adjustVideoSize, 150);
        handler.postDelayed(this::adjustVideoSize, 450);
        handler.postDelayed(this::adjustIconRow, 260);
        log("Player: tela cheia " + (fullscreen ? "ligada" : "desligada"));
    }

    void enterPip() {
        if (Build.VERSION.SDK_INT < 26) { toast("PiP não existe neste Android"); return; }
        if (player == null || currentCh == null) { toast("Toca algo primeiro pra usar o PiP"); return; }
        try {
            Rational ratio = (videoW > 0 && videoH > 0)
                    ? new Rational(videoW, videoH) : new Rational(16, 9);
            // PiP só aceita proporção entre 0.418 e 2.39
            float r = (float) ratio.getNumerator() / ratio.getDenominator();
            if (r < 0.42f || r > 2.38f) ratio = new Rational(16, 9);
            PictureInPictureParams.Builder pb = new PictureInPictureParams.Builder()
                    .setAspectRatio(ratio);
            // PiP recorta a partir do retângulo do VÍDEO, não da tela inteira
            // (antes a janelinha mostrava a navegação inferior cortada)
            Rect hint = new Rect();
            if (videoSurface != null && videoSurface.getGlobalVisibleRect(hint)
                    && hint.width() > 0 && hint.height() > 0)
                pb.setSourceRectHint(hint);
            if (Build.VERSION.SDK_INT >= 31) pb.setAutoEnterEnabled(true);
            PictureInPictureParams params = pb.build();
            boolean ok = enterPictureInPictureMode(params);
            log("Player: PiP " + (ok ? "entrou" : "recusado pelo sistema"));
            if (!ok) toast("O sistema recusou o PiP Confere a permissão do app nas configurações.");
        } catch (Exception e) {
            log("Player: PiP erro " + e);
            toast("PiP não disponível aqui ");
        }
    }

    String qualityLabel(Ch v) {
        String n = Ch.norm(v.name + " " + v.url);
        String q = n.contains("4k") || n.contains("2160") ? "4K"
                : n.contains("1080") || n.contains("fhd") ? "1080p FHD"
                : n.contains("720") || n.contains(" hd") ? "720p HD"
                : n.contains("480") || n.contains(" sd") ? "480p SD" : "Fonte";
        return q + " — " + v.name
                + (v.health == 1 ? "  ● com sinal" : v.health == 2 ? "  ● sem sinal" : "")
                + (currentCh != null && v.url.equals(currentCh.url) ? "  ✓ atual" : "");
    }

    void pickVariant() {
        if (currentCh == null) { toast("Toca um canal primeiro"); return; }
        if (currentCh.type != TYPE_LIVE) {
            toast("Qualidade/fonte é pros canais ao vivo; on demand é arquivo único");
            return;
        }
        final List<Ch> vars = variantsOf(currentCh);
        if (vars.size() <= 1) {
            toast("Este canal só tem 1 fonte na lista");
            log("Qualidade: " + currentCh.name + " só tem 1 fonte");
            return;
        }
        String[] labels = new String[vars.size()];
        for (int i = 0; i < vars.size(); i++) labels[i] = qualityLabel(vars.get(i));
        new AlertDialog.Builder(this)
                .setTitle("Qualidade / fonte — " + currentCh.name + " (" + vars.size() + ")")
                .setItems(labels, (d, w) -> {
                    Ch chosen = vars.get(w);
                    log("Qualidade: trocando pra " + chosen.name
                            + " [" + maskUrl(chosen.url) + "]");
                    int pos = currentPos;
                    play(chosen, pos);
                }).show();
    }

    void transcriptionDialog() {
        boolean liveCaptionOn = false;
        try {
            android.view.accessibility.CaptioningManager cm =
                    (android.view.accessibility.CaptioningManager)
                            getSystemService(Context.CAPTIONING_SERVICE);
            liveCaptionOn = cm != null && cm.isEnabled();
        } catch (Exception ignored) {}
        log("Transcrição: diálogo aberto (Legenda Instantânea do sistema "
                + (liveCaptionOn ? "LIGADA" : "desligada/não detectada") + ")");
        new AlertDialog.Builder(this)
                .setTitle("Transcrição automática")
                .setMessage("Sinceridade: embutir transcrição de verdade no LumeTV hoje não é viável leve.\n\n"
                        + "• O reconhecedor de voz do Android escuta o MICROFONE, não o áudio interno do vídeo.\n"
                        + "• Whisper no aparelho exigiria baixar um modelo de centenas de MB e torrar bateria/processador — inviável neste celular e neste app.\n\n"
                        + "O caminho real é a Legenda Instantânea (Live Caption) do próprio Android: ela transcreve o áudio de qualquer vídeo tocando, por cima do app.\n\n"
                        + "Estado detectado: " + (liveCaptionOn
                            ? "ligada ✅ — se não aparece, ativa em Acessibilidade > Legenda Instantânea."
                            : "desligada ou não detectada neste aparelho."))
                .setPositiveButton("Abrir Acessibilidade", (d, w) -> {
                    try {
                        startActivity(new Intent(
                                android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (Exception e) { toast("Não consegui abrir as configurações"); }
                })
                .setNeutralButton("Config. de legenda", (d, w) -> {
                    try {
                        startActivity(new Intent(
                                android.provider.Settings.ACTION_CAPTIONING_SETTINGS));
                    } catch (Exception e) {
                        try {
                            startActivity(new Intent(
                                    android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
                        } catch (Exception e2) { toast("Não consegui abrir as configurações"); }
                    }
                })
                .setNegativeButton("Fechar", null).show();
    }

    // ---------- Legenda externa / aparência / OpenSubtitles ----------
    void applyCaptionStyle() {
        if (caption != null) {
            caption.setTextSize(capSize);
            caption.setTextColor(subColor);
            caption.setBackgroundColor(Color.argb(subBgAlpha, 0, 0, 0));
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) caption.getLayoutParams();
            if (lp != null) {
                lp.gravity = subPos == 1 ? Gravity.TOP : Gravity.BOTTOM;
                lp.bottomMargin = subPos == 1 ? 0 : dp(8);
                lp.topMargin = subPos == 1 ? dp(40) : 0;
                caption.setLayoutParams(lp);
            }
            caption.bringToFront();
        }
        if (subtitleView != null) {
            CaptionStyleCompat style = new CaptionStyleCompat(subColor,
                    Color.argb(Math.max(subBgAlpha, 120), 0, 0, 0), Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, Typeface.DEFAULT_BOLD);
            subtitleView.setStyle(style);
            subtitleView.setFractionalTextSize(Math.max(0.035f, capSize / 420f), false);
            subtitleView.setBottomPaddingFraction(subPos == 1 ? 0.75f : 0.08f);
            subtitleView.bringToFront();
        }
    }

    void persistSubStyle() {
        prefs.edit().putFloat("capSize", capSize).putInt("subColor", subColor)
                .putInt("subBgAlpha", subBgAlpha).putInt("subPos", subPos)
                .putLong("subOffsetMs", subOffsetMs).apply();
        applyCaptionStyle();
    }

    void showExtSubAt(long posMs) {
        String found = "";
        for (SubCue cue : extSubs) {
            if (posMs >= cue.start && posMs <= cue.end) { found = cue.text; break; }
            if (cue.start > posMs) break;
        }
        if (caption == null) return;
        if (!found.equals(caption.getText().toString())) caption.setText(found);
        caption.setVisibility(found.isEmpty() ? View.GONE : View.VISIBLE);
        if (!found.isEmpty()) caption.bringToFront();
    }

    static long parseSubTime(String t) {
        try {
            t = t.trim().replace(',', '.');
            String[] parts = t.split(":");
            double sec = Double.parseDouble(parts[parts.length - 1]);
            long total = (long) (sec * 1000);
            if (parts.length >= 2) total += Long.parseLong(parts[parts.length - 2]) * 60000L;
            if (parts.length >= 3) total += Long.parseLong(parts[parts.length - 3]) * 3600000L;
            return total;
        } catch (Exception e) { return -1; }
    }

    int loadSubtitleText(String text, String label) {
        List<SubCue> cues = new ArrayList<>();
        String clean = text.replace("\uFEFF", "").replace("\r\n", "\n").replace("\r", "\n");
        for (String block : clean.split("\n\s*\n")) {
            String[] lines = block.trim().split("\n");
            int timeLine = -1;
            for (int i = 0; i < lines.length; i++)
                if (lines[i].contains("-->")) { timeLine = i; break; }
            if (timeLine < 0) continue;
            String[] times = lines[timeLine].split("-->");
            if (times.length < 2) continue;
            long start = parseSubTime(times[0]);
            long end = parseSubTime(times[1].trim().split("\\s+")[0]);
            if (start < 0 || end < start) continue;
            StringBuilder sb = new StringBuilder();
            for (int i = timeLine + 1; i < lines.length; i++) {
                String ln = lines[i].replaceAll("<[^>]+>", "").trim();
                if (!ln.isEmpty()) {
                    if (sb.length() > 0) sb.append("\n");
                    sb.append(ln);
                }
            }
            if (sb.length() == 0) continue;
            SubCue cue = new SubCue();
            cue.start = start; cue.end = end; cue.text = sb.toString();
            cues.add(cue);
        }
        if (cues.isEmpty()) return 0;
        cues.sort((a, b) -> Long.compare(a.start, b.start));
        extSubs.clear();
        extSubs.addAll(cues);
        extSubLabel = label;
        if (subtitleView != null) subtitleView.setCues(null);
        caption.setText("Legenda externa ligada ✓ (" + cues.size() + " falas)");
        caption.setVisibility(View.VISIBLE);
        caption.bringToFront();
        log("Legenda externa: " + label + " carregada, " + cues.size()
                + " falas, ajuste=" + (subOffsetMs / 1000.0) + "s");
        if (isCasting() && currentCh != null) {
            log("Cast: recarregando na TV pra anexar a legenda externa");
            loadOnCast(currentCh, isLiveForCast(currentCh) ? 0 : remotePosition());
        }
        return cues.size();
    }

    void subtitleMenu() {
        if (currentCh == null) { toast("Toca algo primeiro"); return; }
        String[] opts = {
            "Faixa de legenda do canal/filme",
            "Buscar no OpenSubtitles",
            "Carregar .srt/.vtt do celular",
            "Aparência da legenda",
            "⏱ Ajuste de sincronia (" + String.format(Locale.ROOT, "%+.1fs", subOffsetMs / 1000.0) + ")",
            extSubs.isEmpty() ? "Legenda externa: nenhuma" : "✕ Desligar legenda externa (" + extSubLabel + ")"
        };
        new AlertDialog.Builder(this).setTitle("Legendas — " + currentCh.name)
                .setItems(opts, (d, w) -> {
                    if (w == 0) pickSubtitle();
                    else if (w == 1) openSubtitlesFlow();
                    else if (w == 2) {
                        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        i.addCategory(Intent.CATEGORY_OPENABLE);
                        i.setType("*/*");
                        startActivityForResult(i, reqSrt);
                    } else if (w == 3) subtitleAppearance();
                    else if (w == 4) subtitleOffset();
                    else {
                        extSubs.clear(); extSubLabel = "";
                        caption.setText(""); caption.setVisibility(View.GONE);
                        log("Legenda externa desligada");
                        toast("Legenda externa desligada");
                    }
                }).show();
    }

    void subtitleAppearance() {
        String[] opts = {
            "Tamanho: A− (atual " + Math.round(capSize) + ")",
            "Tamanho: A+",
            "Cor: branca", "Cor: amarela", "Cor: vermelha",
            "Fundo: forte", "Fundo: leve", "Fundo: sem fundo",
            "Posição: embaixo", "Posição: em cima"
        };
        new AlertDialog.Builder(this).setTitle("Aparência da legenda")
                .setItems(opts, (d, w) -> {
                    if (w == 0) capSize = Math.max(14, capSize - 3);
                    else if (w == 1) capSize = Math.min(42, capSize + 3);
                    else if (w == 2) subColor = Color.WHITE;
                    else if (w == 3) subColor = Color.YELLOW;
                    else if (w == 4) subColor = ACCENT_SOFT;
                    else if (w == 5) subBgAlpha = 220;
                    else if (w == 6) subBgAlpha = 110;
                    else if (w == 7) subBgAlpha = 0;
                    else if (w == 8) subPos = 0;
                    else if (w == 9) subPos = 1;
                    persistSubStyle();
                    caption.setText("Exemplo de legenda ✓");
                    caption.setVisibility(View.VISIBLE);
                    caption.bringToFront();
                    handler.postDelayed(() -> {
                        if (extSubs.isEmpty()
                                && caption.getText().toString().startsWith("Exemplo")) {
                            caption.setText(""); caption.setVisibility(View.GONE);
                        }
                    }, 2500);
                    log("Legenda: aparência tamanho=" + Math.round(capSize)
                            + " cor=" + subColor + " fundoAlpha=" + subBgAlpha + " pos=" + subPos);
                }).show();
    }

    void subtitleOffset() {
        String[] opts = {"−2,0s", "−1,0s", "−0,5s", "Zerar ajuste", "+0,5s", "+1,0s", "+2,0s"};
        long[] deltas = {-2000, -1000, -500, Long.MIN_VALUE, 500, 1000, 2000};
        new AlertDialog.Builder(this)
                .setTitle("⏱ Sincronia (atual "
                        + String.format(Locale.ROOT, "%+.1fs", subOffsetMs / 1000.0) + ")")
                .setMessage("Legenda atrasada em relação à fala? Usa + pra adiantar o texto. "
                        + "Legenda adiantada? Usa −.")
                .setItems(opts, (d, w) -> {
                    subOffsetMs = deltas[w] == Long.MIN_VALUE ? 0 : subOffsetMs + deltas[w];
                    persistSubStyle();
                    toast("Ajuste de legenda: "
                            + String.format(Locale.ROOT, "%+.1fs", subOffsetMs / 1000.0));
                    log("Legenda: ajuste de sincronia=" + (subOffsetMs / 1000.0) + "s");
                }).show();
    }

    String cleanTitleForSearch(Ch c) {
        String t = c.type == TYPE_SERIES ? seriesTitle(c.name) : c.name;
        t = t.replaceAll("(?i)\\b(1080p|720p|480p|4k|fhd|hd|sd|dublado|legendado|dual|audio)\\b", " ");
        t = t.replaceAll("\\([^)]*\\)", " ").replaceAll("\\[[^]]*\\]", " ");
        return t.replaceAll("\\s+", " ").trim();
    }

    void openSubtitlesFlow() {
        String key = prefs.getString("osApiKey", "");
        if (key.isEmpty()) {
            EditText in = et("Cola tua chave de API do OpenSubtitles");
            in.setSingleLine(true);
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(16), dp(8), dp(16), dp(8));
            box.addView(tv("A API atual do OpenSubtitles exige chave (a antiga XML-RPC morreu em 2023). "
                    + "Cria uma conta grátis em opensubtitles.com, gera a chave em Consumers e cola aqui. "
                    + "Ela fica salva só neste aparelho. Sem chave, usa o .srt do celular.", 15, MUTED));
            box.addView(in);
            new AlertDialog.Builder(this).setTitle("OpenSubtitles — precisa de chave")
                    .setView(box)
                    .setPositiveButton("Salvar e buscar", (d, w) -> {
                        String k = in.getText().toString().trim();
                        if (k.isEmpty()) { toast("Cola a chave primeiro"); return; }
                        prefs.edit().putString("osApiKey", k).apply();
                        log("OpenSubtitles: chave salva no aparelho (não registrada no log)");
                        searchOpenSubtitles(k);
                    })
                    .setNeutralButton("Abrir site", (d, w) -> {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW,
                                    Uri.parse("https://www.opensubtitles.com/en/consumers")));
                        } catch (Exception e) { toast("Não consegui abrir o site"); }
                    })
                    .setNegativeButton("Cancelar", null).show();
            return;
        }
        searchOpenSubtitles(key);
    }

    void searchOpenSubtitles(String apiKey) {
        final Ch target = currentCh;
        final String query = cleanTitleForSearch(target);
        toast("Buscando legenda pra “" + query + "”…");
        log("OpenSubtitles: buscando query=\"" + query + "\""
                + (target.season > 0 ? " S" + target.season + "E" + target.episode : ""));
        new Thread(() -> {
            try {
                StringBuilder u = new StringBuilder(
                        "https://api.opensubtitles.com/api/v1/subtitles?languages=pt-br,pt,en&query=")
                        .append(URLEncoder.encode(query, "UTF-8"));
                if (target.season > 0) u.append("&season_number=").append(target.season);
                if (target.episode > 0) u.append("&episode_number=").append(target.episode);
                HttpURLConnection conn = (HttpURLConnection) new URL(u.toString()).openConnection();
                conn.setConnectTimeout(15000); conn.setReadTimeout(20000);
                conn.setRequestProperty("Api-Key", apiKey);
                conn.setRequestProperty("User-Agent", "LumeTV v" + VERSION);
                conn.setRequestProperty("Accept", "application/json");
                int code = conn.getResponseCode();
                InputStream in = code >= 200 && code < 400
                        ? conn.getInputStream() : conn.getErrorStream();
                String body = in == null ? "" : readAll(in, 2 * 1024 * 1024);
                if (code < 200 || code >= 400) {
                    log("OpenSubtitles: busca HTTP " + code + " " + body.substring(0, Math.min(200, body.length())));
                    runOnUiThread(() -> new AlertDialog.Builder(this)
                            .setTitle("OpenSubtitles recusou (" + code + ")")
                            .setMessage(code == 403
                                    ? "Chave inválida ou sem permissão. Confere a chave em opensubtitles.com > Consumers."
                                    : "O servidor respondeu erro " + code + ". Tenta de novo ou usa .srt do celular.")
                            .setPositiveButton("Trocar chave", (d, w) -> {
                                prefs.edit().remove("osApiKey").apply();
                                openSubtitlesFlow();
                            })
                            .setNegativeButton("Fechar", null).show());
                    return;
                }
                JSONObject root = new JSONObject(body);
                JSONArray data = root.optJSONArray("data");
                List<String> labels = new ArrayList<>();
                List<Long> fileIds = new ArrayList<>();
                if (data != null) {
                    for (int i = 0; i < data.length() && labels.size() < 30; i++) {
                        JSONObject item = data.optJSONObject(i);
                        if (item == null) continue;
                        JSONObject at = item.optJSONObject("attributes");
                        if (at == null) continue;
                        JSONArray files = at.optJSONArray("files");
                        if (files == null || files.length() == 0) continue;
                        long fid = files.optJSONObject(0) != null
                                ? files.optJSONObject(0).optLong("file_id", 0) : 0;
                        if (fid == 0) continue;
                        String lang = at.optString("language", "?");
                        String release = at.optString("release", "");
                        int dl = at.optInt("download_count", 0);
                        labels.add(lang.toUpperCase(Locale.ROOT) + " • "
                                + (release.isEmpty() ? query : release)
                                + (dl > 0 ? " • " + dl + " downloads" : ""));
                        fileIds.add(fid);
                    }
                }
                log("OpenSubtitles: " + labels.size() + " opções pra \"" + query + "\"");
                runOnUiThread(() -> {
                    if (labels.isEmpty()) {
                        new AlertDialog.Builder(this).setTitle("Nenhuma legenda encontrada")
                                .setMessage("O OpenSubtitles não achou legenda pra “" + query + "”"
                                        + (target.season > 0 ? " S" + target.season + "E" + target.episode : "")
                                        + ". O conteúdo provavelmente já está em PT-BR ou o título na lista difere do original.")
                                .setPositiveButton("Entendi", null).show();
                        return;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("Legendas pra “" + query + "” (" + labels.size() + ")")
                            .setItems(labels.toArray(new String[0]),
                                    (d, w) -> downloadOpenSubtitle(apiKey, fileIds.get(w), labels.get(w)))
                            .show();
                });
            } catch (Exception e) {
                log("OpenSubtitles: ERRO busca " + e);
                runOnUiThread(() -> toast("Erro buscando legenda Detalhes em Logs."));
            }
        }).start();
    }

    void downloadOpenSubtitle(String apiKey, long fileId, String label) {
        toast("Baixando legenda…");
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(
                        "https://api.opensubtitles.com/api/v1/download").openConnection();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setConnectTimeout(15000); conn.setReadTimeout(20000);
                conn.setRequestProperty("Api-Key", apiKey);
                conn.setRequestProperty("User-Agent", "LumeTV v" + VERSION);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("Accept", "application/json");
                try (OutputStream out = conn.getOutputStream()) {
                    out.write(("{\"file_id\":" + fileId + "}").getBytes("UTF-8"));
                }
                int code = conn.getResponseCode();
                InputStream in = code >= 200 && code < 400
                        ? conn.getInputStream() : conn.getErrorStream();
                String body = in == null ? "" : readAll(in, 500000);
                if (code < 200 || code >= 400) {
                    log("OpenSubtitles: download HTTP " + code + " "
                            + body.substring(0, Math.min(200, body.length())));
                    runOnUiThread(() -> new AlertDialog.Builder(this)
                            .setTitle("Download recusado (" + code + ")")
                            .setMessage("Sem login, o OpenSubtitles libera poucos downloads por dia por chave/IP; "
                                    + "depois exige conta. Tenta outra legenda, espera virar o dia ou usa .srt do celular.")
                            .setPositiveButton("Entendi", null).show());
                    return;
                }
                String link = new JSONObject(body).optString("link", "");
                if (link.isEmpty()) throw new IOException("resposta sem link de download");
                HttpURLConnection dl = (HttpURLConnection) new URL(link).openConnection();
                dl.setConnectTimeout(15000); dl.setReadTimeout(30000);
                dl.setRequestProperty("User-Agent", "LumeTV v" + VERSION);
                String srt = readAll(dl.getInputStream(), 5 * 1024 * 1024);
                runOnUiThread(() -> {
                    int n = loadSubtitleText(srt, "OpenSubtitles: " + label);
                    toast(n > 0 ? "✅ Legenda carregada (" + n + " falas)"
                            : "A legenda baixada veio vazia/ilegível ");
                });
            } catch (Exception e) {
                log("OpenSubtitles: ERRO download " + e);
                runOnUiThread(() -> toast("Erro baixando legenda Detalhes em Logs."));
            }
        }).start();
    }

    void pickSubtitle() {
        if (player == null || currentCh == null) { toast("Toca um canal primeiro"); return; }
        List<String> names = new ArrayList<>();
        List<Tracks.Group> groups = new ArrayList<>();
        List<Integer> trackIdx = new ArrayList<>();
        for (Tracks.Group g : player.getCurrentTracks().getGroups()) {
            if (g.getType() != C.TRACK_TYPE_TEXT) continue;
            for (int i = 0; i < g.length; i++) {
                Format f = g.getTrackFormat(i);
                String lang = f.language == null ? "" : f.language;
                String label = f.label == null ? "" : f.label;
                names.add("Legenda " + (names.size() + 1)
                        + (label.isEmpty() ? "" : " — " + label)
                        + (lang.isEmpty() ? "" : " (" + lang + ")")
                        + (g.isTrackSelected(i) ? "  ✓" : ""));
                groups.add(g);
                trackIdx.add(i);
            }
        }
        if (names.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Sem legenda neste canal")
                    .setMessage("A fonte deste canal não envia faixa de legenda, então não há o que ligar aqui. "
                            + "Canais de outro provedor ou VOD costumam trazer.")
                    .setPositiveButton("Entendi", null).show();
            log("Legenda: canal sem faixa");
            return;
        }
        names.add("Desligar legenda");
        new AlertDialog.Builder(this).setTitle("Legenda")
                .setItems(names.toArray(new String[0]), (d, w) -> {
                    try {
                        if (w < groups.size()) {
                            player.setTrackSelectionParameters(player.getTrackSelectionParameters()
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(new TrackSelectionOverride(
                                            groups.get(w).getMediaTrackGroup(), trackIdx.get(w)))
                                    .build());
                            log("Legenda: faixa " + (w + 1) + " ligada");
                            caption.setText("Legenda ligada ✓");
                            caption.setVisibility(View.VISIBLE);
                            caption.bringToFront();
                            handler.postDelayed(() -> {
                                if (caption.getText().toString().equals("Legenda ligada ✓")) {
                                    caption.setText(""); caption.setVisibility(View.GONE);
                                }
                            }, 2500);
                            showStatus("Legenda ligada", OK, true);
                        } else {
                            player.setTrackSelectionParameters(player.getTrackSelectionParameters()
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build());
                            caption.setText(""); caption.setVisibility(View.GONE);
                            if (subtitleView != null) subtitleView.setCues(null);
                            log("Legenda: desligada");
                        }
                    } catch (Exception e) { toast("Não consegui trocar a legenda"); log("Legenda: erro " + e); }
                }).show();
    }

    // ---------- Canais (v3.1: uma fileira de filtro, resto em folhas) ----------
    // Referências escolhidas das galerias do Gus: navbar.gallery (poucos
    // destinos, navegação enxuta), styles.refero.design (tokens/hierarquia:
    // um acento, superfícies quietas), neaticons (ícone consistente, estado
    // line/solid), cta.gallery (um CTA primário claro), recent.design e
    // affectui (componente limpo com estado visível). Princípios, sem asset.
    void buildChannels() {
        pageChannels = new LinearLayout(this);
        pageChannels.setOrientation(LinearLayout.VERTICAL);
        content.addView(pageChannels, lpW(-1, 0, 1));

        LinearLayout headRow = new LinearLayout(this);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        channelsHeader = tv("", 22, TEXT);
        channelsHeader.setSingleLine(true);
        channelsHeader.setEllipsize(TextUtils.TruncateAt.END);
        channelsHeader.setTypeface(null, Typeface.BOLD);
        channelsHeader.setPadding(0, dp(4), 0, dp(2));
        headRow.addView(channelsHeader, lpW(0, -2, 1));
        overflowBtn = btn("⋮", false);
        overflowBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 20);
        overflowBtn.setContentDescription("Mais ações da lista");
        overflowBtn.setOnClickListener(v -> channelsOverflowMenu());
        headRow.addView(overflowBtn, lp(dp(48), dp(44)));
        pageChannels.addView(headRow);
        channelsSub = tv("", 13, MUTED);
        channelsSub.setSingleLine(true);
        channelsSub.setEllipsize(TextUtils.TruncateAt.END);
        channelsSub.setPadding(0, 0, 0, dp(2));
        pageChannels.addView(channelsSub);

        LinearLayout searchRow = new LinearLayout(this);
        search = et("Buscar na biblioteca…");
        search.setSingleLine(true);
        search.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 15);
        LinearLayout.LayoutParams sp = lpW(0, dp(48), 1);
        sp.rightMargin = dp(6);
        searchRow.addView(search, sp);
        filterBtn = btn("Filtros", false);
        filterBtn.setContentDescription("Abrir filtros: grupo, Brasil, favoritos, sinal");
        filterBtn.setOnClickListener(v -> filterSheet());
        searchRow.addView(filterBtn, lp(-2, dp(48)));
        pageChannels.addView(searchRow, lpM(-1, -2, 4));
        search.addTextChangedListener(new TextWatcher() {
            public void afterTextChanged(Editable e) {
                if (searchTask != null) handler.removeCallbacks(searchTask);
                searchTask = () -> refresh();
                handler.postDelayed(searchTask, 400);
            }
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
        });

        // Única fileira visível: tipo de conteúdo
        HorizontalScrollView typeScroll = new HorizontalScrollView(this);
        typeScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout typeRow = new LinearLayout(this);
        typeAllBtn = btn("Tudo", true);
        typeLiveBtn = btn("Ao vivo", false);
        typeVodBtn = btn("On Demand", false);
        typeMovieBtn = btn("Filmes", false);
        typeSeriesBtn = btn("Séries", false);
        Button[] typeBtns = {typeAllBtn, typeLiveBtn, typeVodBtn, typeMovieBtn, typeSeriesBtn};
        int[] typeVals = {-1, 0, 3, 1, 2};
        for (int i = 0; i < typeBtns.length; i++) {
            typeBtns[i].setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 13);
            typeBtns[i].setEllipsize(null);
            typeBtns[i].setMinHeight(dp(40)); typeBtns[i].setMinimumHeight(dp(40));
            LinearLayout.LayoutParams tp2 = lp(-2, dp(40));
            if (i < typeBtns.length - 1) tp2.rightMargin = dp(6);
            typeRow.addView(typeBtns[i], tp2);
            final int tv2 = typeVals[i];
            typeBtns[i].setOnClickListener(v -> {
                selType = tv2; seriesKey = null; seriesName = null;
                syncChips(); refresh();
            });
        }
        typeScroll.addView(typeRow);
        pageChannels.addView(typeScroll, lpM(-1, dp(44), 6));
        // v3.21: ao vivo pode virar grade de guia (horários) ou lista
        guideToggleRow = new LinearLayout(this);
        guideListBtn = btn("Lista", true);
        guideGridBtn = btn("Grade do guia", false);
        guideListBtn.setOnClickListener(v -> {
            guideGridMode = false; syncGuideToggle(); refresh();
        });
        guideGridBtn.setOnClickListener(v -> {
            guideGridMode = true; syncGuideToggle(); refresh();
        });
        guideToggleRow.addView(guideListBtn, lpW(0, dp(42), 1));
        LinearLayout.LayoutParams gbp = lpW(0, dp(42), 1); gbp.leftMargin = dp(8);
        guideToggleRow.addView(guideGridBtn, gbp);
        guideToggleRow.setVisibility(View.GONE);
        pageChannels.addView(guideToggleRow, lpM(-1, -2, 6));
        guideBox = new LinearLayout(this);
        guideBox.setOrientation(LinearLayout.VERTICAL);
        guideBox.setVisibility(View.GONE);
        pageChannels.addView(guideBox, lpW(-1, 0, 1));
        seriesBackBtn = btn("← Voltar pras séries", true);
        seriesBackBtn.setVisibility(View.GONE);
        seriesBackBtn.setOnClickListener(v -> {
            seriesKey = null; seriesName = null; selType = 2;
            syncChips(); refresh();
        });
        pageChannels.addView(seriesBackBtn, lpM(-1, dp(42), 4));

        activeFilterText = tv("", 12, ACCENT_SOFT);
        activeFilterText.setSingleLine(true);
        activeFilterText.setEllipsize(TextUtils.TruncateAt.END);
        activeFilterText.setPadding(dp(2), dp(2), dp(2), dp(2));
        activeFilterText.setVisibility(View.GONE);
        activeFilterText.setOnClickListener(v -> filterSheet());
        pageChannels.addView(activeFilterText);

        // Botões de ação fora da tela: vivem no menu ⋮ (objetos mantidos
        // porque teste de sinal/seleção atualizam o texto deles)
        testBtn = btn("Testar sinal", false);
        testBtn.setOnClickListener(v -> { if (testing) testing = false; else testSignal(); });
        removeBadBtn = btn("Sem sinal", false);
        removeBadBtn.setOnClickListener(v -> confirmRemoveNoSignal());
        selectBtn = btn("Selecionar", false);
        selectBtn.setOnClickListener(v -> setSelectMode(!selectMode));
        exportBtn = btn("Exportar .m3u", false);
        exportBtn.setOnClickListener(v -> pickExport());
        deleteAllBtn = btn("Apagar tudo", false);
        deleteAllBtn.setOnClickListener(v -> confirmDeleteAll());
        allBtn = btn("Todos", true);
        brBtn = btn("Brasil/Português", false);
        favBtn = btn("Favoritos", false);
        signalBtn = btn("Com sinal", false);

        selBar = new LinearLayout(this);
        selBar.setVisibility(View.GONE);
        selBar.setGravity(Gravity.CENTER_VERTICAL);
        selCount = tv("0 selecionados", 13, TEXT);
        selCount.setSingleLine(true);
        selBar.addView(selCount, lpW(0, dp(44), 1));
        selAllBtn = btn("Todos", false);
        selAllBtn.setOnClickListener(v -> {
            selectAllFiltered = true;
            selectedUrls.clear();
            selectAllTotal = shownTotal;
            selGroup = group; selBr = brOnly; selFav = favOnly; selSignal = signalOnly;
            selQuery = search == null ? "" : Ch.norm(search.getText().toString().trim());
            updateSelBar(); refresh();
        });
        selDeleteBtn = btn("Excluir", true);
        selDeleteBtn.setOnClickListener(v -> confirmDeleteSelected());
        selCancelBtn = btn("Cancelar", false);
        selCancelBtn.setOnClickListener(v -> setSelectMode(false));
        for (Button b : new Button[]{selAllBtn, selDeleteBtn, selCancelBtn}) {
            b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 13);
            b.setEllipsize(null);
            LinearLayout.LayoutParams bp = lp(-2, dp(44)); bp.leftMargin = dp(6);
            selBar.addView(b, bp);
        }
        pageChannels.addView(selBar, lpM(-1, -2, 4));
        testStatus = tv("", 13, MUTED);
        testStatus.setSingleLine(true);
        testStatus.setEllipsize(TextUtils.TruncateAt.END);
        testStatus.setVisibility(View.GONE);
        testStatus.setOnClickListener(v -> { if (testing) testing = false; });
        pageChannels.addView(testStatus);

        emptyBox = new LinearLayout(this);
        emptyBox.setOrientation(LinearLayout.VERTICAL);
        emptyBox.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyBox.setPadding(dp(16), dp(36), dp(16), dp(16));
        TextView big = tv("▶", 52, ACCENT);
        big.setGravity(Gravity.CENTER);
        emptyBox.addView(big);
        emptyText = tv("Nenhum canal por aqui ainda.\nAdiciona tua lista M3U pra começar a assistir.", 17, MUTED);
        emptyText.setGravity(Gravity.CENTER);
        emptyBox.addView(emptyText);
        emptyBtn = btn("Adicionar minha lista M3U", true);
        emptyBtn.setOnClickListener(v -> goNav(4));
        emptyBox.addView(emptyBtn, lpM(-1, -2, 14));
        pageChannels.addView(emptyBox);

        // v3.6: grade responsiva — pôsteres (filme/série/on demand) em
        // colunas conforme a largura (celular/tablet); ao vivo e
        // biblioteca geral em diretório de 1 coluna. Colunas em refresh().
        list = new GridView(this);
        list.setNumColumns(1);
        list.setHorizontalSpacing(dp(10));
        list.setVerticalSpacing(dp(10));
        list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        list.setFastScrollEnabled(true);
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        pageChannels.addView(list, lpW(-1, 0, 1));
        list.setOnItemClickListener((p, v, pos, id) -> {
            Ch c = pageItem(pos);
            if (c == null) return;
            if (selectMode) {
                if (selectedUrls.contains(c.url)) selectedUrls.remove(c.url);
                else selectedUrls.add(c.url);
                updateSelBar();
                if (channelAdapter != null) channelAdapter.notifyDataSetChanged();
            } else if (c.type == TYPE_SERIES && seriesKey == null && selType != 1) {
                showDetail(c);
            } else if (c.type == TYPE_MOVIE && seriesKey == null) {
                showDetail(c);
            } else play(c, pos);
        });
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            Ch c = pageItem(pos);
            if (c == null) return true;
            if (!selectMode) {
                setSelectMode(true);
                selectedUrls.add(c.url);
                updateSelBar();
                refresh();
                return true;
            }
            toggleFav(c);
            toast(c.fav ? "Favoritado: " + displayName(c) : "Removido dos favoritos");
            log("Favorito " + (c.fav ? "adicionado" : "removido") + ": " + c.name);
            refresh();
            return true;
        });
    }

    int activeFilterCount() {
        int n = 0;
        if (!group.equals("Todos")) n++;
        if (brOnly) n++;
        if (favOnly) n++;
        if (signalOnly) n++;
        return n;
    }

    void channelsOverflowMenu() {
        long bad = noSignalCount(false);
        String[] opts = {
            testing ? "Parar teste de sinal" : "Testar sinal dos canais da tela",
            "Excluir canais sem sinal (" + bad + ")",
            selectMode ? "Sair da seleção" : "Selecionar vários",
            "Exportar .m3u",
            "Apagar todos os canais"
        };
        new AlertDialog.Builder(this).setTitle("Ações da lista")
                .setItems(opts, (d, w) -> {
                    if (w == 0) { if (testing) testing = false; else testSignal(); }
                    else if (w == 1) confirmRemoveNoSignal();
                    else if (w == 2) setSelectMode(!selectMode);
                    else if (w == 3) pickExport();
                    else confirmDeleteAll();
                }).show();
    }

    void filterSheet() {
        List<String> labels = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        labels.add((brOnly ? "● " : "○ ") + "Brasil / Português");
        acts.add(() -> { brOnly = !brOnly; logFilterCounts("filtro BR " + (brOnly ? "ligado" : "desligado")); });
        labels.add((favOnly ? "● " : "○ ") + "Favoritos");
        acts.add(() -> favOnly = !favOnly);
        labels.add((signalOnly ? "● " : "○ ") + "Com sinal confirmado");
        acts.add(() -> signalOnly = !signalOnly);
        labels.add("Grupo: " + group + "  (toca pra trocar)");
        acts.add(this::groupSheet);
        if (activeFilterCount() > 0) {
            labels.add("Limpar filtros");
            acts.add(() -> { brOnly = false; favOnly = false; signalOnly = false; group = "Todos"; });
        }
        new AlertDialog.Builder(this).setTitle("Filtros")
                .setItems(labels.toArray(new String[0]), (d, w) -> {
                    acts.get(w).run();
                    if (w != 3) { syncChips(); refresh(); }
                }).show();
    }

    void groupSheet() {
        List<String> labels = new ArrayList<>();
        labels.add((group.equals("Todos") ? "● " : "○ ") + "Todos os grupos");
        List<String> names = new ArrayList<>();
        names.add("Todos");
        try (Cursor cur = db.rawQuery(
                "SELECT COALESCE(grp,'Sem grupo') g, COUNT(*) n FROM channels "
                + "GROUP BY grp ORDER BY n DESC LIMIT 60", null)) {
            while (cur.moveToNext()) {
                String g = cur.getString(0);
                names.add(g);
                labels.add((g.equals(group) ? "● " : "○ ") + g + " (" + cur.getLong(1) + ")");
            }
        } catch (Exception e) { log("Banco: erro nos grupos: " + e); }
        new AlertDialog.Builder(this).setTitle("Grupo")
                .setItems(labels.toArray(new String[0]), (d, w) -> {
                    group = names.get(w);
                    syncChips(); refresh();
                }).show();
    }

    void syncChips() {
        if (typeAllBtn != null) {
            chipStyle(typeAllBtn, selType == -1);
            chipStyle(typeLiveBtn, selType == 0);
            chipStyle(typeVodBtn, selType == 3);
            chipStyle(typeMovieBtn, selType == 1);
            chipStyle(typeSeriesBtn, selType == 2);
        }
        if (seriesBackBtn != null)
            seriesBackBtn.setVisibility(seriesKey != null ? View.VISIBLE : View.GONE);
        int n = activeFilterCount();
        if (filterBtn != null) {
            filterBtn.setText(n > 0 ? "Filtros (" + n + ")" : "Filtros");
            chipStyle(filterBtn, n > 0);
        }
        if (activeFilterText != null) {
            List<String> parts = new ArrayList<>();
            if (!group.equals("Todos")) parts.add(group);
            if (brOnly) parts.add("Brasil/Português");
            if (favOnly) parts.add("Favoritos");
            if (signalOnly) parts.add("Com sinal");
            activeFilterText.setText(parts.isEmpty() ? ""
                    : "Filtro ativo: " + String.join("  •  ", parts) + "   (toca pra mudar)");
            activeFilterText.setVisibility(parts.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    void chipStyle(Button b, boolean sel) {
        if (b == null) return;
        b.setBackground(rounded(sel ? ACCENT : SURFACE2, 6));
        b.setTextColor(sel ? ON_ACCENT : TEXT);
        b.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
    }


    // ---------- Banco de canais (SQLite, sem dependência extra) ----------
    void initDb() {
        db = openOrCreateDatabase("lumetv.db", MODE_PRIVATE, null);
        try { db.execSQL("PRAGMA journal_mode=WAL"); } catch (Exception ignored) {}
        try { db.execSQL("PRAGMA synchronous=NORMAL"); } catch (Exception ignored) {}
        db.execSQL("CREATE TABLE IF NOT EXISTS channels("
                + "url TEXT PRIMARY KEY, name TEXT, grp TEXT, lang TEXT, country TEXT,"
                + "logo TEXT, search_key TEXT, is_br INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS favorites(url TEXT PRIMARY KEY)");
        db.execSQL("CREATE TABLE IF NOT EXISTS health(url TEXT PRIMARY KEY, health INTEGER, ts INTEGER)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ch_grp ON channels(grp)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ch_br ON channels(is_br)");
        // v3.0: tipo (ao vivo/filme/série), chave de agrupamento, progresso
        addColumnIfMissing("channels", "type", "INTEGER DEFAULT 0");
        addColumnIfMissing("channels", "base_key", "TEXT DEFAULT ''");
        addColumnIfMissing("channels", "season", "INTEGER DEFAULT 0");
        addColumnIfMissing("channels", "episode", "INTEGER DEFAULT 0");
        db.execSQL("CREATE TABLE IF NOT EXISTS progress(url TEXT PRIMARY KEY, pos INTEGER, dur INTEGER, ts INTEGER)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ch_type ON channels(type)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ch_base ON channels(base_key)");
        // v3.1: índices compostos pros caminhos quentes da lista gigante
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ch_type_base ON channels(type, base_key)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ch_grp_type ON channels(grp, type)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ch_br_type ON channels(is_br, type)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_ch_name ON channels(name)");
        // v3.18 EPG (XMLTV): tvg-id do canal + programas por chave
        // normalizada (tvg-id ou nome). Só o que o usuário configurar.
        addColumnIfMissing("channels", "tvg_id", "TEXT DEFAULT ''");
        db.execSQL("CREATE TABLE IF NOT EXISTS epg(key TEXT, title TEXT, start_ms INTEGER, stop_ms INTEGER)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_epg_key_start ON epg(key, start_ms)");
        try { db.execSQL("PRAGMA optimize"); } catch (Exception ignored) {}
        totalChannels = dbCount("SELECT COUNT(*) FROM channels", null);
        backfillTypesAsync();
    }

    void addColumnIfMissing(String table, String col, String decl) {
        try (Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null)) {
            while (c.moveToNext()) if (col.equals(c.getString(1))) return;
        } catch (Exception e) { log("Banco: PRAGMA " + e); return; }
        try { db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + col + " " + decl); }
        catch (Exception e) { log("Banco: ALTER " + col + " " + e); }
    }

    /** Classifica biblioteca antiga; na v3.1 reclassifica TUDO uma vez,
     *  porque a base_key antiga separava variantes (H.265 x FHD).
     *  v3.3: checkpoint persistido (commit síncrono a cada lote) — se o
     *  app fechar no meio, retoma de onde parou em vez de recomeçar do
     *  zero a cada abertura (290 mil itens levavam minutos repetidos).
     *  Lote maior, só grava linha que mudou, flag final com commit(). */
    void backfillTypesAsync() {
        if (backfillRunning) return;
        boolean full = !prefs.getBoolean("baseKeyV31", false);
        long checkpoint = full ? prefs.getLong("baseKeyV31Rowid", 0) : 0;
        long pending = full
                ? dbCount("SELECT COUNT(*) FROM channels WHERE rowid>?", new String[]{String.valueOf(checkpoint)})
                : dbCount("SELECT COUNT(*) FROM channels WHERE base_key IS NULL OR base_key=''", null);
        if (pending == 0) {
            if (full) prefs.edit().putBoolean("baseKeyV31", true)
                    .remove("baseKeyV31Rowid").commit();
            return;
        }
        backfillRunning = true;
        final long startRowid = checkpoint;
        final long total = pending;
        log("Unificando variantes: " + total + " itens pendentes"
                + (full && checkpoint > 0 ? " (retomando do rowid " + checkpoint + ")" : ""));
        Thread t = new Thread(() -> {
            long done = 0, changed = 0, lastRowid = startRowid, lastLog = 0;
            try {
                SQLiteStatement upd = db.compileStatement(
                        "UPDATE channels SET type=?, base_key=?, season=?, episode=? WHERE url=?");
                // v3.4: cursor por rowid SEMPRE (full e incremental). Antes,
                // no modo incremental, linhas com base_key='' que continuavam
                // '' após classificar (nome vazio) eram relidas pra sempre:
                // "400000/20 itens" queimando CPU/IO durante o vídeo e
                // derrubando o ao vivo. Com cursor, cada linha é visitada
                // no máximo uma vez e o laço termina.
                while (done <= total) {
                    // Não compete com o vídeo: enquanto toca, espera.
                    while (player != null && player.isPlaying()
                            && currentCh != null) {
                        try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
                    }
                    List<Ch> batch = new ArrayList<>();
                    List<Object[]> old = new ArrayList<>();
                    String sql = full
                            ? "SELECT rowid,name,grp,url,type,base_key,season,episode FROM channels WHERE rowid>? ORDER BY rowid LIMIT 5000"
                            : "SELECT rowid,name,grp,url,type,base_key,season,episode FROM channels WHERE (base_key IS NULL OR base_key='') AND rowid>? ORDER BY rowid LIMIT 5000";
                    try (Cursor cur = db.rawQuery(sql,
                            new String[]{String.valueOf(lastRowid)})) {
                        while (cur.moveToNext()) {
                            lastRowid = cur.getLong(0);
                            batch.add(new Ch(cur.getString(1), cur.getString(2), cur.getString(3)));
                            old.add(new Object[]{cur.getInt(4),
                                    cur.getString(5) == null ? "" : cur.getString(5),
                                    cur.getInt(6), cur.getInt(7)});
                        }
                    }
                    if (batch.isEmpty()) break;
                    db.beginTransaction();
                    try {
                        for (int i = 0; i < batch.size(); i++) {
                            Ch c = batch.get(i);
                            classifyInto(c);
                            Object[] o = old.get(i);
                            if ((Integer) o[0] == c.type && o[1].equals(c.baseKey)
                                    && (Integer) o[2] == c.season && (Integer) o[3] == c.episode)
                                continue;
                            upd.clearBindings();
                            upd.bindLong(1, c.type); upd.bindString(2, c.baseKey);
                            upd.bindLong(3, c.season); upd.bindLong(4, c.episode);
                            upd.bindString(5, c.url);
                            upd.executeUpdateDelete();
                            changed++;
                        }
                        db.setTransactionSuccessful();
                    } finally { db.endTransaction(); }
                    done += batch.size();
                    if (full) prefs.edit().putLong("baseKeyV31Rowid", lastRowid).commit();
                    if (done - lastLog >= 50000 || done >= total) {
                        lastLog = done;
                        log("Unificando variantes: " + Math.min(done, total)
                                + "/" + total + " itens…");
                    }
                    try { Thread.sleep(30); } catch (InterruptedException e) { return; }
                }
                upd.close();
                if (full) prefs.edit().putBoolean("baseKeyV31", true)
                        .remove("baseKeyV31Rowid").commit();
                countCache.clear(); totalDirty = true;
                log("Classificação: " + done + " itens conferidos, " + changed
                        + " atualizados (variantes unificadas; terminou, não roda de novo)");
                runOnUiThread(() -> refresh());
            } catch (Exception e) {
                log("Classificação: ERRO " + e + " (feitos " + done
                        + "; retoma do checkpoint na próxima abertura)");
            } finally { backfillRunning = false; }
        });
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    long dbCount(String sql, String[] args) {
        try (Cursor c = db.rawQuery(sql, args)) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } catch (Exception e) { log("Banco: erro em contagem: " + e); return 0; }
    }

    static class Where {
        String sql = "1=1";
        List<String> args = new ArrayList<>();
        String[] arr() { return args.toArray(new String[0]); }
    }

    Where whereFor(String grp, boolean br, boolean fav, boolean signal, String q) {
        return whereFor(grp, br, fav, signal, q, -1, null);
    }
    Where whereFor(String grp, boolean br, boolean fav, boolean signal, String q,
                   int type, String sKey) {
        Where w = new Where();
        StringBuilder sb = new StringBuilder("1=1");
        if (type == 3) sb.append(" AND c.type IN (1,2)");
        else if (type >= 0) sb.append(" AND c.type=").append(type);
        if (sKey != null) { sb.append(" AND c.base_key=?"); w.args.add(sKey); }
        if (grp != null && !grp.equals("Todos")) { sb.append(" AND c.grp=?"); w.args.add(grp); }
        if (br) sb.append(" AND c.is_br=1");
        if (fav) sb.append(" AND EXISTS(SELECT 1 FROM favorites f WHERE f.url=c.url)");
        if (signal) sb.append(" AND EXISTS(SELECT 1 FROM health h WHERE h.url=c.url AND h.health=1)");
        if (q != null && !q.isEmpty()) {
            sb.append(" AND c.search_key LIKE ? ESCAPE '\\'");
            w.args.add("%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
        }
        w.sql = sb.toString();
        return w;
    }

    Where currentWhere() {
        String q = search == null ? "" : Ch.norm(search.getText().toString().trim());
        return whereFor(group, brOnly, favOnly, signalOnly, q, selType, seriesKey);
    }
    /** Lista agrupa variantes ao vivo e episódios por série; dentro da série, não. */
    boolean groupedList() { return seriesKey == null; }
    // Agrupar+ordenar por (type, base_key) usa o índice composto e a
    // página sai sem varrer/ordenar 290 mil linhas (simulação: ~275ms -> <1ms)
    static final String GROUP_KEY = "c.type, c.base_key";

    List<Ch> queryChannels(Where w, int limit, int offset) {
        return queryChannels(w, limit, offset, groupedList());
    }
    List<Ch> queryChannels(Where w, int limit, int offset, boolean grouped) {
        List<Ch> out = new ArrayList<>();
        String sql = "SELECT c.name,c.grp,c.url,c.lang,c.country,c.logo,"
                + "COALESCE(h.health,0),COALESCE(h.ts,0),"
                + "EXISTS(SELECT 1 FROM favorites f WHERE f.url=c.url),"
                + "c.type,c.base_key,c.season,c.episode,"
                + (grouped ? "COUNT(*)" : "1") + ","
                + "COALESCE(p.pos,0),COALESCE(p.dur,0),MAX(COALESCE(c.tvg_id,'')) "
                + "FROM channels c LEFT JOIN health h ON h.url=c.url "
                + "LEFT JOIN progress p ON p.url=c.url WHERE " + w.sql
                + (grouped ? " GROUP BY " + GROUP_KEY : "")
                + (seriesKey != null
                    ? " ORDER BY c.season, c.episode, c.name"
                    : grouped ? " ORDER BY c.type, c.base_key"
                    : " ORDER BY c.type, c.base_key, c.rowid")
                + " LIMIT " + limit + " OFFSET " + offset;
        try (Cursor cur = db.rawQuery(sql, w.arr())) {
            while (cur.moveToNext()) {
                Ch c = new Ch(cur.getString(0), cur.getString(1), cur.getString(2));
                c.lang = cur.getString(3) == null ? "" : cur.getString(3);
                c.country = cur.getString(4) == null ? "" : cur.getString(4);
                c.logo = cur.getString(5) == null ? "" : cur.getString(5);
                c.health = cur.getInt(6); c.healthTs = cur.getLong(7);
                c.fav = cur.getInt(8) != 0;
                c.type = cur.getInt(9);
                c.baseKey = cur.getString(10) == null ? "" : cur.getString(10);
                c.season = cur.getInt(11); c.episode = cur.getInt(12);
                c.variants = cur.getInt(13);
                c.progPos = cur.getLong(14); c.progDur = cur.getLong(15);
                c.tvgId = cur.getString(16) == null ? "" : cur.getString(16);
                if (c.type == TYPE_SERIES && seriesKey == null)
                    c.name = seriesTitle(c.name);
                out.add(c);
            }
        } catch (Exception e) { log("Banco: erro ao listar canais: " + e); }
        attachEpg(out);
        return out;
    }

    long shownCount(Where w) {
        String key = (groupedList() ? "g|" : "u|") + w.sql + "|" + String.join(",", w.args);
        Long cached = countCache.get(key);
        if (cached != null) return cached;
        long n = !groupedList()
                ? dbCount("SELECT COUNT(*) FROM channels c WHERE " + w.sql, w.arr())
                : dbCount("SELECT COUNT(*) FROM (SELECT 1 FROM channels c WHERE " + w.sql
                        + " GROUP BY " + GROUP_KEY + ")", w.arr());
        if (countCache.size() > 64) countCache.clear();
        countCache.put(key, n);
        return n;
    }
    void invalidateCounts() { countCache.clear(); totalDirty = true; }

    List<Ch> variantsOf(Ch c) {
        List<Ch> out = new ArrayList<>();
        if (c.baseKey == null || c.baseKey.isEmpty()) { out.add(c); return out; }
        try (Cursor cur = db.rawQuery(
                "SELECT c.name,c.grp,c.url,c.lang,c.country,c.logo,COALESCE(h.health,0),COALESCE(c.tvg_id,'') "
                + "FROM channels c LEFT JOIN health h ON h.url=c.url "
                + "WHERE c.type=? AND c.base_key=? "
                // v3.4: HLS (.m3u8) antes de .ts progressivo — segmentado
                // aguenta soluço de rede sem declarar fim da transmissão.
                + "ORDER BY (COALESCE(h.health,0)=1) DESC, (COALESCE(h.health,0)=2) ASC, "
                + "(c.url LIKE '%.m3u8%') DESC, c.rowid",
                new String[]{String.valueOf(c.type), c.baseKey})) {
            while (cur.moveToNext()) {
                Ch v = new Ch(cur.getString(0), cur.getString(1), cur.getString(2));
                v.lang = cur.getString(3) == null ? "" : cur.getString(3);
                v.country = cur.getString(4) == null ? "" : cur.getString(4);
                v.logo = cur.getString(5) == null ? "" : cur.getString(5);
                v.health = cur.getInt(6);
                v.tvgId = cur.getString(7) == null ? "" : cur.getString(7);
                v.type = c.type; v.baseKey = c.baseKey;
                out.add(v);
            }
        } catch (Exception e) { log("Banco: erro nas variantes: " + e); }
        if (out.isEmpty()) out.add(c);
        return out;
    }

    Ch pageItem(int pos) {
        if (pos < 0 || pos >= shownTotal) return null;
        int page = pos / PAGE;
        List<Ch> rows = pageCache.get(page);
        if (rows == null) {
            rows = queryChannels(currentWhere(), PAGE, page * PAGE);
            if (pageCache.size() > 12) pageCache.clear();
            pageCache.put(page, rows);
        }
        int i = pos - page * PAGE;
        return i < rows.size() ? rows.get(i) : null;
    }

    boolean isSelected(String url) {
        return selectAllFiltered ? !selectedUrls.contains(url) : selectedUrls.contains(url);
    }

    long selectedCount() {
        return selectAllFiltered
                ? Math.max(0, selectAllTotal - selectedUrls.size())
                : selectedUrls.size();
    }

    void toggleFav(Ch c) {
        c.fav = !c.fav;
        countCache.clear();
        if (c.fav) db.execSQL("INSERT OR IGNORE INTO favorites(url) VALUES(?)", new Object[]{c.url});
        else db.delete("favorites", "url=?", new String[]{c.url});
    }

    static class ImportCancelled extends IOException {
        ImportCancelled() { super("importação cancelada pelo usuário"); }
    }

    interface ChannelSink { int onChannel(Ch c) throws IOException; } // 1=novo 0=existente -1=filtrado

    /** Importação em lotes transacionais: parcial fica salvo se parar no meio. */
    class ImportSession implements ChannelSink {
        final boolean replace;
        final NameFilter nameFilter;
        boolean replaceStarted = false, inTx = false, filterLogged = false;
        long novos = 0, existentes = 0, parsed = 0, read = 0, filteredOut = 0;
        int batch = 0;
        SQLiteStatement ins, upd;
        ImportSession(boolean replace) { this(replace, null); }
        ImportSession(boolean replace, NameFilter nameFilter) {
            this.replace = replace;
            this.nameFilter = nameFilter;
            ins = db.compileStatement("INSERT OR IGNORE INTO channels"
                    + "(url,name,grp,lang,country,logo,search_key,is_br,type,base_key,season,episode,tvg_id)"
                    + " VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)");
            upd = db.compileStatement("UPDATE channels SET "
                    + "name=CASE WHEN ?<>'' AND ? NOT LIKE 'Canal %' THEN ? ELSE name END,"
                    + "grp=CASE WHEN ?<>'' AND ?<>'Sem grupo' THEN ? ELSE grp END,"
                    + "lang=CASE WHEN ?<>'' THEN ? ELSE lang END,"
                    + "country=CASE WHEN ?<>'' THEN ? ELSE country END,"
                    + "logo=CASE WHEN ?<>'' THEN ? ELSE logo END,"
                    + "search_key=CASE WHEN length(?)>length(search_key) THEN ? ELSE search_key END, "
                    + "is_br=MAX(is_br,?), type=?, base_key=?, season=?, episode=?,"
                    + "tvg_id=CASE WHEN ?<>'' THEN ? ELSE tvg_id END WHERE url=? AND ("
                    + "name<>? OR grp<>? OR logo<>? OR type<>? OR base_key<>? OR tvg_id<>?)");
        }
        void ensureTx() {
            if (!inTx) { db.beginTransaction(); inTx = true; }
        }
        void commitBatch() {
            if (inTx) { db.setTransactionSuccessful(); db.endTransaction(); inTx = false; batch = 0; }
        }
        public int onChannel(Ch c) throws IOException {
            if (importCancelled) throw new ImportCancelled();
            read++;
            if (nameFilter != null && nameFilter.match(c.name) < 0) {
                filteredOut++;
                return -1;
            }
            ensureTx();
            if (replace && !replaceStarted) {
                db.delete("channels", null, null);
                replaceStarted = true;
                log("Importar: modo SUBSTITUIR — lista anterior descartada por escolha do usuário");
            }
            c.refreshKey();
            classifyInto(c);
            ins.clearBindings();
            ins.bindString(1, c.url.trim());
            ins.bindString(2, c.name == null ? "Canal" : c.name);
            ins.bindString(3, c.group == null ? "Sem grupo" : c.group);
            ins.bindString(4, c.lang == null ? "" : c.lang);
            ins.bindString(5, c.country == null ? "" : c.country);
            ins.bindString(6, c.logo == null ? "" : c.logo);
            ins.bindString(7, c.searchKey);
            ins.bindLong(8, c.isBrazilPortuguese() ? 1 : 0);
            ins.bindLong(9, c.type);
            ins.bindString(10, c.baseKey);
            ins.bindLong(11, c.season);
            ins.bindLong(12, c.episode);
            ins.bindString(13, c.tvgId == null ? "" : c.tvgId);
            long row = ins.executeInsert();
            parsed++;
            boolean isNew = row != -1;
            if (isNew) novos++;
            else {
                existentes++;
                String n = c.name == null ? "" : c.name, g = c.group == null ? "" : c.group;
                String la = c.lang == null ? "" : c.lang, co = c.country == null ? "" : c.country;
                String lo = c.logo == null ? "" : c.logo;
                upd.clearBindings();
                String[] vals = {n, n, n, g, g, g, la, la, co, co, lo, lo, c.searchKey, c.searchKey};
                for (int i = 0; i < vals.length; i++) upd.bindString(i + 1, vals[i]);
                upd.bindLong(15, c.isBrazilPortuguese() ? 1 : 0);
                upd.bindLong(16, c.type);
                upd.bindString(17, c.baseKey);
                upd.bindLong(18, c.season);
                upd.bindLong(19, c.episode);
                String tid = c.tvgId == null ? "" : c.tvgId;
                upd.bindString(20, tid);
                upd.bindString(21, tid);
                upd.bindString(22, c.url.trim());
                // v3.21: WHERE só casa se algo mudou — reimportar a mesma
                // lista não reescreve 290 mil linhas no WAL à toa
                upd.bindString(23, n); upd.bindString(24, g);
                upd.bindString(25, lo); upd.bindLong(26, c.type);
                upd.bindString(27, c.baseKey); upd.bindString(28, tid);
                upd.executeUpdateDelete();
            }
            if (++batch >= 5000) commitBatch();
            return isNew ? 1 : 0;
        }
        void logFilterSummary(String source) {
            if (nameFilter == null || filterLogged) return;
            filterLogged = true;
            log("Filtro de nomes (" + nameFilter.label + ", " + source + "): "
                    + parsed + " importados de " + read + " lidos, "
                    + filteredOut + " fora da lista, "
                    + nameFilter.notFoundCount() + " nomes sem match");
            String m = nameFilter.matchedSummary();
            if (!m.isEmpty()) log("Filtro de nomes: casados (nome=variantes): " + m);
            List<String> nf = nameFilter.notFound();
            if (!nf.isEmpty())
                log("Filtro de nomes: SEM match: " + String.join(", ", nf));
        }
        void finish() {
            commitBatch();
            try { ins.close(); upd.close(); } catch (Exception ignored) {}
            totalChannels = dbCount("SELECT COUNT(*) FROM channels", null);
        }
    }

    List<String> loadGradeNames() {
        List<String> out = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(
                getAssets().open("grade-brasil.txt"), "UTF-8"))) {
            String line;
            while ((line = br.readLine()) != null)
                if (!line.trim().isEmpty()) out.add(line.trim());
        } catch (Exception e) {
            log("Filtro de nomes: ERRO ao ler grade embutida: " + e);
        }
        return out;
    }

    NameFilter currentNameFilter() {
        if (!nameFilterOn) return null;
        if (useCustomNames) {
            String text = customNamesIn != null ? customNamesIn.getText().toString()
                    : prefs.getString("customNames", "");
            List<String> names = parseNameList(text);
            if (names.isEmpty()) return null;
            return new NameFilter(names, "minha lista (" + names.size() + " nomes)");
        }
        List<String> grade = loadGradeNames();
        return new NameFilter(grade, "Grade Brasil (" + grade.size() + " canais)");
    }

    boolean ensureNameFilterReady() {
        if (!nameFilterOn) return true;
        NameFilter f = currentNameFilter();
        if (f == null || f.wanted.isEmpty()) {
            goNav(4);
            setInsertStatus("Filtro de nomes ligado, mas a lista de nomes está vazia \n"
                    + "Cola os nomes (um por linha), escolhe um .txt ou volta pra Grade Brasil.", WARN);
            return false;
        }
        return true;
    }

    ImportSession newImportSession() {
        importCancelled = false;
        NameFilter filter = currentNameFilter();
        if (filter != null)
            log("Filtro de nomes LIGADO (" + filter.label + "): só entram canais que casarem; "
                    + "todas as variantes HD/SD/servidores ficam");
        ImportSession s = new ImportSession(replaceMode, filter);
        if (replaceMode) {
            replaceMode = false;
            if (replaceBtn != null) {
                replaceBtn.setText("Modo: somar à lista atual (toca pra substituir)");
                replaceBtn.setBackground(rounded(SURFACE2, 6));
            }
        }
        return s;
    }


    void logFilterCounts(String when) {
        long total = dbCount("SELECT COUNT(*) FROM channels", null);
        long br = dbCount("SELECT COUNT(*) FROM channels WHERE is_br=1", null);
        long ok = dbCount("SELECT COUNT(*) FROM health h JOIN channels c ON c.url=h.url WHERE h.health=1", null);
        long bad = dbCount("SELECT COUNT(*) FROM health h JOIN channels c ON c.url=h.url WHERE h.health=2", null);
        long fav = dbCount("SELECT COUNT(*) FROM favorites f JOIN channels c ON c.url=f.url", null);
        totalChannels = total;
        long live = dbCount("SELECT COUNT(*) FROM channels WHERE type=0", null);
        long movies = dbCount("SELECT COUNT(*) FROM channels WHERE type=1", null);
        long series = dbCount("SELECT COUNT(*) FROM channels WHERE type=2", null);
        log("Filtro (" + when + "): total=" + total + " aoVivo=" + live
                + " filmes=" + movies + " series=" + series
                + " Brasil/Português=" + br
                + " comSinal=" + ok + " semSinal=" + bad + " favoritos=" + fav);
    }

    void testSignal() {
        if (shownTotal == 0) { toast("Nenhum canal na tela pra testar"); return; }
        final List<Ch> targets = queryChannels(currentWhere(), 80, 0, false);
        testing = true;
        testBtn.setText("Parar teste");
        testStatus.setVisibility(View.VISIBLE);
        testStatus.setText("Testando 0/" + targets.size() + "…");
        log("Teste de sinal: começando em " + targets.size() + " canais da tela"
                + (shownTotal > targets.size() ? " (primeiros 80 de " + shownTotal + ")" : ""));
        new Thread(() -> {
            java.util.concurrent.ExecutorService pool =
                    java.util.concurrent.Executors.newFixedThreadPool(6);
            java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.atomic.AtomicInteger okCount = new java.util.concurrent.atomic.AtomicInteger();
            List<java.util.concurrent.Future<?>> futs = new ArrayList<>();
            for (Ch c : targets) {
                futs.add(pool.submit(() -> {
                    if (!testing) return;
                    boolean ok = probe(c);
                    markHealth(c, ok ? 1 : 2);
                    if (ok) okCount.incrementAndGet();
                    int d = done.incrementAndGet();
                    runOnUiThread(() -> {
                        testStatus.setText("Testando " + d + "/" + targets.size()
                                + "…  ● " + okCount.get() + " com sinal");
                        pageCache.clear();
                        if (channelAdapter != null) channelAdapter.notifyDataSetChanged();
                    });
                }));
            }
            for (java.util.concurrent.Future<?> f : futs) {
                try { f.get(); } catch (Exception e) {}
            }
            pool.shutdown();
            final boolean stopped = !testing;
            testing = false;
            log("Teste de sinal: " + (stopped ? "parado pelo usuário" : "terminou")
                    + " — " + okCount.get() + "/" + done.get() + " com sinal");
            runOnUiThread(() -> {
                testBtn.setText("Testar sinal");
                testStatus.setText((stopped ? "Teste parado. " : "Teste pronto. ")
                        + "● " + okCount.get() + " com sinal de " + done.get() + " testados.");
                refresh();
                if (!stopped && prefs.getBoolean("autoRemoveNoSignal", false))
                    removeNoSignal(true);
            });
        }).start();
    }

    long noSignalCount(boolean favorites) {
        return dbCount("SELECT COUNT(*) FROM channels c JOIN health h ON h.url=c.url "
                + "WHERE h.health=2 AND " + (favorites ? "EXISTS" : "NOT EXISTS")
                + "(SELECT 1 FROM favorites f WHERE f.url=c.url)", null);
    }

    void confirmRemoveNoSignal() {
        long bad = noSignalCount(false), badFav = noSignalCount(true);
        if (bad == 0) {
            toast(badFav > 0
                    ? "Só favoritos estão sem sinal — eles ficam protegidos ⭐"
                    : "Nenhum canal sem sinal pra excluir. Testa o sinal primeiro ");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Excluir canais sem sinal?")
                .setMessage("Vão sair " + bad + " canais marcados como sem sinal."
                        + (badFav > 0 ? "\n" + badFav + " favorito(s) sem sinal FICAM (protegidos)." : "")
                        + "\nNão dá pra desfazer (dá pra importar a lista de novo).")
                .setPositiveButton("Excluir " + bad, (d, w) -> removeNoSignal(false))
                .setNegativeButton("Cancelar", null).show();
    }

    void removeNoSignal(boolean auto) {
        long keptFav = noSignalCount(true);
        int removed = db.delete("channels",
                "EXISTS(SELECT 1 FROM health h WHERE h.url=channels.url AND h.health=2) "
                + "AND NOT EXISTS(SELECT 1 FROM favorites f WHERE f.url=channels.url)", null);
        if (removed == 0) {
            if (!auto) toast("Nenhum canal sem sinal pra excluir");
            return;
        }
        groupBarSignature = ""; invalidateCounts();
        refresh();
        log("Sem sinal: " + removed + " canais excluídos"
                + (auto ? " automaticamente após o teste" : " pelo usuário")
                + (keptFav > 0 ? "; " + keptFav + " favorito(s) sem sinal mantidos" : "")
                + "; restam " + totalChannels);
        toast("" + removed + " canais sem sinal excluídos. Restam " + totalChannels + ".");
        logFilterCounts("exclusão sem sinal");
    }

    void setSelectMode(boolean on) {
        selectMode = on;
        if (!on) { selectedUrls.clear(); selectAllFiltered = false; }
        if (selBar != null) selBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (selectBtn != null) selectBtn.setText(on ? "Selecionando…" : "Selecionar");
        updateSelBar();
        refresh();
    }

    void updateSelBar() {
        if (selCount != null) selCount.setText(selectedCount() + " selecionado(s)");
    }

    void confirmDeleteSelected() {
        long count = selectedCount();
        if (count == 0) { toast("Nenhum canal selecionado"); return; }
        long favSel;
        if (selectAllFiltered) {
            Where w = whereFor(selGroup, selBr, true, selSignal, selQuery);
            favSel = dbCount("SELECT COUNT(*) FROM channels c WHERE " + w.sql, w.arr());
            // exclusões individuais de favoritos não descontadas: número é teto, ok pro aviso
        } else {
            favSel = 0;
            for (String u : selectedUrls)
                favSel += dbCount("SELECT COUNT(*) FROM favorites WHERE url=?", new String[]{u});
        }
        final long favSelF = favSel;
        new AlertDialog.Builder(this)
                .setTitle("Excluir " + count + " canal(is)?")
                .setMessage("Eles saem da biblioteca deste aparelho."
                        + (favSelF > 0 ? "\n" + favSelF + " deles é favorito e também sai." : "")
                        + "\nNão dá pra desfazer (dá pra importar a lista de novo).")
                .setPositiveButton("Excluir", (d, w) -> {
                    int removed;
                    db.beginTransaction();
                    try {
                        if (selectAllFiltered) {
                            Where where = whereFor(selGroup, selBr, selFav, selSignal, selQuery);
                            String sql = "DELETE FROM channels WHERE url IN "
                                    + "(SELECT c.url FROM channels c WHERE " + where.sql + ")";
                            // exclusões via tabela temporária (pode ser muita coisa)
                            db.execSQL("CREATE TEMP TABLE IF NOT EXISTS sel_excl(url TEXT PRIMARY KEY)");
                            db.delete("sel_excl", null, null);
                            SQLiteStatement st = db.compileStatement(
                                    "INSERT OR IGNORE INTO sel_excl(url) VALUES(?)");
                            for (String u : selectedUrls) {
                                st.clearBindings(); st.bindString(1, u); st.executeInsert();
                            }
                            st.close();
                            sql = "DELETE FROM channels WHERE url IN "
                                    + "(SELECT c.url FROM channels c WHERE " + where.sql + ") "
                                    + "AND url NOT IN (SELECT url FROM sel_excl)";
                            SQLiteStatement del = db.compileStatement(sql);
                            for (int i = 0; i < where.args.size(); i++)
                                del.bindString(i + 1, where.args.get(i));
                            removed = del.executeUpdateDelete();
                            del.close();
                            db.delete("sel_excl", null, null);
                        } else {
                            removed = 0;
                            SQLiteStatement del = db.compileStatement(
                                    "DELETE FROM channels WHERE url=?");
                            for (String u : selectedUrls) {
                                del.clearBindings(); del.bindString(1, u);
                                removed += del.executeUpdateDelete();
                            }
                            del.close();
                        }
                        db.execSQL("DELETE FROM favorites WHERE url NOT IN (SELECT url FROM channels)");
                        db.setTransactionSuccessful();
                    } finally { db.endTransaction(); }
                    groupBarSignature = ""; invalidateCounts();
                    log("Seleção: " + removed + " canais excluídos em lote");
                    setSelectMode(false);
                    toast("" + removed + " excluídos. Restam " + totalChannels + ".");
                })
                .setNegativeButton("Cancelar", null).show();
    }

    void confirmDeleteAll() {
        long total = dbCount("SELECT COUNT(*) FROM channels", null);
        if (total == 0) { toast("Nenhum canal pra apagar"); return; }
        long favCount = dbCount("SELECT COUNT(*) FROM favorites f JOIN channels c ON c.url=f.url", null);
        new AlertDialog.Builder(this)
                .setTitle("Apagar TODOS os canais?")
                .setMessage("Vão sair os " + total + " canais salvos neste aparelho"
                        + (favCount > 0 ? ", incluindo " + favCount + " favorito(s)" : "")
                        + ".\n\nNão dá pra desfazer. Se quiser guardar, exporta o .m3u antes ⬆")
                .setPositiveButton("Continuar", (d, w) -> new AlertDialog.Builder(this)
                        .setTitle("Tem certeza mesmo?")
                        .setMessage("Apagar os " + total + " canais de vez?")
                        .setPositiveButton("Apagar tudo", (d2, w2) -> deleteAllChannels())
                        .setNegativeButton("Cancelar", null).show())
                .setNegativeButton("Cancelar", null).show();
    }

    void deleteAllChannels() {
        long total = dbCount("SELECT COUNT(*) FROM channels", null);
        db.delete("channels", null, null);
        db.delete("favorites", null, null);
        db.delete("health", null, null);
        prefs.edit().putStringSet("favs", new HashSet<>()).apply();
        try { new File(getFilesDir(), "playlist.m3u").delete(); } catch (Exception ignored) {}
        try { new File(getFilesDir(), "health.tsv").delete(); } catch (Exception ignored) {}
        group = "Todos"; favOnly = false; brOnly = false; signalOnly = false;
        groupBarSignature = ""; invalidateCounts();
        setSelectMode(false);
        syncChips();
        refresh();
        if (insertStatus != null) setInsertStatus("Lista limpa. Adiciona uma nova quando quiser ", MUTED);
        log("Apagar tudo: " + total + " canais excluídos pelo usuário (favoritos incluídos)");
        toast("" + total + " canais apagados.");
    }

    void pickExport() {
        long total = dbCount("SELECT COUNT(*) FROM channels", null);
        if (total == 0) { toast("Nenhum canal pra exportar"); return; }
        long favN = dbCount("SELECT COUNT(*) FROM channels c WHERE EXISTS"
                + "(SELECT 1 FROM favorites f WHERE f.url=c.url)", null);
        long brN = dbCount("SELECT COUNT(*) FROM channels WHERE is_br=1", null);
        String[] opts = {
            "Todos os canais (" + total + ")",
            "Só os da tela/filtro atual (" + shownTotal + ")",
            "Só favoritos (" + favN + ")",
            "Só Brasil/Português (" + brN + ")",
            "Só com sinal confirmado (" + countHealth(1) + ")"
        };
        new AlertDialog.Builder(this).setTitle("Exportar .m3u pra compartilhar")
                .setItems(opts, (d, w) -> {
                    Where where;
                    if (w == 0) where = whereFor("Todos", false, false, false, "");
                    else if (w == 1) where = currentWhere();
                    else if (w == 2) where = whereFor("Todos", false, true, false, "");
                    else if (w == 3) where = whereFor("Todos", true, false, false, "");
                    else where = whereFor("Todos", false, false, true, "");
                    exportM3u(where, opts[w]);
                }).show();
    }

    long countHealth(int h) {
        return dbCount("SELECT COUNT(*) FROM channels c JOIN health hh ON hh.url=c.url "
                + "WHERE hh.health=" + h, null);
    }

    void exportM3u(Where where, String label) {
        long count = dbCount("SELECT COUNT(*) FROM channels c WHERE " + where.sql, where.arr());
        if (count == 0) { toast("Nada pra exportar nessa opção"); return; }
        toast("Exportando " + count + " canais…");
        new Thread(() -> {
            try {
                File dir = new File(getCacheDir(), "export");
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, "lumetv-canais.m3u");
                long written = 0;
                try (BufferedWriter bw = new BufferedWriter(new OutputStreamWriter(
                        new FileOutputStream(f), "UTF-8"), 65536);
                     Cursor cur = db.rawQuery(
                        "SELECT c.name,c.grp,c.url,c.lang,c.country,c.logo FROM channels c WHERE "
                        + where.sql + " ORDER BY c.rowid", where.arr())) {
                    bw.write("#EXTM3U\n");
                    while (cur.moveToNext()) {
                        String n = cur.getString(0) == null ? "Canal" : cur.getString(0).replace("\n", " ");
                        String g = cur.getString(1) == null ? "Sem grupo" : cur.getString(1).replace("\"", "'");
                        bw.write("#EXTINF:-1 group-title=\"" + g + "\"");
                        String la = cur.getString(3), co = cur.getString(4), lo = cur.getString(5);
                        if (la != null && !la.isEmpty()) bw.write(" tvg-language=\"" + la.replace("\"", "'") + "\"");
                        if (co != null && !co.isEmpty()) bw.write(" tvg-country=\"" + co.replace("\"", "'") + "\"");
                        if (lo != null && !lo.isEmpty()) bw.write(" tvg-logo=\"" + lo.replace("\"", "'") + "\"");
                        bw.write("," + n + "\n" + cur.getString(2) + "\n");
                        written++;
                    }
                }
                final long writtenF = written;
                log("Exportar: " + writtenF + " canais (" + label + ") em lumetv-canais.m3u");
                runOnUiThread(() -> {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("audio/x-mpegurl");
                    i.putExtra(Intent.EXTRA_SUBJECT, "Canais do LumeTV (" + writtenF + ")");
                    i.putExtra(Intent.EXTRA_STREAM,
                            Uri.parse("content://" + getPackageName() + ".files/export.m3u"));
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(i, "Enviar lista .m3u"));
                });
            } catch (Exception e) {
                log("Exportar: ERRO " + e);
                runOnUiThread(() -> toast("Não consegui exportar Detalhes em Logs."));
            }
        }).start();
    }

    boolean probe(Ch c) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(c.url);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36");
            String origin = u.getProtocol() + "://" + u.getHost()
                    + (u.getPort() > 0 ? ":" + u.getPort() : "");
            conn.setRequestProperty("Referer", origin + "/");
            conn.setRequestProperty("Origin", origin);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 400) return false;
            InputStream in = conn.getInputStream();
            byte[] buf = new byte[4096];
            int n = in.read(buf);
            in.close();
            if (n <= 0) return false;
            String head = new String(buf, 0, Math.min(n, 512), "UTF-8");
            String type = String.valueOf(conn.getContentType()).toLowerCase(Locale.ROOT);
            return head.contains("#EXTM3U") || head.contains("#EXTINF")
                    || type.contains("mpegurl") || type.contains("video")
                    || type.contains("octet-stream") || n > 512;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // ---------- Inserir lista ----------
    void buildInsert() {
        pageInsert = new LinearLayout(this);
        pageInsert.setOrientation(LinearLayout.VERTICAL);
        pageInsert.setPadding(0, 0, 0, dp(24));
        insertScroll = new ScrollView(this);
        insertScroll.addView(pageInsert);
        content.addView(insertScroll, lpW(-1, 0, 1));

        TextView h = tv("Configurações", 26, TEXT);
        h.setTypeface(null, Typeface.BOLD);
        pageInsert.addView(h);
        pageInsert.addView(tv("Playlist, importação, atualizações e logs — tudo aqui. "
                + "Tua lista fica salva só neste celular.", 15, MUTED));
        TextView playlistH = tv("Playlist", 19, TEXT);
        playlistH.setTypeface(null, Typeface.BOLD);
        pageInsert.addView(playlistH, lpM(-1, -2, 14));
        pageInsert.addView(tv("Cola o link da lista M3U que teu provedor te deu.", 15, MUTED));

        urlIn = et("https://…/lista.m3u  (ou link Xtream get.php)");
        urlIn.setSingleLine(false);
        urlIn.setMinLines(2);
        urlIn.setInputType(InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        pageInsert.addView(urlIn, lpM(-1, -2, 10));

        fetchBtn = btn("⬇ Carregar lista do link", true);
        fetchBtn.setOnClickListener(v -> importFromUrl(urlIn.getText().toString().trim()));
        pageInsert.addView(fetchBtn, lpM(-1, -2, 10));
        // v3.16: listas importadas por URL ficam guardadas e podem ser
        // atualizadas (botão + checagem automática 1x/dia ao abrir).
        refreshListsBtn = btn("↻ Atualizar listas salvas", false);
        refreshListsBtn.setOnClickListener(v -> refreshSavedLists(true));
        pageInsert.addView(refreshListsBtn, lpM(-1, -2, 8));
        savedListsStatus = tv("", 14, MUTED);
        pageInsert.addView(savedListsStatus, lpM(-1, -2, 6));
        providersBox = new LinearLayout(this);
        providersBox.setOrientation(LinearLayout.VERTICAL);
        pageInsert.addView(providersBox, lpM(-1, -2, 4));
        updateSavedListsUi();
        // v3.20: provedor GitHub genérico (repositório/pasta/arquivo do usuário)
        LinearLayout ghCard = new LinearLayout(this);
        ghCard.setOrientation(LinearLayout.VERTICAL);
        ghCard.setBackground(rounded(SURFACE, CORNER_DP));
        ghCard.setPadding(dp(14), dp(12), dp(14), dp(14));
        TextView ghH = tv("Listas de um repositório do GitHub", 19, TEXT);
        ghH.setTypeface(null, Typeface.BOLD);
        ghCard.addView(ghH);
        ghCard.addView(tv("Cola o link de um repositório, de uma pasta ou de um arquivo "
                + ".m3u/.m3u8 do GitHub. O app acha os arquivos de lista, importa e guarda "
                + "como provedor: quando um arquivo muda lá, ele atualiza aqui junto com as "
                + "listas salvas. Nenhum repositório vem embutido.", 15, MUTED));
        EditText ghIn = et("https://github.com/dono/repositorio");
        ghIn.setSingleLine(false); ghIn.setMinLines(2);
        ghIn.setInputType(InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        ghCard.addView(ghIn, lpM(-1, -2, 8));
        Button ghBtn = btn("Conectar e importar do GitHub", true);
        ghBtn.setOnClickListener(v -> connectGithub(ghIn.getText().toString().trim()));
        ghCard.addView(ghBtn, lpM(-1, -2, 8));
        pageInsert.addView(ghCard, lpM(-1, -2, 10));

        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        pageInsert.addView(progress, lpM(-1, -2, 8));
        cancelImportBtn = btn("⏹ Cancelar importação (parcial fica salvo)", false);
        cancelImportBtn.setVisibility(View.GONE);
        cancelImportBtn.setOnClickListener(v -> {
            importCancelled = true;
            cancelImportBtn.setEnabled(false);
            cancelImportBtn.setText("Cancelando…");
            log("Importar: cancelamento pedido pelo usuário");
        });
        pageInsert.addView(cancelImportBtn, lpM(-1, -2, 8));

        insertStatus = tv("", 17, MUTED);
        insertStatus.setBackground(rounded(SURFACE, 6));
        insertStatus.setPadding(dp(16), dp(14), dp(16), dp(14));
        insertStatus.setVisibility(View.GONE);
        pageInsert.addView(insertStatus, lpM(-1, -2, 10));

        pageInsert.addView(tv("— ou —", 16, MUTED));
        pageInsert.addView(tv("Cola o conteúdo da lista:", 18, TEXT));
        pasteIn = et("#EXTM3U …");
        pasteIn.setMinLines(5);
        pasteIn.setGravity(Gravity.TOP);
        pageInsert.addView(pasteIn, lpM(-1, -2, 6));
        Button gp = btn("✅ Usar conteúdo colado", false);
        gp.setOnClickListener(v -> importFromPaste(pasteIn.getText().toString()));
        pageInsert.addView(gp, lpM(-1, -2, 10));

        Button gf = btn("Abrir arquivo .m3u / .m3u8 / .zip do celular", false);
        gf.setOnClickListener(v -> {
            if (!ensureNameFilterReady()) return;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, reqFile);
        });
        pageInsert.addView(gf, lpM(-1, -2, 10));


        // --- Filtro de importação por nomes (v2.0) ---
        pageInsert.addView(tv("Importar só os canais que você quer", 18, TEXT), lpM(-1, -2, 16));
        pageInsert.addView(tv("Com o filtro ligado, só entram canais cujo nome casa com a grade "
                + "ou com tua lista de nomes. Todas as variantes (HD, SD, outros servidores) "
                + "do mesmo canal ficam — dá pra juntar depois.", 15, MUTED));
        nameFilterOn = prefs.getBoolean("nameFilterOn", false);
        useCustomNames = prefs.getBoolean("useCustomNames", false);
        nameFilterBox = new CheckBox(this);
        nameFilterBox.setText("Importar só canais da grade/nomes");
        nameFilterBox.setTextColor(TEXT);
        nameFilterBox.setTextSize(16);
        nameFilterBox.setChecked(nameFilterOn);
        nameFilterBox.setOnCheckedChangeListener((v, checked) -> {
            nameFilterOn = checked;
            prefs.edit().putBoolean("nameFilterOn", checked).apply();
            log("Filtro de nomes: " + (checked ? "LIGADO" : "desligado"));
            updateNameFilterUi();
        });
        pageInsert.addView(nameFilterBox, lpM(-1, -2, 8));
        nameSourceBtn = btn("", false);
        nameSourceBtn.setOnClickListener(v -> {
            useCustomNames = !useCustomNames;
            prefs.edit().putBoolean("useCustomNames", useCustomNames).apply();
            updateNameFilterUi();
        });
        pageInsert.addView(nameSourceBtn, lpM(-1, -2, 8));
        customNamesIn = et("Um nome por linha…\nGlobo\nSBT\nESPN");
        customNamesIn.setMinLines(4);
        customNamesIn.setGravity(Gravity.TOP);
        customNamesIn.setText(prefs.getString("customNames", ""));
        customNamesIn.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence a, int b, int c, int d) {}
            public void onTextChanged(CharSequence a, int b, int c, int d) {}
            public void afterTextChanged(Editable e) {
                prefs.edit().putString("customNames", e.toString()).apply();
            }
        });
        pageInsert.addView(customNamesIn, lpM(-1, -2, 6));
        pickNamesBtn = btn("Escolher .txt com nomes", false);
        pickNamesBtn.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("text/*");
            startActivityForResult(i, reqNames);
        });
        pageInsert.addView(pickNamesBtn, lpM(-1, -2, 8));
        cleanGradeBtn = btn("Limpar biblioteca mantendo só grade/nomes", false);
        cleanGradeBtn.setOnClickListener(v -> confirmCleanKeepingNames());
        pageInsert.addView(cleanGradeBtn, lpM(-1, -2, 8));
        updateNameFilterUi();

        replaceBtn = btn("Modo: somar à lista atual (toca pra substituir)", false);
        replaceBtn.setOnClickListener(v -> {
            replaceMode = !replaceMode;
            replaceBtn.setText(replaceMode
                    ? "Modo: SUBSTITUIR lista atual na próxima importação"
                    : "Modo: somar à lista atual (toca pra substituir)");
            replaceBtn.setBackground(rounded(replaceMode ? ACCENT : SURFACE2, 6));
            log("Importar: modo " + (replaceMode ? "SUBSTITUIR" : "somar/acumular"));
        });
        pageInsert.addView(replaceBtn, lpM(-1, -2, 14));
        pageInsert.addView(tv("Por padrão, cada lista ou canal novo SOMA aos que já estão no aparelho "
                + "(sem duplicar o mesmo link). Substituir só se você ligar o modo acima.", 15, MUTED));

        Button clearBtn = btn("Apagar todos os canais", false);
        clearBtn.setOnClickListener(v -> confirmDeleteAll());
        pageInsert.addView(clearBtn, lpM(-1, -2, 10));

        autoRemoveBox = new CheckBox(this);
        autoRemoveBox.setText("Excluir automaticamente os sem sinal depois do teste (favoritos ficam)");
        autoRemoveBox.setTextColor(TEXT);
        autoRemoveBox.setTextSize(14);
        autoRemoveBox.setChecked(prefs.getBoolean("autoRemoveNoSignal", false));
        autoRemoveBox.setOnCheckedChangeListener((v, checked) -> {
            prefs.edit().putBoolean("autoRemoveNoSignal", checked).apply();
            log("Sem sinal: exclusão automática após teste " + (checked ? "LIGADA" : "desligada"));
        });
        pageInsert.addView(autoRemoveBox, lpM(-1, -2, 14));

        updateBtn = btn("Procurar atualizações", false);
        updateBtn.setOnClickListener(v -> checkUpdates(true));
        pageInsert.addView(updateBtn, lpM(-1, -2, 18));
        updateStatus = tv("Versão instalada: " + VERSION, 15, MUTED);
        pageInsert.addView(updateStatus);

        // v3.18 Guia de programação (EPG/XMLTV) — fonte do usuário
        LinearLayout epgCard = new LinearLayout(this);
        epgCard.setOrientation(LinearLayout.VERTICAL);
        epgCard.setBackground(rounded(SURFACE, CORNER_DP));
        epgCard.setPadding(dp(14), dp(12), dp(14), dp(14));
        TextView epgH = tv("Guia de programação (EPG)", 19, TEXT);
        epgH.setTypeface(null, Typeface.BOLD);
        epgCard.addView(epgH);
        epgCard.addView(tv("Cola o link XMLTV do teu provedor (pode ser .xml ou .xml.gz). "
                + "O app mostra o que está passando agora e a seguir nos canais ao vivo, "
                + "casando pelo tvg-id da lista ou pelo nome do canal. "
                + "Se a lista já trouxer o guia no cabeçalho, ele entra sozinho. "
                + "Nenhum guia vem embutido.", 15, MUTED));
        epgUrlIn = et("https://…/guia.xml ou guia.xml.gz");
        epgUrlIn.setSingleLine(false);
        epgUrlIn.setMinLines(2);
        epgUrlIn.setInputType(InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        epgUrlIn.setText(prefs.getString("epgUrl", ""));
        epgCard.addView(epgUrlIn, lpM(-1, -2, 8));
        epgRefreshBtn = btn("Salvar e atualizar guia", true);
        epgRefreshBtn.setOnClickListener(v -> {
            String u = epgUrlIn.getText().toString().trim();
            prefs.edit().putString("epgUrl", u).apply();
            if (u.isEmpty()) { updateEpgUi(); toast("Cola o link do guia primeiro"); return; }
            refreshEpg(true);
        });
        epgCard.addView(epgRefreshBtn, lpM(-1, -2, 8));
        Button epgClearBtn = btn("Remover guia", false);
        epgClearBtn.setOnClickListener(v -> {
            prefs.edit().remove("epgUrl").remove("epgUpdatedAt").apply();
            epgUrlIn.setText("");
            new Thread(() -> { try { db.delete("epg", null, null); } catch (Exception ignored) {}
                epgCount = 0;
                runOnUiThread(() -> { updateEpgUi(); refresh(); }); }).start();
            log("EPG: guia removido pelo usuário");
            toast("Guia removido");
        });
        epgCard.addView(epgClearBtn, lpM(-1, -2, 8));
        epgStatus = tv("", 14, MUTED);
        epgCard.addView(epgStatus, lpM(-1, -2, 6));
        pageInsert.addView(epgCard, lpM(-1, -2, 18));
        updateEpgUi();

        // v3.19 backup/sincronização por arquivo (conceito OpenTV)
        LinearLayout bkCard = new LinearLayout(this);
        bkCard.setOrientation(LinearLayout.VERTICAL);
        bkCard.setBackground(rounded(SURFACE, CORNER_DP));
        bkCard.setPadding(dp(14), dp(12), dp(14), dp(14));
        TextView bkH = tv("Backup e sincronização", 19, TEXT);
        bkH.setTypeface(null, Typeface.BOLD);
        bkCard.addView(bkH);
        bkCard.addView(tv("Exporta provedores (links das listas), favoritos, "
                + "progresso e ajustes num arquivo JSON pra guardar ou levar pra "
                + "outro aparelho. Importar soma ao que já existe, sem apagar nada. "
                + "Atenção: o arquivo contém os links das tuas listas (com senha, "
                + "se tiver) — guarda como senha.", 15, MUTED));
        Button bkExp = btn("Exportar backup (.json)", true);
        bkExp.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Exportar backup?")
                .setMessage("O arquivo vai conter os links completos das tuas listas, "
                        + "incluindo usuário/senha se o link tiver. Não compartilha com ninguém.")
                .setPositiveButton("Exportar", (d, w) -> {
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("application/json");
                    i.putExtra(Intent.EXTRA_TITLE, "lumetv-backup.json");
                    startActivityForResult(i, reqBackupExport);
                }).setNegativeButton("Cancelar", null).show());
        bkCard.addView(bkExp, lpM(-1, -2, 8));
        Button bkImp = btn("Importar backup (.json)", false);
        bkImp.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, reqBackupImport);
        });
        bkCard.addView(bkImp, lpM(-1, -2, 8));
        pageInsert.addView(bkCard, lpM(-1, -2, 18));

        TextView sysH = tv("Sistema", 19, TEXT);
        sysH.setTypeface(null, Typeface.BOLD);
        pageInsert.addView(sysH, lpM(-1, -2, 18));
        Button logsBtn = btn("Logs do app", false);
        logsBtn.setOnClickListener(v -> { show(pageLogs);
            logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN)); });
        pageInsert.addView(logsBtn, lpM(-1, -2, 8));
        pageInsert.addView(tv("Sem nenhuma lista embutida. Se algo der errado, os Logs "
                + "mostram o que aconteceu (com senha escondida) pra você me mandar.", 15, MUTED));
    }


    void updateNameFilterUi() {
        if (nameSourceBtn == null) return;
        int customCount = parseNameList(customNamesIn == null ? ""
                : customNamesIn.getText().toString()).size();
        nameSourceBtn.setText(useCustomNames
                ? "Fonte dos nomes: minha lista (" + customCount + " nomes) — toca pra Grade Brasil"
                : "Fonte dos nomes: Grade Brasil (189 canais) — toca pra minha lista");
        nameSourceBtn.setBackground(rounded(nameFilterOn ? ACCENT : SURFACE2, 6));
        nameSourceBtn.setTextColor(nameFilterOn ? ON_ACCENT : TEXT);
        if (customNamesIn != null)
            customNamesIn.setVisibility(useCustomNames ? View.VISIBLE : View.GONE);
        if (pickNamesBtn != null)
            pickNamesBtn.setVisibility(useCustomNames ? View.VISIBLE : View.GONE);
    }

    /** Limpa a biblioteca mantendo só o que casa com grade/nomes. */
    void confirmCleanKeepingNames() {
        long total = dbCount("SELECT COUNT(*) FROM channels", null);
        if (total == 0) { toast("Nenhum canal na biblioteca"); return; }
        final NameFilter filter;
        if (nameFilterOn) {
            if (!ensureNameFilterReady()) return;
            filter = currentNameFilter();
        } else {
            // Mesmo com filtro de importação desligado, a limpeza usa a
            // fonte escolhida (grade por padrão).
            boolean wasOn = nameFilterOn;
            nameFilterOn = true;
            filter = currentNameFilter();
            nameFilterOn = wasOn;
            if (filter == null || filter.wanted.isEmpty()) {
                setInsertStatus("Lista de nomes vazia Cola os nomes ou volta pra Grade Brasil.", WARN);
                return;
            }
        }
        setBusy(true, "Conferindo " + total + " canais contra " + filter.label + "…");
        log("Limpar mantendo grade/nomes: conferindo " + total + " canais (" + filter.label + ")");
        new Thread(() -> {
            long keep = 0;
            try {
                db.execSQL("CREATE TEMP TABLE IF NOT EXISTS keep_urls(url TEXT PRIMARY KEY)");
                db.delete("keep_urls", null, null);
                SQLiteStatement ins = db.compileStatement(
                        "INSERT OR IGNORE INTO keep_urls(url) VALUES(?)");
                db.beginTransaction();
                int batch = 0;
                try (Cursor cur = db.rawQuery("SELECT name,url FROM channels", null)) {
                    while (cur.moveToNext()) {
                        if (filter.match(cur.getString(0)) >= 0) {
                            ins.clearBindings();
                            ins.bindString(1, cur.getString(1));
                            ins.executeInsert();
                            keep++;
                            if (++batch >= 2000) {
                                db.setTransactionSuccessful(); db.endTransaction();
                                db.beginTransaction(); batch = 0;
                            }
                        }
                    }
                }
                db.setTransactionSuccessful();
                db.endTransaction();
                ins.close();
            } catch (Exception e) {
                try { db.endTransaction(); } catch (Exception ignored) {}
                log("Limpar mantendo grade/nomes: ERRO " + e);
                runOnUiThread(() -> { setBusy(false, null);
                    setInsertStatus("Não consegui conferir a biblioteca Detalhes em Logs.", ERR); });
                return;
            }
            final long keepF = keep, removeF = total - keep;
            final long favRemove = dbCount("SELECT COUNT(*) FROM favorites f JOIN channels c "
                    + "ON c.url=f.url WHERE c.url NOT IN (SELECT url FROM keep_urls)", null);
            runOnUiThread(() -> {
                setBusy(false, null);
                if (removeF == 0) {
                    db.delete("keep_urls", null, null);
                    setInsertStatus("✅ Os " + total + " canais já são todos da "
                            + filter.label + ". Nada pra limpar.", OK);
                    log("Limpar mantendo grade/nomes: nada fora da lista");
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle("Limpar biblioteca?")
                        .setMessage("Ficam " + keepF + " canais que casam com " + filter.label
                                + " (todas as variantes).\nSaem " + removeF + " canais"
                                + (favRemove > 0 ? ", incluindo " + favRemove + " favorito(s)" : "")
                                + ".\n" + filter.notFoundCount() + " nomes da lista não têm canal na biblioteca."
                                + "\n\nNão dá pra desfazer (dá pra importar a lista de novo).")
                        .setPositiveButton("Limpar (" + removeF + " saem)", (d, w) -> {
                            int removed = db.delete("channels",
                                    "url NOT IN (SELECT url FROM keep_urls)", null);
                            db.execSQL("DELETE FROM favorites WHERE url NOT IN (SELECT url FROM channels)");
                            db.execSQL("DELETE FROM health WHERE url NOT IN (SELECT url FROM channels)");
                            db.delete("keep_urls", null, null);
                            groupBarSignature = ""; invalidateCounts();
                            refresh();
                            setInsertStatus("✅ Biblioteca limpa: " + keepF + " canais da "
                                    + filter.label + " ficaram, " + removed + " saíram.", OK);
                            log("Limpar mantendo grade/nomes: " + removed + " excluídos, "
                                    + keepF + " mantidos (" + filter.label + ")");
                            String m = filter.matchedSummary();
                            if (!m.isEmpty()) log("Limpar: casados (nome=variantes): " + m);
                            List<String> nf = filter.notFound();
                            if (!nf.isEmpty()) log("Limpar: SEM match: " + String.join(", ", nf));
                            logFilterCounts("limpeza grade/nomes");
                            toast("" + removed + " fora, " + keepF + " ficaram ");
                        })
                        .setNegativeButton("Cancelar", (d, w) -> db.delete("keep_urls", null, null))
                        .setOnCancelListener(d -> db.delete("keep_urls", null, null))
                        .show();
            });
        }).start();
    }

    void setInsertStatus(String msg, int color) {
        insertStatus.setText(msg);
        insertStatus.setTextColor(color);
        insertStatus.setVisibility(View.VISIBLE);
    }

    void setBusy(boolean busy, String msg) {
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (cancelImportBtn != null) {
            cancelImportBtn.setVisibility(busy ? View.VISIBLE : View.GONE);
            cancelImportBtn.setEnabled(true);
            cancelImportBtn.setText("⏹ Cancelar importação (parcial fica salvo)");
        }
        fetchBtn.setEnabled(!busy);
        if (refreshListsBtn != null) refreshListsBtn.setEnabled(!busy && !refreshingLists);
        fetchBtn.setText(busy ? "Carregando…" : "⬇ Carregar lista do link");
        if (msg != null) setInsertStatus(msg, MUTED);
    }

    // ---------- Logs ----------
    void buildLogs() {
        pageLogs = new LinearLayout(this);
        pageLogs.setOrientation(LinearLayout.VERTICAL);
        content.addView(pageLogs, lpW(-1, 0, 1));

        Button backSettings = btn("← Configurações", false);
        backSettings.setOnClickListener(v -> goNav(4));
        pageLogs.addView(backSettings, lp(-2, dp(44)));
        TextView h = tv("Logs", 26, TEXT);
        h.setTypeface(null, Typeface.BOLD);
        pageLogs.addView(h);
        pageLogs.addView(tv("Registro do que o app tentou fazer. Senhas dos links são escondidas. "
                + "Se a lista não carregar, copia e manda pra Summy.", 15, MUTED));

        LinearLayout row = new LinearLayout(this);
        Button copy = btn("Copiar", true), share = btn("↗ Compartilhar", false), clear = btn("Limpar", false);
        copy.setOnClickListener(v -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("LumeTV logs", logBuf.toString()));
            toast("Logs copiados ");
        });
        share.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, "Logs do LumeTV");
            i.putExtra(Intent.EXTRA_TEXT, logBuf.toString());
            startActivity(Intent.createChooser(i, "Enviar logs"));
        });
        clear.setOnClickListener(v -> {
            logBuf.setLength(0);
            prefs.edit().putString("logs", "").apply();
            logView.setText("");
            log("Logs limpos");
        });
        row.addView(copy, lpW(0, -2, 1));
        row.addView(share, lpW(0, -2, 1.2f));
        row.addView(clear, lpW(0, -2, 0.8f));
        pageLogs.addView(row, lpM(-1, -2, 8));

        logScroll = new ScrollView(this);
        logScroll.setBackground(rounded(SURFACE, 6));
        logView = tv(logBuf.toString(), 13, Color.rgb(220, 214, 245));
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setPadding(dp(12), dp(12), dp(12), dp(12));
        logView.setTextIsSelectable(true);
        logScroll.addView(logView);
        pageLogs.addView(logScroll, lpM(-1, 0, 10));
        ((LinearLayout.LayoutParams) logScroll.getLayoutParams()).weight = 1;
    }

    // ---------- Importação ----------


    // ---------- v3.16 listas salvas / atualização automática ----------
    // Só URLs que o próprio usuário importou por link. Reimportar soma
    // e deduplica por URL do canal (ImportSession), favoritos ficam.
    // v3.19: provedores organizados (conceito OpenTV): cada lista salva
    // tem nome, liga/desliga e última atualização. Formato antigo
    // (array de strings) continua lido e migrado na primeira gravação.
    static class Provider {
        String name = "", url = "", kind = "url"; boolean enabled = true; long updatedAt = 0;
        JSONObject fileShas = new JSONObject(); // v3.20 GitHub: caminho -> sha
    }
    java.util.List<Provider> loadProviders() {
        java.util.List<Provider> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("savedLists", "[]"));
            for (int i = 0; i < a.length(); i++) {
                Provider pr = new Provider();
                Object o = a.opt(i);
                if (o instanceof JSONObject) {
                    JSONObject j = (JSONObject) o;
                    pr.url = j.optString("url", "");
                    pr.name = j.optString("name", "");
                    pr.enabled = j.optBoolean("enabled", true);
                    pr.updatedAt = j.optLong("updatedAt", 0);
                    pr.kind = j.optString("kind", "url");
                    JSONObject fs = j.optJSONObject("fileShas");
                    if (fs != null) pr.fileShas = fs;
                } else pr.url = a.optString(i, "");
                if (pr.url.isEmpty()) continue;
                boolean dup = false;
                for (Provider x : out) if (x.url.equals(pr.url)) dup = true;
                if (dup) continue;
                if (pr.name.isEmpty()) pr.name = providerName(pr.url, out.size() + 1);
                out.add(pr);
            }
        } catch (Exception ignored) {}
        return out;
    }
    String providerName(String url, int n) {
        try {
            String h = new URL(url).getHost();
            if (h != null && !h.isEmpty()) return h;
        } catch (Exception ignored) {}
        return "Lista " + n;
    }
    void saveProviders(java.util.List<Provider> all) {
        try {
            JSONArray a = new JSONArray();
            for (Provider pr : all) {
                JSONObject j = new JSONObject();
                j.put("name", pr.name); j.put("url", pr.url);
                j.put("enabled", pr.enabled); j.put("updatedAt", pr.updatedAt);
                j.put("kind", pr.kind); j.put("fileShas", pr.fileShas);
                a.put(j);
            }
            prefs.edit().putString("savedLists", a.toString()).apply();
        } catch (Exception e) { log("Provedores: erro ao salvar " + e); }
    }
    java.util.List<String> loadSavedLists() {
        java.util.List<String> out = new ArrayList<>();
        for (Provider pr : loadProviders()) if (pr.enabled) out.add(pr.url);
        return out;
    }
    void rememberSavedList(String url) {
        if (url == null || url.isEmpty()) return;
        java.util.List<Provider> all = loadProviders();
        boolean found = false;
        for (Provider pr : all) if (pr.url.equals(url)) {
            found = true; pr.updatedAt = System.currentTimeMillis();
        }
        if (!found) {
            Provider pr = new Provider();
            pr.url = url; pr.name = providerName(url, all.size() + 1);
            pr.updatedAt = System.currentTimeMillis();
            all.add(pr);
            log("Provedores: '" + pr.name + "' guardado pra atualização ("
                    + all.size() + " no total): " + maskUrl(url));
        }
        saveProviders(all);
        prefs.edit().putLong("savedListsCheckedAt", System.currentTimeMillis()).apply();
        runOnUiThread(this::updateSavedListsUi);
    }
    void updateSavedListsUi() {
        if (savedListsStatus == null) return;
        java.util.List<Provider> all = loadProviders();
        int on = 0; for (Provider pr : all) if (pr.enabled) on++;
        long at = prefs.getLong("savedListsCheckedAt", 0);
        String when = at == 0 ? "nunca" : new java.text.SimpleDateFormat("dd/MM HH:mm", Locale.ROOT)
                .format(new java.util.Date(at));
        savedListsStatus.setText(all.isEmpty()
                ? "Nenhum provedor guardado ainda. Importa uma lista pelo link acima e ela fica salva pra atualizar sozinha (1x/dia ao abrir)."
                : all.size() + (all.size() == 1 ? " provedor guardado" : " provedores guardados")
                        + " (" + on + " ligado(s)) pra atualização automática (1x/dia ao abrir). Última checagem: " + when + ".");
        if (refreshListsBtn != null) {
            refreshListsBtn.setEnabled(on > 0 && !refreshingLists);
            refreshListsBtn.setText(refreshingLists ? "Atualizando listas…" : "↻ Atualizar listas salvas");
        }
        if (providersBox == null) return;
        providersBox.removeAllViews();
        for (Provider pr : all) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(rounded(SURFACE, CORNER_DP));
            card.setPadding(dp(14), dp(10), dp(14), dp(12));
            TextView t = tv(pr.name, 17, TEXT);
            t.setTypeface(null, Typeface.BOLD);
            card.addView(t);
            String upd = pr.updatedAt == 0 ? "nunca atualizada"
                    : "atualizada " + new java.text.SimpleDateFormat("dd/MM HH:mm", Locale.ROOT)
                            .format(new java.util.Date(pr.updatedAt));
            card.addView(tv(("github".equals(pr.kind) ? "GitHub · " : "") + maskUrl(pr.url) + "\n" + upd, 13, MUTED));
            CheckBox en = new CheckBox(this);
            en.setText("Atualizar automaticamente");
            en.setTextColor(TEXT); en.setTextSize(15);
            en.setChecked(pr.enabled);
            en.setOnCheckedChangeListener((v, checked) -> {
                java.util.List<Provider> cur = loadProviders();
                for (Provider x : cur) if (x.url.equals(pr.url)) x.enabled = checked;
                saveProviders(cur);
                log("Provedores: '" + pr.name + "' " + (checked ? "LIGADO" : "desligado")
                        + " pra atualização automática");
                updateSavedListsUi();
            });
            card.addView(en, lpM(-1, -2, 4));
            LinearLayout row = new LinearLayout(this);
            Button up = btn("Atualizar", false);
            up.setEnabled(!refreshingLists);
            up.setOnClickListener(v -> refreshSavedLists(true, pr.url));
            Button rn = btn("Renomear", false);
            rn.setOnClickListener(v -> {
                EditText in = et("Nome do provedor");
                in.setText(pr.name);
                new AlertDialog.Builder(this).setTitle("Renomear provedor")
                        .setView(in)
                        .setPositiveButton("Salvar", (d, w) -> {
                            String nm = in.getText().toString().trim();
                            if (nm.isEmpty()) return;
                            java.util.List<Provider> cur = loadProviders();
                            for (Provider x : cur) if (x.url.equals(pr.url)) x.name = nm;
                            saveProviders(cur); updateSavedListsUi();
                            log("Provedores: renomeado pra '" + nm + "'");
                        }).setNegativeButton("Cancelar", null).show();
            });
            Button rm = btn("Remover", false);
            rm.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("Remover provedor?")
                    .setMessage("'" + pr.name + "' sai das listas salvas e para de atualizar. "
                            + "Os canais já importados continuam na biblioteca.")
                    .setPositiveButton("Remover", (d, w) -> {
                        java.util.List<Provider> cur = loadProviders();
                        cur.removeIf(x -> x.url.equals(pr.url));
                        saveProviders(cur); updateSavedListsUi();
                        log("Provedores: '" + pr.name + "' removido (canais mantidos)");
                    }).setNegativeButton("Cancelar", null).show());
            row.addView(up, lpW(0, -2, 1));
            row.addView(rn, lpW(0, -2, 1));
            row.addView(rm, lpW(0, -2, 1));
            card.addView(row, lpM(-1, -2, 6));
            providersBox.addView(card, lpM(-1, -2, 8));
        }
    }
    // v3.21: atualização de listas roda com serviço em primeiro plano
    // (notificação de progresso + wake lock) — sair do app não para mais
    // no meio. Permissão de notificação pedida uma vez, sem bloquear.
    void startListSync(String title) {
        try {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                    "android.permission.POST_NOTIFICATIONS")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 77);
        } catch (Exception ignored) {}
        ListSyncService.start(this, title);
        log("Listas: serviço em primeiro plano ligado (" + title + ")");
    }
    void stopListSync() { ListSyncService.stop(this); }

    void maybeAutoRefreshLists() {
        if (loadSavedLists().isEmpty()) return;
        long last = prefs.getLong("savedListsCheckedAt", 0);
        if (System.currentTimeMillis() - last < 24L * 60 * 60 * 1000) {
            log("Listas salvas: checagem automática pulada (última há menos de 24h)");
            return;
        }
        log("Listas salvas: checagem automática diária ao abrir");
        refreshSavedLists(false);
    }
    void refreshSavedLists(boolean manual) { refreshSavedLists(manual, null); }
    void refreshSavedLists(boolean manual, String onlyUrl) {
        java.util.List<Provider> targets = new ArrayList<>();
        for (Provider pr : loadProviders())
            if (onlyUrl != null ? pr.url.equals(onlyUrl) : pr.enabled) targets.add(pr);
        java.util.List<String> urls = new ArrayList<>();
        for (Provider pr : targets) urls.add(pr.url);
        if (urls.isEmpty()) {
            if (manual) toast("Nenhuma lista por link guardada ainda");
            updateSavedListsUi(); return;
        }
        if (refreshingLists) { if (manual) toast("Já estou atualizando as listas…"); return; }
        refreshingLists = true; importCancelled = false;
        startListSync("Atualizando listas salvas");
        updateSavedListsUi();
        if (manual) setInsertStatus("Atualizando " + urls.size() + " lista(s) salva(s)…", MUTED);
        log("Listas salvas: atualizando " + urls.size() + " lista(s)" + (manual ? " (manual)" : " (automático)"));
        new Thread(() -> {
            long novosTotal = 0, parsedTotal = 0; int ok = 0, fail = 0;
            int provIdx = 0;
            for (Provider target : targets) {
                provIdx++;
                ListSyncService.progress("Lista " + provIdx + "/" + targets.size()
                        + ": " + target.name + "…");
                String url = target.url;
                if ("github".equals(target.kind)) {
                    try {
                        long[] res = refreshGithubProvider(target);
                        ok++; parsedTotal += res[0]; novosTotal += res[1];
                    } catch (Exception e) {
                        fail++;
                        log("GitHub: ERRO em " + maskUrl(url) + ": " + humanError(e));
                    }
                    continue;
                }
                // sempre somando/dedupe, sem filtro de nomes e sem substituir
                ImportSession session = new ImportSession(false, null);
                try {
                    ParseResult r = downloadParse(url, session);
                    if (r.hlsStream && r.extinf == 0 && session.parsed == 0) {
                        session.onChannel(new Ch(guessName(url, 1), "Direto", url));
                    }
                    session.finish();
                    ok++; novosTotal += session.novos; parsedTotal += session.parsed;
                    java.util.List<Provider> cur = loadProviders();
                    for (Provider x : cur) if (x.url.equals(url))
                        x.updatedAt = System.currentTimeMillis();
                    saveProviders(cur);
                    log("Listas salvas: " + maskUrl(url) + " — " + session.parsed
                            + " canais lidos, " + session.novos + " novos, "
                            + session.existentes + " já existiam");
                } catch (Exception e) {
                    try { session.finish(); } catch (Exception ignored) {}
                    fail++;
                    log("Listas salvas: ERRO em " + maskUrl(url) + ": " + humanError(e)
                            + (session.parsed > 0 ? " (parcial de " + session.parsed + " mantido)" : ""));
                }
            }
            prefs.edit().putLong("savedListsCheckedAt", System.currentTimeMillis()).apply();
            final long novosF = novosTotal, parsedF = parsedTotal;
            final int okF = ok, failF = fail;
            log("Listas salvas: atualização terminou — " + okF + " ok, " + failF
                    + " com erro, " + parsedF + " canais lidos, " + novosF + " novos");
            stopListSync();
            runOnUiThread(() -> {
                refreshingLists = false;
                groupBarSignature = ""; invalidateCounts(); refresh(); refreshHomeRows(true);
                updateSavedListsUi();
                if (manual || novosF > 0) {
                    setInsertStatus("✅ Listas atualizadas: " + novosF + " canal(is) novo(s) de "
                            + parsedF + " lidos" + (failF > 0 ? "; " + failF + " lista(s) com erro (ver Logs)" : "")
                            + ". Favoritos mantidos.", failF > 0 ? WARN : OK);
                    if (novosF > 0) toast(novosF + " canal(is) novo(s) nas listas");
                }
            });
        }).start();
    }


    // ---------- v3.20 provedor GitHub genérico ----------
    // Só repositório/pasta/arquivo que o usuário cola. API pública do
    // GitHub lista .m3u/.m3u8; sha de cada arquivo decide o que baixar
    // de novo. Nenhum repositório embutido ou indicado.
    void connectGithub(String raw) {
        if (raw == null || raw.isEmpty()) { toast("Cola o link do GitHub primeiro"); return; }
        String url = raw;
        if (!url.toLowerCase().startsWith("http")) url = "https://" + url;
        try { parseGithubUrl(url); }
        catch (Exception e) { toast("Link do GitHub não reconhecido"); log("GitHub: link inválido: " + e.getMessage()); return; }
        java.util.List<Provider> all = loadProviders();
        Provider found = null;
        for (Provider pr : all) if (pr.url.equals(url)) found = pr;
        if (found == null) {
            found = new Provider();
            found.url = url; found.kind = "github";
            try { String[] g = parseGithubUrl(url); found.name = g[0] + "/" + g[1]; }
            catch (Exception e) { found.name = "GitHub"; }
            all.add(found); saveProviders(all);
            log("GitHub: provedor '" + found.name + "' conectado: " + maskUrl(url));
        }
        updateSavedListsUi();
        refreshSavedLists(true, url);
    }
    // devolve {owner, repo, ref(ou ""), path(ou ""), isFile}
    String[] parseGithubUrl(String url) throws Exception {
        URL u = new URL(url);
        String host = u.getHost().toLowerCase();
        String[] seg = u.getPath().split("/");
        java.util.List<String> parts = new ArrayList<>();
        for (String x : seg) if (!x.isEmpty()) parts.add(java.net.URLDecoder.decode(x, "UTF-8"));
        if (host.equals("raw.githubusercontent.com")) {
            if (parts.size() < 4) throw new IOException("link raw incompleto");
            return new String[]{parts.get(0), parts.get(1), parts.get(2),
                    String.join("/", parts.subList(3, parts.size())), "file"};
        }
        if (!host.equals("github.com") && !host.equals("www.github.com"))
            throw new IOException("não é link do GitHub");
        if (parts.size() < 2) throw new IOException("falta dono/repositório");
        String repo = parts.get(1).replaceAll("\\.git$", "");
        if (parts.size() == 2) return new String[]{parts.get(0), repo, "", "", ""};
        String mode = parts.get(2);
        if ((mode.equals("tree") || mode.equals("blob")) && parts.size() >= 4) {
            String path = parts.size() > 4 ? String.join("/", parts.subList(4, parts.size())) : "";
            return new String[]{parts.get(0), repo, parts.get(3), path,
                    mode.equals("blob") ? "file" : ""};
        }
        throw new IOException("formato de link não suportado");
    }
    String githubApi(String apiUrl) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(apiUrl).openConnection();
        c.setConnectTimeout(20000); c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "LumeTV v" + VERSION);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        int code = c.getResponseCode();
        if (code == 403 || code == 429) { c.disconnect();
            throw new IOException("GitHub limitou as consultas por agora (HTTP " + code + "); tenta mais tarde"); }
        if (code < 200 || code >= 300) { c.disconnect();
            throw new IOException("GitHub respondeu HTTP " + code + " (repositório público?)"); }
        String body = readAll(c.getInputStream(), 8 * 1024 * 1024);
        c.disconnect();
        return body;
    }
    static String encPath(String p) {
        StringBuilder b = new StringBuilder();
        for (String x : p.split("/")) {
            if (b.length() > 0) b.append('/');
            try { b.append(java.net.URLEncoder.encode(x, "UTF-8").replace("+", "%20")); }
            catch (Exception e) { b.append(x); }
        }
        return b.toString();
    }
    // devolve {canaisLidos, novos}
    long[] refreshGithubProvider(Provider pr) throws Exception {
        String[] g = parseGithubUrl(pr.url);
        String owner = g[0], repo = g[1], ref = g[2], path = g[3];
        boolean isFile = "file".equals(g[4]);
        if (ref.isEmpty()) {
            JSONObject info = new JSONObject(githubApi(
                    "https://api.github.com/repos/" + owner + "/" + repo));
            ref = info.optString("default_branch", "main");
        }
        // lista arquivos .m3u/.m3u8 com sha
        java.util.List<String[]> files = new ArrayList<>(); // {path, sha}
        if (isFile) {
            JSONObject j = new JSONObject(githubApi("https://api.github.com/repos/"
                    + owner + "/" + repo + "/contents/" + encPath(path) + "?ref=" + ref));
            files.add(new String[]{path, j.optString("sha", "")});
        } else {
            JSONObject tree = new JSONObject(githubApi("https://api.github.com/repos/"
                    + owner + "/" + repo + "/git/trees/" + ref + "?recursive=1"));
            JSONArray arr = tree.optJSONArray("tree");
            if (arr != null) for (int i = 0; i < arr.length() && files.size() < 50; i++) {
                JSONObject e = arr.optJSONObject(i);
                if (e == null || !"blob".equals(e.optString("type"))) continue;
                String fp = e.optString("path", "");
                String low = fp.toLowerCase();
                if (!low.endsWith(".m3u") && !low.endsWith(".m3u8")) continue;
                if (!path.isEmpty() && !fp.startsWith(path + "/") && !fp.equals(path)) continue;
                files.add(new String[]{fp, e.optString("sha", "")});
            }
            if (tree.optBoolean("truncated", false))
                log("GitHub: árvore do repositório truncada pela API; peguei os primeiros arquivos");
        }
        if (files.isEmpty()) throw new IOException("nenhum arquivo .m3u/.m3u8 encontrado nesse link");
        log("GitHub: " + owner + "/" + repo + "@" + ref + " — " + files.size() + " arquivo(s) de lista");
        long parsed = 0, novos = 0; int changed = 0, same = 0;
        for (String[] f : files) {
            if (!f[1].isEmpty() && f[1].equals(pr.fileShas.optString(f[0], ""))) {
                same++; log("GitHub: " + f[0] + " sem mudança (sha igual), pulando");
                continue;
            }
            String raw = "https://raw.githubusercontent.com/" + owner + "/" + repo
                    + "/" + ref + "/" + encPath(f[0]);
            ImportSession session = new ImportSession(false, null);
            try {
                ParseResult r = downloadParse(raw, session);
                if (r.hlsStream && r.extinf == 0 && session.parsed == 0)
                    session.onChannel(new Ch(guessName(raw, 1), "Direto", raw));
                session.finish();
                parsed += session.parsed; novos += session.novos; changed++;
                pr.fileShas.put(f[0], f[1]);
                log("GitHub: " + f[0] + " atualizado — " + session.parsed + " canais lidos, "
                        + session.novos + " novos");
            } catch (Exception e) {
                try { session.finish(); } catch (Exception ignored) {}
                log("GitHub: ERRO em " + f[0] + ": " + humanError(e));
            }
        }
        // persiste shas + data no provedor guardado
        java.util.List<Provider> cur = loadProviders();
        for (Provider x : cur) if (x.url.equals(pr.url)) {
            x.fileShas = pr.fileShas; x.updatedAt = System.currentTimeMillis();
        }
        saveProviders(cur);
        log("GitHub: " + changed + " arquivo(s) atualizado(s), " + same + " sem mudança, "
                + novos + " canais novos");
        return new long[]{parsed, novos};
    }

    // ---------- v3.19 backup/sincronização por arquivo ----------
    String buildBackupJson() throws Exception {
        JSONObject root = new JSONObject();
        root.put("app", "LumeTV"); root.put("version", VERSION);
        root.put("exportedAt", System.currentTimeMillis());
        JSONArray provs = new JSONArray();
        for (Provider pr : loadProviders()) {
            JSONObject j = new JSONObject();
            j.put("name", pr.name); j.put("url", pr.url); j.put("enabled", pr.enabled);
            j.put("kind", pr.kind); j.put("fileShas", pr.fileShas);
            provs.put(j);
        }
        root.put("providers", provs);
        JSONArray favs = new JSONArray();
        try (Cursor c = db.rawQuery("SELECT url FROM favorites", null)) {
            while (c.moveToNext()) favs.put(c.getString(0));
        }
        root.put("favorites", favs);
        JSONArray prog = new JSONArray();
        try (Cursor c = db.rawQuery("SELECT url,pos,dur,ts FROM progress", null)) {
            while (c.moveToNext()) {
                JSONObject j = new JSONObject();
                j.put("url", c.getString(0)); j.put("pos", c.getLong(1));
                j.put("dur", c.getLong(2)); j.put("ts", c.getLong(3));
                prog.put(j);
            }
        }
        root.put("progress", prog);
        JSONObject st = new JSONObject();
        st.put("epgUrl", prefs.getString("epgUrl", ""));
        st.put("nameFilterOn", prefs.getBoolean("nameFilterOn", false));
        st.put("useCustomNames", prefs.getBoolean("useCustomNames", false));
        st.put("customNames", prefs.getString("customNames", ""));
        st.put("capSize", prefs.getFloat("capSize", 22f));
        st.put("subOffsetMs", prefs.getLong("subOffsetMs", 0));
        root.put("settings", st);
        return root.toString(2);
    }
    void applyBackupJson(String text) throws Exception {
        JSONObject root = new JSONObject(text);
        if (!"LumeTV".equals(root.optString("app", "")))
            throw new IOException("arquivo não é backup do LumeTV");
        java.util.List<Provider> all = loadProviders();
        int newProv = 0;
        JSONArray provs = root.optJSONArray("providers");
        if (provs != null) for (int i = 0; i < provs.length(); i++) {
            JSONObject j = provs.optJSONObject(i);
            if (j == null) continue;
            String url = j.optString("url", "");
            if (url.isEmpty()) continue;
            boolean dup = false;
            for (Provider x : all) if (x.url.equals(url)) dup = true;
            if (dup) continue;
            Provider pr = new Provider();
            pr.url = url;
            pr.name = j.optString("name", providerName(url, all.size() + 1));
            pr.enabled = j.optBoolean("enabled", true);
            pr.kind = j.optString("kind", "url");
            JSONObject fs = j.optJSONObject("fileShas");
            if (fs != null) pr.fileShas = fs;
            all.add(pr); newProv++;
        }
        saveProviders(all);
        int favs = 0;
        JSONArray fa = root.optJSONArray("favorites");
        if (fa != null) for (int i = 0; i < fa.length(); i++) {
            String u = fa.optString(i, "");
            if (!u.isEmpty()) {
                db.execSQL("INSERT OR IGNORE INTO favorites(url) VALUES(?)", new Object[]{u});
                favs++;
            }
        }
        int prog = 0;
        JSONArray pa = root.optJSONArray("progress");
        if (pa != null) for (int i = 0; i < pa.length(); i++) {
            JSONObject j = pa.optJSONObject(i);
            if (j == null || j.optString("url", "").isEmpty()) continue;
            ContentValues v = new ContentValues();
            v.put("url", j.optString("url")); v.put("pos", j.optLong("pos"));
            v.put("dur", j.optLong("dur")); v.put("ts", j.optLong("ts"));
            db.insertWithOnConflict("progress", null, v, SQLiteDatabase.CONFLICT_REPLACE);
            prog++;
        }
        JSONObject st = root.optJSONObject("settings");
        if (st != null) {
            SharedPreferences.Editor e = prefs.edit();
            if (!st.optString("epgUrl", "").isEmpty()) e.putString("epgUrl", st.optString("epgUrl"));
            e.putBoolean("nameFilterOn", st.optBoolean("nameFilterOn", false));
            e.putBoolean("useCustomNames", st.optBoolean("useCustomNames", false));
            e.putString("customNames", st.optString("customNames", ""));
            e.putFloat("capSize", (float) st.optDouble("capSize", 22));
            e.putLong("subOffsetMs", st.optLong("subOffsetMs", 0));
            e.apply();
            capSize = prefs.getFloat("capSize", 22f);
            subOffsetMs = prefs.getLong("subOffsetMs", 0);
        }
        log("Backup: importado — " + newProv + " provedor(es) novo(s), "
                + favs + " favorito(s), " + prog + " progresso(s) (soma, nada apagado)");
        final int np = newProv, fv = favs;
        runOnUiThread(() -> {
            updateSavedListsUi(); updateEpgUi();
            if (epgUrlIn != null) epgUrlIn.setText(prefs.getString("epgUrl", ""));
            invalidateCounts(); refresh(); refreshHomeRows(true);
            setInsertStatus("✅ Backup importado: " + np + " provedor(es) novo(s), "
                    + fv + " favorito(s). Atualiza as listas salvas pra trazer os canais.",
                    OK);
            toast("Backup importado");
        });
    }

    void importFromUrl(String u) {
        if (u.isEmpty()) { setInsertStatus("Cola um link primeiro ", WARN); return; }
        if (!ensureNameFilterReady()) return;
        if (u.contains("#EXTINF") || u.startsWith("#EXTM3U")) {
            log("Importar: conteúdo colado no campo de link, tratando como texto");
            importTextAsync(u, "texto colado no campo de link");
            return;
        }
        if (!u.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) {
            u = "https://" + u;
            log("Importar: link sem esquema, assumindo https://");
        }
        String path = u.split("\\?")[0].toLowerCase();
        if ((path.endsWith(".ts") || path.endsWith(".mp4"))
                && !u.toLowerCase().contains("get.php")) {
            String name = "Canal direto";
            try {
                String host = new URL(u).getHost();
                if (host != null) name = host;
            } catch (Exception e) {}
            log("Importar: link de canal único detectado: " + maskUrl(u));
            ImportSession session = newImportSession();
            ParseResult r = new ParseResult(); r.urls = 1; r.parsed = 1;
            try { session.onChannel(new Ch(name, "Direto", u)); } catch (IOException e) {}
            session.finish();
            finishImport(r, session, "", "canal direto", false);
            return;
        }
        if (u.toLowerCase().contains("get.php") && !u.toLowerCase().contains("type=")) {
            u += (u.contains("?") ? "&" : "?") + "type=m3u_plus";
            log("Importar: link Xtream sem type, acrescentei type=m3u_plus");
        }
        final String url = u;
        startListSync("Importando lista por link");
        setBusy(true, "Baixando a lista… isso pode demorar numa internet lenta. Pode sair do app, continua em segundo plano.");
        log("Importar: baixando " + maskUrl(url));
        final ImportSession session = newImportSession();
        new Thread(() -> {
            try {
                ParseResult r = downloadParse(url, session);
                logParse("download", r, r.firstContent);
                if (r.hlsStream && r.extinf == 0 && session.parsed == 0) {
                    log("Importar: .m3u8 é stream HLS único (variantes=" + r.hlsVariants
                            + ", segmentos=" + r.hlsSegments + "), não lista — vira 1 canal");
                    session.onChannel(new Ch(guessName(url, 1), "Direto", url));
                    r.parsed = 1;
                } else if (url.toLowerCase().split("\\?")[0].endsWith(".m3u8")) {
                    log("Importar: .m3u8 é lista de canais (" + session.parsed + " canais)");
                }
                session.finish();
                final ParseResult fr = r;
                if (session.parsed > 0) rememberSavedList(url);
                stopListSync();
                runOnUiThread(() -> { setBusy(false, null); finishImport(fr, session, fr.firstContent, "link", false); });
            } catch (ImportCancelled e) {
                session.finish();
                log("Importar: cancelado pelo usuário; parcial mantido (" + session.parsed + " canais lidos)");
                stopListSync();
                runOnUiThread(() -> { setBusy(false, null); finishImport(new ParseResult(), session, "", "link", true); });
            } catch (Exception e) {
                session.finish();
                session.logFilterSummary("link (erro)");
                stopListSync();
                log("Importar: ERRO no download: " + e.getClass().getSimpleName() + ": " + e.getMessage()
                        + (session.parsed > 0 ? " (parcial de " + session.parsed + " canais mantido)" : ""));
                runOnUiThread(() -> {
                    setBusy(false, null);
                    refresh();
                    setInsertStatus("Não consegui baixar a lista inteira \nMotivo: " + humanError(e)
                            + (session.parsed > 0 ? "\n✅ " + session.novos + " canais novos já ficaram salvos." : "")
                            + "\n\nConfere se o link está completo e se a internet tá de pé. "
                            + "Detalhes na aba Logs.", ERR);
                });
            }
        }).start();
    }

    void importFromPaste(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) { setInsertStatus("Cola o conteúdo da lista primeiro ", WARN); return; }
        if (!ensureNameFilterReady()) return;
        if (t.matches("(?is)^https?://\\S+$")) {
            log("Importar: link colado no campo de conteúdo, tratando como link");
            importFromUrl(t);
            return;
        }
        importTextAsync(t, "conteúdo colado");
    }

    void importTextAsync(String text, String source) {
        setBusy(true, "Lendo a lista…");
        log("Importar: lendo " + source + " (" + text.length() + " caracteres)");
        final ImportSession session = newImportSession();
        new Thread(() -> {
            try {
                ParseResult r = parseReader(new BufferedReader(new StringReader(text)), null, session);
                logParse(source, r, text);
                session.finish();
                runOnUiThread(() -> { setBusy(false, null); finishImport(r, session, text, source, false); });
            } catch (ImportCancelled e) {
                session.finish();
                runOnUiThread(() -> { setBusy(false, null); finishImport(new ParseResult(), session, "", source, true); });
            } catch (Exception e) {
                session.finish();
                session.logFilterSummary(source + " (erro)");
                log("Importar: ERRO " + e);
                runOnUiThread(() -> { setBusy(false, null); refresh();
                    setInsertStatus("Não consegui ler o conteúdo Motivo: " + e.getMessage(), ERR); });
            }
        }).start();
    }

    ParseResult parseZip(InputStream rawIn, String label, ImportSession session) throws IOException {
        ParseResult total = new ParseResult();
        ZipInputStream zin = new ZipInputStream(new BufferedInputStream(rawIn, 65536));
        ZipEntry e; int files = 0, ignored = 0;
        while ((e = zin.getNextEntry()) != null) {
            if (importCancelled) throw new ImportCancelled();
            String en = e.getName();
            String low = en.toLowerCase();
            if (e.isDirectory()) continue;
            if (!(low.endsWith(".m3u") || low.endsWith(".m3u8"))) {
                ignored++;
                log("ZIP: ignorado (não é lista): " + en);
                continue;
            }
            files++;
            runOnUiThread(() -> setInsertStatus(label + "… lendo " + en + " ", MUTED));
            CountingInputStream cin = new CountingInputStream(zin);
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(cin, Charset.forName("UTF-8")), 65536);
            long beforeParsed = session.parsed, beforeNovos = session.novos;
            ParseResult r = parseReader(br, (bytes, lines, chs) -> {
                long mb = cin.count / (1024 * 1024);
                runOnUiThread(() -> setInsertStatus(label + "… " + en + "\n"
                        + mb + " MB lidos, " + session.read + " canais lidos, " + session.parsed + " importados ", MUTED));
            }, session);
            r.bytes = cin.count;
            if (r.hlsStream && r.extinf == 0) {
                log("ZIP: " + en + " é stream HLS único (sem endereço tocável no arquivo), pulado");
                continue;
            }
            log("ZIP: " + en + " — " + r.parsed + " canais (" + (session.novos - beforeNovos)
                    + " novos), " + r.bytes + " bytes, duplicados=" + r.duplicates);
            total.lines += r.lines; total.extinf += r.extinf; total.urls += r.urls;
            total.skipped += r.skipped; total.duplicates += r.duplicates;
            total.bytes += r.bytes; total.parsed += r.parsed;
            if (total.firstContent.isEmpty()) total.firstContent = r.firstContent;
            if (total.bytes > MAX_LIST_BYTES)
                throw new IOException("ZIP grande demais descompactado (mais de 512 MB) — divide em partes menores.");
        }
        log("ZIP: " + files + " listas lidas, " + ignored + " arquivos ignorados, total "
                + total.parsed + " canais");
        if (files == 0) total.firstContent = "ZIP sem nenhuma .m3u/.m3u8 dentro";
        return total;
    }

    static boolean isZipMagic(byte[] b) {
        return b.length >= 4 && b[0] == 'P' && b[1] == 'K' && b[2] == 3 && b[3] == 4;
    }

    void logParse(String source, ParseResult r, String text) {
        log("Parse (" + source + "): linhas=" + r.lines + " EXTINF=" + r.extinf
                + " urls=" + r.urls + " canais=" + r.parsed
                + " grupos=" + r.groups + " ignoradas=" + r.skipped + " duplicados=" + r.duplicates);
        if (r.parsed == 0) {
            log("Parse: NENHUM canal. Conteúdo parece: " + sniffKind(text)
                    + " | começo: " + r.firstContent);
        }
    }

    static String sniffKind(String text) {
        String t = text == null ? "" : text.trim().toLowerCase();
        if (t.startsWith("<!doctype") || t.startsWith("<html") || t.contains("<head"))
            return "página HTML (provavelmente login/erro do servidor, não é lista)";
        if (t.startsWith("{") || t.startsWith("["))
            return "JSON (resposta de API, não é lista M3U)";
        if (t.contains("#extm3u") || t.contains("#extinf"))
            return "M3U, mas sem URL de canal válida depois dos #EXTINF";
        return "texto desconhecido";
    }

    String humanError(Exception e) {
        String m = String.valueOf(e.getMessage());
        if (e instanceof UnknownHostException) return "não achei o servidor (endereço errado ou sem internet).";
        if (e instanceof SocketTimeoutException) return "o servidor demorou demais pra responder.";
        if (e instanceof javax.net.ssl.SSLException) return "problema de certificado HTTPS do servidor.";
        if (m.contains("HTTP 401") || m.contains("HTTP 403"))
            return "o servidor recusou o acesso (" + m + "). Usuário/senha do link podem estar errados ou vencidos.";
        if (m.contains("HTTP 404")) return "link não encontrado no servidor (HTTP 404).";
        if (m.startsWith("HTTP")) return "o servidor respondeu " + m + ".";
        return m;
    }

    ParseResult downloadParse(String urlStr, ImportSession session) throws Exception {
        String current = urlStr;
        for (int hop = 0; hop <= 8; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(current).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000);
            c.setReadTimeout(45000);
            c.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; SM-A155M) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36");
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Encoding", "gzip");
            int code = c.getResponseCode();
            String type = c.getContentType();
            log("HTTP " + code + " " + maskUrl(current) + (type == null ? "" : " [" + type + "]"));
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("HTTP " + code + " sem destino de redirect");
                current = new URL(new URL(current), loc).toString();
                log("Redirect → " + maskUrl(current));
                continue;
            }
            if (code < 200 || code >= 300) {
                String body = "";
                try { body = readAll(c.getErrorStream(), 2000); } catch (Exception e) {}
                c.disconnect();
                throw new IOException("HTTP " + code + (body.trim().isEmpty() ? "" : " — " + snippet(body)));
            }
            InputStream in = c.getInputStream();
            if ("gzip".equalsIgnoreCase(c.getContentEncoding())) in = new GZIPInputStream(in);
            String charset = "UTF-8";
            if (type != null) {
                Matcher m = Pattern.compile("charset=([\\w-]+)").matcher(type);
                if (m.find()) charset = m.group(1);
            }
            Charset cs;
            try { cs = Charset.forName(charset); } catch (Exception e) { cs = Charset.forName("UTF-8"); }
            PushbackInputStream pb = new PushbackInputStream(new BufferedInputStream(in, 65536), 4);
            byte[] magic = new byte[4]; int mn = pb.read(magic);
            if (mn > 0) pb.unread(magic, 0, mn);
            ParseResult r;
            if (isZipMagic(magic)) {
                log("Download: conteúdo é ZIP, lendo listas de dentro");
                r = parseZip(pb, "Baixando ZIP", session);
            } else {
                r = parseStream(pb, cs, "Baixando e lendo a lista", session);
            }
            c.disconnect();
            log("Download+parse em fluxo: " + r.bytes + " bytes, " + r.parsed + " canais");
            return r;
        }
        throw new IOException("redirects demais (loop?)");
    }

    static String snippet(String s) {
        String t = s.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        return t.length() > 140 ? t.substring(0, 140) + "…" : t;
    }

    static byte[] readBytes(InputStream in, int cap) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > cap) throw new IOException("conteúdo grande demais (>" + (cap/1024/1024) + " MB)");
        }
        in.close();
        return out.toByteArray();
    }

    static String readAll(InputStream in, int cap) throws IOException {
        if (in == null) return "";
        return new String(readBytes(in, cap), "UTF-8");
    }

    static final long MAX_LIST_BYTES = 512L * 1024 * 1024;

    static class CountingInputStream extends FilterInputStream {
        long count = 0;
        CountingInputStream(InputStream in) { super(in); }
        public int read() throws IOException { int b = super.read(); if (b >= 0) count++; return b; }
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                count += n;
                if (count > MAX_LIST_BYTES)
                    throw new IOException("lista grande demais (mais de 512 MB) — divide em partes menores.");
            }
            return n;
        }
    }

    interface ProgressCb { void onProgress(long bytes, int lines, int channels); }

    ParseResult parseStream(InputStream rawIn, Charset cs, String label,
                            ImportSession session) throws IOException {
        CountingInputStream cin = new CountingInputStream(new BufferedInputStream(rawIn, 65536));
        BufferedReader br = new BufferedReader(new InputStreamReader(cin, cs), 65536);
        ParseResult r = parseReader(br, (bytes, lines, chs) -> {
            long mb = cin.count / (1024 * 1024);
            ListSyncService.progress(mb + " MB lidos, " + session.parsed
                    + " canais importados (" + session.novos + " novos)");
            runOnUiThread(() -> setInsertStatus(label + "… " + mb + " MB lidos, "
                    + session.read + " canais lidos, " + session.parsed + " importados ", MUTED));
        }, session);
        r.bytes = cin.count;
        br.close();
        return r;
    }

    static ParseResult parseReader(BufferedReader br, ProgressCb cb,
                                   ChannelSink sink) throws IOException {
        ParseResult r = new ParseResult();
        String name = null, grp = "Sem grupo", extGrp = null, lang = "", country = "", logo = "", tvgId = "";
        boolean pendingVariant = false, sawTargetDuration = false;
        Set<String> groups = new HashSet<>();
        String raw;
        long lastProgress = 0;
        while ((raw = br.readLine()) != null) {
            String l = raw.replace("\uFEFF", "").trim();
            r.lines++;
            if (cb != null && r.lines - lastProgress >= 20000) {
                lastProgress = r.lines;
                cb.onProgress(0, r.lines, r.parsed);
            }
            if (l.isEmpty()) continue;
            if (r.firstContent.isEmpty())
                r.firstContent = l.length() > 90 ? l.substring(0, 90) + "…" : l;
            String low = l.toLowerCase();
            if (low.startsWith("#extm3u")) {
                String eu = attr(l, "url-tvg");
                if (eu == null || eu.isEmpty()) eu = attr(l, "x-tvg-url");
                if (eu == null || eu.isEmpty()) eu = attr(l, "tvg-url");
                if (eu != null && !eu.isEmpty()) r.epgUrl = eu.trim();
            } else if (low.startsWith("#extinf")) {
                r.extinf++;
                grp = attr(l, "group-title");
                if (grp == null || grp.isEmpty()) grp = extGrp != null ? extGrp : "Sem grupo";
                String lg = attr(l, "tvg-language");
                lang = lg == null ? "" : lg;
                String ct = attr(l, "tvg-country");
                country = ct == null ? "" : ct;
                String lg2 = attr(l, "tvg-logo");
                logo = lg2 == null ? "" : lg2;
                String ti = attr(l, "tvg-id");
                tvgId = ti == null ? "" : ti;
                name = extinfName(l);
                if (name == null || name.isEmpty()) name = attr(l, "tvg-name");
                if (name == null || name.isEmpty()) name = "Canal " + (r.parsed + 1);
            } else if (low.startsWith("#extgrp:")) {
                extGrp = l.substring(8).trim();
                if (extGrp.isEmpty()) extGrp = null;
            } else if (low.startsWith("#ext-x-stream-inf")) {
                r.hlsVariants++; pendingVariant = true; continue;
            } else if (low.startsWith("#ext-x-targetduration") || low.startsWith("#ext-x-media-sequence")) {
                sawTargetDuration = true; continue;
            } else if (l.startsWith("#")) {
                continue;
            } else if (isUrl(l)) {
                String pathOnly = l.split("\\?")[0].toLowerCase();
                boolean segmentLike = pathOnly.endsWith(".ts") || pathOnly.endsWith(".m4s")
                        || pathOnly.endsWith(".aac") || pathOnly.endsWith(".mp4");
                if (pendingVariant || (name == null && segmentLike && sawTargetDuration)) {
                    if (segmentLike) r.hlsSegments++;
                    pendingVariant = false;
                    continue;
                }
                pendingVariant = false;
                r.urls++;
                String url = l.replace(" ", "%20");
                String n = name;
                if (n == null) n = guessName(l, r.parsed + 1);
                Ch ch = new Ch(n, grp, url);
                ch.lang = lang; ch.country = country; ch.logo = logo; ch.tvgId = tvgId;
                int sinkResult = sink.onChannel(ch);
                if (sinkResult == 0) r.duplicates++;
                r.parsed++;
                groups.add(grp);
                lang = ""; country = ""; logo = ""; tvgId = "";
                name = null;
                grp = extGrp != null ? extGrp : "Sem grupo";
            } else {
                r.skipped++;
            }
        }
        r.groups = groups.size();
        r.hlsStream = r.extinf == 0 && (r.hlsVariants > 0 || r.hlsSegments > 0 || sawTargetDuration);
        return r;
    }

    static final Pattern URL_PAT = Pattern.compile(
            "(?i)^(https?|rtmps?|rtsp|udp|mms)://\\S+$|^\\S+\\.(m3u8|ts|mp4|mkv)(\\?\\S*)?$");
    static boolean isUrl(String l) { return URL_PAT.matcher(l).matches(); }

    // v3.21: padrões de atributo compilados uma vez só (antes eram
    // 3 compilações por atributo, 5 atributos por canal)
    static final Map<String, Pattern[]> ATTR_PATS = new java.util.concurrent.ConcurrentHashMap<>();
    static String attr(String line, String key) {
        Pattern[] pats = ATTR_PATS.computeIfAbsent(key, k -> new Pattern[]{
                Pattern.compile("(?i)" + Pattern.quote(k) + "\\s*=\\s*\"([^\"]*)\""),
                Pattern.compile("(?i)" + Pattern.quote(k) + "\\s*=\\s*'([^']*)'"),
                Pattern.compile("(?i)" + Pattern.quote(k) + "\\s*=\\s*([^\\s,]+)")});
        for (Pattern pat : pats) {
            Matcher m = pat.matcher(line);
            if (m.find()) return m.group(1).trim();
        }
        return null;
    }

    static String extinfName(String line) {
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') inQuotes = !inQuotes;
            else if (ch == ',' && !inQuotes) return line.substring(i + 1).trim();
        }
        return null;
    }

    static String guessName(String url, int n) {
        try {
            String path = new URL(url).getPath();
            String last = path.substring(path.lastIndexOf('/') + 1);
            last = last.replaceAll("(?i)\\.(m3u8|ts|mp4|mkv)$", "");
            if (!last.isEmpty() && !last.matches("\\d+")) return URLDecoder.decode(last, "UTF-8");
        } catch (Exception e) {}
        return "Canal " + n;
    }

    void finishImport(ParseResult r, ImportSession session, String rawText,
                      String source, boolean cancelled) {
        totalChannels = dbCount("SELECT COUNT(*) FROM channels", null);
        session.logFilterSummary(source);
        if (session.parsed == 0 && session.nameFilter != null && session.read > 0) {
            setInsertStatus("Nenhum dos " + session.read + " canais lidos casou com "
                    + session.nameFilter.label + " \n"
                    + session.nameFilter.notFoundCount() + " nomes sem match."
                    + (totalChannels == 0 ? "" : "\nTua biblioteca (" + totalChannels + " canais) foi mantida.")
                    + "\nDetalhes na aba Logs.", ERR);
            log("Importar: filtro de nomes barrou tudo via " + source + " (" + session.read
                    + " lidos, 0 importados); biblioteca mantida (" + totalChannels + ")");
            refresh();
            return;
        }
        if (session.parsed == 0) {
            String kind = sniffKind(rawText);
            setInsertStatus("Nenhum canal encontrado \nO conteúdo parece: " + kind + "."
                    + (totalChannels == 0 ? "" : "\nTua lista anterior (" + totalChannels + " canais) foi mantida.")
                    + "\nDetalhes na aba Logs — copia e manda pra Summy se travar.", ERR);
            log("Importar: falhou, 0 canais via " + source + "; lista anterior mantida (" + totalChannels + ")");
            refresh();
            return;
        }
        if (r != null && r.epgUrl != null && !r.epgUrl.isEmpty()
                && !r.epgUrl.equals(prefs.getString("epgUrl", ""))) {
            prefs.edit().putString("epgUrl", r.epgUrl).apply();
            if (epgUrlIn != null) epgUrlIn.setText(r.epgUrl);
            log("EPG: guia indicado no cabeçalho da lista guardado: " + maskUrl(r.epgUrl));
            updateEpgUi();
            refreshEpg(false);
        }
        group = "Todos"; favOnly = false; brOnly = false; signalOnly = false;
        groupBarSignature = ""; invalidateCounts();
        syncChips();
        refresh();
        setInsertStatus((cancelled ? "⏹ Importação cancelada, parcial mantido. " : "✅ ")
                + (session.nameFilter != null
                    ? session.parsed + " importados de " + session.read + " lidos ("
                      + session.novos + " novos, " + session.existentes + " já existiam) • "
                      + session.nameFilter.notFoundCount() + " nomes sem match. "
                    : session.novos + " canais novos, " + session.existentes + " já existiam. ")
                + "Total agora: " + totalChannels + " canais ", cancelled ? WARN : OK);
        log("Importar: " + (cancelled ? "CANCELADO (parcial mantido)" : "SUCESSO")
                + " via " + source + ": " + session.novos + " novos, " + session.existentes
                + " já existiam, total=" + totalChannels);
        logFilterCounts("importação");
        toast(session.novos + " novos • total " + totalChannels + " canais ");
        goNav(1);
    }

    /** Migração única: playlist.m3u/prefs + favoritos + health.tsv -> SQLite. */
    void migrateLegacyAsync() {
        boolean needPlaylist = !prefs.getBoolean("dbPlaylistMigrated", false);
        boolean needMeta = !prefs.getBoolean("dbMetaMigrated", false);
        if (needMeta) {
            try {
                db.beginTransaction();
                SQLiteStatement st = db.compileStatement(
                        "INSERT OR IGNORE INTO favorites(url) VALUES(?)");
                for (String u : prefs.getStringSet("favs", new HashSet<>())) {
                    st.clearBindings(); st.bindString(1, u); st.executeInsert();
                }
                st.close();
                File hf = new File(getFilesDir(), "health.tsv");
                if (hf.exists()) {
                    SQLiteStatement hs = db.compileStatement(
                            "INSERT OR REPLACE INTO health(url,health,ts) VALUES(?,?,?)");
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(
                            new FileInputStream(hf), "UTF-8"), 65536)) {
                        String line;
                        while ((line = br.readLine()) != null) {
                            String[] parts = line.split("\t", 3);
                            if (parts.length == 3) {
                                try {
                                    hs.clearBindings();
                                    hs.bindString(1, parts[2].trim());
                                    hs.bindLong(2, Long.parseLong(parts[0]));
                                    hs.bindLong(3, Long.parseLong(parts[1]));
                                    hs.executeInsert();
                                } catch (Exception ignored) {}
                            }
                        }
                    }
                    hs.close();
                }
                db.setTransactionSuccessful();
            } catch (Exception e) {
                log("Migração favoritos/saúde: ERRO " + e);
            } finally {
                try { db.endTransaction(); } catch (Exception ignored) {}
            }
            prefs.edit().putBoolean("dbMetaMigrated", true).apply();
        }
        if (!needPlaylist) return;
        if (totalChannels > 0) {
            prefs.edit().putBoolean("dbPlaylistMigrated", true).apply();
            return;
        }
        File f = new File(getFilesDir(), "playlist.m3u");
        String old = prefs.getString("playlist", "");
        if ((!f.exists() || f.length() == 0) && old.isEmpty()) {
            prefs.edit().putBoolean("dbPlaylistMigrated", true).apply();
            return;
        }
        setBusy(true, "Migrando tua lista salva pro banco novo…");
        log("Migração: lista antiga encontrada, importando pro SQLite");
        new Thread(() -> {
            ImportSession session = new ImportSession(false);
            try {
                ParseResult r;
                if (f.exists() && f.length() > 0) {
                    r = parseStream(new FileInputStream(f), Charset.forName("UTF-8"),
                            "Migrando lista salva", session);
                } else {
                    r = parseReader(new BufferedReader(new StringReader(old)), null, session);
                }
                session.finish();
                prefs.edit().putBoolean("dbPlaylistMigrated", true)
                        .remove("playlist").apply();
                try {
                    File bak = new File(getFilesDir(), "playlist.m3u.migrado");
                    if (f.exists()) f.renameTo(bak);
                } catch (Exception ignored) {}
                log("Migração: " + session.parsed + " canais da lista antiga no SQLite ("
                        + session.novos + " novos); total=" + totalChannels);
                runOnUiThread(() -> {
                    setBusy(false, null);
                    groupBarSignature = ""; invalidateCounts();
                    refresh();
                    if (totalChannels > 0) goNav(0);
                });
            } catch (Exception e) {
                session.finish();
                log("Migração da lista antiga: ERRO " + e
                        + " (parcial de " + session.parsed + " canais mantido)");
                runOnUiThread(() -> { setBusy(false, null); refresh(); });
            }
        }).start();
    }

    static String fmtCount(long n) {
        return String.format(Locale.ROOT, "%,d", n).replace(',', '.');
    }
    long typeGroupedCount(int type) {
        String key = "typeCount|" + type;
        Long cached = countCache.get(key);
        if (cached != null) return cached;
        long n = dbCount("SELECT COUNT(*) FROM (SELECT 1 FROM channels c "
                + "WHERE c.type=" + type + " GROUP BY c.type, c.base_key)", null);
        countCache.put(key, n);
        return n;
    }

    // ---------- Lista de canais ----------
    void refresh() {
        if (list == null || db == null) return;
        if (totalDirty) {
            totalChannels = dbCount("SELECT COUNT(*) FROM channels", null);
            totalDirty = false;
        }
        Where w = currentWhere();
        shownTotal = shownCount(w);
        pageCache.clear();
        // v3.2: rótulo = filtro atual; contagem = itens agrupados do filtro
        // (variantes/episódios contam 1), nunca o total bruto da lista
        // grade de pôsteres só no on demand; episódios ficam em lista
        boolean posterGrid = seriesKey == null && (selType == 1 || selType == 2 || selType == 3);
        int widthDp = (int) (getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        int cols = posterGrid ? Math.max(3, Math.min(6, widthDp / (POSTER_W_DP + SPACE_DP))) : 1;
        if (list.getNumColumns() != cols) list.setNumColumns(cols);
        String headLabel = seriesKey != null ? seriesName
                : favOnly && navDest == 3 ? "Minha Lista"
                : selType == 0 ? "Ao vivo" : selType == 3 ? "On Demand"
                : selType == 1 ? "Filmes" : selType == 2 ? "Séries" : "Biblioteca";
        channelsHeader.setText(headLabel);
        String unit = seriesKey != null ? "episódios"
                : selType == 0 ? "canais" : selType == 1 ? "filmes"
                : selType == 2 ? "séries" : "itens";
        String sub = fmtCount(shownTotal) + " " + unit;
        if (selType == -1 && seriesKey == null && totalChannels > 0) {
            sub += "  •  " + fmtCount(typeGroupedCount(0)) + " ao vivo"
                 + "  •  " + fmtCount(typeGroupedCount(1)) + " filmes"
                 + "  •  " + fmtCount(typeGroupedCount(2)) + " séries";
        }
        if (channelsSub != null) channelsSub.setText(totalChannels == 0 ? "" : sub);
        boolean empty = shownTotal == 0;
        syncGuideToggle();
        boolean grid = guideGridMode && selType == 0 && seriesKey == null && !empty;
        if (guideBox != null) guideBox.setVisibility(grid ? View.VISIBLE : View.GONE);
        emptyBox.setVisibility(empty ? View.VISIBLE : View.GONE);
        list.setVisibility(empty || grid ? View.GONE : View.VISIBLE);
        if (grid) {
            String sig = group + "|" + brOnly + "|" + favOnly + "|" + signalOnly
                    + "|" + (search == null ? "" : search.getText().toString())
                    + "|" + shownTotal;
            long nowMs = System.currentTimeMillis();
            if (!sig.equals(guideSig) || nowMs - guideBuiltAt > 5 * 60 * 1000) {
                guideSig = sig; guideBuiltAt = nowMs;
                buildGuideGrid();
            }
        }
        if (empty) {
            if (totalChannels == 0) {
                emptyText.setText("Nenhum canal por aqui ainda.\nAdiciona tua lista M3U pra começar a assistir.");
                emptyBtn.setVisibility(View.VISIBLE);
            } else if (selType == 0) {
                emptyText.setText("Nenhum canal ao vivo nesta lista/filtro.\n"
                        + "Filmes e séries ficam em On Demand.");
                emptyBtn.setVisibility(View.GONE);
            } else if (selType == 3 || selType == 1 || selType == 2) {
                emptyText.setText("Nada on demand aqui ainda \n"
                        + "Filmes e séries são detectados pelo link/grupo/nome (S01E01). "
                        + "Se tua lista só tem canal ao vivo, é isso mesmo.");
                emptyBtn.setVisibility(View.GONE);
            } else if (favOnly) {
                emptyText.setText("Nenhum favorito ainda ⭐\nToque na estrela de um canal pra favoritar.");
                emptyBtn.setVisibility(View.GONE);
            } else if (signalOnly) {
                emptyText.setText("Nenhum canal confirmado com sinal ainda \n"
                        + "Usa “Testar sinal” ou toca num canal — quem responder ganha o ● verde.");
                emptyBtn.setVisibility(View.GONE);
            } else if (brOnly) {
                emptyText.setText("Nenhum canal Brasil/Português nesta lista.\n"
                        + "O filtro olha idioma, país, grupo e nome do canal; "
                        + "se a lista não traz nada disso, volta pra “Todos” e usa a busca.");
                emptyBtn.setVisibility(View.GONE);
            } else {
                emptyText.setText("Nada encontrado pra essa busca/filtro.\nTenta outro nome ou volta pra “Todos”.");
                emptyBtn.setVisibility(View.GONE);
            }
        }
        if (channelAdapter == null) {
            channelAdapter = new BaseAdapter() {
                public int getCount() { return (int) Math.min(shownTotal, Integer.MAX_VALUE); }
                public Object getItem(int p) { return pageItem(p); }
                public long getItemId(int p) { return p; }
                public View getView(int p, View v, ViewGroup parent) {
                    Ch c = pageItem(p);
                    if (c == null) c = new Ch("…", "", "");
                    LinearLayout row;
                    Object[] h;
                    boolean poster = seriesKey == null
                            && (selType == 1 || selType == 2 || selType == 3);
                    if (v instanceof LinearLayout && v.getTag() instanceof Object[]
                            && ((Object[]) v.getTag()).length > 9
                            && ((Boolean) ((Object[]) v.getTag())[7]) == poster) {
                        row = (LinearLayout) v;
                        h = (Object[]) v.getTag();
                    } else if (poster) {
                        // pôster 2:3-ish: arte (tvg-logo) ou letra, título, meta
                        row = new LinearLayout(MainActivity.this);
                        row.setOrientation(LinearLayout.VERTICAL);
                        row.setBackgroundColor(Color.TRANSPARENT);
                        row.setPadding(dp(6), dp(6), dp(6), dp(SPACE_DP));
                        FrameLayout logoBox = new FrameLayout(MainActivity.this);
                        logoBox.setBackground(rounded(SURFACE2, CORNER_DP));
                        logoBox.setClipToOutline(true);
                        TextView letter = tv("?", 40, ACCENT);
                        letter.setTypeface(null, Typeface.BOLD);
                        letter.setGravity(Gravity.CENTER);
                        logoBox.addView(letter, new FrameLayout.LayoutParams(-1, -1));
                        ImageView img = new ImageView(MainActivity.this);
                        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        logoBox.addView(img, new FrameLayout.LayoutParams(-1, -1));
                        TextView star = tv("", 24, MUTED);
                        star.setGravity(Gravity.CENTER);
                        star.setPadding(dp(6), dp(2), dp(6), dp(2));
                        star.setContentDescription("Favoritar / Minha Lista");
                        FrameLayout.LayoutParams starLp = new FrameLayout.LayoutParams(
                                -2, -2, Gravity.TOP | Gravity.END);
                        logoBox.addView(star, starLp);
                        CheckBox check = new CheckBox(MainActivity.this);
                        check.setClickable(false);
                        check.setFocusable(false);
                        check.setVisibility(View.GONE);
                        logoBox.addView(check, new FrameLayout.LayoutParams(
                                -2, -2, Gravity.TOP | Gravity.START));
                        row.addView(logoBox, lp(-1, dp(POSTER_W_DP * 3 / 2)));
                        TextView n = tv("", BASE_FONT_SP, TEXT);
                        n.setTypeface(null, Typeface.BOLD);
                        n.setPadding(0, dp(8), 0, 0);
                        n.setMaxLines(2);
                        n.setEllipsize(TextUtils.TruncateAt.END);
                        TextView g = tv("", 12, MUTED);
                        g.setPadding(0, dp(2), 0, 0);
                        g.setSingleLine(true);
                        g.setEllipsize(TextUtils.TruncateAt.END);
                        TextView badge = tv("", 12, MUTED);
                        badge.setPadding(0, dp(2), 0, 0);
                        badge.setMaxLines(2);
                        badge.setEllipsize(TextUtils.TruncateAt.END);
                        row.addView(n); row.addView(g); row.addView(badge);
                        h = new Object[]{n, g, badge, star, img, letter, check, true, null, null};
                        row.setTag(h);
                    } else {
                        row = new LinearLayout(MainActivity.this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setBackground(rounded(SURFACE, 8));
                        row.setPadding(dp(12), dp(10), dp(12), dp(10));
                        row.setMinimumHeight(dp(68));
                        // Logo (tvg-logo) com letra de reserva
                        FrameLayout logoBox = new FrameLayout(MainActivity.this);
                        logoBox.setBackground(rounded(SURFACE2, 6));
                        TextView letter = tv("?", 24, ACCENT_SOFT);
                        letter.setTypeface(null, Typeface.BOLD);
                        letter.setGravity(Gravity.CENTER);
                        logoBox.addView(letter, new FrameLayout.LayoutParams(-1, -1));
                        ImageView img = new ImageView(MainActivity.this);
                        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        img.setPadding(dp(4), dp(4), dp(4), dp(4));
                        logoBox.addView(img, new FrameLayout.LayoutParams(-1, -1));
                        LinearLayout.LayoutParams lb = lp(dp(56), dp(52));
                        lb.rightMargin = dp(12);
                        row.addView(logoBox, lb);
                        LinearLayout col = new LinearLayout(MainActivity.this);
                        col.setOrientation(LinearLayout.VERTICAL);
                        TextView n = tv("", 17, TEXT);
                        n.setTypeface(null, Typeface.BOLD);
                        n.setPadding(0, 0, 0, 0);
                        n.setSingleLine(true);
                        n.setEllipsize(TextUtils.TruncateAt.END);
                        TextView g = tv("", 14, MUTED);
                        g.setPadding(0, dp(2), 0, 0);
                        g.setSingleLine(true);
                        g.setEllipsize(TextUtils.TruncateAt.END);
                        TextView badge = tv("", 13, MUTED);
                        badge.setPadding(0, dp(3), 0, 0);
                        col.addView(n);
                        col.addView(g);
                        // v3.18 linha de guia estilo TV: agora (destaque),
                        // barra de progresso do programa e a seguir
                        TextView epgNow = tv("", 14, TEXT);
                        epgNow.setPadding(0, dp(3), 0, 0);
                        epgNow.setSingleLine(true);
                        epgNow.setEllipsize(TextUtils.TruncateAt.END);
                        epgNow.setVisibility(View.GONE);
                        col.addView(epgNow);
                        ProgressBar epgBar = new ProgressBar(MainActivity.this, null,
                                android.R.attr.progressBarStyleHorizontal);
                        epgBar.setMax(1000);
                        epgBar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
                        epgBar.setProgressBackgroundTintList(
                                android.content.res.ColorStateList.valueOf(SURFACE2));
                        epgBar.setVisibility(View.GONE);
                        LinearLayout.LayoutParams barLp = lp(-1, dp(4));
                        barLp.topMargin = dp(4); barLp.bottomMargin = dp(2);
                        col.addView(epgBar, barLp);
                        col.addView(badge);
                        row.addView(col, lpW(0, -2, 1));
                        CheckBox check = new CheckBox(MainActivity.this);
                        check.setClickable(false);
                        check.setFocusable(false);
                        check.setVisibility(View.GONE);
                        row.addView(check, 0);
                        TextView star = tv("", 26, MUTED);
                        star.setGravity(Gravity.CENTER);
                        star.setPadding(dp(10), dp(8), dp(4), dp(8));
                        star.setContentDescription("Favoritar");
                        row.addView(star);
                        h = new Object[]{n, g, badge, star, img, letter, check, false, epgNow, epgBar};
                        row.setTag(h);
                    }
                    TextView n = (TextView) h[0], g = (TextView) h[1], badge = (TextView) h[2];
                    TextView star = (TextView) h[3];
                    ImageView img = (ImageView) h[4];
                    TextView letter = (TextView) h[5];
                    CheckBox check = (CheckBox) h[6];
                    check.setVisibility(selectMode ? View.VISIBLE : View.GONE);
                    check.setChecked(isSelected(c.url));
                    GradientDrawable rowBg = rounded(
                            selectMode && isSelected(c.url) ? SURFACE2 : SURFACE, CORNER_DP);
                    rowBg.setStroke(dp(1), SURFACE2);
                    row.setBackground(rowBg);
                    n.setText(displayName(c));
                    String meta = c.group;
                    if (!c.lang.isEmpty()) meta += "  •  " + c.lang;
                    if (!c.country.isEmpty()) meta += "  •  " + c.country;
                    g.setText(meta);
                    String badgeTxt;
                    int badgeColor;
                    if (c.health == 1) { badgeTxt = "● com sinal"; badgeColor = ACCENT_SOFT; }
                    else if (c.health == 2) { badgeTxt = "● sem sinal"; badgeColor = ERR; }
                    else { badgeTxt = "○ sinal não testado"; badgeColor = MUTED; }
                    if (c.type == TYPE_SERIES && seriesKey == null)
                        badgeTxt = "Série • " + c.variants + " episódio(s) — toca pra abrir";
                    else if (c.type == TYPE_SERIES)
                        badgeTxt = "▶ T" + c.season + " E" + c.episode
                                + (c.progPos > 10000 && c.progDur > 0
                                    ? " • continuar em " + fmtTime(c.progPos) : "");
                    else if (c.type == TYPE_MOVIE)
                        badgeTxt = "Filme" + (c.variants > 1 ? " • " + c.variants + " fontes" : "")
                                + (c.progPos > 10000 && c.progDur > 0
                                    ? " • continuar em " + fmtTime(c.progPos)
                                      + " (" + Math.round(100f * c.progPos / c.progDur) + "%)" : "")
                                + " • " + badgeTxt;
                    else if (c.variants > 1)
                        badgeTxt += " • " + c.variants + " fontes/qualidades";
                    badge.setText(badgeTxt);
                    badge.setTextColor(badgeColor);
                    TextView epgNowTv = (TextView) h[8];
                    ProgressBar epgBarPb = (ProgressBar) h[9];
                    if (epgNowTv != null && c.type == TYPE_LIVE
                            && (!c.epgNow.isEmpty() || !c.epgNext.isEmpty())) {
                        StringBuilder eb = new StringBuilder();
                        if (!c.epgNow.isEmpty())
                            eb.append("Agora ").append(epgClock(c.epgStart))
                              .append("–").append(epgClock(c.epgStop))
                              .append("  ").append(c.epgNow);
                        if (!c.epgNext.isEmpty()) {
                            if (eb.length() > 0) eb.append("\n");
                            eb.append("A seguir ").append(epgClock(c.epgNextStart))
                              .append("  ").append(c.epgNext);
                        }
                        epgNowTv.setText(eb.toString());
                        epgNowTv.setSingleLine(false);
                        epgNowTv.setMaxLines(2);
                        epgNowTv.setVisibility(View.VISIBLE);
                        long nowMs = System.currentTimeMillis();
                        if (epgBarPb != null && c.epgStop > c.epgStart
                                && nowMs >= c.epgStart && nowMs < c.epgStop) {
                            epgBarPb.setProgress((int) (1000L * (nowMs - c.epgStart)
                                    / (c.epgStop - c.epgStart)));
                            epgBarPb.setVisibility(View.VISIBLE);
                        } else if (epgBarPb != null) epgBarPb.setVisibility(View.GONE);
                    } else {
                        if (epgNowTv != null) epgNowTv.setVisibility(View.GONE);
                        if (epgBarPb != null) epgBarPb.setVisibility(View.GONE);
                    }
                    star.setText(c.fav ? "\u2605" : "\u2606");
                    star.setTextColor(c.fav ? ACCENT : MUTED);
                    final Ch fc = c;
                    star.setOnClickListener(x -> {
                        toggleFav(fc);
                        toast(fc.fav ? "Favoritado: " + fc.name : "Removido dos favoritos");
                        log("Favorito " + (fc.fav ? "adicionado" : "removido") + ": " + fc.name);
                        refresh();
                    });
                    String initial = c.name == null || c.name.trim().isEmpty()
                            ? "?" : c.name.trim().substring(0, 1).toUpperCase(Locale.ROOT);
                    letter.setText(initial);
                    loadLogo(img, letter, c.logo);
                    return row;
                }
            };
            list.setAdapter(channelAdapter);
        } else {
            channelAdapter.notifyDataSetChanged();
        }
    }

    void loadLogo(ImageView img, TextView letter, String url) {
        img.setTag(url);
        img.setImageBitmap(null);
        letter.setVisibility(View.VISIBLE);
        if (url == null || !url.toLowerCase(Locale.ROOT).startsWith("http")) return;
        Bitmap cached = logoCache.get(url);
        if (cached != null) {
            img.setImageBitmap(cached);
            letter.setVisibility(View.INVISIBLE);
            return;
        }
        if (logoFailed.contains(url) || !logoInFlight.add(url)) return;
        logoPool.submit(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) Chrome/126.0 Mobile");
                Bitmap bmp = null;
                if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 400) {
                    byte[] data = readAllBytes(conn.getInputStream(), 2 * 1024 * 1024);
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    int sample = 1;
                    while (bounds.outWidth / (sample * 2) >= 112
                            && bounds.outHeight / (sample * 2) >= 104) sample *= 2;
                    opts.inSampleSize = sample;
                    bmp = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
                }
                conn.disconnect();
                if (bmp != null) {
                    logoCache.put(url, bmp);
                    final Bitmap fb = bmp;
                    runOnUiThread(() -> {
                        if (url.equals(img.getTag())) {
                            img.setImageBitmap(fb);
                            letter.setVisibility(View.INVISIBLE);
                        }
                    });
                } else {
                    if (logoFailed.size() > 500) logoFailed.clear();
                    logoFailed.add(url);
                }
            } catch (Exception e) {
                if (logoFailed.size() > 500) logoFailed.clear();
                logoFailed.add(url);
            } finally { logoInFlight.remove(url); }
        });
    }

    static byte[] readAllBytes(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > max) break;
        }
        return out.toByteArray();
    }

    void rebuildGroupBarIfNeeded() { /* v3.1: grupos na folha de filtros */ }

    void zap(int dir) {
        if (shownTotal == 0) { toast("Nenhum canal na lista"); return; }
        int next = currentPos < 0 ? 0
                : (int) ((currentPos + dir + shownTotal) % shownTotal);
        Ch c = pageItem(next);
        if (c != null) play(c, next);
    }

    void markHealth(Ch c, int health) {
        if (c == null || c.url == null || c.url.isEmpty()) return;
        boolean changed = c.health != health;
        c.health = health;
        c.healthTs = System.currentTimeMillis();
        ContentValues v = new ContentValues();
        v.put("url", c.url); v.put("health", health); v.put("ts", c.healthTs);
        db.insertWithOnConflict("health", null, v, SQLiteDatabase.CONFLICT_REPLACE);
        if (changed) {
            countCache.clear();
            if (channelAdapter != null)
                runOnUiThread(() -> { pageCache.clear(); channelAdapter.notifyDataSetChanged(); });
        }
    }

    void play(Ch c) { play(c, -1); }

    void play(Ch c, int pos) {
        navDest = 0;
        show(pagePlayer);
        classifyInto(c);
        if (c.type == TYPE_LIVE && c.variants > 1) {
            List<Ch> vars = variantsOf(c);
            if (!vars.isEmpty()) {
                Ch best = vars.get(0);
                boolean curHls = c.url != null && c.url.contains(".m3u8");
                boolean bestHls = best.url != null && best.url.contains(".m3u8");
                // melhor fonte = com sinal confirmado, ou HLS quando a
                // escolhida é .ts e existe variante HLS sem sinal ruim
                if (best.health == 1 || (bestHls && !curHls && best.health != 2)) {
                    best.variants = vars.size();
                    best.fav = c.fav;
                    c = best;
                }
                // v3.5: 4K no celular derruba por banda; se há FHD do
                // mesmo canal, começa nele (4K continua no menu Qualidade).
                if (qualityRank(c) == 4) {
                    for (Ch v : vars) if (qualityRank(v) == 3 && v.health != 2) {
                        log("Player: começando em FHD em vez de 4K (banda): " + v.name);
                        v.variants = vars.size(); v.fav = c.fav; c = v; break;
                    }
                }
            }
        }
        saveProgress(true);
        currentCh = c;
        currentPos = pos;
        retryCount = 0;
        liveReconnects = 0;
        resetCastWatchdog();
        hlsSwapTried = false;
        reconnectPending = false;
        if (retryTask != null) handler.removeCallbacks(retryTask);
        nowPlaying.setText("▶ " + c.name);
        if (playerTitle != null) playerTitle.setText(c.name);
        if (c.type == TYPE_LIVE && c.epgNow.isEmpty()) attachEpg(java.util.Collections.singletonList(c));
        if (playerMeta != null) playerMeta.setText(
                (c.type == TYPE_LIVE && !c.epgNow.isEmpty()
                        ? "Agora: " + c.epgNow + "  •  " : "")
                + typeLabel(c.type)
                + (c.type == TYPE_SERIES && c.season > 0 ? " T" + c.season + " E" + c.episode : "")
                + (c.group == null || c.group.isEmpty() ? "" : "  •  " + c.group)
                + (c.variants > 1 && c.type == TYPE_LIVE ? "  •  " + c.variants + " fontes" : "")
                + (c.health == 2 ? "  •  sem sinal da última vez" : c.health == 1 ? "  •  ● com sinal" : ""));
        if (seekRow != null) seekRow.setVisibility(c.type != TYPE_LIVE ? View.VISIBLE : View.GONE);
        if (qualityBtn != null) qualityBtn.setVisibility(c.type == TYPE_LIVE ? View.VISIBLE : View.GONE);
        prefs.edit().putString("lastName", c.name).putString("lastUrl", c.url).apply();
        startPlayback();
    }

    void startPlayback() {
        Ch c = currentCh;
        if (c == null) return;
        if (isCasting()) { loadOnCast(c, c.type != TYPE_LIVE ? savedProgress(c.url) : 0); return; }
        ensurePlayer();
        caption.setText(""); caption.setVisibility(View.GONE); if (subtitleView != null) subtitleView.setCues(null); cueEvents = 0; lastCueLog = 0; emptyCueEvents = 0; cueSamplesLogged = 0; lastTrackLogSig = "";
        showStatus(liveReconnects > 0 ? "Reconectando… (" + liveReconnects + ")"
                : retryCount == 0 ? "Carregando…"
                : "Tentando de novo (" + retryCount + "/3)…", TEXT, false);
        syncPlayerMode(); pokeControls();
        resumeBtn.setVisibility(View.GONE);
        if (retryBtn != null) retryBtn.setVisibility(View.GONE);
        Map<String, String> headers = new HashMap<>();
        headers.put("Accept", "*/*");
        headers.put("Connection", "keep-alive");
        try {
            URL u = new URL(c.url);
            String origin = u.getProtocol() + "://" + u.getHost()
                    + (u.getPort() > 0 ? ":" + u.getPort() : "");
            headers.put("Referer", origin + "/");
            headers.put("Origin", origin);
        } catch (Exception e) { /* link não-HTTP: sem Referer/Origin */ }
        log("Player: abrindo " + c.name + " [" + maskUrl(c.url)
                + "] via ExoPlayer com cabeçalhos " + headers.keySet());
        try {
            // v3.5: se o servidor derruba sempre, troca a identidade
            // nas reconexões avançadas (alguns limitam por UA).
            String ua = liveReconnects >= 8 ? "okhttp/4.12.0"
                    : liveReconnects >= 4 ? "VLC/3.0.20 LibVLC/3.0.20"
                    : "Mozilla/5.0 (Linux; Android 14; SM-A155M) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36";
            if (liveReconnects >= 4) log("Player: reconexão com UA alternativo ("
                    + (liveReconnects >= 8 ? "okhttp" : "VLC") + ")");
            DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                    .setUserAgent(ua)
                    .setDefaultRequestProperties(headers)
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(10000)
                    .setReadTimeoutMs(20000);
            DefaultDataSource.Factory dataSourceFactory =
                    new DefaultDataSource.Factory(this, httpFactory);
            androidx.media3.exoplayer.source.MediaSource mediaSource =
                    new DefaultMediaSourceFactory(dataSourceFactory)
                            .createMediaSource(MediaItem.fromUri(Uri.parse(c.url)));
            player.setMediaSource(mediaSource);
            player.prepare();
            if (c.type != TYPE_LIVE) {
                long resume = savedProgress(c.url);
                if (resume > 0) {
                    player.seekTo(resume);
                    showStatus("Continuando de " + fmtTime(resume), TEXT, true);
                    log("Player: continuando " + c.name + " de " + fmtTime(resume));
                }
            }
            player.play();
            playStartAt = System.currentTimeMillis();
            updateKeepScreenOn();
            final Ch playingCh = c;
            handler.postDelayed(() -> {
                if (currentCh == playingCh && player != null && player.isPlaying()
                        && countTextTracks() > 0 && cueEvents == 0)
                    log("Legenda: faixa existe mas NENHUMA cue chegou em 20s "
                            + "(fonte não manda texto ou manda só em trechos com fala)");
            }, 20000);
        } catch (Exception e) {
            showStatus("Não deu play. " + e.getMessage(), ERR, false);
            setControlsVisible(true);
            if (retryBtn != null) retryBtn.setVisibility(View.VISIBLE);
            log("Player: ERRO ao abrir: " + e);
        }
    }

    // ---------- v3.9 Chromecast ----------
    boolean castInitTried = false;
    void initCast() {
        if (castContext != null || castInitTried) return;
        castInitTried = true;
        try {
        if (castRouteCb == null) castRouteCb = new MediaRouter.Callback() {};
        castContext = CastContext.getSharedInstance(this);
        mediaRouter = MediaRouter.getInstance(this);
        castSelector = new MediaRouteSelector.Builder()
                .addControlCategory(CastMediaControlIntent.categoryForCast("CC1AD845"))
                .build();
        // descoberta ativa enquanto o app está aberto (botão mostra estado)
        mediaRouter.addCallback(castSelector, castRouteCb,
                MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY);
        castContext.getSessionManager().addSessionManagerListener(
                new SessionManagerListener<CastSession>() {
            public void onSessionStarting(CastSession s) {
                log("Cast: conectando…"); showStatus("Conectando na TV…", TEXT, false);
            }
            public void onSessionStarted(CastSession s, String id) { onCastConnected(s); }
            public void onSessionResuming(CastSession s, String id) { log("Cast: retomando…"); }
            public void onSessionResumed(CastSession s, boolean wasSuspended) { onCastConnected(s); }
            public void onSessionResumeFailed(CastSession s, int err) {
                log("Cast: retomada falhou (" + err + ")"); castSession = null; syncCastUi();
            }
            public void onSessionEnding(CastSession s) { saveCastProgress(); }
            public void onSessionEnded(CastSession s, int err) {
                long pos = remotePosition();
                log("Cast: sessão encerrada (" + err + "), posição=" + fmtTime(pos)
                        + (castUserDisconnect ? " (usuário desconectou)" : ""));
                castSession = null; syncCastUi();
                // v3.12: queda sem o usuário pedir (ex. 2161 no .ts) em canal
                // ao vivo: reconecta sozinho e recarrega o canal, sem cair
                // pro celular no meio. Só desiste após 3 tentativas.
                if (!castUserDisconnect && currentCh != null && isLiveForCast(currentCh)
                        && castReconnectAttempts < 3) {
                    scheduleCastReconnect(err);
                    return;
                }
                castDeviceName = ""; releaseCastWake(); updateKeepScreenOn();
                showStatus("Desconectado da TV", TEXT, true);
                // volta pro celular na mesma posição
                if (currentCh != null && currentCh.type != TYPE_LIVE && pos > 0) {
                    ensurePlayer(); startPlaybackLocalAt(pos);
                } else if (currentCh != null) {
                    startPlayback();
                }
            }
            public void onSessionStartFailed(CastSession s, int err) {
                log("Cast: conexão falhou (" + err + ")");
                castSession = null; syncCastUi();
                if (!castUserDisconnect && currentCh != null && isLiveForCast(currentCh)
                        && castReconnectAttempts > 0 && castReconnectAttempts < 3) {
                    scheduleCastReconnect(err); return;
                }
                castReconnectAttempts = 0; releaseCastWake(); updateKeepScreenOn();
                showStatus("Não consegui conectar na TV (" + err + ")", ERR, true);
                if (currentCh != null) startPlayback();
            }
            public void onSessionSuspended(CastSession s, int reason) {
                log("Cast: sessão suspensa (" + reason + ")");
            }
        }, CastSession.class);
        CastSession cur = castContext.getSessionManager().getCurrentCastSession();
        if (cur != null && cur.isConnected()) onCastConnected(cur);
        log("Cast: SDK pronto (receiver padrão CC1AD845, sem registro)");
        syncCastUi();
        } catch (Throwable e) {
            // v3.10: Error (NoClassDefFound/Verify) não é Exception; Cast nunca derruba o app
            castContext = null; castSession = null;
            log("Cast: init falhou (app segue sem Cast): " + e);
            try { toast("Chromecast indisponível neste aparelho"); } catch (Throwable ignored) {}
        }
    }

    boolean isCasting() { try { return castSession != null && castSession.isConnected(); } catch (Throwable e) { return false; } }

    void onCastConnected(CastSession s) {
        castSession = s;
        try {
            CastDevice d = s.getCastDevice();
            castDeviceName = d != null ? d.getFriendlyName() : "TV";
        } catch (Exception e) { castDeviceName = "TV"; }
        castLastDeviceName = castDeviceName; castUserDisconnect = false;
        acquireCastWake(); updateKeepScreenOn();
        log("Cast: conectado em " + castDeviceName);
        showStatus("Transmitindo para " + castDeviceName, OK, true);
        RemoteMediaClient rmc = s.getRemoteMediaClient();
        if (rmc != null) rmc.registerCallback(new RemoteMediaClient.Callback() {
            @Override public void onStatusUpdated() { logCastReceiverStatus(); syncCastUi(); }
            @Override public void onMetadataUpdated() { syncCastUi(); }
        });
        syncCastUi();
        if (currentCh != null) {
            long pos = 0;
            if (currentCh.type != TYPE_LIVE && player != null) pos = player.getCurrentPosition();
            if (player != null) player.pause();
            loadOnCast(currentCh, pos);
        }
    }

    void syncCastUi() {
        int tint = isCasting() ? ACCENT : Color.WHITE;
        if (castBtn != null) castBtn.setColorFilter(tint);
        if (headerCastBtn != null) headerCastBtn.setColorFilter(tint);
        if (isCasting() && playerMeta != null && currentCh != null
                && !playerMeta.getText().toString().contains("📺")) {
            playerMeta.setText(playerMeta.getText() + "  •  📺 " + castDeviceName);
        }
    }

    String castContentType(String url) {
        String p = (url == null ? "" : url.split("\\?")[0]).toLowerCase(Locale.ROOT);
        if (p.endsWith(".m3u8")) return "application/x-mpegURL";
        if (p.endsWith(".mp4") || p.endsWith(".m4v")) return "video/mp4";
        if (p.endsWith(".webm")) return "video/webm";
        if (p.endsWith(".mkv")) return "video/x-matroska";
        if (p.endsWith(".ts")) return "video/mp2t";
        if (p.endsWith(".mp3")) return "audio/mpeg";
        return "video/mp4";
    }

    /** v3.12: .ts é ao vivo pro Cast mesmo se a classificação chamou de
     *  filme (grupo "Filmes" fazia MEGAPIX escapar da conversão e o
     *  receiver derrubava a sessão 2161). VOD de verdade é mp4/mkv ou
     *  caminho /movie/ /series/. */
    boolean isLiveForCast(Ch c) {
        if (c == null) return false;
        if (c.type == TYPE_LIVE) return true;
        String u = (c.url == null ? "" : c.url).toLowerCase(Locale.ROOT);
        String path = u.split("\\?")[0];
        return path.endsWith(".ts") && !u.contains("/movie/") && !u.contains("/series/");
    }
    void acquireCastWake() {
        try {
            if (castWakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                castWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LumeTV:cast");
                castWakeLock.setReferenceCounted(false);
            }
            if (!castWakeLock.isHeld()) castWakeLock.acquire(4 * 60 * 60 * 1000L);
        } catch (Throwable e) { log("Cast: wake lock falhou: " + e); }
    }
    void releaseCastWake() {
        try { if (castWakeLock != null && castWakeLock.isHeld()) castWakeLock.release(); }
        catch (Throwable ignored) {}
    }
    void logCastReceiverStatus() {
        try {
            RemoteMediaClient rmc = castSession == null ? null : castSession.getRemoteMediaClient();
            MediaStatus st = rmc == null ? null : rmc.getMediaStatus();
            if (st == null) return;
            String line = "playerState=" + st.getPlayerState()
                    + " idleReason=" + st.getIdleReason()
                    + " pos=" + fmtTime(remotePosition());
            if (!line.equals(lastCastStatusLog)) {
                lastCastStatusLog = line;
                log("Cast: status receiver " + line);
            }
        } catch (Throwable ignored) {}
    }
    void scheduleCastReconnect(int err) {
        castReconnectAttempts++;
        long delay = castReconnectAttempts == 1 ? 3000
                : castReconnectAttempts == 2 ? 6000 : 12000;
        log("Cast: reconectando sozinho em " + (delay / 1000) + "s (tentativa "
                + castReconnectAttempts + "/3, erro " + err + ") em " + castLastDeviceName);
        showStatus("Conexão com a TV caiu. Reconectando… ("
                + castReconnectAttempts + "/3)", TEXT, false);
        acquireCastWake(); updateKeepScreenOn();
        if (castReconnectTask != null) handler.removeCallbacks(castReconnectTask);
        castReconnectTask = () -> {
            castReconnectTask = null;
            if (castUserDisconnect || mediaRouter == null) return;
            try {
                mediaRouter.addCallback(castSelector, castRouteCb,
                        MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY);
                for (MediaRouter.RouteInfo r : mediaRouter.getRoutes()) {
                    if (!r.isDefault() && r.matchesSelector(castSelector)
                            && r.getName().equals(castLastDeviceName)) {
                        log("Cast: reselecionando " + r.getName());
                        mediaRouter.selectRoute(r);
                        return;
                    }
                }
                log("Cast: TV " + castLastDeviceName + " não encontrada na rede agora");
                if (castReconnectAttempts < 3) scheduleCastReconnect(err);
                else {
                    castReconnectAttempts = 0; releaseCastWake(); updateKeepScreenOn();
                    showStatus("Não consegui reconectar na TV. Voltando pro celular.", ERR, true);
                    if (currentCh != null) startPlayback();
                }
            } catch (Throwable e) { log("Cast: reconexão falhou: " + e); }
        };
        handler.postDelayed(castReconnectTask, delay);
    }

    // v3.19: legenda externa na TV. O receiver padrão só aceita faixa
    // de texto por URL (WebVTT); a legenda carregada no celular vira
    // um .vtt servido pelo próprio aparelho na rede local, e a TV
    // busca daí. Sem servidor nosso na internet, sem upload.
    String extSubVtt() {
        StringBuilder sb = new StringBuilder("WEBVTT\n\n");
        for (SubCue cue : extSubs) {
            long a = Math.max(0, cue.start + subOffsetMs);
            long b = Math.max(a + 500, cue.end + subOffsetMs);
            sb.append(vttTime(a)).append(" --> ").append(vttTime(b)).append("\n")
              .append(cue.text).append("\n\n");
        }
        return sb.toString();
    }
    static String vttTime(long ms) {
        long h = ms / 3600000, m = (ms / 60000) % 60, sec = (ms / 1000) % 60, x = ms % 1000;
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", h, m, sec, x);
    }
    String lanIp() {
        try {
            java.util.Enumeration<java.net.NetworkInterface> ifs =
                    java.net.NetworkInterface.getNetworkInterfaces();
            while (ifs.hasMoreElements()) {
                java.net.NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                java.util.Enumeration<java.net.InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress a = addrs.nextElement();
                    if (a instanceof java.net.Inet4Address && a.isSiteLocalAddress())
                        return a.getHostAddress();
                }
            }
        } catch (Exception e) { log("Cast legenda: IP local falhou: " + e); }
        return null;
    }
    String ensureSubServerUrl() {
        if (extSubs.isEmpty()) return null;
        String ip = lanIp();
        if (ip == null) { log("Cast legenda: sem IP de rede local, TV não alcança a legenda"); return null; }
        try {
            if (subServer == null || subServer.isClosed()) {
                subServer = new java.net.ServerSocket(0);
                subServerPort = subServer.getLocalPort();
                final java.net.ServerSocket srv = subServer;
                new Thread(() -> {
                    while (!srv.isClosed()) {
                        try (java.net.Socket sock = srv.accept()) {
                            sock.setSoTimeout(5000);
                            byte[] buf = new byte[2048];
                            sock.getInputStream().read(buf);
                            byte[] body = extSubVtt().getBytes("UTF-8");
                            OutputStream out = sock.getOutputStream();
                            out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/vtt; charset=utf-8\r\n"
                                    + "Access-Control-Allow-Origin: *\r\nContent-Length: "
                                    + body.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                            out.write(body); out.flush();
                        } catch (Exception e) {
                            if (!srv.isClosed()) log("Cast legenda: servidor local: " + e);
                        }
                    }
                }).start();
                log("Cast legenda: servindo .vtt na rede local (porta " + subServerPort + ")");
            }
            return "http://" + ip + ":" + subServerPort + "/legenda.vtt";
        } catch (Exception e) {
            log("Cast legenda: servidor local falhou: " + e);
            return null;
        }
    }
    void loadOnCast(Ch c, long posMs) { loadOnCastAttempt(c, posMs, 1); }
    void loadOnCastAttempt(Ch c, long posMs, int attempt) {
        if (!isCasting() || c == null) return;
        boolean live = isLiveForCast(c);
        String url = c.url;
        String path = (url == null ? "" : url.split("\\?")[0]).toLowerCase(Locale.ROOT);
        // v3.12: converte .ts -> HLS ANTES do primeiro load, sempre
        // (inclusive canal classificado como filme pelo grupo).
        if (live && path.endsWith(".ts")) {
            url = url.replaceFirst("(?i)\\.ts(?=\\?|$)", ".m3u8");
            log("Cast: ao vivo .ts -> HLS (.m3u8) antes de enviar pra TV");
        }
        if (path.endsWith(".mkv"))
            log("Cast: aviso — MKV pode não tocar no receiver padrão");
        MediaMetadata meta = new MediaMetadata(
                live ? MediaMetadata.MEDIA_TYPE_TV_SHOW
                                    : MediaMetadata.MEDIA_TYPE_MOVIE);
        meta.putString(MediaMetadata.KEY_TITLE, c.name == null ? "LumeTV" : c.name);
        if (c.group != null && !c.group.isEmpty())
            meta.putString(MediaMetadata.KEY_SUBTITLE, c.group);
        if (c.type == TYPE_SERIES && c.season > 0) {
            meta.putInt(MediaMetadata.KEY_SEASON_NUMBER, c.season);
            meta.putInt(MediaMetadata.KEY_EPISODE_NUMBER, c.episode);
        }
        if (c.logo != null && c.logo.startsWith("http")) {
            try { meta.addImage(new WebImage(Uri.parse(c.logo))); } catch (Exception ignored) {}
        }
        MediaInfo.Builder infoB = new MediaInfo.Builder(url)
                .setStreamType(live
                        ? MediaInfo.STREAM_TYPE_LIVE : MediaInfo.STREAM_TYPE_BUFFERED)
                .setContentType(castContentType(url))
                .setMetadata(meta);
        // v3.19: legenda externa como faixa de texto do receiver,
        // com estilo legível (fundo preto, letra grande).
        String subUrl = ensureSubServerUrl();
        if (subUrl != null) {
            MediaTrack track = new MediaTrack.Builder(1, MediaTrack.TYPE_TEXT)
                    .setName(extSubLabel.isEmpty() ? "Legenda" : extSubLabel)
                    .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                    .setContentId(subUrl)
                    .setContentType("text/vtt")
                    .setLanguage("pt")
                    .build();
            infoB.setMediaTracks(java.util.Collections.singletonList(track));
            TextTrackStyle style = new TextTrackStyle();
            style.setBackgroundColor(android.graphics.Color.argb(190, 0, 0, 0));
            style.setForegroundColor(android.graphics.Color.WHITE);
            style.setFontScale(1.2f);
            infoB.setTextTrackStyle(style);
            log("Cast: legenda externa anexada pra TV (" + extSubs.size() + " falas, via rede local)");
        }
        MediaInfo info = infoB.build();
        MediaLoadRequestData.Builder reqB = new MediaLoadRequestData.Builder()
                .setMediaInfo(info)
                .setAutoplay(true)
                .setCurrentTime(Math.max(0, posMs));
        if (subUrl != null && castSubsOn) reqB.setActiveTrackIds(new long[]{1});
        MediaLoadRequestData req = reqB.build();
        castLoading = true;
        if (live) { // v3.17: relógio do watchdog começa no load
            if (!c.url.equals(castWatchdogUrl)) {
                castWatchdogUrl = c.url; castWatchdogReloads = 0;
            }
            castStallSince = System.currentTimeMillis();
            castPlayingSince = 0; castLastPos = -1;
        }
        showStatus("Enviando para " + castDeviceName + "…", TEXT, false);
        log("Cast: carregando " + c.name + " [" + maskUrl(url) + "] tipo="
                + castContentType(url) + " pos=" + fmtTime(posMs)
                + " tentativa=" + attempt + "/3 aoVivo=" + live);
        RemoteMediaClient rmc = castSession.getRemoteMediaClient();
        if (rmc == null) { showStatus("TV sem cliente de mídia", ERR, true); return; }
        rmc.load(req).setResultCallback(result -> {
            castLoading = false;
            if (result.getStatus().isSuccess()) {
                castReconnectAttempts = 0;
                log("Cast: tocando na TV");
                showStatus("📺 " + castDeviceName, OK, true);
                markHealth(c, 1);
                logCastReceiverStatus();
            } else {
                int code = result.getStatus().getStatusCode();
                log("Cast: receiver recusou (" + code + ") tentativa " + attempt + "/3");
                logCastReceiverStatus();
                // v3.12: 2100 às vezes é transitório (HLS do Pluto recusou
                // uma vez e tocou na seguinte): tenta de novo com espera.
                if (attempt < 3 && isCasting() && currentCh != null
                        && c.url != null && c.url.equals(currentCh.url)) {
                    long delay = attempt == 1 ? 2000 : 5000;
                    showStatus("A TV recusou (" + code + "). Tentando de novo… ("
                            + (attempt + 1) + "/3)", TEXT, false);
                    handler.postDelayed(() -> loadOnCastAttempt(c, live ? 0 : posMs, attempt + 1), delay);
                } else {
                    log("Cast: receiver recusou de vez (" + code + ") — formato/URL/cabeçalho "
                            + "que a TV não alcança (token, .ts, MKV, rede local)");
                    showStatus("A TV não conseguiu tocar esse link (" + code
                            + "). HLS/MP4 costuma funcionar; .ts/MKV/token pode falhar.",
                            ERR, false);
                    setControlsVisible(true);
                }
            }
            syncCastUi();
        });
        syncPlayerMode(); pokeControls();
    }


    void resetCastWatchdog() {
        castStallSince = 0; castPlayingSince = 0;
        castLastPos = -1; castLastPosChangeAt = 0;
        castWatchdogReloads = 0; castWatchdogDescents = 0;
        castWatchdogUrl = ""; castWatchdogGaveUpUrl = "";
        castWatchdogTried.clear();
    }

    /** v3.17: vigia o receiver enquanto canal ao vivo transmite.
     *  Buffering/loading/idle (ou PLAYING com posição congelada) por
     *  mais de 10s = recarrega o mesmo canal (HLS) até 5 vezes; se
     *  continuar travando, desce de qualidade/fonte variante (sem
     *  repetir fonte já tentada). Tocando estável por 30s zera tudo.
     *  Pausa do usuário nunca dispara. */
    void castWatchdogTick() {
        try {
            if (!isCasting() || currentCh == null || castUserDisconnect
                    || castReconnectTask != null || !isLiveForCast(currentCh)) return;
            if (currentCh.url != null && currentCh.url.equals(castWatchdogGaveUpUrl)) return;
            long now = System.currentTimeMillis();
            RemoteMediaClient rmc = castSession.getRemoteMediaClient();
            MediaStatus st = rmc == null ? null : rmc.getMediaStatus();
            int state = st == null ? MediaStatus.PLAYER_STATE_UNKNOWN : st.getPlayerState();
            int idle = st == null ? MediaStatus.IDLE_REASON_NONE : st.getIdleReason();
            long pos = remotePosition();
            if (state == MediaStatus.PLAYER_STATE_PAUSED) {
                castStallSince = 0; castPlayingSince = 0; return;
            }
            if (state == MediaStatus.PLAYER_STATE_PLAYING) {
                if (castLastPos < 0 || Math.abs(pos - castLastPos) > 500) {
                    castLastPos = pos; castLastPosChangeAt = now;
                }
                boolean frozen = castLastPosChangeAt > 0
                        && now - castLastPosChangeAt > 12000;
                if (!frozen) {
                    castStallSince = 0;
                    if (castPlayingSince == 0) castPlayingSince = now;
                    if (now - castPlayingSince > 30000
                            && (castWatchdogReloads > 0 || castWatchdogDescents > 0)) {
                        log("Cast watchdog: canal estável há 30s na TV, zerando contadores"
                                + " (recargas=" + castWatchdogReloads
                                + " descidas=" + castWatchdogDescents + ")");
                        castWatchdogReloads = 0; castWatchdogDescents = 0;
                        castWatchdogTried.clear();
                    }
                    return;
                }
                log("Cast watchdog: posição congelada na TV há "
                        + ((now - castLastPosChangeAt) / 1000) + "s (pos=" + fmtTime(pos) + ")");
                castWatchdogAct("posição congelada");
                return;
            }
            // BUFFERING / LOADING / IDLE / UNKNOWN: relógio da trava
            castPlayingSince = 0;
            if (castStallSince == 0) { castStallSince = now; return; }
            long stalled = now - castStallSince;
            if (stalled < 10000) return;
            log("Cast watchdog: receiver travado há " + (stalled / 1000)
                    + "s playerState=" + state + " idleReason=" + idle
                    + " canal=" + currentCh.name);
            castWatchdogAct("buffering/idle " + (stalled / 1000) + "s");
        } catch (Throwable e) {
            log("Cast watchdog: erro (segue sem vigia neste tick): " + e);
        }
    }

    void castWatchdogAct(String motivo) {
        if (!isCasting() || currentCh == null) return;
        castStallSince = System.currentTimeMillis(); // próximo prazo: +10s
        castLastPos = -1; castLastPosChangeAt = 0;
        if (castWatchdogReloads < 5) {
            castWatchdogReloads++;
            log("Cast watchdog: recarregando mesmo canal HLS (" + motivo + ") tentativa "
                    + castWatchdogReloads + "/5 — " + currentCh.name);
            showStatus("Canal travou na TV. Recarregando… ("
                    + castWatchdogReloads + "/5)", WARN, false);
            loadOnCast(currentCh, 0);
            return;
        }
        // 5 recargas não resolveram: desce de qualidade/fonte
        castWatchdogTried.add(currentCh.url);
        Ch next = pickCastDescendVariant(currentCh);
        if (next == null) {
            castWatchdogGaveUpUrl = currentCh.url;
            log("Cast watchdog: desisti após 5 recargas e "
                    + castWatchdogDescents + " descida(s), sem outra fonte — "
                    + currentCh.name + " (fonte fraca; troca de canal ou de fonte em Qualidade)");
            showStatus("Canal não firmou na TV. Troca de canal ou de fonte em Qualidade.",
                    ERR, false);
            setControlsVisible(true);
            return;
        }
        castWatchdogDescents++;
        castWatchdogReloads = 0;
        next.fav = currentCh.fav;
        log("Cast watchdog: descendo de fonte rank " + qualityRank(currentCh)
                + " -> " + qualityRank(next) + " (" + currentCh.name
                + " -> " + next.name + ") descida " + castWatchdogDescents);
        showStatus("Descendo a qualidade na TV: " + next.name, WARN, false);
        currentCh = next;
        castWatchdogUrl = next.url;
        if (playerTitle != null) playerTitle.setText(next.name);
        nowPlaying.setText("▶ " + next.name);
        prefs.edit().putString("lastName", next.name)
                .putString("lastUrl", next.url).apply();
        loadOnCast(next, 0);
    }

    /** Melhor variante ainda não tentada: prefere rank menor que o atual
     *  (o maior entre os menores), depois rank igual/menor, HLS e com
     *  sinal na frente; nunca repete fonte já tentada pelo watchdog. */
    Ch pickCastDescendVariant(Ch cur) {
        List<Ch> vars = variantsOf(cur);
        if (vars.size() <= 1) return null;
        int curRank = qualityRank(cur);
        Ch best = null; int bestScore = Integer.MIN_VALUE;
        for (Ch v : vars) {
            if (v.url == null || v.url.equals(cur.url)
                    || castWatchdogTried.contains(v.url)) continue;
            int r = qualityRank(v);
            int score = 0;
            if (r < curRank) score += 1000 + r * 10;       // descer um degrau
            else if (r == curRank) score += 500;            // outra fonte igual
            else score += r;                                // subir: último caso
            if (v.url.contains(".m3u8")) score += 50;
            if (v.health == 1) score += 30;
            if (v.health == 2) score -= 200;
            if (score > bestScore) { bestScore = score; best = v; }
        }
        if (best != null) best.variants = vars.size();
        return best;
    }

    long remotePosition() {
        try {
            if (!isCasting()) return 0;
            RemoteMediaClient rmc = castSession.getRemoteMediaClient();
            return rmc != null ? Math.max(0, rmc.getApproximateStreamPosition()) : 0;
        } catch (Exception e) { return 0; }
    }
    long remoteDuration() {
        try {
            if (!isCasting()) return 0;
            RemoteMediaClient rmc = castSession.getRemoteMediaClient();
            MediaStatus st = rmc != null ? rmc.getMediaStatus() : null;
            return st != null && st.getMediaInfo() != null
                    ? Math.max(0, st.getMediaInfo().getStreamDuration()) : 0;
        } catch (Exception e) { return 0; }
    }
    boolean remotePlaying() {
        try {
            RemoteMediaClient rmc = castSession.getRemoteMediaClient();
            return rmc != null && rmc.isPlaying();
        } catch (Exception e) { return false; }
    }
    void remoteToggle() {
        try {
            RemoteMediaClient rmc = castSession.getRemoteMediaClient();
            if (rmc == null) return;
            if (rmc.isPlaying()) rmc.pause(); else rmc.play();
        } catch (Exception e) { log("Cast: play/pause falhou: " + e); }
    }
    void remoteSeek(long posMs) {
        try {
            RemoteMediaClient rmc = castSession.getRemoteMediaClient();
            if (rmc != null) rmc.seek(new MediaSeekOptions.Builder()
                    .setPosition(Math.max(0, posMs)).build());
        } catch (Exception e) { log("Cast: seek falhou: " + e); }
    }
    void saveCastProgress() {
        if (currentCh == null || currentCh.type == TYPE_LIVE || db == null) return;
        long pos = remotePosition(), dur = remoteDuration();
        if (pos < 3000 || dur <= 0) return;
        ContentValues v = new ContentValues();
        v.put("url", currentCh.url); v.put("pos", pos); v.put("dur", dur);
        v.put("ts", System.currentTimeMillis());
        try { db.insertWithOnConflict("progress", null, v, SQLiteDatabase.CONFLICT_REPLACE); }
        catch (Exception ignored) {}
        currentCh.progPos = pos; currentCh.progDur = dur;
    }
    void startPlaybackLocalAt(long posMs) {
        // desconectou: retoma no celular (startPlayback lê progresso salvo;
        // grava a posição remota antes pra ele continuar daí)
        saveCastProgress();
        startPlayback();
    }
    void tickCast() {
        // v3.19: janela ao vivo do receiver (timeshift na TV)
        try {
            RemoteMediaClient r = castSession == null ? null : castSession.getRemoteMediaClient();
            if (r != null && currentCh != null && isLiveForCast(currentCh) && seekRow != null) {
                long a = r.getApproximateLiveSeekableRangeStart();
                long b = r.getApproximateLiveSeekableRangeEnd();
                if (b - a > 30000) {
                    seekRow.setVisibility(View.VISIBLE);
                    long behind = Math.max(0, b - remotePosition());
                    if (!seeking) {
                        seekBar.setProgress((int) (1000 * Math.max(0, remotePosition() - a) / (b - a)));
                        timeCur.setText(behind < 8000 ? "AO VIVO" : "-" + fmtTime(behind));
                        timeLeft.setText(fmtTime(b - a));
                    }
                    if (liveEdgeBtn != null) liveEdgeBtn.setVisibility(behind > 8000 ? View.VISIBLE : View.GONE);
                }
            }
        } catch (Exception ignored) {}
        castWatchdogTick();
        long pos = remotePosition(), dur = remoteDuration();
        boolean vod = currentCh.type != TYPE_LIVE && dur > 0;
        if (seekRow != null) seekRow.setVisibility(vod ? View.VISIBLE : View.GONE);
        if (vod && !seeking) {
            seekBar.setProgress((int) (1000 * pos / Math.max(1, dur)));
            timeCur.setText(fmtTime(pos));
            timeLeft.setText("-" + fmtTime(Math.max(0, dur - pos)));
        }
        if (playPauseBtn != null)
            playPauseBtn.setImageResource(remotePlaying()
                    ? R.drawable.ic_pause : R.drawable.ic_play);
        if (vod && remotePlaying()
                && System.currentTimeMillis() - lastProgSave > 5000) {
            lastProgSave = System.currentTimeMillis();
            saveCastProgress();
        }
    }

    void castDialog() {
        try { initCast(); } catch (Throwable e) { log("Cast: dialog init falhou: "+e); }
        if (castContext == null) { toast("Chromecast indisponível neste aparelho"); return; }
        if (castContext == null || mediaRouter == null) {
            try { initCast(); } catch (Exception e) {
                new AlertDialog.Builder(this).setTitle("Chromecast")
                    .setMessage("Google Play Services indisponível neste aparelho: " + e)
                    .setPositiveButton("OK", null).show();
                return;
            }
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(8));
        box.setBackgroundColor(BG);
        TextView head = tv(isCasting()
                ? "Transmitindo para " + castDeviceName
                : "Escolhe a TV (mesma rede Wi-Fi)", 16, TEXT);
        head.setTypeface(null, Typeface.BOLD);
        box.addView(head);
        TextView hint = tv("A TV busca o vídeo direto do link. HLS e MP4 funcionam "
                + "melhor; canal .ts vira HLS automaticamente. Link com token/cabeçalho "
                + "especial ou MKV pode ser recusado pelo receiver.", 12, MUTED);
        box.addView(hint);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        box.addView(list);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setView(box).setNegativeButton("Fechar", null).create();
        Runnable[] fillRef = new Runnable[1];
        Runnable fill = () -> {
            list.removeAllViews();
            List<MediaRouter.RouteInfo> routes = new ArrayList<>();
            for (MediaRouter.RouteInfo r : mediaRouter.getRoutes()) {
                if (!r.isDefault() && r.matchesSelector(castSelector)) routes.add(r);
            }
            if (routes.isEmpty()) {
                TextView none = tv("Nenhuma TV encontrada ainda. Confere se a TV/Chromecast "
                        + "está ligado e no mesmo Wi-Fi, espera uns segundos e toca em Buscar de novo.",
                        14, MUTED);
                none.setPadding(0, dp(14), 0, dp(14));
                list.addView(none);
            }
            for (MediaRouter.RouteInfo r : routes) {
                boolean sel = r.isSelected();
                Button b = btn((sel ? "● " : "○ ") + r.getName()
                        + (sel ? "  (conectado)" : ""), sel);
                b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                b.setOnClickListener(v -> {
                    castUserDisconnect = false; castReconnectAttempts = 0;
                    log("Cast: selecionando " + r.getName());
                    mediaRouter.selectRoute(r);
                    dlg.dismiss();
                });
                list.addView(b, lpM(-1, dp(52), 4));
            }
            Button again = btn("Buscar de novo", false);
            again.setOnClickListener(v -> {
                mediaRouter.addCallback(castSelector, castRouteCb,
                        MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY);
                handler.postDelayed(() -> { if (dlg.isShowing()) fillRef[0].run(); }, 2500);
                toast("Procurando TVs…");
            });
            list.addView(again, lpM(-1, dp(48), 4));
            if (isCasting()) {
                // v3.19 controles da TV no diálogo (conceito OpenTV)
                LinearLayout ctl = new LinearLayout(this);
                Button pp = btn("⏯ Tocar/Pausar", false);
                pp.setOnClickListener(v -> { remoteToggle(); });
                Button b10 = btn("−10s", false);
                b10.setOnClickListener(v -> remoteSeek(Math.max(0, remotePosition() - 10000)));
                Button f10 = btn("+10s", false);
                f10.setOnClickListener(v -> remoteSeek(remotePosition() + 10000));
                ctl.addView(pp, lpW(0, dp(52), 1.4f));
                ctl.addView(b10, lpW(0, dp(52), 1));
                ctl.addView(f10, lpW(0, dp(52), 1));
                list.addView(ctl, lpM(-1, -2, 4));
                if (!extSubs.isEmpty()) {
                    Button subT = btn(castSubsOn ? "Legenda na TV: ligada" : "Legenda na TV: desligada", castSubsOn);
                    subT.setOnClickListener(v -> {
                        castSubsOn = !castSubsOn;
                        try {
                            RemoteMediaClient r = castSession.getRemoteMediaClient();
                            if (r != null) r.setActiveMediaTracks(castSubsOn ? new long[]{1} : new long[0]);
                        } catch (Exception e) { log("Cast: alternar legenda falhou: " + e); }
                        log("Cast: legenda na TV " + (castSubsOn ? "LIGADA" : "desligada"));
                        fillRef[0].run();
                    });
                    list.addView(subT, lpM(-1, dp(52), 4));
                }
                // volume da TV
                TextView volLabel = tv("Volume da TV", 13, MUTED);
                list.addView(volLabel);
                SeekBar vol = new SeekBar(this);
                vol.setMax(100);
                try { vol.setProgress((int) Math.round(castSession.getVolume() * 100)); }
                catch (Exception ignored) {}
                vol.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
                vol.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));
                vol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    public void onProgressChanged(SeekBar sb, int p, boolean u) {
                        if (u && isCasting()) {
                            try { castSession.setVolume(p / 100.0); }
                            catch (Exception e) { log("Cast: volume falhou: " + e); }
                        }
                    }
                    public void onStartTrackingTouch(SeekBar sb) {}
                    public void onStopTrackingTouch(SeekBar sb) {}
                });
                list.addView(vol, lpM(-1, dp(44), 2));
                Button disc = btn("Desconectar da TV", true);
                disc.setOnClickListener(v -> {
                    castUserDisconnect = true; castReconnectAttempts = 0; resetCastWatchdog();
                    if (castReconnectTask != null) { handler.removeCallbacks(castReconnectTask); castReconnectTask = null; }
                    saveCastProgress();
                    castContext.getSessionManager().endCurrentSession(true);
                    dlg.dismiss();
                });
                list.addView(disc, lpM(-1, dp(52), 4));
            }
        };
        fillRef[0] = fill;
        fill.run();
        dlg.show();
        // atualiza a lista enquanto procura
        handler.postDelayed(() -> { if (dlg.isShowing()) fill.run(); }, 3000);
    }

    void toast(String t) { Toast.makeText(this, t, Toast.LENGTH_LONG).show(); }


    @Override protected void onActivityResult(int rq, int rc, Intent d) {
        super.onActivityResult(rq, rc, d);
        if (rq == reqSrt && rc == RESULT_OK && d != null) {
            new Thread(() -> {
                try {
                    InputStream in = getContentResolver().openInputStream(d.getData());
                    if (in == null) throw new IOException("não consegui abrir o arquivo");
                    String text = readAll(in, 5 * 1024 * 1024);
                    String name = d.getData().getLastPathSegment();
                    runOnUiThread(() -> {
                        int n = loadSubtitleText(text, "arquivo: " + name);
                        toast(n > 0 ? "✅ Legenda carregada (" + n + " falas)"
                                : "Não achei falas nesse arquivo É .srt/.vtt mesmo?");
                        if (n == 0) log("Legenda externa: arquivo sem cues legíveis");
                    });
                } catch (Exception e) {
                    log("Legenda externa: ERRO ao ler arquivo " + e);
                    runOnUiThread(() -> toast("Não consegui ler a legenda Detalhes em Logs."));
                }
            }).start();
            return;
        }
        if (rq == reqBackupExport && rc == RESULT_OK && d != null) {
            new Thread(() -> {
                try {
                    String json = buildBackupJson();
                    try (OutputStream out = getContentResolver().openOutputStream(d.getData())) {
                        if (out == null) throw new IOException("não consegui criar o arquivo");
                        out.write(json.getBytes("UTF-8"));
                    }
                    log("Backup: exportado (" + json.length() + " bytes, contém links das listas)");
                    runOnUiThread(() -> toast("Backup exportado — guarda como senha"));
                } catch (Exception e) {
                    log("Backup: ERRO ao exportar " + e);
                    runOnUiThread(() -> toast("Não consegui exportar o backup. Detalhes em Logs."));
                }
            }).start();
            return;
        }
        if (rq == reqBackupImport && rc == RESULT_OK && d != null) {
            new Thread(() -> {
                try {
                    InputStream in = getContentResolver().openInputStream(d.getData());
                    if (in == null) throw new IOException("não consegui abrir o arquivo");
                    applyBackupJson(readAll(in, 20 * 1024 * 1024));
                } catch (Exception e) {
                    log("Backup: ERRO ao importar " + e);
                    runOnUiThread(() -> setInsertStatus(
                            "Não consegui importar o backup. Motivo: " + e.getMessage(), ERR));
                }
            }).start();
            return;
        }
        if (rq == reqNames && rc == RESULT_OK && d != null) {
            new Thread(() -> {
                try {
                    InputStream in = getContentResolver().openInputStream(d.getData());
                    if (in == null) throw new IOException("não consegui abrir o arquivo");
                    String text = readAll(in, 2 * 1024 * 1024);
                    List<String> names = parseNameList(text);
                    runOnUiThread(() -> {
                        customNamesIn.setText(text);
                        useCustomNames = true;
                        nameFilterOn = true;
                        nameFilterBox.setChecked(true);
                        prefs.edit().putBoolean("useCustomNames", true)
                                .putBoolean("nameFilterOn", true)
                                .putString("customNames", text).apply();
                        updateNameFilterUi();
                        setInsertStatus("✅ " + names.size() + " nomes carregados do .txt. "
                                + "Filtro ligado: a próxima importação só traz esses canais.", OK);
                        log("Filtro de nomes: " + names.size() + " nomes carregados de arquivo .txt");
                    });
                } catch (Exception e) {
                    log("Filtro de nomes: ERRO ao ler .txt: " + e);
                    runOnUiThread(() -> setInsertStatus(
                            "Não consegui ler o .txt de nomes Motivo: " + e.getMessage(), ERR));
                }
            }).start();
            return;
        }
        if (rq == reqFile && rc == RESULT_OK && d != null) {
            setBusy(true, "Lendo o arquivo…");
            final ImportSession session = newImportSession();
            new Thread(() -> {
                try {
                    InputStream in = getContentResolver().openInputStream(d.getData());
                    if (in == null) throw new IOException("não consegui abrir o arquivo");
                    PushbackInputStream pb = new PushbackInputStream(new BufferedInputStream(in, 65536), 4);
                    byte[] magic = new byte[4]; int mn = pb.read(magic);
                    if (mn > 0) pb.unread(magic, 0, mn);
                    ParseResult r;
                    if (isZipMagic(magic)) {
                        log("Arquivo: ZIP detectado, importando todas as .m3u/.m3u8 de dentro");
                        r = parseZip(pb, "Lendo o ZIP", session);
                    } else {
                        r = parseStream(pb, Charset.forName("UTF-8"), "Lendo o arquivo", session);
                        if (r.hlsStream && r.extinf == 0) {
                            log("Arquivo: .m3u8 é stream HLS único (variantes=" + r.hlsVariants
                                    + ", segmentos=" + r.hlsSegments + ") sem endereço tocável — nada importado");
                            r.firstContent = "stream HLS único (.m3u8 de um canal só, sem link) — cola o link dele no campo de link";
                        }
                    }
                    log("Arquivo: " + r.bytes + " bytes lidos em fluxo");
                    logParse("arquivo", r, r.firstContent);
                    session.finish();
                    final ParseResult fr = r;
                    runOnUiThread(() -> { setBusy(false, null); finishImport(fr, session, fr.firstContent, "arquivo", false); });
                } catch (ImportCancelled e) {
                    session.finish();
                    log("Arquivo: importação cancelada; parcial mantido (" + session.parsed + " canais)");
                    runOnUiThread(() -> { setBusy(false, null); finishImport(new ParseResult(), session, "", "arquivo", true); });
                } catch (Exception e) {
                    session.finish();
                    session.logFilterSummary("arquivo (erro)");
                    log("Arquivo: ERRO " + e
                            + (session.parsed > 0 ? " (parcial de " + session.parsed + " canais mantido)" : ""));
                    runOnUiThread(() -> {
                        setBusy(false, null);
                        refresh();
                        setInsertStatus("Não consegui abrir o arquivo inteiro \nMotivo: " + e.getMessage()
                                + (session.parsed > 0
                                    ? "\n✅ " + session.novos + " canais novos já ficaram salvos." : ""), ERR);
                    });
                }
            }).start();
        }
    }

    // ---------- Atualização (método Constela: versao.json + apk.b64) ----------
    void checkUpdates(boolean manual) {
        if (manual) {
            if (updateBtn != null) { updateBtn.setEnabled(false); updateBtn.setText("Procurando…"); }
            if (headerUpdateBtn != null) { headerUpdateBtn.setEnabled(false); headerUpdateBtn.setText("…"); }
            toast("Procurando atualização…");
            if (updateStatus != null) updateStatus.setText("Procurando atualização…");
            log("Atualização: checagem manual pedida pelo usuário");
        }
        new Thread(() -> {
            try {
                // Cache-busting: raw.githubusercontent cacheia por minutos e já
                // mostrou versão velha (GitHub=1.3 com 1.4 instalada).
                HttpURLConnection c = (HttpURLConnection) new URL(
                        "https://raw.githubusercontent.com/megusand/lumetv/main/versao.json?t="
                        + System.currentTimeMillis()).openConnection();
                c.setUseCaches(false);
                c.setConnectTimeout(10000);
                c.setReadTimeout(10000);
                c.setRequestProperty("User-Agent", "LumeTV");
                c.setRequestProperty("Cache-Control", "no-cache");
                c.setRequestProperty("Pragma", "no-cache");
                String json = readAll(c.getInputStream(), 100000);
                Matcher vm = Pattern.compile("\"versionName\"\\s*:\\s*\"([0-9.]+)\"").matcher(json);
                Matcher cm = Pattern.compile("\"versionCode\"\\s*:\\s*([0-9]+)").matcher(json);
                Matcher um = Pattern.compile("\"apkB64Url\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
                Matcher nm = Pattern.compile("\"notes\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
                if (vm.find() && cm.find() && um.find()) {
                    String remote = vm.group(1), url = um.group(1);
                    int remoteCode = Integer.parseInt(cm.group(1));
                    String notes = nm.find() ? nm.group(1) : "";
                    log("Atualização: versão no GitHub=" + remote + " (code " + remoteCode
                            + "), instalada=" + VERSION + " (code " + VERSION_CODE + ")");
                    final String remoteF = remote, urlF = url, notesF = notes;
                    final int remoteCodeF = remoteCode;
                    runOnUiThread(() -> {
                        if (updateBtn != null) { updateBtn.setEnabled(true); updateBtn.setText("Procurar atualizações"); }
                        if (headerUpdateBtn != null) { headerUpdateBtn.setEnabled(true); headerUpdateBtn.setText("↻"); }
                        if (remoteCodeF > VERSION_CODE) {
                            if (updateStatus != null)
                                updateStatus.setText("Nova versão disponível: " + remoteF + " ✨");
                            new AlertDialog.Builder(this)
                                    .setTitle("Atualização disponível ✨")
                                    .setMessage("Versão " + remoteF + " do LumeTV (a tua é " + VERSION + ")."
                                            + (notesF.isEmpty() ? "" : "\n\n" + notesF)
                                            + "\n\nBaixar e instalar agora?")
                                    .setPositiveButton("Baixar e instalar", (d, w) -> downloadAndInstall(urlF))
                                    .setNegativeButton("Depois", null).show();
                        } else if (manual) {
                            if (updateStatus != null)
                                updateStatus.setText("✅ Você já está na versão mais nova (" + VERSION + ").");
                            toast("✅ LumeTV atualizado (" + VERSION + ")");
                        } else if (updateStatus != null) {
                            updateStatus.setText("Versão instalada: " + VERSION + " (atualizado ✅)");
                        }
                    });
                } else if (manual) {
                    runOnUiThread(() -> {
                        if (updateBtn != null) { updateBtn.setEnabled(true); updateBtn.setText("Procurar atualizações"); }
                        if (headerUpdateBtn != null) { headerUpdateBtn.setEnabled(true); headerUpdateBtn.setText("↻"); }
                        if (updateStatus != null) updateStatus.setText("Não consegui ler a versão no GitHub Tenta de novo.");
                    });
                    log("Atualização: versao.json sem campos esperados");
                }
            } catch (Exception e) {
                log("Atualização: não consegui conferir (" + e.getMessage() + ")");
                if (manual) runOnUiThread(() -> {
                    if (updateBtn != null) { updateBtn.setEnabled(true); updateBtn.setText("Procurar atualizações"); }
                        if (headerUpdateBtn != null) { headerUpdateBtn.setEnabled(true); headerUpdateBtn.setText("↻"); }
                    if (updateStatus != null)
                        updateStatus.setText("Erro ao procurar atualização Confere a internet e tenta de novo.");
                    toast("Erro ao procurar atualização ");
                });
            }
        }).start();
    }

    void downloadAndInstall(String url) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this).setTitle("Permitir instalação")
                    .setMessage("Para atualizar, o Android pede permissão para este app instalar atualizações. "
                            + "Toque em Permitir na próxima tela e depois abra o app de novo.")
                    .setPositiveButton("Abrir permissão", (d, w) -> startActivity(new Intent(
                            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("Cancelar", null).show();
            return;
        }
        toast("Baixando atualização…");
        log("Atualização: baixando APK");
        new Thread(() -> {
            try {
                String bust = url + (url.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis();
                HttpURLConnection c = (HttpURLConnection) new URL(bust).openConnection();
                c.setUseCaches(false);
                c.setRequestProperty("Cache-Control", "no-cache");
                c.setRequestProperty("Pragma", "no-cache");
                c.setConnectTimeout(15000);
                c.setReadTimeout(60000);
                String b64 = readAll(c.getInputStream(), 60 * 1024 * 1024);
                byte[] apk = android.util.Base64.decode(
                        b64.replaceAll("\\s+", ""), android.util.Base64.DEFAULT);
                File dir = new File(getCacheDir(), "updates");
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, "lumetv-atualizacao.apk");
                try (FileOutputStream out = new FileOutputStream(f)) { out.write(apk); }
                log("Atualização: APK baixado (" + apk.length + " bytes), abrindo instalador");
                runOnUiThread(() -> {
                    Intent i = new Intent(Intent.ACTION_VIEW);
                    i.setDataAndType(Uri.parse("content://" + getPackageName() + ".files/atualizacao.apk"),
                            "application/vnd.android.package-archive");
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                });
            } catch (Exception e) {
                log("Atualização: ERRO " + e);
                runOnUiThread(() -> toast("Não consegui baixar a atualização. Confira a internet e tente de novo."));
            }
        }).start();
    }

    // ---------- v3.13 pôsteres/fileiras ----------
    LinearLayout posterRow(String title) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView t = tv(title, 18, TEXT);
        t.setTypeface(null, Typeface.BOLD);
        t.setLetterSpacing(-0.01f);
        t.setPadding(0, dp(16), 0, dp(6));
        t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(t);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(this);
        strip.addView(tv("Carregando…", 13, MUTED));
        hs.addView(strip);
        box.addView(hs);
        box.setTag(strip);
        return box;
    }

    View posterCard(String name, String poster, String meta, View.OnClickListener click) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        FrameLayout art = new FrameLayout(this);
        art.setBackground(rounded(SURFACE2, CORNER_DP));
        art.setClipToOutline(true);
        TextView letter = tv(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT),
                44, ACCENT);
        letter.setTypeface(null, Typeface.BOLD);
        letter.setGravity(Gravity.CENTER);
        art.addView(letter, new FrameLayout.LayoutParams(-1, -1));
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(img, new FrameLayout.LayoutParams(-1, -1));
        card.addView(art, lp(dp(POSTER_W_DP), dp(POSTER_W_DP * 3 / 2)));
        TextView n = tv(name, BASE_FONT_SP, TEXT);
        n.setTypeface(null, Typeface.BOLD);
        n.setPadding(0, dp(6), 0, 0);
        n.setMaxLines(2); n.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(n, lp(dp(POSTER_W_DP), -2));
        if (meta != null && !meta.isEmpty()) {
            TextView m = tv(meta, 12, MUTED);
            m.setPadding(0, dp(1), 0, 0);
            m.setSingleLine(true); m.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(m, lp(dp(POSTER_W_DP), -2));
        }
        LinearLayout.LayoutParams cp = lp(dp(POSTER_W_DP), -2);
        cp.rightMargin = dp(SPACE_DP);
        card.setLayoutParams(cp);
        card.setOnClickListener(click);
        loadLogo(img, letter, poster);
        return card;
    }

    // ---------- v3.21 redesign aprovado na prévia (guia estilo TV) ----------
    // Grade de horários (canais x horas) com linha do "agora", prévia
    // tocando ao escolher canal na grade e detalhe de filme/série.
    // Conceito inspirado no OpenTV (GPL-3.0); implementação original,
    // identidade preto/branco/vermelho aprovada no Estúdio.
    boolean guideGridMode = false;
    LinearLayout guideToggleRow, guideBox;
    Button guideListBtn, guideGridBtn;
    long guideBuiltAt = 0; String guideSig = "";

    void syncGuideToggle() {
        if (guideToggleRow == null) return;
        boolean live = selType == 0 && seriesKey == null;
        guideToggleRow.setVisibility(live ? View.VISIBLE : View.GONE);
        if (!live && guideBox != null) guideBox.setVisibility(View.GONE);
        if (guideListBtn != null) {
            chipStyle(guideListBtn, !guideGridMode);
            chipStyle(guideGridBtn, guideGridMode);
        }
    }

    /** Monta a grade: até 60 canais do filtro atual, janela agora-30min
     *  até +3h, blocos proporcionais à duração, linha vermelha do agora.
     *  Sem EPG, explica e volta pra lista (nada de grade vazia fingida). */
    void buildGuideGrid() {
        if (guideBox == null) return;
        guideBox.removeAllViews();
        if (epgRowCount() == 0) {
            TextView t = tv("Sem guia de programação ainda.\n"
                    + "Cola o link do guia (XMLTV) em Configurações → Guia de programação, "
                    + "ou importa uma lista que traga o guia no cabeçalho. "
                    + "Enquanto isso, a lista mostra os canais normalmente.", 15, MUTED);
            t.setPadding(dp(4), dp(16), dp(4), dp(16));
            guideBox.addView(t);
            Button go = btn("Configurar guia", true);
            go.setOnClickListener(v -> goNav(4));
            guideBox.addView(go, lpM(-1, dp(48), 8));
            return;
        }
        final long now = System.currentTimeMillis();
        final long winStart = now - 30L * 60 * 1000;
        final long winEnd = now + 3L * 60 * 60 * 1000;
        final float pxPerMin = dp(3); // 3dp por minuto: 3h30 = 630dp de grade
        TextView loading = tv("Montando a grade…", 14, MUTED);
        guideBox.addView(loading);
        new Thread(() -> {
            List<Ch> chans = queryChannels(currentWhere(), 60, 0, true);
            // programas da janela por chave do canal
            Map<String, List<Object[]>> progs = new HashMap<>();
            try (Cursor cur = db.rawQuery(
                    "SELECT key,title,start_ms,stop_ms FROM epg "
                    + "WHERE stop_ms>? AND start_ms<? ORDER BY key,start_ms",
                    new String[]{String.valueOf(winStart), String.valueOf(winEnd)})) {
                while (cur.moveToNext()) {
                    progs.computeIfAbsent(cur.getString(0), k -> new ArrayList<>())
                            .add(new Object[]{cur.getString(1), cur.getLong(2), cur.getLong(3)});
                }
            } catch (Exception e) { log("Guia grade: " + e); }
            runOnUiThread(() -> {
                if (!guideGridMode || selType != 0) return;
                guideBox.removeAllViews();
                int nameW = dp(118);
                int gridW = (int) ((winEnd - winStart) / 60000f * pxPerMin);
                // cabeçalho de horas
                LinearLayout head = new LinearLayout(this);
                TextView corner = tv("Agora " + epgClock(now), 12, ACCENT_SOFT);
                corner.setTypeface(null, Typeface.BOLD);
                corner.setGravity(Gravity.CENTER_VERTICAL);
                head.addView(corner, lp(nameW, dp(28)));
                FrameLayout headGrid = new FrameLayout(this);
                for (long t = (winStart / 3600000L + 1) * 3600000L; t < winEnd; t += 3600000L) {
                    TextView h = tv(epgClock(t), 12, MUTED);
                    FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-2, dp(28));
                    hp.leftMargin = (int) ((t - winStart) / 60000f * pxPerMin);
                    headGrid.addView(h, hp);
                }
                head.addView(headGrid, lp(gridW, dp(28)));
                HorizontalScrollView hsv = new HorizontalScrollView(this);
                hsv.setHorizontalScrollBarEnabled(true);
                LinearLayout table = new LinearLayout(this);
                table.setOrientation(LinearLayout.VERTICAL);
                table.addView(head);
                int withProg = 0;
                for (Ch c : chans) {
                    List<Object[]> ps = null;
                    for (String k : new String[]{epgKey(c.tvgId), epgKey(c.name),
                            epgKey(displayName(c))}) {
                        if (!k.isEmpty() && progs.containsKey(k)) { ps = progs.get(k); break; }
                    }
                    LinearLayout row = new LinearLayout(this);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(0, dp(2), 0, dp(2));
                    TextView nm = tv(displayName(c), 13, TEXT);
                    nm.setTypeface(null, Typeface.BOLD);
                    nm.setMaxLines(2);
                    nm.setEllipsize(TextUtils.TruncateAt.END);
                    nm.setPadding(dp(6), dp(6), dp(6), dp(6));
                    nm.setBackground(rounded(SURFACE, 8));
                    nm.setContentDescription("Assistir " + displayName(c));
                    final Ch fc = c;
                    nm.setOnClickListener(v -> play(fc));
                    row.addView(nm, lp(nameW, dp(52)));
                    FrameLayout grid = new FrameLayout(this);
                    grid.setBackgroundColor(SURFACE);
                    if (ps != null && !ps.isEmpty()) {
                        withProg++;
                        for (Object[] pr : ps) {
                            long st = Math.max(winStart, (Long) pr[1]);
                            long en = Math.min(winEnd, (Long) pr[2]);
                            if (en <= st) continue;
                            boolean onAir = now >= (Long) pr[1] && now < (Long) pr[2];
                            TextView blk = tv(epgClock((Long) pr[1]) + " " + pr[0],
                                    12, onAir ? TEXT : MUTED);
                            blk.setMaxLines(2);
                            blk.setEllipsize(TextUtils.TruncateAt.END);
                            blk.setPadding(dp(6), dp(4), dp(6), dp(4));
                            GradientDrawable bg = rounded(onAir ? SURFACE2 : BG, 8);
                            bg.setStroke(dp(1), onAir ? ACCENT : SURFACE2);
                            blk.setBackground(bg);
                            final String title = (String) pr[0];
                            final long pst = (Long) pr[1], pen = (Long) pr[2];
                            blk.setOnClickListener(v -> showProgramDetail(fc, title, pst, pen));
                            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                                    Math.max(dp(36), (int) ((en - st) / 60000f * pxPerMin) - dp(3)),
                                    dp(48));
                            bp.leftMargin = (int) ((st - winStart) / 60000f * pxPerMin);
                            bp.topMargin = dp(2);
                            grid.addView(blk, bp);
                        }
                    } else {
                        TextView none = tv("sem guia pra este canal", 12, MUTED);
                        none.setPadding(dp(8), dp(14), 0, 0);
                        grid.addView(none);
                    }
                    // linha do agora
                    View nowLine = new View(this);
                    nowLine.setBackgroundColor(ACCENT);
                    FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(dp(2), dp(52));
                    nlp.leftMargin = (int) ((now - winStart) / 60000f * pxPerMin);
                    grid.addView(nowLine, nlp);
                    row.addView(grid, lp(gridW, dp(52)));
                    table.addView(row);
                }
                hsv.addView(table);
                guideBox.addView(hsv, lpW(-1, 0, 1));
                guideBox.addView(tv(withProg + " de " + chans.size()
                        + " canais com guia nesta tela • toca no canal pra assistir, "
                        + "no programa pra ver detalhes", 12, MUTED));
                // rola pra deixar o "agora" visível
                hsv.post(() -> hsv.scrollTo(Math.max(0,
                        (int) ((now - winStart) / 60000f * pxPerMin) - dp(60)), 0));
                log("Guia grade: " + chans.size() + " canais, " + withProg + " com programas");
            });
        }).start();
    }

    void showProgramDetail(Ch c, String title, long start, long stop) {
        long now = System.currentTimeMillis();
        String when = epgClock(start) + "–" + epgClock(stop)
                + (now >= start && now < stop ? "  •  no ar agora"
                        : start > now ? "  •  começa em "
                                + Math.max(1, (start - now) / 60000) + " min" : "  •  já passou");
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(displayName(c) + "\n" + when)
                .setPositiveButton("▶ Assistir canal", (d, w) -> play(c))
                .setNegativeButton("Fechar", null)
                .show();
    }

    /** Detalhe de filme/série (prévia aprovada): capa, meta, assistir,
     *  minha lista e episódios quando é série. Sem sinopse inventada:
     *  a lista M3U não traz sinopse, então nada de texto falso. */
    void showDetail(Ch c) {
        classifyInto(c);
        attachEpg(java.util.Collections.singletonList(c));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        FrameLayout art = new FrameLayout(this);
        art.setBackground(rounded(SURFACE2, CORNER_DP));
        art.setClipToOutline(true);
        TextView letter = tv(displayName(c).isEmpty() ? "?"
                : displayName(c).substring(0, 1).toUpperCase(Locale.ROOT), 56, ACCENT);
        letter.setTypeface(null, Typeface.BOLD);
        letter.setGravity(Gravity.CENTER);
        art.addView(letter, new FrameLayout.LayoutParams(-1, -1));
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(img, new FrameLayout.LayoutParams(-1, -1));
        box.addView(art, lp(-1, dp(210)));
        loadLogo(img, letter, c.logo);
        TextView meta = tv(typeLabel(c.type)
                + (c.group != null && !c.group.isEmpty() ? "  •  " + c.group : "")
                + (c.variants > 1 ? "  •  " + c.variants
                        + (c.type == TYPE_SERIES ? " episódios" : " fontes") : "")
                + (c.progPos > 10000 && c.progDur > 0
                        ? "\nContinuar em " + fmtTime(c.progPos) + " de " + fmtTime(c.progDur) : "")
                + (!c.epgNow.isEmpty() ? "\nAgora: " + c.epgNow : ""), 14, MUTED);
        meta.setPadding(0, dp(12), 0, 0);
        box.addView(meta);
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(displayName(c))
                .setView(box)
                .setPositiveButton(c.type == TYPE_SERIES ? "Ver episódios" : "▶ Assistir",
                        (d, w) -> {
                            if (c.type == TYPE_SERIES) {
                                seriesKey = c.baseKey; seriesName = displayName(c);
                                selType = 2; navDest = 1;
                                show(pageChannels); syncChips(); refresh();
                            } else play(c);
                        })
                .setNeutralButton(c.fav ? "★ Na Minha Lista" : "☆ Minha Lista", (d, w) -> {
                    toggleFav(c);
                    toast(c.fav ? "Na Minha Lista: " + displayName(c)
                            : "Removido da Minha Lista");
                    refresh(); refreshHomeRows(true);
                })
                .setNegativeButton("Fechar", null)
                .create();
        dlg.show();
    }

    void refreshHomeRows(boolean force) {
        if (homeRows == null || db == null) return;
        long now = System.currentTimeMillis();
        if (!force && now - homeRowsAt < 30000) return;
        homeRowsAt = now;
        new Thread(() -> {
            List<Object[]> rows = new ArrayList<>(); // {titulo, List<Ch>}
            try {
                rows.add(new Object[]{"Continuar assistindo", queryHome(
                        "SELECT c.name,c.grp,c.url,c.logo,c.type FROM progress p "
                        + "JOIN channels c ON c.url=p.url WHERE p.pos>10000 "
                        + "ORDER BY p.ts DESC LIMIT 20")});
                rows.add(new Object[]{"Filmes", queryHome(
                        "SELECT name,grp,url,logo,type FROM channels WHERE type=1 "
                        + "GROUP BY base_key LIMIT 24")});
                rows.add(new Object[]{"Séries", queryHome(
                        "SELECT name,grp,url,logo,type FROM channels WHERE type=2 "
                        + "GROUP BY base_key LIMIT 24")});
                rows.add(new Object[]{"Ao vivo no Brasil", queryHome(
                        "SELECT name,grp,url,logo,type FROM channels "
                        + "WHERE type=0 AND is_br=1 GROUP BY base_key LIMIT 24")});
                rows.add(new Object[]{"Minha Lista", queryHome(
                        "SELECT c.name,c.grp,c.url,c.logo,c.type FROM favorites f "
                        + "JOIN channels c ON c.url=f.url LIMIT 24")});
            } catch (Exception e) { log("Home fileiras: " + e); }
            runOnUiThread(() -> {
                if (homeRows == null) return;
                homeRows.removeAllViews();
                boolean any = false;
                for (Object[] r : rows) {
                    @SuppressWarnings("unchecked")
                    List<Ch> items = (List<Ch>) r[1];
                    if (items.isEmpty()) continue;
                    any = true;
                    LinearLayout rowBox = posterRow((String) r[0]);
                    LinearLayout strip = (LinearLayout) rowBox.getTag();
                    strip.removeAllViews();
                    for (Ch c : items) {
                        View card = posterCard(displayName(c), c.logo,
                                c.group, v -> {
                                    if (c.type == TYPE_LIVE) play(c);
                                    else showDetail(c);
                                });
                        strip.addView(card);
                    }
                    homeRows.addView(rowBox);
                }
                if (!any) homeRows.addView(tv(
                        "Importa tua lista em Configurações e os pôsteres aparecem aqui.",
                        14, MUTED));
            });
        }).start();
    }

    // ---------- v3.18 EPG (XMLTV) ----------
    // Implementação original do LumeTV. A ideia (guia XMLTV com
    // agora/a seguir na lista ao vivo) foi inspirada no StreamVault
    // (Davidona/StreamVault-IPTV) — sem copiar código, asset ou marca;
    // a licença dele é source-available não-comercial, não MIT.
    static String epgKey(String t) { return NameFilter.normalizeName(t == null ? "" : t); }
    static String epgClock(long ms) {
        return ms <= 0 ? "" : new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date(ms));
    }
    long epgRowCount() {
        if (epgCount < 0) {
            try { epgCount = dbCount("SELECT COUNT(*) FROM epg", null); }
            catch (Exception e) { epgCount = 0; }
        }
        return epgCount;
    }
    void updateEpgUi() {
        if (epgStatus == null) return;
        long at = prefs.getLong("epgUpdatedAt", 0);
        String when = at == 0 ? "nunca" : new SimpleDateFormat("dd/MM HH:mm", Locale.ROOT)
                .format(new Date(at));
        epgStatus.setText(refreshingEpg ? "Baixando e lendo o guia…"
                : prefs.getString("epgUrl", "").isEmpty()
                        ? "Sem guia configurado. Os canais mostram só nome/grupo."
                        : "Guia configurado. Última atualização: " + when
                                + ". Atualiza sozinho 1x/dia ao abrir.");
        if (epgRefreshBtn != null) {
            epgRefreshBtn.setEnabled(!refreshingEpg);
            epgRefreshBtn.setText(refreshingEpg ? "Atualizando guia…" : "Salvar e atualizar guia");
        }
    }
    void maybeAutoRefreshEpg() {
        if (prefs.getString("epgUrl", "").isEmpty()) return;
        long last = prefs.getLong("epgUpdatedAt", 0);
        if (System.currentTimeMillis() - last < 12L * 60 * 60 * 1000) return;
        log("EPG: atualização automática (guia com mais de 12h)");
        refreshEpg(false);
    }
    void refreshEpg(boolean manual) {
        String url = prefs.getString("epgUrl", "").trim();
        if (url.isEmpty()) { if (manual) toast("Cola o link do guia primeiro"); return; }
        if (refreshingEpg) { if (manual) toast("Já estou atualizando o guia…"); return; }
        if (!url.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) url = "https://" + url;
        final String u = url;
        refreshingEpg = true; updateEpgUi();
        log("EPG: baixando guia " + maskUrl(u));
        new Thread(() -> {
            String result; boolean ok = false;
            try {
                int n = downloadAndStoreEpg(u);
                prefs.edit().putLong("epgUpdatedAt", System.currentTimeMillis()).apply();
                epgCount = -1;
                result = "✅ Guia atualizado: " + n + " programa(s) de hoje/amanhã guardados.";
                ok = true;
                log("EPG: " + result);
            } catch (Exception e) {
                result = "Não consegui ler o guia: " + humanError(e)
                        + " (o guia anterior, se tinha, ficou).";
                log("EPG: ERRO " + e);
            }
            final String rf = result; final boolean okF = ok;
            runOnUiThread(() -> {
                refreshingEpg = false; updateEpgUi();
                if (manual || okF) setInsertStatus(rf, okF ? OK : ERR);
                if (okF) { pageCache.clear(); refresh(); refreshHomeRows(true); }
            });
        }).start();
    }
    int downloadAndStoreEpg(String url) throws Exception {
        HttpURLConnection conn = null;
        InputStream raw = null;
        String cur = url;
        for (int hop = 0; hop < 6; hop++) {
            conn = (HttpURLConnection) new URL(cur).openConnection();
            conn.setConnectTimeout(15000); conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "LumeTV v" + VERSION);
            conn.setRequestProperty("Accept-Encoding", "gzip");
            int code = conn.getResponseCode();
            if (code >= 300 && code < 400 && conn.getHeaderField("Location") != null) {
                cur = new URL(new URL(cur), conn.getHeaderField("Location")).toString();
                conn.disconnect(); conn = null; continue;
            }
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code + " no guia");
            raw = conn.getInputStream();
            break;
        }
        if (raw == null) throw new IOException("redirecionamentos demais no guia");
        BufferedInputStream bis = new BufferedInputStream(raw, 65536);
        bis.mark(2);
        int b1 = bis.read(), b2 = bis.read();
        bis.reset();
        InputStream in = (b1 == 0x1f && b2 == 0x8b) ? new GZIPInputStream(bis) : bis;
        try { return parseXmltv(in); }
        finally { try { in.close(); } catch (Exception ignored) {}
                  if (conn != null) conn.disconnect(); }
    }
    static long parseXmltvTime(String t) {
        if (t == null) return 0;
        String v = t.trim();
        String[] fmts = {"yyyyMMddHHmmss Z", "yyyyMMddHHmmssZ", "yyyyMMddHHmmss", "yyyyMMddHHmm"};
        for (String f : fmts) {
            try {
                SimpleDateFormat sdf = new SimpleDateFormat(f, Locale.ROOT);
                sdf.setLenient(false);
                return sdf.parse(v).getTime();
            } catch (Exception ignored) {}
        }
        return 0;
    }
    int parseXmltv(InputStream in) throws Exception {
        long now = System.currentTimeMillis();
        long from = now - 3L * 60 * 60 * 1000, to = now + 48L * 60 * 60 * 1000;
        Map<String, List<String>> channelKeys = new HashMap<>();
        db.execSQL("DROP TABLE IF EXISTS epg_stage");
        db.execSQL("CREATE TABLE epg_stage(key TEXT, title TEXT, start_ms INTEGER, stop_ms INTEGER)");
        SQLiteStatement ins = db.compileStatement(
                "INSERT INTO epg_stage(key,title,start_ms,stop_ms) VALUES(?,?,?,?)");
        int kept = 0, seen = 0, batch = 0;
        boolean inTx = false;
        try {
            XmlPullParser x = Xml.newPullParser();
            x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            x.setInput(in, null);
            String curChannelId = null, curProgChannel = null, curTitle = null;
            long curStart = 0, curStop = 0;
            boolean inChannel = false, inProgramme = false, inTitle = false, inDisplay = false;
            int ev = x.getEventType();
            while (ev != XmlPullParser.END_DOCUMENT) {
                String tag = x.getName();
                if (ev == XmlPullParser.START_TAG && tag != null) {
                    if (tag.equalsIgnoreCase("channel")) {
                        inChannel = true; curChannelId = x.getAttributeValue(null, "id");
                    } else if (tag.equalsIgnoreCase("display-name") && inChannel) inDisplay = true;
                    else if (tag.equalsIgnoreCase("programme")) {
                        inProgramme = true; curTitle = null;
                        curProgChannel = x.getAttributeValue(null, "channel");
                        curStart = parseXmltvTime(x.getAttributeValue(null, "start"));
                        curStop = parseXmltvTime(x.getAttributeValue(null, "stop"));
                        if (curStop <= curStart) curStop = curStart + 60L * 60 * 1000;
                    } else if (tag.equalsIgnoreCase("title") && inProgramme) inTitle = true;
                } else if (ev == XmlPullParser.TEXT) {
                    String txt = x.getText() == null ? "" : x.getText().trim();
                    if (inDisplay && curChannelId != null && !txt.isEmpty()) {
                        List<String> keys = channelKeys.computeIfAbsent(
                                curChannelId, k -> new ArrayList<>());
                        String k1 = epgKey(curChannelId), k2 = epgKey(txt);
                        if (!k1.isEmpty() && !keys.contains(k1)) keys.add(k1);
                        if (!k2.isEmpty() && !keys.contains(k2)) keys.add(k2);
                    } else if (inTitle && !txt.isEmpty()) {
                        curTitle = curTitle == null ? txt : curTitle + " " + txt;
                    }
                } else if (ev == XmlPullParser.END_TAG && tag != null) {
                    if (tag.equalsIgnoreCase("display-name")) inDisplay = false;
                    else if (tag.equalsIgnoreCase("channel")) { inChannel = false; curChannelId = null; }
                    else if (tag.equalsIgnoreCase("title")) inTitle = false;
                    else if (tag.equalsIgnoreCase("programme")) {
                        inProgramme = false; seen++;
                        if (curProgChannel != null && curTitle != null && !curTitle.isEmpty()
                                && curStart > 0 && curStop > from && curStart < to
                                && kept < 300000) {
                            List<String> keys = channelKeys.get(curProgChannel);
                            if (keys == null || keys.isEmpty()) {
                                keys = new ArrayList<>();
                                String k = epgKey(curProgChannel);
                                if (!k.isEmpty()) keys.add(k);
                            }
                            if (!inTx) { db.beginTransaction(); inTx = true; }
                            for (String k : keys) {
                                ins.clearBindings();
                                ins.bindString(1, k);
                                ins.bindString(2, curTitle);
                                ins.bindLong(3, curStart);
                                ins.bindLong(4, curStop);
                                ins.executeInsert();
                            }
                            kept++;
                            if (++batch >= 2000) {
                                db.setTransactionSuccessful(); db.endTransaction();
                                inTx = false; batch = 0;
                            }
                        }
                    }
                }
                ev = x.next();
            }
            if (inTx) { db.setTransactionSuccessful(); db.endTransaction(); inTx = false; }
            if (kept == 0) throw new IOException("guia sem programas de hoje/amanhã ("
                    + seen + " lidos) — confere o link");
            db.beginTransaction();
            try {
                db.delete("epg", null, null);
                db.execSQL("INSERT INTO epg(key,title,start_ms,stop_ms) "
                        + "SELECT key,title,start_ms,stop_ms FROM epg_stage");
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
            return kept;
        } finally {
            if (inTx) { try { db.endTransaction(); } catch (Exception ignored) {} }
            try { ins.close(); } catch (Exception ignored) {}
            try { db.execSQL("DROP TABLE IF EXISTS epg_stage"); } catch (Exception ignored) {}
        }
    }
    /** Preenche agora/a seguir dos canais ao vivo da página (índice por chave). */
    void attachEpg(List<Ch> items) {
        if (items == null || items.isEmpty() || db == null) return;
        try { if (epgRowCount() == 0) return; } catch (Exception e) { return; }
        long now = System.currentTimeMillis();
        Map<String, String[]> cache = new HashMap<>();
        for (Ch c : items) {
            if (c.type != TYPE_LIVE) continue;
            Set<String> keys = new LinkedHashSet<>();
            String k1 = epgKey(c.tvgId); if (!k1.isEmpty()) keys.add(k1);
            if (c.baseKey != null && !c.baseKey.isEmpty()) keys.add(c.baseKey);
            String k3 = epgKey(displayName(c)); if (!k3.isEmpty()) keys.add(k3);
            if (keys.isEmpty()) continue;
            String cacheKey = String.join("|", keys);
            String[] hit = cache.get(cacheKey);
            if (hit == null) {
                hit = new String[]{"", "", "0", "0", "0"};
                StringBuilder qs = new StringBuilder();
                List<String> args = new ArrayList<>();
                for (String k : keys) { if (qs.length() > 0) qs.append(","); qs.append("?"); args.add(k); }
                args.add(String.valueOf(now));
                try (Cursor cur = db.rawQuery(
                        "SELECT title,start_ms,stop_ms FROM epg WHERE key IN (" + qs
                        + ") AND stop_ms>? ORDER BY start_ms LIMIT 6",
                        args.toArray(new String[0]))) {
                    while (cur.moveToNext()) {
                        long st = cur.getLong(1), sp = cur.getLong(2);
                        if (st <= now && now < sp && hit[0].isEmpty()) {
                            hit[0] = cur.getString(0); hit[2] = String.valueOf(st);
                            hit[3] = String.valueOf(sp);
                        } else if (st > now && hit[1].isEmpty()
                                && !cur.getString(0).equals(hit[0])) {
                            hit[1] = cur.getString(0); hit[4] = String.valueOf(st);
                        }
                        if (!hit[0].isEmpty() && !hit[1].isEmpty()) break;
                    }
                } catch (Exception ignored) {}
                cache.put(cacheKey, hit);
            }
            c.epgNow = hit[0]; c.epgNext = hit[1];
            c.epgStart = Long.parseLong(hit[2]); c.epgStop = Long.parseLong(hit[3]);
            c.epgNextStart = Long.parseLong(hit[4]);
        }
    }

    List<Ch> queryHome(String sql) {
        List<Ch> out = new ArrayList<>();
        try (Cursor cur = db.rawQuery(sql, null)) {
            while (cur.moveToNext()) {
                Ch c = new Ch(cur.getString(0), cur.getString(1), cur.getString(2));
                c.logo = cur.getString(3) == null ? "" : cur.getString(3);
                c.type = cur.getInt(4);
                out.add(c);
            }
        } catch (Exception ignored) {}
        return out;
    }
}
