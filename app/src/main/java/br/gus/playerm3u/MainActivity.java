package br.gus.playerm3u;
import android.app.*;import android.content.*;import android.graphics.Color;import android.media.*;import android.net.Uri;import android.os.*;import android.text.*;import android.view.*;import android.widget.*;
import java.io.*;import java.net.*;import java.util.*;import java.util.regex.*;
public class MainActivity extends Activity{
 static class Ch{String name,group,url;Ch(String n,String g,String u){name=n;group=g;url=u;}}
 List<Ch> channels=new ArrayList<>(),shown=new ArrayList<>();
 String group="Todos";boolean favOnly=false;SharedPreferences prefs;Set<String> favs;
 LinearLayout root,pageChannels,pageInsert,pagePlayer;ListView list;EditText search,urlIn,pasteIn;TextView status,nowPlaying,caption;HorizontalScrollView groupScroll;LinearLayout groupBar;
 VideoView video;MediaPlayer mp;float capSize=22;int reqFile=7;
 int dp(int v){return (int)(v*getResources().getDisplayMetrics().density);}
 Button btn(String t){Button b=new Button(this);b.setText(t);b.setTextSize(18);b.setTextColor(Color.WHITE);b.setBackgroundColor(Color.rgb(88,28,135));b.setPadding(dp(16),dp(14),dp(16),dp(14));return b;}
 TextView tv(String t,float s){TextView v=new TextView(this);v.setText(t);v.setTextSize(s);v.setTextColor(Color.WHITE);v.setPadding(dp(8),dp(8),dp(8),dp(8));return v;}
 EditText et(String hint){EditText e=new EditText(this);e.setHint(hint);e.setHintTextColor(Color.LTGRAY);e.setTextColor(Color.WHITE);e.setTextSize(18);e.setBackgroundColor(Color.rgb(40,25,70));e.setPadding(dp(14),dp(14),dp(14),dp(14));return e;}
 @Override protected void onCreate(Bundle b){super.onCreate(b);prefs=getSharedPreferences("p",0);favs=new HashSet<>(prefs.getStringSet("favs",new HashSet<>()));
  root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(Color.rgb(22,10,46));setContentView(root);
  root.addView(tv("📺 LumeTV",26));
  LinearLayout tabs=new LinearLayout(this);
  Button t1=btn("▶ Assistir"),t2=btn("📺 Canais"),t3=btn("➕ Inserir M3U");
  tabs.addView(t1,new LinearLayout.LayoutParams(0,-2,1));tabs.addView(t2,new LinearLayout.LayoutParams(0,-2,1));tabs.addView(t3,new LinearLayout.LayoutParams(0,-2,1));root.addView(tabs);
  buildPlayer();buildChannels();buildInsert();
  t1.setOnClickListener(v->show(pagePlayer));t2.setOnClickListener(v->show(pageChannels));t3.setOnClickListener(v->show(pageInsert));
  String saved=prefs.getString("playlist","");if(!saved.isEmpty())parse(saved);
  show(channels.isEmpty()?pageInsert:pageChannels);refresh();checkUpdates();
 }
 void show(View p){pagePlayer.setVisibility(p==pagePlayer?View.VISIBLE:View.GONE);pageChannels.setVisibility(p==pageChannels?View.VISIBLE:View.GONE);pageInsert.setVisibility(p==pageInsert?View.VISIBLE:View.GONE);}
 void buildPlayer(){pagePlayer=new LinearLayout(this);pagePlayer.setOrientation(LinearLayout.VERTICAL);root.addView(pagePlayer,new LinearLayout.LayoutParams(-1,0,1));
  nowPlaying=tv("Nenhum canal tocando. Vai em Canais e toca num canal.",20);pagePlayer.addView(nowPlaying);
  FrameLayout fr=new FrameLayout(this);video=new VideoView(this);fr.addView(video,new FrameLayout.LayoutParams(-1,-1));
  caption=tv("",capSize);caption.setGravity(Gravity.CENTER);caption.setBackgroundColor(Color.argb(160,0,0,0));
  FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);fr.addView(caption,cp);
  pagePlayer.addView(fr,new LinearLayout.LayoutParams(-1,0,1));
  MediaController mc=new MediaController(this);mc.setAnchorView(video);video.setMediaController(mc);
  video.setOnPreparedListener(m->{mp=m;status.setText("Tocando ▶");try{m.setOnTimedTextListener((p,t)->runOnUiThread(()->caption.setText(t==null?"":t.getText())));}catch(Exception e){}
   // ativa primeira faixa de legenda se existir
   try{MediaPlayer.TrackInfo[] ti=m.getTrackInfo();for(int i=0;i<ti.length;i++)if(ti[i].getTrackType()==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT||ti[i].getTrackType()==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_SUBTITLE){m.selectTrack(i);break;}}catch(Exception e){}});
  video.setOnErrorListener((m,w,e)->{status.setText("Não deu play 😢 O link pode ter vencido ou o formato não toca no celular. Tenta outro canal.");return true;});
  LinearLayout row=new LinearLayout(this);Button cc=btn("💬 Legenda"),am=btn("A−"),ap=btn("A+"),stop=btn("⏹ Parar");
  cc.setOnClickListener(v->pickSubtitle());am.setOnClickListener(v->{capSize=Math.max(14,capSize-3);caption.setTextSize(capSize);});ap.setOnClickListener(v->{capSize=Math.min(40,capSize+3);caption.setTextSize(capSize);});
  stop.setOnClickListener(v->{video.stopPlayback();caption.setText("");nowPlaying.setText("Parado.");});
  row.addView(cc,new LinearLayout.LayoutParams(0,-2,1));row.addView(am);row.addView(ap);row.addView(stop,new LinearLayout.LayoutParams(0,-2,1));pagePlayer.addView(row);
  status=tv("",17);pagePlayer.addView(status);
 }
 void pickSubtitle(){if(mp==null){toast("Toca um canal primeiro");return;}
  try{MediaPlayer.TrackInfo[] ti=mp.getTrackInfo();List<String> names=new ArrayList<>();List<Integer> idx=new ArrayList<>();
   for(int i=0;i<ti.length;i++){int ty=ti[i].getTrackType();if(ty==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT||ty==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_SUBTITLE){idx.add(i);String lang="";try{lang=ti[i].getLanguage();}catch(Exception e){}names.add("Legenda "+(names.size()+1)+(lang==null||lang.isEmpty()?"":" ("+lang+")"));}}
   if(names.isEmpty()){toast("Esse canal não traz faixa de legenda 😢");return;}
   names.add("Desligar legenda");
   new AlertDialog.Builder(this).setTitle("Legenda").setItems(names.toArray(new String[0]),(d,w)->{try{if(w<idx.size())mp.selectTrack(idx.get(w));else for(int i:idx)mp.deselectTrack(i);}catch(Exception e){toast("Não consegui trocar a legenda");}}).show();
  }catch(Exception e){toast("Sem legenda nesse canal");}}
 void buildChannels(){pageChannels=new LinearLayout(this);pageChannels.setOrientation(LinearLayout.VERTICAL);root.addView(pageChannels,new LinearLayout.LayoutParams(-1,0,1));
  search=et("🔎 Buscar canal...");pageChannels.addView(search);
  search.addTextChangedListener(new TextWatcher(){public void afterTextChanged(Editable e){refresh();}public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){}});
  groupScroll=new HorizontalScrollView(this);groupBar=new LinearLayout(this);groupScroll.addView(groupBar);pageChannels.addView(groupScroll);
  Button fav=btn("⭐ Só favoritos");fav.setOnClickListener(v->{favOnly=!favOnly;fav.setText(favOnly?"⭐ Favoritos (ligado)":"⭐ Só favoritos");refresh();});pageChannels.addView(fav);
  list=new ListView(this);pageChannels.addView(list,new LinearLayout.LayoutParams(-1,0,1));
  list.setOnItemClickListener((p,v,pos,id)->play(shown.get(pos)));
  list.setOnItemLongClickListener((p,v,pos,id)->{Ch c=shown.get(pos);if(favs.contains(c.url))favs.remove(c.url);else favs.add(c.url);prefs.edit().putStringSet("favs",favs).apply();toast(favs.contains(c.url)?"⭐ Favoritado":"Removido dos favoritos");refresh();return true;});
  pageChannels.addView(tv("Toque: assistir • Toque longo: favoritar ⭐",15));
 }
 void buildInsert(){pageInsert=new LinearLayout(this);pageInsert.setOrientation(LinearLayout.VERTICAL);ScrollView sv=new ScrollView(this);sv.addView(pageInsert);root.addView(sv,new LinearLayout.LayoutParams(-1,0,1));
  pageInsert.addView(tv("Cola o link da tua lista M3U:",20));urlIn=et("https://.../lista.m3u");pageInsert.addView(urlIn);
  Button go=btn("⬇ Carregar lista do link");pageInsert.addView(go);go.setOnClickListener(v->fetch(urlIn.getText().toString().trim()));
  pageInsert.addView(tv("Ou cola o conteúdo da lista:",20));pasteIn=et("#EXTM3U ...");pasteIn.setMinLines(5);pageInsert.addView(pasteIn);
  Button gp=btn("✅ Usar conteúdo colado");pageInsert.addView(gp);gp.setOnClickListener(v->{parse(pasteIn.getText().toString());save();});
  Button gf=btn("📂 Abrir arquivo .m3u do celular");pageInsert.addView(gf);
  gf.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");startActivityForResult(i,reqFile);});
  pageInsert.addView(tv("Sem nenhuma lista embutida: os links são teus e ficam salvos só neste celular.",16));
 }
 void save(){StringBuilder s=new StringBuilder("#EXTM3U\n");for(Ch c:channels)s.append("#EXTINF:-1 group-title=\"").append(c.group).append("\",").append(c.name).append("\n").append(c.url).append("\n");prefs.edit().putString("playlist",s.toString()).apply();}
 void fetch(String u){if(u.isEmpty()){toast("Cola um link primeiro");return;}toast("Carregando lista...");
  new Thread(()->{try{HttpURLConnection c=(HttpURLConnection)new URL(u).openConnection();c.setConnectTimeout(15000);c.setReadTimeout(20000);c.setRequestProperty("User-Agent","Mozilla/5.0");
   BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"));StringBuilder s=new StringBuilder();String l;while((l=r.readLine())!=null)s.append(l).append("\n");
   runOnUiThread(()->{parse(s.toString());save();});
  }catch(Exception e){runOnUiThread(()->toast("Não consegui baixar a lista 😢 Confere o link ou cola o conteúdo."));}}).start();}
 void parse(String text){channels.clear();String name=null,grp="Sem grupo";
  for(String raw:text.split("\n")){String l=raw.trim();if(l.startsWith("#EXTINF")){Matcher m=Pattern.compile("group-title=\"([^\"]*)\"").matcher(l);grp=m.find()&&!m.group(1).isEmpty()?m.group(1):"Sem grupo";int comma=l.lastIndexOf(',');name=comma>=0?l.substring(comma+1).trim():"Canal";}
   else if(!l.isEmpty()&&!l.startsWith("#")){channels.add(new Ch(name==null?"Canal":name,grp,l));name=null;grp="Sem grupo";}}
  group="Todos";refresh();toast(channels.size()+" canais carregados 📺");if(!channels.isEmpty())show(pageChannels);}
 void refresh(){if(list==null)return;String q=search==null?"":search.getText().toString().toLowerCase();shown.clear();
  for(Ch c:channels){if(!group.equals("Todos")&&!c.group.equals(group))continue;if(favOnly&&!favs.contains(c.url))continue;if(!q.isEmpty()&&!c.name.toLowerCase().contains(q))continue;shown.add(c);}
  List<String> labels=new ArrayList<>();for(Ch c:shown)labels.add((favs.contains(c.url)?"⭐ ":"")+c.name+"\n"+c.group);
  list.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,labels){public View getView(int p,View v,ViewGroup par){TextView t=(TextView)super.getView(p,v,par);t.setTextColor(Color.WHITE);t.setTextSize(19);t.setPadding(dp(14),dp(14),dp(14),dp(14));return t;}});
  groupBar.removeAllViews();Set<String> gs=new TreeSet<>();for(Ch c:channels)gs.add(c.group);List<String> all=new ArrayList<>();all.add("Todos");all.addAll(gs);
  for(String g:all){Button b=btn(g.equals(group)?"● "+g:g);b.setOnClickListener(v->{group=g;refresh();});groupBar.addView(b);}}
 void play(Ch c){show(pagePlayer);nowPlaying.setText("▶ "+c.name);caption.setText("");status.setText("Carregando...");
  try{video.setVideoURI(Uri.parse(c.url));video.requestFocus();video.start();}catch(Exception e){status.setText("Não deu play 😢");}}
 void toast(String t){Toast.makeText(this,t,Toast.LENGTH_LONG).show();}
 @Override protected void onActivityResult(int rq,int rc,Intent d){super.onActivityResult(rq,rc,d);if(rq==reqFile&&rc==RESULT_OK&&d!=null){try{BufferedReader r=new BufferedReader(new InputStreamReader(getContentResolver().openInputStream(d.getData()),"UTF-8"));StringBuilder s=new StringBuilder();String l;while((l=r.readLine())!=null)s.append(l).append("\n");parse(s.toString());save();}catch(Exception e){toast("Não consegui abrir o arquivo");}}}

 void checkUpdates(){new Thread(()->{try{HttpURLConnection c=(HttpURLConnection)new URL("https://raw.githubusercontent.com/megusand/lumetv/main/versao.json").openConnection();c.setConnectTimeout(10000);c.setReadTimeout(10000);c.setRequestProperty("User-Agent","LumeTV");
  BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"));StringBuilder sb=new StringBuilder();String l;while((l=r.readLine())!=null)sb.append(l);
  String json=sb.toString();
  Matcher vm=Pattern.compile("\"versionName\"\\s*:\\s*\"([0-9.]+)\"").matcher(json);
  Matcher cm=Pattern.compile("\"versionCode\"\\s*:\\s*([0-9]+)").matcher(json);
  Matcher um=Pattern.compile("\"apkB64Url\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
  Matcher nm=Pattern.compile("\"notes\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
  if(vm.find()&&cm.find()&&um.find()){String remote=vm.group(1),url=um.group(1);int remoteCode=Integer.parseInt(cm.group(1));String notes=nm.find()?nm.group(1):"";
   if(remoteCode>3)runOnUiThread(()->new AlertDialog.Builder(this).setTitle("Atualização disponível ✨").setMessage("Versão "+remote+" do LumeTV (a tua é 1.2)."+(notes.isEmpty()?"":"\n\n"+notes)+"\n\nBaixar e instalar agora?").setPositiveButton("Baixar e instalar",(d,w)->downloadAndInstall(url)).setNegativeButton("Depois",null).show());}
 }catch(Exception e){}}).start();}
 void downloadAndInstall(String url){
  if(android.os.Build.VERSION.SDK_INT>=26&&!getPackageManager().canRequestPackageInstalls()){
   new AlertDialog.Builder(this).setTitle("Permitir instalação").setMessage("Para atualizar, o Android pede permissão para este app instalar atualizações. Toque em Permitir na próxima tela e depois abra o app de novo.").setPositiveButton("Abrir permissão",(d,w)->startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())))).setNegativeButton("Cancelar",null).show();return;}
  toast("Baixando atualização…");
  new Thread(()->{try{HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();c.setConnectTimeout(15000);c.setReadTimeout(60000);
   BufferedReader r=new BufferedReader(new InputStreamReader(c.getInputStream(),"UTF-8"));StringBuilder sb=new StringBuilder();String l;while((l=r.readLine())!=null)sb.append(l);
   byte[] apk=android.util.Base64.decode(sb.toString().replaceAll("\\s+",""),android.util.Base64.DEFAULT);
   File dir=new File(getCacheDir(),"updates");if(!dir.exists())dir.mkdirs();File f=new File(dir,"lumetv-atualizacao.apk");
   try(FileOutputStream out=new FileOutputStream(f)){out.write(apk);}
   runOnUiThread(()->{Intent i=new Intent(Intent.ACTION_VIEW);i.setDataAndType(Uri.parse("content://"+getPackageName()+".files/atualizacao.apk"),"application/vnd.android.package-archive");i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(i);});
  }catch(Exception e){runOnUiThread(()->toast("Não consegui baixar a atualização. Confira a internet e tente de novo."));}}).start();}
}
