package br.gus.playerm3u;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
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
import androidx.media3.ui.CaptionStyleCompat;
import androidx.media3.ui.SubtitleView;

/**
 * LumeTV v1.8.2 — player M3U pessoal, foco em legenda.
 * Redesign: navy profundo + lima, cards com logo, saúde do canal visível.
 * Sem lista embutida: os links são do usuário e ficam só no aparelho.
 * Interface e estados seguem design_interface_aprendizado.py (checklist LumeTV).
 */
public class MainActivity extends Activity {
    static final String VERSION = "1.8.2";
    static final int VERSION_CODE = 11;

    // Paleta v1.6: navy profundo + lima (inspiração: apps de TV polidos,
    // sem copiar marca/asset de ninguém). Lima só no que importa: ação,
    // seleção e sinal bom. Texto sobre lima é escuro (contraste).
    static final int BG = Color.rgb(5, 10, 20);
    static final int SURFACE = Color.rgb(13, 24, 43);
    static final int SURFACE2 = Color.rgb(21, 37, 62);
    static final int ACCENT = Color.rgb(163, 230, 53);
    static final int ACCENT_SOFT = Color.rgb(190, 242, 100);
    static final int ON_ACCENT = Color.rgb(10, 20, 5);
    static final int TEXT = Color.WHITE;
    static final int MUTED = Color.rgb(148, 170, 200);
    static final int OK = Color.rgb(74, 222, 128);
    static final int ERR = Color.rgb(248, 113, 113);
    static final int WARN = Color.rgb(251, 191, 36);

    static class Ch {
        String name, group, url, lang = "", country = "", logo = "", searchKey = "";
        int health = 0; // 0=não testado, 1=com sinal, 2=sem sinal
        long healthTs = 0;
        Ch(String n, String g, String u) { name = n; group = g; url = u; }
        void refreshKey() {
            searchKey = norm(name + " " + group + " " + lang + " " + country);
        }
        static String norm(String t) {
            if (t == null) return "";
            String n = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD)
                    .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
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
            return l.matches(".*[\\(\\[\\s]br[\\)\\]\\s].*");
        }
    }

    static class ParseResult {
        List<Ch> channels = new ArrayList<>();
        int lines, extinf, urls, skipped, groups, duplicates, hlsVariants, hlsSegments;
        boolean hlsStream;
        long bytes;
        String firstContent = "";
    }

    List<Ch> channels = new ArrayList<>(), shown = new ArrayList<>();
    String group = "Todos";
    boolean favOnly = false;
    boolean brOnly = false;
    boolean signalOnly = false;
    volatile boolean testing = false;
    final Map<String, Bitmap> logoCache = Collections.synchronizedMap(new HashMap<>());
    final java.util.concurrent.ExecutorService logoPool =
            java.util.concurrent.Executors.newFixedThreadPool(4);
    String groupBarSignature = "";
    BaseAdapter channelAdapter;
    SharedPreferences prefs;
    Set<String> favs;

    LinearLayout root, content, pageChannels, pageInsert, pagePlayer, pageLogs;
    Button tabPlayer, tabChannels, tabInsert, tabLogs;
    ListView list;
    EditText search, urlIn, pasteIn;
    TextView status, nowPlaying, caption, insertStatus, channelsHeader, emptyText, logView;
    Button headerUpdateBtn, emptyBtn, favBtn, brBtn, allBtn, signalBtn, testBtn, fetchBtn, resumeBtn, retryBtn, replaceBtn, playPauseBtn, updateBtn, removeBadBtn;
    CheckBox autoRemoveBox;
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
        b.setTextSize(15);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setIncludeFontPadding(false);
        b.setTextColor(primary ? ON_ACCENT : TEXT);
        b.setTypeface(null, primary ? Typeface.BOLD : Typeface.NORMAL);
        b.setAllCaps(false);
        b.setBackground(rounded(primary ? ACCENT : SURFACE2, 999));
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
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
        e.setHintTextColor(Color.rgb(110, 130, 160));
        e.setTextColor(TEXT);
        e.setTextSize(17);
        e.setBackground(rounded(SURFACE, 14));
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
        favs = new HashSet<>(prefs.getStringSet("favs", new HashSet<>()));
        capSize = prefs.getFloat("capSize", 22);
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
        root.setPadding(dp(10), dp(6), dp(10), dp(4));
        setContentView(root);

        // Header compacto (fonte grande do sistema não pode comer a tela)
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView mark = tv("▶", 15, ON_ACCENT);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(rounded(ACCENT, 8));
        mark.setPadding(dp(8), dp(2), dp(8), dp(2));
        header.addView(mark);
        TextView title = tv("  LumeTV", 20, TEXT);
        title.setTypeface(null, Typeface.BOLD);
        title.setSingleLine(true);
        header.addView(title);
        TextView ver = tv("  v" + VERSION, 12, ACCENT_SOFT);
        ver.setSingleLine(true);
        header.addView(ver);
        View spacer = new View(this);
        header.addView(spacer, lpW(0, 1, 1));
        headerUpdateBtn = btn("🔄", false);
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
        tabs.setPadding(0, dp(4), 0, dp(2));
        tabPlayer = btn("▶ Assistir", false);
        tabChannels = btn("📺 Canais", false);
        tabInsert = btn("＋ Lista", false);
        tabLogs = btn("🧾 Logs", false);
        Button[] allTabs = {tabPlayer, tabChannels, tabInsert, tabLogs};
        for (int i = 0; i < allTabs.length; i++) {
            allTabs[i].setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 12); allTabs[i].setEllipsize(null);
            allTabs[i].setPadding(dp(2), dp(2), dp(2), dp(2));
            allTabs[i].setMinHeight(dp(48));
            LinearLayout.LayoutParams p = lpW(0, dp(48), 1);
            if (i < allTabs.length - 1) p.rightMargin = dp(6);
            tabs.addView(allTabs[i], p);
        }
        root.addView(tabs);
        tabPlayer.setOnClickListener(v -> show(pagePlayer));
        tabChannels.setOnClickListener(v -> show(pageChannels));
        tabInsert.setOnClickListener(v -> show(pageInsert));
        tabLogs.setOnClickListener(v -> { show(pageLogs); logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN)); });

        log("LumeTV v" + VERSION + " aberto (Android " + Build.VERSION.RELEASE + ")");
        loadSaved();
        loadHealth();
        logFilterCounts("abertura");
        show(channels.isEmpty() ? pageInsert : pageChannels);
        refresh();
        checkUpdates(false);
    }

    void show(View p) {
        pagePlayer.setVisibility(p == pagePlayer ? View.VISIBLE : View.GONE);
        pageChannels.setVisibility(p == pageChannels ? View.VISIBLE : View.GONE);
        insertScroll.setVisibility(p == pageInsert ? View.VISIBLE : View.GONE);
        pageLogs.setVisibility(p == pageLogs ? View.VISIBLE : View.GONE);
        Button[] tabs = {tabPlayer, tabChannels, tabInsert, tabLogs};
        View[] pages = {pagePlayer, pageChannels, pageInsert, pageLogs};
        for (int i = 0; i < tabs.length; i++) {
            boolean sel = p == pages[i];
            tabs[i].setBackground(rounded(sel ? ACCENT : SURFACE2, 999));
            tabs[i].setTextColor(sel ? ON_ACCENT : TEXT);
            tabs[i].setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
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
        pagePlayer.addView(nowPlaying);

        String lastName = prefs.getString("lastName", "");
        String lastUrl = prefs.getString("lastUrl", "");
        resumeBtn = btn("↩ Continuar: " + lastName, true);
        resumeBtn.setVisibility(lastUrl.isEmpty() ? View.GONE : View.VISIBLE);
        resumeBtn.setOnClickListener(v -> play(new Ch(lastName, "", lastUrl)));
        pagePlayer.addView(resumeBtn, lpM(-1, -2, 6));

        videoFrame = new FrameLayout(this);
        videoFrame.setBackground(rounded(Color.BLACK, 16));
        // v1.8.1: PlayerView REMOVIDO — ele puxa androidx.core/recyclerview,
        // que o build manual não inclui, e o app crashava na abertura.
        // SurfaceView + SubtitleView por cima (adicionada DEPOIS = z-order
        // acima), com bringToFront em cada cue.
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
        subtitleView.setBottomPaddingFraction(0.08f);
        subtitleView.setVisibility(View.VISIBLE);
        videoFrame.addView(subtitleView, new FrameLayout.LayoutParams(-1, -1));
        caption = tv("", capSize, TEXT);
        caption.setGravity(Gravity.CENTER);
        caption.setTypeface(null, Typeface.BOLD);
        caption.setShadowLayer(4, 0, 2, Color.BLACK);
        caption.setBackgroundColor(Color.argb(190, 0, 0, 0));
        caption.setPadding(dp(10), dp(5), dp(10), dp(5));
        caption.setVisibility(View.GONE);
        FrameLayout.LayoutParams capLp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        capLp.bottomMargin = dp(8); capLp.leftMargin = dp(8); capLp.rightMargin = dp(8);
        videoFrame.addView(caption, capLp);
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setBackgroundColor(Color.argb(150, 5, 10, 20));
        overlay.setPadding(dp(14), dp(8), dp(14), dp(8));
        playerTitle = tv("Nenhum canal", 16, TEXT);
        playerTitle.setTypeface(null, Typeface.BOLD);
        playerTitle.setSingleLine(true);
        playerTitle.setEllipsize(TextUtils.TruncateAt.END);
        playerMeta = tv("", 12, ACCENT_SOFT);
        playerMeta.setSingleLine(true);
        overlay.addView(playerTitle);
        overlay.addView(playerMeta);
        videoFrame.addView(overlay, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        if (subtitleView != null) subtitleView.bringToFront();
        caption.bringToFront();
        videoFrame.setOnClickListener(v -> {
            if (player != null && player.getPlaybackState() != Player.STATE_IDLE) {
                if (player.isPlaying()) player.pause(); else player.play();
            }
        });
        pagePlayer.addView(videoFrame, lpM(-1, 0, 6));
        ((LinearLayout.LayoutParams) videoFrame.getLayoutParams()).weight = 1;

        LinearLayout row = new LinearLayout(this);
        Button prev = btn("⏮", false), next = btn("⏭", false);
        prev.setContentDescription("Canal anterior");
        next.setContentDescription("Próximo canal");
        prev.setOnClickListener(v -> zap(-1));
        next.setOnClickListener(v -> zap(1));
        playPauseBtn = btn("⏸", true);
        playPauseBtn.setContentDescription("Pausar ou tocar");
        Button cc = btn("💬 CC", true), am = btn("A−", false), ap = btn("A+", false), stop = btn("⏹", false);
        cc.setContentDescription("Legenda"); am.setContentDescription("Diminuir legenda");
        ap.setContentDescription("Aumentar legenda");
        stop.setContentDescription("Parar");
        playPauseBtn.setOnClickListener(v -> {
            if (player == null) { toast("Toca um canal primeiro"); return; }
            if (player.isPlaying()) player.pause(); else player.play();
        });
        cc.setOnClickListener(v -> pickSubtitle());
        am.setOnClickListener(v -> { capSize = Math.max(14, capSize - 3); caption.setTextSize(capSize); if (subtitleView != null) { subtitleView.setFractionalTextSize(Math.max(0.035f, capSize / 420f), false); } prefs.edit().putFloat("capSize", capSize).apply(); });
        ap.setOnClickListener(v -> { capSize = Math.min(42, capSize + 3); caption.setTextSize(capSize); if (subtitleView != null) { subtitleView.setFractionalTextSize(Math.max(0.035f, capSize / 420f), false); } prefs.edit().putFloat("capSize", capSize).apply(); });
        stop.setOnClickListener(v -> stopPlayback(true));
        Button[] ctrls = {prev, playPauseBtn, cc, am, ap, next, stop};
        for (int i = 0; i < ctrls.length; i++) {
            ctrls[i].setTextSize(15);
            LinearLayout.LayoutParams cp = lpW(0, dp(50), 1);
            if (i < ctrls.length - 1) cp.rightMargin = dp(5);
            row.addView(ctrls[i], cp);
        }
        pagePlayer.addView(row, lpM(-1, -2, 6));

        status = tv("", 14, MUTED);
        pagePlayer.addView(status);
        retryBtn = btn("↻ Tentar de novo", true);
        retryBtn.setVisibility(View.GONE);
        retryBtn.setOnClickListener(v -> { if (currentCh != null) { retryCount = 0; startPlayback(); } });
        pagePlayer.addView(retryBtn, lpM(-1, -2, 8));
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
        player = new ExoPlayer.Builder(this)
                .setTrackSelector(selector)
                .build();
        if (videoSurface != null) player.setVideoSurfaceView(videoSurface);
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_BUFFERING) {
                    status.setText("Carregando… (buffer)");
                    status.setTextColor(MUTED);
                } else if (state == Player.STATE_READY) {
                    retryCount = 0;
                    if (retryBtn != null) retryBtn.setVisibility(View.GONE);
                    int subs = countTextTracks();
                    status.setText(subs > 0
                            ? "Tocando ▶  •  Legenda disponível (" + subs + (subs == 1 ? " faixa" : " faixas") + ")"
                            : "Tocando ▶  •  Este canal não traz faixa de legenda");
                    status.setTextColor(subs > 0 ? OK : WARN);
                    log("Player: tocando (ExoPlayer), faixas de legenda=" + subs);
                    markHealth(currentCh, 1);
                } else if (state == Player.STATE_ENDED) {
                    status.setText("O canal terminou (fim da transmissão).");
                    status.setTextColor(MUTED);
                }
            }
            @Override public void onIsPlayingChanged(boolean isPlaying) {
                playPauseBtn.setText(isPlaying ? "⏸" : "▶");
            }
            @Override public void onPlayerError(PlaybackException error) {
                log("Player: ERRO ExoPlayer code=" + error.errorCode
                        + " (" + error.getErrorCodeName() + ") " + error.getMessage()
                        + " (tentativa " + (retryCount + 1) + ")");
                if (currentCh != null && retryCount < 3) {
                    retryCount++;
                    int wait = retryCount * 2;
                    status.setText("Falhou a conexão com o canal 😢 Tentando de novo em "
                            + wait + "s (" + retryCount + "/3)…");
                    status.setTextColor(WARN);
                    log("Player: nova tentativa " + retryCount + "/3 em " + wait + "s");
                    retryTask = () -> startPlayback();
                    handler.postDelayed(retryTask, wait * 1000L);
                } else {
                    markHealth(currentCh, 2);
                    status.setText("Não deu play 😢 " + humanPlayerError(error)
                            + " Toca em Tentar de novo ou escolhe outro canal — detalhes em Logs.");
                    status.setTextColor(ERR);
                    if (retryBtn != null) retryBtn.setVisibility(View.VISIBLE);
                }
            }
            @Override public void onCues(CueGroup cueGroup) {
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

    void adjustVideoSize() {
        if (videoW <= 0 || videoH <= 0 || videoFrame == null) return;
        videoFrame.post(() -> {
            int fw = videoFrame.getWidth(), fh = videoFrame.getHeight();
            if (fw <= 0 || fh <= 0) return;
            float ratio = (float) videoW / videoH;
            int w = fw, h = Math.round(fw / ratio);
            if (h > fh) { h = fh; w = Math.round(fh * ratio); }
            if (videoSurface != null) {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.CENTER);
                videoSurface.setLayoutParams(lp);
            }
            if (subtitleView != null) subtitleView.bringToFront();
            if (caption != null) caption.bringToFront();
        });
    }

    void stopPlayback(boolean byUser) {
        if (retryTask != null) handler.removeCallbacks(retryTask);
        currentCh = null;
        retryCount = 0;
        if (retryBtn != null) retryBtn.setVisibility(View.GONE);
        if (player != null) player.stop();
        caption.setText(""); caption.setVisibility(View.GONE); if (subtitleView != null) subtitleView.setCues(null);
        if (byUser) {
            nowPlaying.setText("Parado.");
            status.setText("");
            playPauseBtn.setText("▶");
            log("Player: parado pelo usuário");
        }
    }

    @Override protected void onDestroy() {
        if (retryTask != null) handler.removeCallbacks(retryTask);
        if (player != null) { player.release(); player = null; }
        super.onDestroy();
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        adjustVideoSize();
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
                            status.setText("Tocando ▶  •  Legenda ligada");
                            status.setTextColor(OK);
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

    // ---------- Canais ----------
    void buildChannels() {
        pageChannels = new LinearLayout(this);
        pageChannels.setOrientation(LinearLayout.VERTICAL);
        content.addView(pageChannels, lpW(-1, 0, 1));

        channelsHeader = tv("", 16, TEXT);
        channelsHeader.setSingleLine(true);
        channelsHeader.setTypeface(null, Typeface.BOLD);
        pageChannels.addView(channelsHeader);

        search = et("🔎 Buscar canal ou grupo…");
        search.setSingleLine(true);
        search.setTextSize(15);
        pageChannels.addView(search, lpM(-1, dp(48), 4));
        search.addTextChangedListener(new TextWatcher() {
            public void afterTextChanged(Editable e) { refresh(); }
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
        });

        groupScroll = new HorizontalScrollView(this);
        groupScroll.setHorizontalScrollBarEnabled(false);
        groupBar = new LinearLayout(this);
        groupBar.setPadding(0, dp(4), 0, dp(2));
        groupScroll.addView(groupBar);
        pageChannels.addView(groupScroll);

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        allBtn = btn("Todos", true);
        brBtn = btn("🇧🇷 Brasil/Português", false);
        favBtn = btn("⭐ Favoritos", false);
        signalBtn = btn("● Com sinal", false);
        for (Button b : new Button[]{allBtn, brBtn, favBtn, signalBtn}) {
            b.setTextSize(13); b.setMinHeight(dp(40)); b.setMinimumHeight(dp(40));
        }
        allBtn.setOnClickListener(v -> { brOnly = false; favOnly = false; signalOnly = false; group = "Todos"; syncChips(); refresh(); });
        brBtn.setOnClickListener(v -> { brOnly = !brOnly; syncChips(); refresh(); logFilterCounts("filtro BR " + (brOnly ? "ligado" : "desligado")); });
        favBtn.setOnClickListener(v -> { favOnly = !favOnly; syncChips(); refresh(); });
        signalBtn.setOnClickListener(v -> { signalOnly = !signalOnly; syncChips(); refresh(); });
        Button[] chipBtns = {allBtn, brBtn, favBtn, signalBtn};
        for (int i = 0; i < chipBtns.length; i++) {
            LinearLayout.LayoutParams cp = lp(-2, dp(40));
            if (i < chipBtns.length - 1) cp.rightMargin = dp(6);
            chipRow.addView(chipBtns[i], cp);
        }
        chipScroll.addView(chipRow);
        pageChannels.addView(chipScroll, lpM(-1, dp(44), 4));

        LinearLayout testRow = new LinearLayout(this);
        testBtn = btn("📡 Testar sinal", false);
        testBtn.setTextSize(13);
        testBtn.setOnClickListener(v -> { if (testing) testing = false; else testSignal(); });
        removeBadBtn = btn("🗑 Sem sinal", false);
        removeBadBtn.setTextSize(13);
        removeBadBtn.setContentDescription("Excluir canais sem sinal");
        removeBadBtn.setOnClickListener(v -> confirmRemoveNoSignal());
        LinearLayout.LayoutParams tp = lpW(0, dp(42), 1); tp.rightMargin = dp(6);
        testRow.addView(testBtn, tp);
        testRow.addView(removeBadBtn, lpW(0, dp(42), 1));
        pageChannels.addView(testRow, lpM(-1, -2, 4));
        LinearLayout actionRow = new LinearLayout(this);
        selectBtn = btn("☑ Selecionar", false);
        selectBtn.setTextSize(13);
        selectBtn.setOnClickListener(v -> setSelectMode(!selectMode));
        exportBtn = btn("⬆ Exportar .m3u", false);
        exportBtn.setTextSize(13);
        exportBtn.setOnClickListener(v -> pickExport());
        deleteAllBtn = btn("🗑 Apagar tudo", false);
        deleteAllBtn.setTextSize(13);
        deleteAllBtn.setContentDescription("Apagar todos os canais");
        deleteAllBtn.setOnClickListener(v -> confirmDeleteAll());
        LinearLayout.LayoutParams ap1 = lpW(0, dp(42), 1); ap1.rightMargin = dp(6);
        LinearLayout.LayoutParams ap2 = lpW(0, dp(42), 1.1f); ap2.rightMargin = dp(6);
        actionRow.addView(selectBtn, ap1);
        actionRow.addView(exportBtn, ap2);
        actionRow.addView(deleteAllBtn, lpW(0, dp(42), 1));
        pageChannels.addView(actionRow, lpM(-1, -2, 4));
        selBar = new LinearLayout(this);
        selBar.setVisibility(View.GONE);
        selCount = tv("0 selecionados", 14, TEXT);
        selCount.setSingleLine(true);
        selBar.addView(selCount, lpW(0, dp(42), 1));
        selAllBtn = btn("Todos da tela", false); selAllBtn.setTextSize(13);
        selAllBtn.setOnClickListener(v -> {
            for (Ch c : shown) selectedUrls.add(c.url);
            updateSelBar(); refresh();
        });
        selDeleteBtn = btn("🗑 Excluir", true); selDeleteBtn.setTextSize(13);
        selDeleteBtn.setOnClickListener(v -> confirmDeleteSelected());
        selCancelBtn = btn("Cancelar", false); selCancelBtn.setTextSize(13);
        selCancelBtn.setOnClickListener(v -> setSelectMode(false));
        for (Button b : new Button[]{selAllBtn, selDeleteBtn, selCancelBtn}) {
            LinearLayout.LayoutParams bp = lp(-2, dp(42)); bp.leftMargin = dp(6);
            selBar.addView(b, bp);
        }
        pageChannels.addView(selBar, lpM(-1, -2, 4));
        testStatus = tv("", 13, MUTED);
        testStatus.setSingleLine(true);
        testStatus.setEllipsize(TextUtils.TruncateAt.END);
        testStatus.setVisibility(View.GONE);
        pageChannels.addView(testStatus);

        emptyBox = new LinearLayout(this);
        emptyBox.setOrientation(LinearLayout.VERTICAL);
        emptyBox.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyBox.setPadding(dp(16), dp(36), dp(16), dp(16));
        TextView big = tv("📺", 52, TEXT);
        big.setGravity(Gravity.CENTER);
        emptyBox.addView(big);
        emptyText = tv("Nenhum canal por aqui ainda.\nAdiciona tua lista M3U pra começar a assistir.", 18, MUTED);
        emptyText.setGravity(Gravity.CENTER);
        emptyBox.addView(emptyText);
        emptyBtn = btn("＋ Adicionar minha lista M3U", true);
        emptyBtn.setOnClickListener(v -> show(pageInsert));
        emptyBox.addView(emptyBtn, lpM(-1, -2, 14));
        pageChannels.addView(emptyBox);

        list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(dp(8));
        pageChannels.addView(list, lpW(-1, 0, 1));
        list.setOnItemClickListener((p, v, pos, id) -> {
            Ch c = shown.get(pos);
            if (selectMode) {
                if (selectedUrls.contains(c.url)) selectedUrls.remove(c.url);
                else selectedUrls.add(c.url);
                updateSelBar();
                if (channelAdapter != null) channelAdapter.notifyDataSetChanged();
            } else play(c);
        });
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            Ch c = shown.get(pos);
            if (!selectMode) {
                setSelectMode(true);
                selectedUrls.add(c.url);
                updateSelBar();
                refresh();
                return true;
            }
            if (favs.contains(c.url)) favs.remove(c.url); else favs.add(c.url);
            prefs.edit().putStringSet("favs", favs).apply();
            toast(favs.contains(c.url) ? "⭐ Favoritado: " + c.name : "Removido dos favoritos");
            log("Favorito " + (favs.contains(c.url) ? "adicionado" : "removido") + ": " + c.name);
            refresh();
            return true;
        });
        TextView hint = tv("Toque: assistir  •  Toque longo: selecionar vários  •  ★ favorita", 12, MUTED);
        hint.setSingleLine(true);
        pageChannels.addView(hint);
    }

    void syncChips() {
        if (allBtn == null) return;
        boolean all = !brOnly && !favOnly && !signalOnly && group.equals("Todos");
        chipStyle(allBtn, all);
        chipStyle(brBtn, brOnly);
        chipStyle(favBtn, favOnly);
        chipStyle(signalBtn, signalOnly);
        brBtn.setText(brOnly ? "● 🇧🇷 Brasil/Português" : "🇧🇷 Brasil/Português");
        favBtn.setText(favOnly ? "● ⭐ Favoritos" : "⭐ Favoritos");
        signalBtn.setText(signalOnly ? "● Com sinal" : "○ Com sinal");
    }

    void chipStyle(Button b, boolean sel) {
        if (b == null) return;
        b.setBackground(rounded(sel ? ACCENT : SURFACE2, 999));
        b.setTextColor(sel ? ON_ACCENT : TEXT);
        b.setTypeface(null, sel ? Typeface.BOLD : Typeface.NORMAL);
    }

    void logFilterCounts(String when) {
        int br = 0, ok = 0, bad = 0;
        for (Ch c : channels) {
            if (c.isBrazilPortuguese()) br++;
            if (c.health == 1) ok++;
            if (c.health == 2) bad++;
        }
        log("Filtro (" + when + "): total=" + channels.size() + " Brasil/Português=" + br
                + " comSinal=" + ok + " semSinal=" + bad + " favoritos=" + favs.size());
    }

    // Teste de sinal em segundo plano: GET curto no link do canal.
    // Não toca vídeo; só confere se o servidor responde com playlist/mídia.
    void testSignal() {
        if (shown.isEmpty()) { toast("Nenhum canal na tela pra testar"); return; }
        final List<Ch> targets = new ArrayList<>(shown.subList(0, Math.min(shown.size(), 80)));
        testing = true;
        testBtn.setText("⏹ Parar teste");
        testStatus.setVisibility(View.VISIBLE);
        testStatus.setText("Testando 0/" + targets.size() + "…");
        log("Teste de sinal: começando em " + targets.size() + " canais da tela"
                + (shown.size() > targets.size() ? " (primeiros 80 de " + shown.size() + ")" : ""));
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
                testBtn.setText("📡 Testar sinal");
                testStatus.setText((stopped ? "Teste parado. " : "Teste pronto. ")
                        + "● " + okCount.get() + " com sinal de " + done.get() + " testados.");
                refresh();
                if (!stopped && prefs.getBoolean("autoRemoveNoSignal", false))
                    removeNoSignal(true);
            });
        }).start();
    }

    // Excluir canais sem sinal: favoritos NUNCA entram (protegidos).
    void confirmRemoveNoSignal() {
        int bad = 0, badFav = 0;
        for (Ch c : channels) if (c.health == 2) {
            if (favs.contains(c.url)) badFav++; else bad++;
        }
        if (bad == 0) {
            toast(badFav > 0
                    ? "Só favoritos estão sem sinal — eles ficam protegidos ⭐"
                    : "Nenhum canal sem sinal pra excluir. Testa o sinal primeiro 📡");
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
        int before = channels.size(), keptFav = 0;
        List<Ch> kept = new ArrayList<>();
        for (Ch c : channels) {
            if (c.health == 2 && !favs.contains(c.url)) continue;
            if (c.health == 2) keptFav++;
            kept.add(c);
        }
        int removed = before - kept.size();
        if (removed == 0) {
            if (!auto) toast("Nenhum canal sem sinal pra excluir");
            return;
        }
        channels = kept;
        savePlaylist(serializePlaylist());
        saveHealth();
        groupBarSignature = "";
        refresh();
        log("Sem sinal: " + removed + " canais excluídos"
                + (auto ? " automaticamente após o teste" : " pelo usuário")
                + (keptFav > 0 ? "; " + keptFav + " favorito(s) sem sinal mantidos" : "")
                + "; restam " + channels.size());
        toast("🗑 " + removed + " canais sem sinal excluídos. Restam " + channels.size() + ".");
        logFilterCounts("exclusão sem sinal");
    }

    void setSelectMode(boolean on) {
        selectMode = on;
        if (!on) selectedUrls.clear();
        if (selBar != null) selBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (selectBtn != null) selectBtn.setText(on ? "☑ Selecionando…" : "☑ Selecionar");
        updateSelBar();
        refresh();
    }

    void updateSelBar() {
        if (selCount != null) selCount.setText(selectedUrls.size() + " selecionado(s)");
    }

    void confirmDeleteSelected() {
        if (selectedUrls.isEmpty()) { toast("Nenhum canal selecionado"); return; }
        int favSel = 0;
        for (Ch c : channels) if (selectedUrls.contains(c.url) && favs.contains(c.url)) favSel++;
        new AlertDialog.Builder(this)
                .setTitle("Excluir " + selectedUrls.size() + " canal(is)?")
                .setMessage("Eles saem da biblioteca deste aparelho."
                        + (favSel > 0 ? "\n⚠ " + favSel + " deles é favorito e também sai." : "")
                        + "\nNão dá pra desfazer (dá pra importar a lista de novo).")
                .setPositiveButton("Excluir", (d, w) -> {
                    int before = channels.size();
                    List<Ch> kept = new ArrayList<>();
                    for (Ch c : channels) if (!selectedUrls.contains(c.url)) kept.add(c);
                    channels = kept;
                    favs.removeAll(selectedUrls);
                    prefs.edit().putStringSet("favs", favs).apply();
                    savePlaylist(serializePlaylist());
                    saveHealth();
                    groupBarSignature = "";
                    log("Seleção: " + (before - channels.size()) + " canais excluídos em lote; restam " + channels.size());
                    toast("🗑 " + (before - channels.size()) + " excluídos. Restam " + channels.size() + ".");
                    setSelectMode(false);
                })
                .setNegativeButton("Cancelar", null).show();
    }

    String serializePlaylist(List<Ch> list) {
        StringBuilder sb = new StringBuilder("#EXTM3U\n");
        for (Ch c : list) {
            String g = c.group == null ? "Sem grupo" : c.group.replace("\"", "'").replace("\n", " ");
            String n = c.name == null ? "Canal" : c.name.replace("\n", " ");
            sb.append("#EXTINF:-1 group-title=\"").append(g).append("\"");
            if (c.lang != null && !c.lang.isEmpty())
                sb.append(" tvg-language=\"").append(c.lang.replace("\"", "'")).append("\"");
            if (c.country != null && !c.country.isEmpty())
                sb.append(" tvg-country=\"").append(c.country.replace("\"", "'")).append("\"");
            if (c.logo != null && !c.logo.isEmpty())
                sb.append(" tvg-logo=\"").append(c.logo.replace("\"", "'")).append("\"");
            sb.append(",").append(n).append("\n");
            sb.append(c.url).append("\n");
        }
        return sb.toString();
    }

    void confirmDeleteAll() {
        if (channels.isEmpty()) { toast("Nenhum canal pra apagar"); return; }
        int favCount = 0;
        for (Ch c : channels) if (favs.contains(c.url)) favCount++;
        final int total = channels.size(), favsN = favCount;
        new AlertDialog.Builder(this)
                .setTitle("⚠ Apagar TODOS os canais?")
                .setMessage("Vão sair os " + total + " canais salvos neste aparelho"
                        + (favsN > 0 ? ", incluindo " + favsN + " favorito(s)" : "")
                        + ".\n\nNão dá pra desfazer. Se quiser guardar, exporta o .m3u antes ⬆")
                .setPositiveButton("Continuar", (d, w) -> new AlertDialog.Builder(this)
                        .setTitle("Tem certeza mesmo?")
                        .setMessage("Apagar os " + total + " canais de vez?")
                        .setPositiveButton("🗑 Apagar tudo", (d2, w2) -> deleteAllChannels())
                        .setNegativeButton("Cancelar", null).show())
                .setNegativeButton("Cancelar", null).show();
    }

    void deleteAllChannels() {
        int total = channels.size();
        channels = new ArrayList<>();
        shown.clear();
        selectedUrls.clear();
        favs.clear();
        prefs.edit().putStringSet("favs", favs).apply();
        savePlaylist("#EXTM3U\n");
        saveHealth();
        group = "Todos"; favOnly = false; brOnly = false; signalOnly = false;
        groupBarSignature = "";
        setSelectMode(false);
        syncChips();
        refresh();
        if (insertStatus != null) setInsertStatus("Lista limpa. Adiciona uma nova quando quiser 🙂", MUTED);
        log("Apagar tudo: " + total + " canais excluídos pelo usuário (favoritos incluídos)");
        toast("🗑 " + total + " canais apagados.");
    }

    void pickExport() {
        if (channels.isEmpty()) { toast("Nenhum canal pra exportar"); return; }
        List<Ch> favList = new ArrayList<>(), brList = new ArrayList<>();
        for (Ch c : channels) {
            if (favs.contains(c.url)) favList.add(c);
            if (c.isBrazilPortuguese()) brList.add(c);
        }
        String[] opts = {
            "Todos os canais (" + channels.size() + ")",
            "Só os da tela/filtro atual (" + shown.size() + ")",
            "Só favoritos (" + favList.size() + ")",
            "Só Brasil/Português (" + brList.size() + ")",
            "Só com sinal confirmado (" + countHealth(1) + ")"
        };
        new AlertDialog.Builder(this).setTitle("Exportar .m3u pra compartilhar")
                .setItems(opts, (d, w) -> {
                    List<Ch> out;
                    if (w == 0) out = channels;
                    else if (w == 1) out = new ArrayList<>(shown);
                    else if (w == 2) out = favList;
                    else if (w == 3) out = brList;
                    else { out = new ArrayList<>(); for (Ch c : channels) if (c.health == 1) out.add(c); }
                    exportM3u(out, opts[w]);
                }).show();
    }

    int countHealth(int h) { int n = 0; for (Ch c : channels) if (c.health == h) n++; return n; }

    void exportM3u(List<Ch> out, String label) {
        if (out.isEmpty()) { toast("Nada pra exportar nessa opção"); return; }
        try {
            File dir = new File(getCacheDir(), "export");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "lumetv-canais.m3u");
            try (FileOutputStream os = new FileOutputStream(f)) {
                os.write(serializePlaylist(out).getBytes("UTF-8"));
            }
            log("Exportar: " + out.size() + " canais (" + label + ") em lumetv-canais.m3u");
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("audio/x-mpegurl");
            i.putExtra(Intent.EXTRA_SUBJECT, "Canais do LumeTV (" + out.size() + ")");
            i.putExtra(Intent.EXTRA_STREAM,
                    Uri.parse("content://" + getPackageName() + ".files/export.m3u"));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Enviar lista .m3u"));
        } catch (Exception e) {
            log("Exportar: ERRO " + e);
            toast("Não consegui exportar 😢 Detalhes em Logs.");
        }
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

        TextView h = tv("Adicionar tua lista", 22, TEXT);
        h.setTypeface(null, Typeface.BOLD);
        pageInsert.addView(h);
        pageInsert.addView(tv("Cola o link da lista M3U que teu provedor te deu. "
                + "Ela fica salva só neste celular.", 16, MUTED));

        urlIn = et("https://…/lista.m3u  (ou link Xtream get.php)");
        urlIn.setSingleLine(false);
        urlIn.setMinLines(2);
        urlIn.setInputType(InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        pageInsert.addView(urlIn, lpM(-1, -2, 10));

        fetchBtn = btn("⬇ Carregar lista do link", true);
        fetchBtn.setOnClickListener(v -> importFromUrl(urlIn.getText().toString().trim()));
        pageInsert.addView(fetchBtn, lpM(-1, -2, 10));

        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        pageInsert.addView(progress, lpM(-1, -2, 8));

        insertStatus = tv("", 17, MUTED);
        insertStatus.setBackground(rounded(SURFACE, 14));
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

        Button gf = btn("📂 Abrir arquivo .m3u / .m3u8 / .zip do celular", false);
        gf.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, reqFile);
        });
        pageInsert.addView(gf, lpM(-1, -2, 10));

        replaceBtn = btn("🔀 Modo: somar à lista atual (toca pra substituir)", false);
        replaceBtn.setOnClickListener(v -> {
            replaceMode = !replaceMode;
            replaceBtn.setText(replaceMode
                    ? "⚠ Modo: SUBSTITUIR lista atual na próxima importação"
                    : "🔀 Modo: somar à lista atual (toca pra substituir)");
            replaceBtn.setBackground(rounded(replaceMode ? Color.rgb(153, 27, 27) : SURFACE2, 14));
            log("Importar: modo " + (replaceMode ? "SUBSTITUIR" : "somar/acumular"));
        });
        pageInsert.addView(replaceBtn, lpM(-1, -2, 14));
        pageInsert.addView(tv("Por padrão, cada lista ou canal novo SOMA aos que já estão no aparelho "
                + "(sem duplicar o mesmo link). Substituir só se você ligar o modo acima.", 15, MUTED));

        Button clearBtn = btn("🗑 Apagar todos os canais", false);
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

        updateBtn = btn("🔄 Procurar atualizações", false);
        updateBtn.setOnClickListener(v -> checkUpdates(true));
        pageInsert.addView(updateBtn, lpM(-1, -2, 18));
        updateStatus = tv("Versão instalada: " + VERSION, 15, MUTED);
        pageInsert.addView(updateStatus);

        pageInsert.addView(tv("Sem nenhuma lista embutida. Se algo der errado, a aba Logs "
                + "mostra o que aconteceu (com senha escondida) pra você me mandar.", 15, MUTED));
    }

    void setInsertStatus(String msg, int color) {
        insertStatus.setText(msg);
        insertStatus.setTextColor(color);
        insertStatus.setVisibility(View.VISIBLE);
    }

    void setBusy(boolean busy, String msg) {
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        fetchBtn.setEnabled(!busy);
        fetchBtn.setText(busy ? "Carregando…" : "⬇ Carregar lista do link");
        if (msg != null) setInsertStatus(msg, MUTED);
    }

    // ---------- Logs ----------
    void buildLogs() {
        pageLogs = new LinearLayout(this);
        pageLogs.setOrientation(LinearLayout.VERTICAL);
        content.addView(pageLogs, lpW(-1, 0, 1));

        TextView h = tv("Logs", 22, TEXT);
        h.setTypeface(null, Typeface.BOLD);
        pageLogs.addView(h);
        pageLogs.addView(tv("Registro do que o app tentou fazer. Senhas dos links são escondidas. "
                + "Se a lista não carregar, copia e manda pra Summy.", 15, MUTED));

        LinearLayout row = new LinearLayout(this);
        Button copy = btn("📋 Copiar", true), share = btn("↗ Compartilhar", false), clear = btn("Limpar", false);
        copy.setOnClickListener(v -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("LumeTV logs", logBuf.toString()));
            toast("Logs copiados 📋");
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
        logScroll.setBackground(rounded(SURFACE, 14));
        logView = tv(logBuf.toString(), 13, Color.rgb(220, 214, 245));
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setPadding(dp(12), dp(12), dp(12), dp(12));
        logView.setTextIsSelectable(true);
        logScroll.addView(logView);
        pageLogs.addView(logScroll, lpM(-1, 0, 10));
        ((LinearLayout.LayoutParams) logScroll.getLayoutParams()).weight = 1;
    }

    // ---------- Importação ----------
    void importFromUrl(String u) {
        if (u.isEmpty()) { setInsertStatus("Cola um link primeiro 🙂", WARN); return; }
        if (u.contains("#EXTINF") || u.startsWith("#EXTM3U")) {
            log("Importar: conteúdo colado no campo de link, tratando como texto");
            importTextAsync(u, "texto colado no campo de link");
            return;
        }
        if (!u.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) {
            u = "https://" + u;
            log("Importar: link sem esquema, assumindo https://");
        }
        // .m3u8 pode ser lista de canais OU stream HLS único: baixa e distingue no parse.
        // Link direto de um canal só (.ts/.mp4) não é lista: vira 1 canal.
        String path = u.split("\\?")[0].toLowerCase();
        if ((path.endsWith(".ts") || path.endsWith(".mp4"))
                && !u.toLowerCase().contains("get.php")) {
            String name = "Canal direto";
            try {
                String host = new URL(u).getHost();
                if (host != null) name = host;
            } catch (Exception e) {}
            ParseResult r = new ParseResult();
            Ch direct = new Ch(name, "Direto", u);
            direct.refreshKey();
            r.channels.add(direct);
            r.urls = 1;
            log("Importar: link de canal único detectado: " + maskUrl(u));
            applyImport(r, "#EXTM3U\n#EXTINF:-1 group-title=\"Direto\"," + name + "\n" + u + "\n", "canal direto");
            return;
        }
        if (u.toLowerCase().contains("get.php") && !u.toLowerCase().contains("type=")) {
            u += (u.contains("?") ? "&" : "?") + "type=m3u_plus";
            log("Importar: link Xtream sem type, acrescentei type=m3u_plus");
        }
        final String url = u;
        setBusy(true, "Baixando a lista… isso pode demorar numa internet lenta.");
        log("Importar: baixando " + maskUrl(url));
        new Thread(() -> {
            try {
                ParseResult r = downloadParse(url);
                logParse("download", r, r.firstContent);
                if (r.hlsStream && r.extinf == 0) {
                    log("Importar: .m3u8 é stream HLS único (variantes=" + r.hlsVariants
                            + ", segmentos=" + r.hlsSegments + "), não lista — vira 1 canal");
                    String nm = guessName(url, 1);
                    ParseResult one = new ParseResult();
                    Ch ch = new Ch(nm, "Direto", url); ch.refreshKey();
                    one.channels.add(ch); one.urls = 1; r = one;
                } else if (url.toLowerCase().split("\\?")[0].endsWith(".m3u8")) {
                    log("Importar: .m3u8 é lista de canais (" + r.channels.size() + " canais)");
                }
                final ParseResult fr = r;
                runOnUiThread(() -> { setBusy(false, null); applyImport(fr, fr.firstContent, "link"); });
            } catch (OutOfMemoryError e) {
                log("Importar: ERRO memória insuficiente pra lista desse tamanho");
                runOnUiThread(() -> { setBusy(false, null);
                    setInsertStatus("Lista grande demais pra memória do aparelho 😢\nDivide em partes menores e importa uma de cada vez (elas somam).", ERR); });
            } catch (Exception e) {
                log("Importar: ERRO no download: " + e.getClass().getSimpleName() + ": " + e.getMessage());
                runOnUiThread(() -> {
                    setBusy(false, null);
                    setInsertStatus("Não consegui baixar a lista 😢\nMotivo: " + humanError(e)
                            + "\n\nConfere se o link está completo e se a internet tá de pé. "
                            + "Detalhes na aba Logs.", ERR);
                });
            }
        }).start();
    }

    void importFromPaste(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) { setInsertStatus("Cola o conteúdo da lista primeiro 🙂", WARN); return; }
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
        new Thread(() -> {
            ParseResult r = parse(text);
            logParse(source, r, text);
            runOnUiThread(() -> { setBusy(false, null); applyImport(r, text, source); });
        }).start();
    }


    static void mergeInto(ParseResult total, ParseResult r) {
        Set<String> seen = new HashSet<>();
        for (Ch c : total.channels) seen.add(c.url);
        for (Ch c : r.channels) {
            if (seen.add(c.url)) total.channels.add(c); else total.duplicates++;
        }
        total.lines += r.lines; total.extinf += r.extinf; total.urls += r.urls;
        total.skipped += r.skipped; total.duplicates += r.duplicates; total.bytes += r.bytes;
        if (total.firstContent.isEmpty()) total.firstContent = r.firstContent;
        Set<String> g = new HashSet<>();
        for (Ch c : total.channels) g.add(c.group);
        total.groups = g.size();
    }

    /** ZIP com várias .m3u/.m3u8: importa todas somando, log por arquivo. */
    ParseResult parseZip(InputStream rawIn, String label) throws IOException {
        ParseResult total = new ParseResult();
        ZipInputStream zin = new ZipInputStream(new BufferedInputStream(rawIn, 65536));
        ZipEntry e; int files = 0, ignored = 0;
        while ((e = zin.getNextEntry()) != null) {
            String en = e.getName();
            String low = en.toLowerCase();
            if (e.isDirectory()) continue;
            if (!(low.endsWith(".m3u") || low.endsWith(".m3u8"))) {
                ignored++;
                log("ZIP: ignorado (não é lista): " + en);
                continue;
            }
            files++;
            runOnUiThread(() -> setInsertStatus(label + "… lendo " + en + " 📦", MUTED));
            // Não fechar o zin: parseReader lê até o fim da entrada atual.
            CountingInputStream cin = new CountingInputStream(zin);
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(cin, Charset.forName("UTF-8")), 65536);
            ParseResult r = parseReader(br, null);
            r.bytes = cin.count;
            if (r.hlsStream && r.extinf == 0) {
                log("ZIP: " + en + " é stream HLS único (sem endereço tocável no arquivo), pulado");
                continue;
            }
            log("ZIP: " + en + " — " + r.channels.size() + " canais, " + r.bytes + " bytes, duplicados=" + r.duplicates);
            mergeInto(total, r);
            if (total.channels.size() > MAX_CHANNELS)
                throw new IOException("canais demais no ZIP (mais de " + MAX_CHANNELS + ") — divide em partes menores.");
            if (total.bytes > MAX_LIST_BYTES)
                throw new IOException("ZIP grande demais descompactado (mais de 512 MB) — divide em partes menores.");
        }
        log("ZIP: " + files + " listas lidas, " + ignored + " arquivos ignorados, total "
                + total.channels.size() + " canais");
        if (files == 0) total.firstContent = "ZIP sem nenhuma .m3u/.m3u8 dentro";
        return total;
    }

    static boolean isZipMagic(byte[] b) {
        return b.length >= 4 && b[0] == 'P' && b[1] == 'K' && b[2] == 3 && b[3] == 4;
    }

    void logParse(String source, ParseResult r, String text) {
        log("Parse (" + source + "): linhas=" + r.lines + " EXTINF=" + r.extinf
                + " urls=" + r.urls + " canais=" + r.channels.size()
                + " grupos=" + r.groups + " ignoradas=" + r.skipped + " duplicados=" + r.duplicates);
        if (r.channels.isEmpty()) {
            String kind = sniffKind(text);
            log("Parse: NENHUM canal. Conteúdo parece: " + kind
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

    /** Download com redirects manuais (inclui http<->https), UA de navegador e gzip. */
    ParseResult downloadParse(String urlStr) throws Exception {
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
                r = parseZip(pb, "Baixando ZIP");
            } else {
                r = parseStream(pb, cs, "Baixando e lendo a lista");
            }
            c.disconnect();
            log("Download+parse em fluxo: " + r.bytes + " bytes, " + r.channels.size() + " canais");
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

    // ---------- Parser M3U robusto ----------
    static final long MAX_LIST_BYTES = 512L * 1024 * 1024;
    static final int MAX_CHANNELS = 400000;

    static class CountingInputStream extends FilterInputStream {
        long count = 0;
        CountingInputStream(InputStream in) { super(in); }
        public int read() throws IOException { int b = super.read(); if (b >= 0) count++; return b; }
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len); if (n > 0) { count += n; if (count > MAX_LIST_BYTES) throw new IOException("lista grande demais (mais de 512 MB) — divide em partes menores."); } return n;
        }
    }

    interface ProgressCb { void onProgress(long bytes, int lines, int channels); }

    ParseResult parseStream(InputStream rawIn, Charset cs, String label) throws IOException {
        CountingInputStream cin = new CountingInputStream(new BufferedInputStream(rawIn, 65536));
        BufferedReader br = new BufferedReader(new InputStreamReader(cin, cs), 65536);
        ParseResult r = parseReader(br, (bytes, lines, chs) -> {
            long mb = cin.count / (1024 * 1024);
            runOnUiThread(() -> setInsertStatus(label + "… " + mb + " MB lidos, "
                    + chs + " canais até agora 📺", MUTED));
        });
        r.bytes = cin.count;
        br.close();
        return r;
    }

    static ParseResult parse(String text) {
        if (text == null) return new ParseResult();
        try { return parseReader(new BufferedReader(new StringReader(text)), null); }
        catch (IOException e) { return new ParseResult(); }
    }

    static ParseResult parseReader(BufferedReader br, ProgressCb cb) throws IOException {
        ParseResult r = new ParseResult();
        String name = null, grp = "Sem grupo", extGrp = null, lang = "", country = "", logo = "";
        boolean pendingVariant = false, sawTargetDuration = false;
        Set<String> groups = new HashSet<>();
        Set<String> seenUrls = new HashSet<>();
        String raw;
        long lastProgress = 0;
        while ((raw = br.readLine()) != null) {
            String l = raw.replace("\uFEFF", "").trim();
            r.lines++;
            if (cb != null && r.lines - lastProgress >= 20000) {
                lastProgress = r.lines;
                cb.onProgress(0, r.lines, r.channels.size());
            }
            if (l.isEmpty()) continue;
            if (r.firstContent.isEmpty())
                r.firstContent = l.length() > 90 ? l.substring(0, 90) + "…" : l;
            String low = l.toLowerCase();
            if (low.startsWith("#extinf")) {
                r.extinf++;
                grp = attr(l, "group-title");
                if (grp == null || grp.isEmpty()) grp = extGrp != null ? extGrp : "Sem grupo";
                String lg = attr(l, "tvg-language");
                lang = lg == null ? "" : lg;
                String ct = attr(l, "tvg-country");
                country = ct == null ? "" : ct;
                String lg2 = attr(l, "tvg-logo");
                logo = lg2 == null ? "" : lg2;
                name = extinfName(l);
                if (name == null || name.isEmpty()) name = attr(l, "tvg-name");
                if (name == null || name.isEmpty()) name = "Canal " + (r.channels.size() + 1);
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
                    // variante/segmento de um stream HLS único, não é canal da lista
                    if (segmentLike) r.hlsSegments++;
                    pendingVariant = false;
                    continue;
                }
                pendingVariant = false;
                r.urls++;
                String url = l.replace(" ", "%20");
                if (!seenUrls.add(url)) { r.duplicates++; }
                else {
                    if (r.channels.size() >= MAX_CHANNELS)
                        throw new IOException("lista com canais demais (mais de " + MAX_CHANNELS
                                + ") — memória do aparelho não aguenta; divide a lista em partes menores.");
                    String n = name;
                    if (n == null) n = guessName(l, r.channels.size() + 1);
                    Ch ch = new Ch(n, grp, url);
                    ch.lang = lang; ch.country = country; ch.logo = logo;
                    ch.refreshKey();
                    r.channels.add(ch);
                    groups.add(grp);
                }
                lang = ""; country = ""; logo = "";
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

    static boolean isUrl(String l) {
        return l.matches("(?i)^(https?|rtmps?|rtsp|udp|mms)://\\S+$")
                || l.matches("(?i)^\\S+\\.(m3u8|ts|mp4|mkv)(\\?\\S*)?$");
    }

    static String attr(String line, String key) {
        Matcher m = Pattern.compile("(?i)" + Pattern.quote(key) + "\\s*=\\s*\"([^\"]*)\"").matcher(line);
        if (m.find()) return m.group(1).trim();
        m = Pattern.compile("(?i)" + Pattern.quote(key) + "\\s*=\\s*'([^']*)'").matcher(line);
        if (m.find()) return m.group(1).trim();
        m = Pattern.compile("(?i)" + Pattern.quote(key) + "\\s*=\\s*([^\\s,]+)").matcher(line);
        if (m.find()) return m.group(1).trim();
        return null;
    }

    /** Nome = texto depois da primeira vírgula fora de aspas. */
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

    void applyImport(ParseResult r, String rawText, String source) {
        if (r.channels.isEmpty()) {
            String kind = sniffKind(rawText);
            setInsertStatus("Nenhum canal encontrado 😢\nO conteúdo parece: " + kind + "."
                    + (channels.isEmpty() ? "" : "\nTua lista anterior (" + channels.size() + " canais) foi mantida.")
                    + "\nDetalhes na aba Logs — copia e manda pra Summy se travar.", ERR);
            log("Importar: falhou, 0 canais via " + source + "; lista anterior mantida (" + channels.size() + ")");
            return;
        }
        int novos = 0, existentes = 0;
        if (replaceMode) {
            channels = new ArrayList<>();
            replaceMode = false;
            if (replaceBtn != null) {
                replaceBtn.setText("🔀 Modo: somar à lista atual (toca pra substituir)");
                replaceBtn.setBackground(rounded(SURFACE2, 14));
            }
            log("Importar: modo SUBSTITUIR — lista anterior descartada por escolha do usuário");
        }
        Map<String, Ch> byUrl = new LinkedHashMap<>();
        for (Ch c : channels) byUrl.put(c.url.trim(), c);
        for (Ch c : r.channels) {
            String key = c.url.trim();
            Ch old = byUrl.get(key);
            if (old == null) {
                byUrl.put(key, c);
                novos++;
            } else {
                existentes++;
                if (c.name != null && !c.name.isEmpty() && !c.name.matches("Canal \\d+")) old.name = c.name;
                if (c.group != null && !c.group.isEmpty() && !c.group.equals("Sem grupo")) old.group = c.group;
                if (c.lang != null && !c.lang.isEmpty()) old.lang = c.lang;
                if (c.country != null && !c.country.isEmpty()) old.country = c.country;
                if (c.logo != null && !c.logo.isEmpty()) old.logo = c.logo;
                old.refreshKey();
            }
        }
        channels = new ArrayList<>(byUrl.values());
        group = "Todos";
        favOnly = false;
        brOnly = false;
        syncChips();
        savePlaylist(serializePlaylist());
        refresh();
        setInsertStatus("✅ " + novos + " canais novos, " + existentes + " já existiam. "
                + "Total agora: " + channels.size() + " canais 📺", OK);
        log("Importar: SUCESSO via " + source + ": " + novos + " novos, " + existentes
                + " já existiam, total=" + channels.size());
        loadHealth();
        logFilterCounts("importação");
        toast(novos + " novos • total " + channels.size() + " canais 📺");
        show(pageChannels);
    }

    String serializePlaylist() {
        StringBuilder sb = new StringBuilder("#EXTM3U\n");
        for (Ch c : channels) {
            String g = c.group == null ? "Sem grupo" : c.group.replace("\"", "'").replace("\n", " ");
            String n = c.name == null ? "Canal" : c.name.replace("\n", " ");
            sb.append("#EXTINF:-1 group-title=\"").append(g).append("\"");
            if (c.lang != null && !c.lang.isEmpty())
                sb.append(" tvg-language=\"").append(c.lang.replace("\"", "'")).append("\"");
            if (c.country != null && !c.country.isEmpty())
                sb.append(" tvg-country=\"").append(c.country.replace("\"", "'")).append("\"");
            if (c.logo != null && !c.logo.isEmpty())
                sb.append(" tvg-logo=\"").append(c.logo.replace("\"", "'")).append("\"");
            sb.append(",").append(n).append("\n");
            sb.append(c.url).append("\n");
        }
        return sb.toString();
    }

    void savePlaylist(String rawText) {
        // Escrita em fluxo: não monta a lista inteira numa String só quando
        // ela já está em memória como canais (listas de centenas de MB).
        try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(
                openFileOutput("playlist.m3u", MODE_PRIVATE), "UTF-8"), 65536)) {
            if (rawText != null && rawText.length() < 1024 && channels.isEmpty()) {
                w.write(rawText);
            } else {
                w.write("#EXTM3U\n");
                for (Ch c : channels) {
                    String g = c.group == null ? "Sem grupo" : c.group.replace("\"", "'").replace("\n", " ");
                    String n = c.name == null ? "Canal" : c.name.replace("\n", " ");
                    w.write("#EXTINF:-1 group-title=\"" + g + "\"");
                    if (c.lang != null && !c.lang.isEmpty()) w.write(" tvg-language=\"" + c.lang.replace("\"", "'") + "\"");
                    if (c.country != null && !c.country.isEmpty()) w.write(" tvg-country=\"" + c.country.replace("\"", "'") + "\"");
                    if (c.logo != null && !c.logo.isEmpty()) w.write(" tvg-logo=\"" + c.logo.replace("\"", "'") + "\"");
                    w.write("," + n + "\n" + c.url + "\n");
                }
            }
            log("Lista salva no aparelho (" + channels.size() + " canais, escrita em fluxo)");
        } catch (Exception e) {
            log("Salvar lista: ERRO " + e);
        }
    }

    void loadSaved() {
        try {
            File f = new File(getFilesDir(), "playlist.m3u");
            if (f.exists() && f.length() > 0) {
                ParseResult r = parseStream(new FileInputStream(f), Charset.forName("UTF-8"), "Carregando lista salva");
                channels = r.channels;
                log("Lista salva carregada: " + channels.size() + " canais (" + r.bytes + " bytes)");
            } else {
                String old = prefs.getString("playlist", "");
                if (!old.isEmpty()) {
                    channels = parse(old).channels;
                    savePlaylist(serializePlaylist());
                    log("Lista antiga migrada do armazenamento anterior: " + channels.size() + " canais");
                }
            }
        } catch (Exception e) {
            log("Carregar lista salva: ERRO " + e);
        }
    }

    // ---------- Lista de canais ----------
    void refresh() {
        if (list == null) return;
        String q = search == null ? "" : Ch.norm(search.getText().toString().trim());
        shown.clear();
        for (Ch c : channels) {
            if (!group.equals("Todos") && !c.group.equals(group)) continue;
            if (brOnly && !c.isBrazilPortuguese()) continue;
            if (favOnly && !favs.contains(c.url)) continue;
            if (signalOnly && c.health != 1) continue;
            if (!q.isEmpty()) {
                if (c.searchKey.isEmpty()) c.refreshKey();
                if (!c.searchKey.contains(q)) continue;
            }
            shown.add(c);
        }
        if (removeBadBtn != null) {
            int bad = 0;
            for (Ch c : channels) if (c.health == 2 && !favs.contains(c.url)) bad++;
            removeBadBtn.setText("🗑 Sem sinal (" + bad + ")");
        }
        channelsHeader.setText(channels.isEmpty() ? "Canais"
                : "Canais (" + shown.size() + (shown.size() != channels.size() ? " de " + channels.size() : "") + ")");
        boolean empty = shown.isEmpty();
        emptyBox.setVisibility(empty ? View.VISIBLE : View.GONE);
        list.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            if (channels.isEmpty()) {
                emptyText.setText("Nenhum canal por aqui ainda.\nAdiciona tua lista M3U pra começar a assistir.");
                emptyBtn.setVisibility(View.VISIBLE);
            } else if (favOnly) {
                emptyText.setText("Nenhum favorito ainda ⭐\nToque longo num canal pra favoritar.");
                emptyBtn.setVisibility(View.GONE);
            } else if (signalOnly) {
                emptyText.setText("Nenhum canal confirmado com sinal ainda 📡\n"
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
                public int getCount() { return shown.size(); }
                public Object getItem(int p) { return shown.get(p); }
                public long getItemId(int p) { return p; }
                public View getView(int p, View v, ViewGroup parent) {
                    Ch c = shown.get(p);
                    LinearLayout row;
                    Object[] h;
                    if (v instanceof LinearLayout && v.getTag() instanceof Object[]) {
                        row = (LinearLayout) v;
                        h = (Object[]) v.getTag();
                    } else {
                        row = new LinearLayout(MainActivity.this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setBackground(rounded(SURFACE, 18));
                        row.setPadding(dp(12), dp(10), dp(12), dp(10));
                        row.setMinimumHeight(dp(76));
                        // Logo (tvg-logo) com letra de reserva
                        FrameLayout logoBox = new FrameLayout(MainActivity.this);
                        logoBox.setBackground(rounded(SURFACE2, 14));
                        TextView letter = tv("?", 24, ACCENT_SOFT);
                        letter.setTypeface(null, Typeface.BOLD);
                        letter.setGravity(Gravity.CENTER);
                        logoBox.addView(letter, new FrameLayout.LayoutParams(-1, -1));
                        ImageView img = new ImageView(MainActivity.this);
                        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        img.setPadding(dp(4), dp(4), dp(4), dp(4));
                        logoBox.addView(img, new FrameLayout.LayoutParams(-1, -1));
                        LinearLayout.LayoutParams lb = lp(dp(64), dp(56));
                        lb.rightMargin = dp(12);
                        row.addView(logoBox, lb);
                        LinearLayout col = new LinearLayout(MainActivity.this);
                        col.setOrientation(LinearLayout.VERTICAL);
                        TextView n = tv("", 18, TEXT);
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
                        col.addView(badge);
                        row.addView(col, lpW(0, -2, 1));
                        CheckBox check = new CheckBox(MainActivity.this);
                        check.setClickable(false);
                        check.setFocusable(false);
                        check.setVisibility(View.GONE);
                        row.addView(check, 0);
                        TextView star = tv("☆", 26, MUTED);
                        star.setGravity(Gravity.CENTER);
                        star.setPadding(dp(10), dp(8), dp(4), dp(8));
                        star.setContentDescription("Favoritar");
                        row.addView(star);
                        h = new Object[]{n, g, badge, star, img, letter, check};
                        row.setTag(h);
                    }
                    TextView n = (TextView) h[0], g = (TextView) h[1], badge = (TextView) h[2];
                    TextView star = (TextView) h[3];
                    ImageView img = (ImageView) h[4];
                    TextView letter = (TextView) h[5];
                    CheckBox check = (CheckBox) h[6];
                    check.setVisibility(selectMode ? View.VISIBLE : View.GONE);
                    check.setChecked(selectedUrls.contains(c.url));
                    row.setBackground(rounded(selectMode && selectedUrls.contains(c.url) ? SURFACE2 : SURFACE, 18));
                    n.setText(c.name);
                    String meta = c.group;
                    if (!c.lang.isEmpty()) meta += "  •  " + c.lang;
                    if (!c.country.isEmpty()) meta += "  •  " + c.country;
                    g.setText(meta);
                    if (c.health == 1) {
                        badge.setText("● com sinal");
                        badge.setTextColor(ACCENT_SOFT);
                    } else if (c.health == 2) {
                        badge.setText("● sem sinal — servidor não respondeu");
                        badge.setTextColor(ERR);
                    } else {
                        badge.setText("○ sinal não testado");
                        badge.setTextColor(MUTED);
                    }
                    boolean fav = favs.contains(c.url);
                    star.setText(fav ? "★" : "☆");
                    star.setTextColor(fav ? WARN : MUTED);
                    star.setOnClickListener(x -> {
                        if (favs.contains(c.url)) favs.remove(c.url); else favs.add(c.url);
                        prefs.edit().putStringSet("favs", favs).apply();
                        toast(favs.contains(c.url) ? "⭐ Favoritado: " + c.name : "Removido dos favoritos");
                        log("Favorito " + (favs.contains(c.url) ? "adicionado" : "removido") + ": " + c.name);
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
        rebuildGroupBarIfNeeded();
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
        logoPool.submit(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(6000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) Chrome/126.0 Mobile");
                if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 400) {
                    Bitmap bmp = BitmapFactory.decodeStream(conn.getInputStream());
                    if (bmp != null) {
                        if (logoCache.size() > 300) logoCache.clear();
                        logoCache.put(url, bmp);
                        runOnUiThread(() -> {
                            if (url.equals(img.getTag())) {
                                img.setImageBitmap(bmp);
                                letter.setVisibility(View.INVISIBLE);
                            }
                        });
                    }
                }
                conn.disconnect();
            } catch (Exception e) { /* logo é enfeite: fica a letra */ }
        });
    }

    void rebuildGroupBarIfNeeded() {
        // Com lista gigante (11 mil canais, ~200 grupos), remontar centenas de botões
        // a cada tecla da busca trava a tela. Só remonta quando os grupos mudam,
        // e limita aos 40 grupos com mais canais (+ o grupo selecionado).
        Map<String, Integer> counts = new HashMap<>();
        for (Ch c : channels) counts.merge(c.group, 1, Integer::sum);
        String signature = channels.size() + "|" + counts.size() + "|" + group;
        if (signature.equals(groupBarSignature)) return;
        groupBarSignature = signature;
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort((a, b) -> b.getValue() - a.getValue());
        List<String> all = new ArrayList<>();
        all.add("Todos");
        for (Map.Entry<String, Integer> e : sorted) {
            if (all.size() > 40) break;
            all.add(e.getKey());
        }
        if (!group.equals("Todos") && !all.contains(group)) all.add(group);
        groupBar.removeAllViews();
        for (String gname : all) {
            Integer n = counts.get(gname);
            String label = gname.equals("Todos") ? "Todos" : gname + (n == null ? "" : " (" + n + ")");
            Button b = btn(gname.equals(group) ? "● " + label : label, gname.equals(group));
            b.setBackground(rounded(gname.equals(group) ? ACCENT : SURFACE2, 999));
            b.setTextSize(13);
            b.setMinHeight(dp(38)); b.setMinimumHeight(dp(38));
            LinearLayout.LayoutParams p = lp(-2, dp(38));
            p.rightMargin = dp(8);
            final String chosen = gname;
            b.setOnClickListener(v -> { group = chosen; groupBarSignature = ""; syncChips(); refresh(); });
            groupBar.addView(b, p);
        }
        if (sorted.size() > 40) {
            TextView more = tv("…e mais " + (sorted.size() - 40) + " grupos (usa a busca 🔎)", 14, MUTED);
            groupBar.addView(more);
        }
    }

    void zap(int dir) {
        List<Ch> base = shown.isEmpty() ? channels : shown;
        if (base.isEmpty()) { toast("Nenhum canal na lista"); return; }
        int idx = currentCh == null ? -1 : base.indexOf(currentCh);
        int next = idx < 0 ? 0 : (idx + dir + base.size()) % base.size();
        play(base.get(next));
    }

    void markHealth(Ch c, int health) {
        if (c == null) return;
        boolean changed = c.health != health;
        c.health = health;
        c.healthTs = System.currentTimeMillis();
        saveHealth();
        if (changed && channelAdapter != null) runOnUiThread(() -> channelAdapter.notifyDataSetChanged());
    }

    void saveHealth() {
        StringBuilder sb = new StringBuilder();
        for (Ch c : channels) if (c.health != 0)
            sb.append(c.health).append("\t").append(c.healthTs).append("\t").append(c.url).append("\n");
        try (FileOutputStream out = openFileOutput("health.tsv", MODE_PRIVATE)) {
            out.write(sb.toString().getBytes("UTF-8"));
        } catch (Exception e) { log("Saúde: erro ao salvar " + e); }
    }

    void loadHealth() {
        try {
            File f = new File(getFilesDir(), "health.tsv");
            if (!f.exists()) return;
            Map<String, long[]> map = new HashMap<>();
            String text = new String(readBytes(new FileInputStream(f), 20 * 1024 * 1024), "UTF-8");
            for (String line : text.split("\n")) {
                String[] parts = line.split("\t", 3);
                if (parts.length == 3) {
                    try { map.put(parts[2].trim(), new long[]{Long.parseLong(parts[0]), Long.parseLong(parts[1])}); }
                    catch (Exception e) {}
                }
            }
            int applied = 0;
            for (Ch c : channels) {
                long[] h = map.get(c.url.trim());
                if (h != null) { c.health = (int) h[0]; c.healthTs = h[1]; applied++; }
            }
            if (applied > 0) log("Saúde: " + applied + " canais com sinal conhecido de antes");
        } catch (Exception e) { log("Saúde: erro ao carregar " + e); }
    }

    void play(Ch c) {
        show(pagePlayer);
        currentCh = c;
        retryCount = 0;
        if (retryTask != null) handler.removeCallbacks(retryTask);
        nowPlaying.setText("▶ " + c.name);
        if (playerTitle != null) playerTitle.setText(c.name);
        if (playerMeta != null) playerMeta.setText(
                (c.group == null ? "" : c.group)
                + (c.health == 2 ? "  •  ⚠ sem sinal da última vez" : c.health == 1 ? "  •  ● com sinal" : ""));
        prefs.edit().putString("lastName", c.name).putString("lastUrl", c.url).apply();
        startPlayback();
    }

    void startPlayback() {
        Ch c = currentCh;
        if (c == null) return;
        ensurePlayer();
        caption.setText(""); caption.setVisibility(View.GONE); if (subtitleView != null) subtitleView.setCues(null); cueEvents = 0; lastCueLog = 0; emptyCueEvents = 0; cueSamplesLogged = 0; lastTrackLogSig = "";
        status.setText(retryCount == 0 ? "Carregando…" : "Tentando de novo (" + retryCount + "/3)…");
        status.setTextColor(MUTED);
        resumeBtn.setVisibility(View.GONE);
        if (retryBtn != null) retryBtn.setVisibility(View.GONE);
        Map<String, String> headers = new HashMap<>();
        headers.put("Accept", "*/*");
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
            DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                    .setUserAgent("Mozilla/5.0 (Linux; Android 14; SM-A155M) AppleWebKit/537.36 "
                            + "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
                    .setDefaultRequestProperties(headers)
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(12000)
                    .setReadTimeoutMs(15000);
            DefaultDataSource.Factory dataSourceFactory =
                    new DefaultDataSource.Factory(this, httpFactory);
            androidx.media3.exoplayer.source.MediaSource mediaSource =
                    new DefaultMediaSourceFactory(dataSourceFactory)
                            .createMediaSource(MediaItem.fromUri(Uri.parse(c.url)));
            player.setMediaSource(mediaSource);
            player.prepare();
            player.play();
            final Ch playingCh = c;
            handler.postDelayed(() -> {
                if (currentCh == playingCh && player != null && player.isPlaying()
                        && countTextTracks() > 0 && cueEvents == 0)
                    log("Legenda: faixa existe mas NENHUMA cue chegou em 20s "
                            + "(fonte não manda texto ou manda só em trechos com fala)");
            }, 20000);
        } catch (Exception e) {
            status.setText("Não deu play 😢 " + e.getMessage());
            status.setTextColor(ERR);
            if (retryBtn != null) retryBtn.setVisibility(View.VISIBLE);
            log("Player: ERRO ao abrir: " + e);
        }
    }

    void toast(String t) { Toast.makeText(this, t, Toast.LENGTH_LONG).show(); }

    @Override protected void onActivityResult(int rq, int rc, Intent d) {
        super.onActivityResult(rq, rc, d);
        if (rq == reqFile && rc == RESULT_OK && d != null) {
            setBusy(true, "Lendo o arquivo…");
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
                        r = parseZip(pb, "Lendo o ZIP");
                    } else {
                        r = parseStream(pb, Charset.forName("UTF-8"), "Lendo o arquivo");
                        if (r.hlsStream && r.extinf == 0) {
                            log("Arquivo: .m3u8 é stream HLS único (variantes=" + r.hlsVariants
                                    + ", segmentos=" + r.hlsSegments + ") sem endereço tocável — nada importado");
                            r.channels.clear();
                            r.firstContent = "stream HLS único (.m3u8 de um canal só, sem link) — cola o link dele no campo de link";
                        }
                    }
                    log("Arquivo: " + r.bytes + " bytes lidos em fluxo");
                    logParse("arquivo", r, r.firstContent);
                    runOnUiThread(() -> { setBusy(false, null); applyImport(r, r.firstContent, "arquivo"); });
                } catch (OutOfMemoryError e) {
                    log("Arquivo: ERRO memória insuficiente pra lista desse tamanho");
                    runOnUiThread(() -> { setBusy(false, null);
                        setInsertStatus("Arquivo grande demais pra memória do aparelho 😢\nDivide a lista em partes menores e importa uma de cada vez (elas somam).", ERR); });
                } catch (Exception e) {
                    log("Arquivo: ERRO " + e);
                    runOnUiThread(() -> {
                        setBusy(false, null);
                        setInsertStatus("Não consegui abrir o arquivo 😢\nMotivo: " + e.getMessage(), ERR);
                    });
                }
            }).start();
        }
    }

    // ---------- Atualização (método Constela: versao.json + apk.b64) ----------
    void checkUpdates(boolean manual) {
        if (manual) {
            if (updateBtn != null) { updateBtn.setEnabled(false); updateBtn.setText("🔄 Procurando…"); }
            if (headerUpdateBtn != null) { headerUpdateBtn.setEnabled(false); headerUpdateBtn.setText("⏳"); }
            toast("🔄 Procurando atualização…");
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
                        if (updateBtn != null) { updateBtn.setEnabled(true); updateBtn.setText("🔄 Procurar atualizações"); }
                        if (headerUpdateBtn != null) { headerUpdateBtn.setEnabled(true); headerUpdateBtn.setText("🔄"); }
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
                        if (updateBtn != null) { updateBtn.setEnabled(true); updateBtn.setText("🔄 Procurar atualizações"); }
                        if (headerUpdateBtn != null) { headerUpdateBtn.setEnabled(true); headerUpdateBtn.setText("🔄"); }
                        if (updateStatus != null) updateStatus.setText("Não consegui ler a versão no GitHub 😢 Tenta de novo.");
                    });
                    log("Atualização: versao.json sem campos esperados");
                }
            } catch (Exception e) {
                log("Atualização: não consegui conferir (" + e.getMessage() + ")");
                if (manual) runOnUiThread(() -> {
                    if (updateBtn != null) { updateBtn.setEnabled(true); updateBtn.setText("🔄 Procurar atualizações"); }
                        if (headerUpdateBtn != null) { headerUpdateBtn.setEnabled(true); headerUpdateBtn.setText("🔄"); }
                    if (updateStatus != null)
                        updateStatus.setText("Erro ao procurar atualização 😢 Confere a internet e tenta de novo.");
                    toast("Erro ao procurar atualização 😢");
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
}
