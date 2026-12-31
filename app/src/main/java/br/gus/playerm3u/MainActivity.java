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
import java.util.zip.GZIPInputStream;
import androidx.media3.common.*;
import androidx.media3.common.text.*;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.*;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;

/**
 * LumeTV v1.5 — player M3U pessoal, foco em legenda.
 * Sem lista embutida: os links são do usuário e ficam só no aparelho.
 * Interface e estados seguem design_interface_aprendizado.py (checklist LumeTV).
 */
public class MainActivity extends Activity {
    static final String VERSION = "1.5";
    static final int VERSION_CODE = 6;

    // Paleta (tema escuro roxo, contraste alto)
    static final int BG = Color.rgb(15, 11, 30);
    static final int SURFACE = Color.rgb(30, 22, 54);
    static final int SURFACE2 = Color.rgb(42, 31, 74);
    static final int ACCENT = Color.rgb(124, 58, 237);
    static final int ACCENT_SOFT = Color.rgb(167, 139, 250);
    static final int TEXT = Color.WHITE;
    static final int MUTED = Color.rgb(196, 181, 253);
    static final int OK = Color.rgb(74, 222, 128);
    static final int ERR = Color.rgb(248, 113, 113);
    static final int WARN = Color.rgb(251, 191, 36);

    static class Ch {
        String name, group, url, lang = "", country = "", searchKey = "";
        Ch(String n, String g, String u) { name = n; group = g; url = u; }
        void refreshKey() {
            searchKey = (name + " " + group + " " + lang + " " + country).toLowerCase(Locale.ROOT);
        }
        boolean isBrazilPortuguese() {
            String l = (lang + " " + country + " " + group).toLowerCase(Locale.ROOT);
            return l.contains("portugu") || l.contains("brazil") || l.contains("brasil")
                    || lang.equalsIgnoreCase("por") || lang.equalsIgnoreCase("pt")
                    || lang.toLowerCase(Locale.ROOT).startsWith("pt-")
                    || country.equalsIgnoreCase("BR");
        }
    }

    static class ParseResult {
        List<Ch> channels = new ArrayList<>();
        int lines, extinf, urls, skipped, groups;
        String firstContent = "";
    }

    List<Ch> channels = new ArrayList<>(), shown = new ArrayList<>();
    String group = "Todos";
    boolean favOnly = false;
    boolean brOnly = false;
    String groupBarSignature = "";
    BaseAdapter channelAdapter;
    SharedPreferences prefs;
    Set<String> favs;

    LinearLayout root, pageChannels, pageInsert, pagePlayer, pageLogs;
    Button tabPlayer, tabChannels, tabInsert, tabLogs;
    ListView list;
    EditText search, urlIn, pasteIn;
    TextView status, nowPlaying, caption, insertStatus, channelsHeader, emptyText, logView;
    Button emptyBtn, favBtn, brBtn, allBtn, fetchBtn, resumeBtn, retryBtn, replaceBtn, playPauseBtn, updateBtn;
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
        b.setTextSize(17);
        b.setTextColor(TEXT);
        b.setAllCaps(false);
        b.setBackground(rounded(primary ? ACCENT : SURFACE2, 14));
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        b.setMinHeight(dp(52));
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
        e.setHintTextColor(Color.rgb(148, 140, 180));
        e.setTextColor(TEXT);
        e.setTextSize(17);
        e.setBackground(rounded(SURFACE, 14));
        e.setPadding(dp(16), dp(16), dp(16), dp(16));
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

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("p", 0);
        favs = new HashSet<>(prefs.getStringSet("favs", new HashSet<>()));
        capSize = prefs.getFloat("capSize", 22);
        logBuf.append(prefs.getString("logs", ""));

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(14), dp(10), dp(14), dp(10));
        setContentView(root);

        TextView title = tv("📺 LumeTV", 27, TEXT);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);
        root.addView(tv("Tua lista, teu canal, com legenda quando a fonte traz.", 15, MUTED));

        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(0, dp(8), 0, dp(8));
        tabPlayer = btn("▶ Assistir", false);
        tabChannels = btn("Canais", false);
        tabInsert = btn("＋ Lista", false);
        tabLogs = btn("Logs", false);
        for (Button t : new Button[]{tabPlayer, tabChannels, tabInsert, tabLogs}) {
            t.setTextSize(15);
            LinearLayout.LayoutParams p = lpW(0, -2, 1);
            p.rightMargin = dp(6);
            tabs.addView(t, p);
        }
        root.addView(tabs);

        buildPlayer();
        buildChannels();
        buildInsert();
        buildLogs();
        tabPlayer.setOnClickListener(v -> show(pagePlayer));
        tabChannels.setOnClickListener(v -> show(pageChannels));
        tabInsert.setOnClickListener(v -> show(pageInsert));
        tabLogs.setOnClickListener(v -> { show(pageLogs); logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN)); });

        log("LumeTV v" + VERSION + " aberto (Android " + Build.VERSION.RELEASE + ")");
        loadSaved();
        show(channels.isEmpty() ? pageInsert : pageChannels);
        refresh();
        checkUpdates(false);
    }

    void show(View p) {
        pagePlayer.setVisibility(p == pagePlayer ? View.VISIBLE : View.GONE);
        pageChannels.setVisibility(p == pageChannels ? View.VISIBLE : View.GONE);
        insertScroll.setVisibility(p == pageInsert ? View.VISIBLE : View.GONE);
        pageLogs.setVisibility(p == pageLogs ? View.VISIBLE : View.GONE);
        tabPlayer.setBackground(rounded(p == pagePlayer ? ACCENT : SURFACE2, 14));
        tabChannels.setBackground(rounded(p == pageChannels ? ACCENT : SURFACE2, 14));
        tabInsert.setBackground(rounded(p == pageInsert ? ACCENT : SURFACE2, 14));
        tabLogs.setBackground(rounded(p == pageLogs ? ACCENT : SURFACE2, 14));
    }

    // ---------- Player (Media3/ExoPlayer) ----------
    void buildPlayer() {
        pagePlayer = new LinearLayout(this);
        pagePlayer.setOrientation(LinearLayout.VERTICAL);
        root.addView(pagePlayer, lpW(-1, 0, 1));

        nowPlaying = tv("Nenhum canal tocando ainda.", 20, TEXT);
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
        videoSurface = new SurfaceView(this);
        videoFrame.addView(videoSurface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        caption = tv("", capSize, TEXT);
        caption.setGravity(Gravity.CENTER);
        caption.setBackgroundColor(Color.argb(170, 0, 0, 0));
        caption.setPadding(dp(10), dp(6), dp(10), dp(6));
        videoFrame.addView(caption, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        videoFrame.setOnClickListener(v -> {
            if (player != null && player.getPlaybackState() != Player.STATE_IDLE) {
                if (player.isPlaying()) player.pause(); else player.play();
            }
        });
        pagePlayer.addView(videoFrame, lpM(-1, 0, 10));
        ((LinearLayout.LayoutParams) videoFrame.getLayoutParams()).weight = 1;

        LinearLayout row = new LinearLayout(this);
        playPauseBtn = btn("⏸ Pausar", true);
        Button cc = btn("💬 Legenda", true), am = btn("A−", false), ap = btn("A+", false), stop = btn("⏹ Parar", false);
        playPauseBtn.setOnClickListener(v -> {
            if (player == null) { toast("Toca um canal primeiro"); return; }
            if (player.isPlaying()) player.pause(); else player.play();
        });
        cc.setOnClickListener(v -> pickSubtitle());
        am.setOnClickListener(v -> { capSize = Math.max(14, capSize - 3); caption.setTextSize(capSize); prefs.edit().putFloat("capSize", capSize).apply(); });
        ap.setOnClickListener(v -> { capSize = Math.min(42, capSize + 3); caption.setTextSize(capSize); prefs.edit().putFloat("capSize", capSize).apply(); });
        stop.setOnClickListener(v -> stopPlayback(true));
        row.addView(playPauseBtn, lpW(0, -2, 1.1f));
        row.addView(cc, lpW(0, -2, 1.2f));
        row.addView(am, lpW(0, -2, 0.55f));
        row.addView(ap, lpW(0, -2, 0.55f));
        row.addView(stop, lpW(0, -2, 0.9f));
        pagePlayer.addView(row, lpM(-1, -2, 10));

        status = tv("", 16, MUTED);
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
                .setSelectUndeterminedTextLanguage(true));
        player = new ExoPlayer.Builder(this)
                .setTrackSelector(selector)
                .build();
        player.setVideoSurfaceView(videoSurface);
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
                } else if (state == Player.STATE_ENDED) {
                    status.setText("O canal terminou (fim da transmissão).");
                    status.setTextColor(MUTED);
                }
            }
            @Override public void onIsPlayingChanged(boolean isPlaying) {
                playPauseBtn.setText(isPlaying ? "⏸ Pausar" : "▶ Tocar");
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
                    status.setText("Não deu play 😢 " + humanPlayerError(error)
                            + " Toca em Tentar de novo ou escolhe outro canal — detalhes em Logs.");
                    status.setTextColor(ERR);
                    if (retryBtn != null) retryBtn.setVisibility(View.VISIBLE);
                }
            }
            @Override public void onCues(CueGroup cueGroup) {
                StringBuilder sb = new StringBuilder();
                for (Cue cue : cueGroup.cues) {
                    if (cue.text != null) {
                        if (sb.length() > 0) sb.append("\n");
                        sb.append(cue.text);
                    }
                }
                caption.setText(sb.toString());
            }
            @Override public void onVideoSizeChanged(VideoSize size) {
                videoW = size.width;
                videoH = size.height;
                adjustVideoSize();
            }
            @Override public void onTracksChanged(Tracks tracks) {
                log("Player: faixas atualizadas, legenda=" + countTextTracks());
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
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(w, h, Gravity.CENTER);
            videoSurface.setLayoutParams(p);
        });
    }

    void stopPlayback(boolean byUser) {
        if (retryTask != null) handler.removeCallbacks(retryTask);
        currentCh = null;
        retryCount = 0;
        if (retryBtn != null) retryBtn.setVisibility(View.GONE);
        if (player != null) player.stop();
        caption.setText("");
        if (byUser) {
            nowPlaying.setText("Parado.");
            status.setText("");
            playPauseBtn.setText("▶ Tocar");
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
                            status.setText("Tocando ▶  •  Legenda ligada");
                            status.setTextColor(OK);
                        } else {
                            player.setTrackSelectionParameters(player.getTrackSelectionParameters()
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                    .build());
                            caption.setText("");
                            log("Legenda: desligada");
                        }
                    } catch (Exception e) { toast("Não consegui trocar a legenda"); log("Legenda: erro " + e); }
                }).show();
    }

    // ---------- Canais ----------
    void buildChannels() {
        pageChannels = new LinearLayout(this);
        pageChannels.setOrientation(LinearLayout.VERTICAL);
        root.addView(pageChannels, lpW(-1, 0, 1));

        channelsHeader = tv("", 18, TEXT);
        channelsHeader.setTypeface(null, Typeface.BOLD);
        pageChannels.addView(channelsHeader);

        search = et("🔎 Buscar canal ou grupo…");
        search.setSingleLine(true);
        pageChannels.addView(search, lpM(-1, -2, 6));
        search.addTextChangedListener(new TextWatcher() {
            public void afterTextChanged(Editable e) { refresh(); }
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
        });

        groupScroll = new HorizontalScrollView(this);
        groupScroll.setHorizontalScrollBarEnabled(false);
        groupBar = new LinearLayout(this);
        groupBar.setPadding(0, dp(8), 0, dp(4));
        groupScroll.addView(groupBar);
        pageChannels.addView(groupScroll);

        LinearLayout chipRow = new LinearLayout(this);
        allBtn = btn("Todos", true);
        brBtn = btn("🇧🇷 Brasil/Português", false);
        favBtn = btn("⭐ Favoritos", false);
        for (Button b : new Button[]{allBtn, brBtn, favBtn}) b.setTextSize(15);
        allBtn.setOnClickListener(v -> { brOnly = false; favOnly = false; group = "Todos"; syncChips(); refresh(); });
        brBtn.setOnClickListener(v -> { brOnly = !brOnly; syncChips(); refresh(); });
        favBtn.setOnClickListener(v -> { favOnly = !favOnly; syncChips(); refresh(); });
        chipRow.addView(allBtn, lpW(0, -2, 0.8f));
        LinearLayout.LayoutParams bp = lpW(0, -2, 1.6f); bp.leftMargin = dp(6); bp.rightMargin = dp(6);
        chipRow.addView(brBtn, bp);
        chipRow.addView(favBtn, lpW(0, -2, 1.1f));
        pageChannels.addView(chipRow, lpM(-1, -2, 6));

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
        list.setOnItemClickListener((p, v, pos, id) -> play(shown.get(pos)));
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            Ch c = shown.get(pos);
            if (favs.contains(c.url)) favs.remove(c.url); else favs.add(c.url);
            prefs.edit().putStringSet("favs", favs).apply();
            toast(favs.contains(c.url) ? "⭐ Favoritado: " + c.name : "Removido dos favoritos");
            log("Favorito " + (favs.contains(c.url) ? "adicionado" : "removido") + ": " + c.name);
            refresh();
            return true;
        });
        pageChannels.addView(tv("Toque: assistir  •  Toque longo: favoritar ⭐", 14, MUTED));
    }

    void syncChips() {
        if (allBtn == null) return;
        boolean all = !brOnly && !favOnly && group.equals("Todos");
        allBtn.setBackground(rounded(all ? ACCENT : SURFACE2, 14));
        brBtn.setBackground(rounded(brOnly ? ACCENT : SURFACE2, 14));
        brBtn.setText(brOnly ? "● 🇧🇷 Brasil/Português" : "🇧🇷 Brasil/Português");
        favBtn.setBackground(rounded(favOnly ? ACCENT : SURFACE2, 14));
        favBtn.setText(favOnly ? "● ⭐ Favoritos" : "⭐ Favoritos");
    }

    // ---------- Inserir lista ----------
    void buildInsert() {
        pageInsert = new LinearLayout(this);
        pageInsert.setOrientation(LinearLayout.VERTICAL);
        pageInsert.setPadding(0, 0, 0, dp(24));
        insertScroll = new ScrollView(this);
        insertScroll.addView(pageInsert);
        root.addView(insertScroll, lpW(-1, 0, 1));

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

        Button gf = btn("📂 Abrir arquivo .m3u do celular", false);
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

        Button clearBtn = btn("🗑 Limpar lista (apagar todos os canais)", false);
        clearBtn.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Limpar lista?")
                .setMessage("Apaga os " + channels.size() + " canais salvos neste aparelho. "
                        + "Favoritos também são apagados. Não dá pra desfazer.")
                .setPositiveButton("Apagar tudo", (d, w) -> {
                    channels = new ArrayList<>();
                    favs.clear();
                    prefs.edit().putStringSet("favs", favs).apply();
                    savePlaylist("#EXTM3U\n");
                    group = "Todos"; favOnly = false; brOnly = false; syncChips();
                    refresh();
                    setInsertStatus("Lista limpa. Adiciona uma nova quando quiser 🙂", MUTED);
                    log("Lista limpa pelo usuário");
                })
                .setNegativeButton("Cancelar", null).show());
        pageInsert.addView(clearBtn, lpM(-1, -2, 10));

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
        root.addView(pageLogs, lpW(-1, 0, 1));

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
        // Link direto de um canal só (.m3u8/.ts/.mp4) não é lista: vira 1 canal.
        String path = u.split("\\?")[0].toLowerCase();
        if ((path.endsWith(".m3u8") || path.endsWith(".ts") || path.endsWith(".mp4"))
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
                String text = download(url);
                ParseResult r = parse(text);
                logParse("download", r, text);
                runOnUiThread(() -> { setBusy(false, null); applyImport(r, text, "link"); });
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

    void logParse(String source, ParseResult r, String text) {
        log("Parse (" + source + "): linhas=" + r.lines + " EXTINF=" + r.extinf
                + " urls=" + r.urls + " canais=" + r.channels.size()
                + " grupos=" + r.groups + " ignoradas=" + r.skipped);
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
    String download(String urlStr) throws Exception {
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
            byte[] bytes = readBytes(in, 40 * 1024 * 1024);
            c.disconnect();
            log("Download: " + bytes.length + " bytes recebidos");
            String charset = "UTF-8";
            if (type != null) {
                Matcher m = Pattern.compile("charset=([\\w-]+)").matcher(type);
                if (m.find()) charset = m.group(1);
            }
            try {
                return new String(bytes, Charset.forName(charset));
            } catch (Exception e) {
                return new String(bytes, "UTF-8");
            }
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
            if (out.size() > cap) throw new IOException("lista grande demais (>40 MB)");
        }
        in.close();
        return out.toByteArray();
    }

    static String readAll(InputStream in, int cap) throws IOException {
        if (in == null) return "";
        return new String(readBytes(in, cap), "UTF-8");
    }

    // ---------- Parser M3U robusto ----------
    static ParseResult parse(String text) {
        ParseResult r = new ParseResult();
        if (text == null) return r;
        String clean = text.replace("\uFEFF", "");
        String name = null, grp = "Sem grupo", extGrp = null, lang = "", country = "";
        Set<String> groups = new HashSet<>();
        for (String raw : clean.split("\\r?\\n")) {
            String l = raw.trim();
            r.lines++;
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
                name = extinfName(l);
                if (name == null || name.isEmpty()) name = attr(l, "tvg-name");
                if (name == null || name.isEmpty()) name = "Canal " + (r.channels.size() + 1);
            } else if (low.startsWith("#extgrp:")) {
                extGrp = l.substring(8).trim();
                if (extGrp.isEmpty()) extGrp = null;
            } else if (l.startsWith("#")) {
                // #EXTM3U, #EXTVLCOPT, #KODIPROP etc.: ignora, mantém nome pendente
                continue;
            } else if (isUrl(l)) {
                r.urls++;
                String n = name;
                if (n == null) n = guessName(l, r.channels.size() + 1);
                Ch ch = new Ch(n, grp, l.replace(" ", "%20"));
                ch.lang = lang;
                ch.country = country;
                ch.refreshKey();
                r.channels.add(ch);
                lang = "";
                country = "";
                groups.add(grp);
                name = null;
                grp = extGrp != null ? extGrp : "Sem grupo";
            } else {
                r.skipped++;
            }
        }
        r.groups = groups.size();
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
            sb.append(",").append(n).append("\n");
            sb.append(c.url).append("\n");
        }
        return sb.toString();
    }

    void savePlaylist(String rawText) {
        try (FileOutputStream out = openFileOutput("playlist.m3u", MODE_PRIVATE)) {
            out.write(rawText.getBytes("UTF-8"));
            log("Lista salva no aparelho (" + rawText.length() + " caracteres)");
        } catch (Exception e) {
            log("Salvar lista: ERRO " + e);
        }
    }

    void loadSaved() {
        try {
            File f = new File(getFilesDir(), "playlist.m3u");
            String text = null;
            if (f.exists()) {
                text = new String(readBytes(new FileInputStream(f), 40 * 1024 * 1024), "UTF-8");
            } else {
                String old = prefs.getString("playlist", "");
                if (!old.isEmpty()) { text = old; savePlaylist(old); log("Lista antiga migrada do armazenamento anterior"); }
            }
            if (text != null && !text.isEmpty()) {
                ParseResult r = parse(text);
                channels = r.channels;
                log("Lista salva carregada: " + channels.size() + " canais");
            }
        } catch (Exception e) {
            log("Carregar lista salva: ERRO " + e);
        }
    }

    // ---------- Lista de canais ----------
    void refresh() {
        if (list == null) return;
        String q = search == null ? "" : search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (Ch c : channels) {
            if (!group.equals("Todos") && !c.group.equals(group)) continue;
            if (brOnly && !c.isBrazilPortuguese()) continue;
            if (favOnly && !favs.contains(c.url)) continue;
            if (!q.isEmpty()) {
                if (c.searchKey.isEmpty()) c.refreshKey();
                if (!c.searchKey.contains(q)) continue;
            }
            shown.add(c);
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
            } else if (brOnly) {
                emptyText.setText("Nenhum canal Brasil/Português nesta lista.\n"
                        + "O filtro usa o idioma/país que a própria lista informa; "
                        + "se ela não traz isso, volta pra “Todos” e usa a busca.");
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
                    TextView n, g, star;
                    if (v instanceof LinearLayout && v.getTag() instanceof TextView[]) {
                        row = (LinearLayout) v;
                        TextView[] tags = (TextView[]) v.getTag();
                        n = tags[0]; g = tags[1]; star = tags[2];
                    } else {
                        row = new LinearLayout(MainActivity.this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setBackground(rounded(SURFACE, 14));
                        row.setPadding(dp(16), dp(12), dp(16), dp(12));
                        LinearLayout col = new LinearLayout(MainActivity.this);
                        col.setOrientation(LinearLayout.VERTICAL);
                        n = tv("", 18, TEXT);
                        n.setTypeface(null, Typeface.BOLD);
                        n.setPadding(0, 0, 0, 0);
                        n.setSingleLine(true);
                        n.setEllipsize(TextUtils.TruncateAt.END);
                        g = tv("", 14, MUTED);
                        g.setPadding(0, dp(2), 0, 0);
                        g.setSingleLine(true);
                        g.setEllipsize(TextUtils.TruncateAt.END);
                        col.addView(n);
                        col.addView(g);
                        row.addView(col, lpW(0, -2, 1));
                        star = tv("⭐", 20, WARN);
                        row.addView(star);
                        TextView play = tv("▶", 20, ACCENT_SOFT);
                        play.setPadding(dp(10), 0, 0, 0);
                        row.addView(play);
                        row.setTag(new TextView[]{n, g, star});
                    }
                    n.setText(c.name);
                    String meta = c.group;
                    if (!c.lang.isEmpty()) meta += "  •  " + c.lang;
                    if (!c.country.isEmpty()) meta += "  •  " + c.country;
                    g.setText(meta);
                    star.setVisibility(favs.contains(c.url) ? View.VISIBLE : View.GONE);
                    return row;
                }
            };
            list.setAdapter(channelAdapter);
        } else {
            channelAdapter.notifyDataSetChanged();
        }
        rebuildGroupBarIfNeeded();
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
            b.setTextSize(15);
            b.setMinHeight(dp(46));
            LinearLayout.LayoutParams p = lp(-2, -2);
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

    void play(Ch c) {
        show(pagePlayer);
        currentCh = c;
        retryCount = 0;
        if (retryTask != null) handler.removeCallbacks(retryTask);
        nowPlaying.setText("▶ " + c.name);
        prefs.edit().putString("lastName", c.name).putString("lastUrl", c.url).apply();
        startPlayback();
    }

    void startPlayback() {
        Ch c = currentCh;
        if (c == null) return;
        ensurePlayer();
        caption.setText("");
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
                    .setConnectTimeoutMs(20000)
                    .setReadTimeoutMs(30000);
            DefaultDataSource.Factory dataSourceFactory =
                    new DefaultDataSource.Factory(this, httpFactory);
            androidx.media3.exoplayer.source.MediaSource mediaSource =
                    new DefaultMediaSourceFactory(dataSourceFactory)
                            .createMediaSource(MediaItem.fromUri(Uri.parse(c.url)));
            player.setMediaSource(mediaSource);
            player.prepare();
            player.play();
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
                    String text = new String(readBytes(
                            getContentResolver().openInputStream(d.getData()),
                            40 * 1024 * 1024), "UTF-8");
                    ParseResult r = parse(text);
                    logParse("arquivo", r, text);
                    runOnUiThread(() -> { setBusy(false, null); applyImport(r, text, "arquivo"); });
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
                        if (updateStatus != null) updateStatus.setText("Não consegui ler a versão no GitHub 😢 Tenta de novo.");
                    });
                    log("Atualização: versao.json sem campos esperados");
                }
            } catch (Exception e) {
                log("Atualização: não consegui conferir (" + e.getMessage() + ")");
                if (manual) runOnUiThread(() -> {
                    if (updateBtn != null) { updateBtn.setEnabled(true); updateBtn.setText("🔄 Procurar atualizações"); }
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
