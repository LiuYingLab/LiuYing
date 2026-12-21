package cn.liuying.player;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.*;

// One shortcut per directory. Only the encrypted MountLogin value is stored.
final class SavedShares {
    static final String PREFIX="share:";
    final SharedPreferences prefs;
    SavedShares(SharedPreferences prefs){this.prefs=prefs;}
    static final class Entry {
        final String path,account,secret,label;
        Entry(String path,String account,String secret,String label){
            this.path=path;this.account=account;this.secret=secret;this.label=label;
        }
        String title(){
            String name=label.isEmpty()?path.substring(6,path.length()-1):label;
            return name+"\n"+(label.isEmpty()?"":path.substring(6)+"  ·  ")+(account.isEmpty()?"访客":account);
        }
    }
    static String key(String path){return PREFIX+Playback.key(path);}
    void save(Entry e){
        JSONArray row=new JSONArray().put(e.path).put(e.account).put(e.secret).put(e.label);
        prefs.edit().putString(key(e.path),row.toString()).apply();
    }
    void remove(String path){prefs.edit().remove(key(path)).apply();}
    Entry get(String path){
        String data=prefs.getString(key(path),null);
        if(data==null)return null;
        try{
            JSONArray a=new JSONArray(data);
            if(path.equals(a.getString(0)))return new Entry(path,a.getString(1),a.getString(2),a.getString(3));
        }catch(JSONException invalid){}
        return null;
    }
    // Include the startup mount for resume lookups. Prefer a more specific saved folder.
    List<Entry> resumable(){
        List<Entry> entries=list();
        String home=prefs.getString("mount","");
        if(home.startsWith("smb://")&&home.endsWith("/"))
            entries.add(new Entry(home,prefs.getString("mountUser",""),prefs.getString(Main.SECRET,""),""));
        entries.removeIf(e->!e.account.isEmpty()&&e.secret.isEmpty());
        entries.sort(Comparator.comparingInt((Entry e)->e.path.length()).reversed());
        return entries;
    }
    static Entry match(List<Entry> entries,String path){
        for(Entry entry:entries)if(path.startsWith(entry.path))return entry;
        return null;
    }
    jcifs.CIFSContext connectFor(String path)throws Exception{
        Entry e=match(resumable(),path);
        if(e==null)throw new java.io.IOException("请在切换来源中重新登录");
        String password=e.account.isEmpty()?"":MountLogin.open(MountKey.get(false),e.path,e.account,e.secret);
        return SmbAccess.connect(e.account,password);
    }
    List<Entry> list(){
        List<Entry> entries=new ArrayList<>();
        String home=prefs.getString("mount","");
        for(String key:prefs.getAll().keySet())if(key.startsWith(PREFIX)){
            try{
                String path=new JSONArray(prefs.getString(key,"")).getString(0);
                Entry e=get(path);
                if(e!=null&&!path.equals(home)&&path.startsWith("smb://")&&path.endsWith("/"))entries.add(e);
            }catch(JSONException invalid){}
        }
        entries.sort(Comparator.comparing(Entry::title));
        return entries;
    }
}
