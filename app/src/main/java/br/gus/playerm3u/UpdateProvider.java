package br.gus.playerm3u;
import android.content.*;import android.database.Cursor;import android.database.MatrixCursor;import android.net.Uri;import android.os.ParcelFileDescriptor;import android.provider.OpenableColumns;import java.io.*;
public class UpdateProvider extends ContentProvider{
 private File fileFor(Uri u){
  String p=u.getPath()==null?"":u.getPath();
  if(p.endsWith("export.m3u")) return new File(getContext().getCacheDir(),"export/lumetv-canais.m3u");
  return new File(getContext().getCacheDir(),"updates/lumetv-atualizacao.apk");
 }
 public boolean onCreate(){return true;}
 public ParcelFileDescriptor openFile(Uri u,String m)throws FileNotFoundException{File f=fileFor(u);if(!f.exists())throw new FileNotFoundException(u.toString());return ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);}
 public String getType(Uri u){return u.getPath()!=null&&u.getPath().endsWith("export.m3u")?"audio/x-mpegurl":"application/vnd.android.package-archive";}
 public Cursor query(Uri u,String[] p,String s,String[] a,String o){File f=fileFor(u);MatrixCursor c=new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE});c.addRow(new Object[]{f.getName(),f.exists()?f.length():0});return c;}
 public Uri insert(Uri u,ContentValues v){return null;}
 public int delete(Uri u,String s,String[] a){return 0;}
 public int update(Uri u,ContentValues v,String s,String[] a){return 0;}
}
