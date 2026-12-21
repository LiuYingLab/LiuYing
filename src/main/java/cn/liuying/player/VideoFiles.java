package cn.liuying.player;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.MediaStore.Video.Media;
import java.io.*;
import java.util.*;
import jcifs.CIFSContext;
import jcifs.smb.SmbFile;
import cn.liuying.player.Library.Item;

final class VideoFiles {
    enum Action { RENAME, MOVE, DELETE }
    static boolean validName(String name){
        if(name==null||name.trim().isEmpty()||name.endsWith(".")||!name.trim().equals(name)||name.length()>240)return false;
        for(char c:name.toCharArray())if(c<32||"/\\:*?\"<>|#%".indexOf(c)>=0)return false;
        return !name.matches("(?i)^(con|prn|aux|nul|com[1-9]|lpt[1-9])(\\..*)?$");
    }
    static String share(String path){
        int start=Folders.server(path).length();
        int end=path.indexOf('/',start);
        if(end<=start)throw new IllegalArgumentException();
        return path.substring(0,end+1);
    }
    static String parent(String path){return path.substring(0,path.lastIndexOf('/')+1);}
    static boolean simplePath(String path){
        if(path==null||path.indexOf('\\')>=0||path.contains("#")||path.contains("%")||path.contains("?"))return false;
        for(String part:path.split("/"))if(part.equals("..")||part.equals("."))return false;
        return true;
    }
    static void verify(Item item,String name,long size,long modified)throws IOException{
        if(item.directory()||!item.name.equals(name)||!Library.video(name)||item.size!=size||
            (item.time>0&&item.time!=modified))throw new IOException("文件有变化，请刷新");
    }
    static String identity(String path,long size,long modified){
        return Playback.key(path+"|"+size+"|"+modified);
    }
    static String remote(Item item,String root,Action action,String arg,CIFSContext auth)throws IOException{
        if(auth==null||!item.path.startsWith(root)||!simplePath(item.path)||!item.path.endsWith("/"+item.name))
            throw new IOException("路径不支持安全修改");
        String dest=action==Action.RENAME?parent(item.path)+arg:action==Action.MOVE?arg+item.name:null;
        if(dest!=null&&(!dest.startsWith(share(item.path))||!simplePath(dest)||dest.equalsIgnoreCase(item.path)
            ||!validName(dest.substring(dest.lastIndexOf('/')+1))))throw new IOException("目标目录或文件名无效");
        try(SmbFile file=new SmbFile(item.path,auth)){
            if(!file.exists()||file.isDirectory()||!file.isFile()||(file.getAttributes()&0x400)!=0)
                throw new IOException("无法确认原文件");
            verify(item,file.getName(),file.length(),file.lastModified());
            if(dest==null){file.delete();return null;}
            try(SmbFile target=new SmbFile(dest,auth)){
                if(target.exists())throw new IOException("已有同名文件");
                file.renameTo(target,false);
            }
            return identity(dest,item.size,item.time);
        }
    }
    static boolean media(Item item){return item.path.startsWith("content://media/");}
    static String check(ContentResolver resolver,Item item,Uri uri,boolean original)throws IOException{
        boolean media=media(item);
        String[] cols=media?new String[]{Media.DISPLAY_NAME,Media.SIZE,Media.DATE_MODIFIED}:
                new String[]{Document.COLUMN_DISPLAY_NAME,Document.COLUMN_SIZE,Document.COLUMN_LAST_MODIFIED};
        try(Cursor c=resolver.query(uri,cols,null,null,null)){
            if(c==null||!c.moveToFirst())throw new IOException("文件不存在");
            long size=c.getLong(1),time=c.getLong(2)*(media?1000:1);
            if(original)verify(item,c.getString(0),size,time);
            return identity(uri.toString(),size,time);
        }
    }
    static String local(ContentResolver resolver,Item item,Action action,String arg)throws IOException{
        Uri uri=Uri.parse(item.path);
        check(resolver,item,uri,true);
        if(action==Action.RENAME&&!validName(arg))throw new IOException("文件名无效");
        if(action==Action.DELETE){
            boolean ok=media(item)?resolver.delete(uri,null,null)==1:DocumentsContract.deleteDocument(resolver,uri);
            if(!ok)throw new IOException("无法删除");
            return null;
        }
        Uri updated;
        if(media(item)){
            String folder=action==Action.MOVE?arg:item.folder;
            if(action==Action.MOVE&&(!simplePath(folder)||!folder.endsWith("/")||folder.startsWith("/")))
                throw new IOException("无效目录");
            String name=action==Action.RENAME?arg:item.name;
            try(Cursor c=resolver.query(Media.getContentUri(android.provider.MediaStore.getVolumeName(uri)),
                    new String[]{Media._ID},Media.DISPLAY_NAME+"=? COLLATE NOCASE AND "+Media.RELATIVE_PATH+"=? COLLATE NOCASE",
                    new String[]{name,folder},null)){
                if(c==null||c.moveToFirst())throw new IOException("已有同名文件");
            }
            ContentValues values=new ContentValues();
            values.put(action==Action.MOVE?Media.RELATIVE_PATH:Media.DISPLAY_NAME,arg);
            if(resolver.update(uri,values,null,null)!=1)throw new IOException("无法修改");
            updated=uri;
        }else{
            DocumentsContract.Path path=DocumentsContract.findDocumentPath(resolver,uri);
            if(path==null||path.getPath().size()<2)throw new IOException("无法定位文件夹");
            List<String> ids=path.getPath();
            Uri parent=DocumentsContract.buildDocumentUriUsingTree(uri,ids.get(ids.size()-2));
            Uri target=action==Action.RENAME?parent:Uri.parse(arg);
            if(!Objects.equals(target.getAuthority(),uri.getAuthority()))throw new IOException("仅支持同一存储服务");
            String name=action==Action.RENAME?arg:item.name;
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(target,DocumentsContract.getDocumentId(target));
            try(Cursor c=resolver.query(children,new String[]{Document.COLUMN_DISPLAY_NAME},null,null,null)){
                if(c==null)throw new IOException("目标目录不可用");
                while(c.moveToNext())if(name.equalsIgnoreCase(c.getString(0)))throw new IOException("已有同名文件");
            }
            updated=action==Action.RENAME?DocumentsContract.renameDocument(resolver,uri,arg):
                    DocumentsContract.moveDocument(resolver,uri,parent,target);
        }
        if(updated==null)throw new IOException("存储服务不支持此操作");
        try{return check(resolver,item,updated,false);}catch(Exception unavailable){return null;}
    }
    static void migrate(SharedPreferences prefs,Item old,String id){
        if(id==null||old.id.equals(id))return;
        SharedPreferences.Editor edit=prefs.edit();
        for(String prefix:new String[]{"","length:","done:","star:","recent:","watched:","notes:"}){
            String key=prefix+old.id;
            if(!prefs.contains(key))continue;
            if(prefix.equals("done:")||prefix.equals("star:"))edit.putBoolean(prefix+id,prefs.getBoolean(key,false));
            else if(prefix.equals("notes:"))edit.putString(prefix+id,prefs.getString(key,"[]"));
            else edit.putLong(prefix+id,prefs.getLong(key,0));
            edit.remove(key);
        }
        edit.apply();
    }
}
