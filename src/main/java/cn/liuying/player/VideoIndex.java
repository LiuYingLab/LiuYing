package cn.liuying.player;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;
import cn.liuying.player.Library.Item;

/** Each committed directory is a complete snapshot of its immediate children.
 * Only traverse children reached from the live, authenticated current level. */
final class VideoIndex extends SQLiteOpenHelper {
    private static VideoIndex instance;
    static synchronized VideoIndex get(Context context){
        if(instance==null)instance=new VideoIndex(context.getApplicationContext());
        return instance;
    }
    private VideoIndex(Context context){
        super(context,"library.db",null,3);
        setWriteAheadLoggingEnabled(true);
    }
    public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE dirs(scope TEXT,parent TEXT,stamp INTEGER,checked INTEGER,PRIMARY KEY(scope,parent))");
        db.execSQL("CREATE TABLE entries(scope TEXT,parent TEXT,path TEXT,name TEXT,bytes INTEGER,mtime INTEGER,walk INTEGER,spell TEXT,initial TEXT,video_id TEXT,PRIMARY KEY(scope,parent,path))");
        db.execSQL("CREATE INDEX by_video ON entries(video_id)");
        createFacts(db);
    }
    void createFacts(SQLiteDatabase db){
        db.execSQL("CREATE TABLE facts(id TEXT PRIMARY KEY,added INTEGER,duration INTEGER,pixels INTEGER)");
    }
    public void onUpgrade(SQLiteDatabase db,int a,int b){
        if(a<2&&b>=2)createFacts(db);
        if(a<3&&b>=3){
            // Resolve existing hashed progress locally once, without re-listing any shares.
            db.execSQL("ALTER TABLE entries ADD COLUMN video_id TEXT");
            try(SQLiteStatement put=db.compileStatement("UPDATE entries SET video_id=? WHERE rowid=?")){
                long last=0;
                while(true){
                    long before=last;
                    try(Cursor rows=db.rawQuery("SELECT rowid,path,bytes,mtime FROM entries WHERE rowid>? ORDER BY rowid LIMIT 400",
                            new String[]{Long.toString(last)})){
                        while(rows.moveToNext()){
                            last=rows.getLong(0);
                            String path=rows.getString(1);
                            if(path.endsWith("/"))continue;
                            put.bindString(1,VideoFiles.identity(path,rows.getLong(2),rows.getLong(3)));
                            put.bindLong(2,last);put.executeUpdateDelete();
                        }
                    }
                    if(last==before)break;
                }
            }
            db.execSQL("CREATE INDEX by_video ON entries(video_id)");
        }
    }

    // Startup can display the last committed level while the live directory is still connecting.
    void previewLevel(String scope,String parent,Library lib,int sort)throws InterruptedException{
        String sql="SELECT e.path,e.name,e.bytes,e.mtime,e.walk,e.spell,e.initial,f.added,f.duration,f.pixels "+
            "FROM entries e JOIN dirs d ON d.scope=e.scope AND d.parent=e.parent "+
            "LEFT JOIN facts f ON f.id=e.video_id WHERE e.scope=? AND e.parent=?";
        try(Cursor rows=getReadableDatabase().rawQuery(sql,new String[]{scope,parent})){
            while(rows.moveToNext()){
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                Item item=lib.item(rows.getString(0),"",rows.getString(1),rows.getLong(2),
                    rows.getLong(3),rows.getInt(4)!=0,rows.getString(5),rows.getString(6));
                item.added=rows.getLong(7);item.duration=rows.getLong(8);item.pixels=rows.getInt(9);
                lib.items.add(item);
            }
        }
        lib.items.sort(Library.order(sort));
    }

    // Read only authorized snapshots. Joining facts avoids thousands of extra metadata lookups.
    void cachedVideos(Set<String> scopes,java.util.function.BiPredicate<String,String> allowed,Library lib,
                      Map<String,Item> found)throws InterruptedException{
        String sql="SELECT e.path,e.name,e.bytes,e.mtime,e.spell,e.initial,f.added,f.duration,f.pixels "+
            "FROM entries e JOIN dirs d ON e.scope=d.scope AND e.parent=d.parent "+
            "LEFT JOIN facts f ON e.video_id=f.id WHERE e.scope=? AND e.video_id IS NOT NULL";
        SQLiteDatabase db=getReadableDatabase();
        for(String owner:scopes)try(Cursor rows=db.rawQuery(sql,new String[]{owner})){
            while(rows.moveToNext()){
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                String path=rows.getString(0);
                if(!allowed.test(owner,path))continue;
                Item item=lib.indexed(path,rows.getString(1),rows.getLong(2),rows.getLong(3),rows.getString(4),rows.getString(5));
                item.added=rows.getLong(6);item.duration=rows.getLong(7);item.pixels=rows.getInt(8);
                found.putIfAbsent(item.id,item);
            }
        }
    }

    // Lookup cost depends on the number of unfinished videos, not the size of the SMB library.
    void resume(List<String> ids,Library lib,Map<String,Item> found,java.util.function.BiPredicate<String,String> allowed)
            throws InterruptedException{
        SQLiteDatabase db=getReadableDatabase();
        for(int i=0;i<ids.size();i+=400){
            List<String> batch=ids.subList(i,Math.min(i+400,ids.size()));
            String slots=String.join(",",Collections.nCopies(batch.size(),"?"));
            String sql="SELECT e.scope,e.path,e.name,e.bytes,e.mtime,e.spell,e.initial FROM entries e "+
                "JOIN dirs d ON d.scope=e.scope AND d.parent=e.parent WHERE e.video_id IN ("+slots+")";
            try(Cursor rows=db.rawQuery(sql,batch.toArray(new String[0]))){
                while(rows.moveToNext()){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                    String path=rows.getString(1);
                    if(!allowed.test(rows.getString(0),path))continue;
                    Item item=lib.indexed(path,rows.getString(2),rows.getLong(3),rows.getLong(4),rows.getString(5),rows.getString(6));
                    found.putIfAbsent(item.id,item);
                }
            }
        }
    }
    // Stable IDs include path, size and modification time. Store no credentials or playable URIs here.
    void enrich(List<Item> items)throws InterruptedException{
        SQLiteDatabase db=getWritableDatabase();
        List<Item> missing=new ArrayList<>();
        for(int start=0;start<items.size();start+=400){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            Map<String,Item> batch=new HashMap<>();
            for(int i=start;i<Math.min(items.size(),start+400);i++){
                Item item=items.get(i);
                if(!item.directory())batch.put(item.id,item);
            }
            if(batch.isEmpty())continue;
            String slots=String.join(",",Collections.nCopies(batch.size(),"?"));
            try(Cursor r=db.rawQuery("SELECT id,added,duration,pixels FROM facts WHERE id IN ("+slots+")",batch.keySet().toArray(new String[0]))){
                while(r.moveToNext()){
                    Item item=batch.remove(r.getString(0));
                    if(item.added<=0)item.added=r.getLong(1);
                    if(item.duration<=0)item.duration=r.getLong(2);
                    if(item.pixels<=0)item.pixels=r.getInt(3);
                }
            }
            missing.addAll(batch.values());
        }
        if(missing.isEmpty())return;
        long now=System.currentTimeMillis();
        db.beginTransactionNonExclusive();
        try(SQLiteStatement put=db.compileStatement("INSERT OR IGNORE INTO facts VALUES(?,?,?,?)")){
            for(Item item:missing){
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                if(item.added<=0)item.added=now;
                put.bindString(1,item.id);put.bindLong(2,item.added);
                put.bindLong(3,item.duration);put.bindLong(4,item.pixels);put.executeInsert();
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    void record(Item item,long ms,int width,int height){
        if(ms>0)item.duration=ms;
        if(width>0&&height>0)item.pixels=Math.min(width,height);
        getWritableDatabase().execSQL("UPDATE facts SET duration=max(duration,?),pixels=max(pixels,?) WHERE id=?",
            new Object[]{item.duration,item.pixels,item.id});
    }
    void relocate(String from,String to){
        if(to==null||from.equals(to))return;
        getWritableDatabase().execSQL("UPDATE OR REPLACE facts SET id=? WHERE id=?",new Object[]{to,from});
    }
    static String scope(String path,String user){
        return Playback.key(Folders.server(path)+"\n"+user);
    }
    static final class Page {
        final List<Item> items=new ArrayList<>();
        long checked;
    }
    Page load(String scope,Item dir,String folder,Library lib)throws InterruptedException{
        SQLiteDatabase db=getReadableDatabase();
        Page page=new Page();
        String sql="SELECT d.checked,e.path,e.name,e.bytes,e.mtime,e.walk,e.spell,e.initial FROM dirs d "+
            "LEFT JOIN entries e ON e.scope=d.scope AND e.parent=d.parent WHERE d.scope=? AND d.parent=? AND d.stamp=?";
        try(Cursor rows=db.rawQuery(sql,new String[]{scope,dir.path,Long.toString(dir.time)})){
            if(!rows.moveToFirst())return null;
            page.checked=rows.getLong(0);
            do{
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                if(!rows.isNull(1))page.items.add(lib.item(rows.getString(1),folder,rows.getString(2),rows.getLong(3),
                    rows.getLong(4),rows.getInt(5)!=0,rows.getString(6),rows.getString(7)));
            }while(rows.moveToNext());
        }
        enrich(page.items);
        return page;
    }
    // A cancelled/failed read must never replace the last complete directory.
    void store(String scope,String parent,long stamp,List<Item> entries)throws InterruptedException{
        enrich(entries);
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransactionNonExclusive();
        try{
            String[] args={scope,parent};
            Map<String,long[]> old=new HashMap<>();
            try(Cursor rows=db.rawQuery("SELECT path,bytes,mtime,walk FROM entries WHERE scope=? AND parent=?",args)){
                while(rows.moveToNext())old.put(rows.getString(0),new long[]{rows.getLong(1),rows.getLong(2),rows.getLong(3)});
            }
            try(SQLiteStatement put=db.compileStatement("INSERT OR REPLACE INTO entries VALUES(?,?,?,?,?,?,?,?,?,?)")){
                for(Item item:entries){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                    long[] prior=old.remove(item.path);
                    int walk=item.descend?1:0;
                    if(prior!=null&&prior[0]==item.size&&prior[1]==item.time&&prior[2]==walk)continue;
                    put.bindString(1,scope);put.bindString(2,parent);put.bindString(3,item.path);
                    put.bindString(4,item.name);put.bindLong(5,item.size);put.bindLong(6,item.time);
                    put.bindLong(7,walk);put.bindString(8,item.spell);put.bindString(9,item.title.initial);
                    if(item.directory())put.bindNull(10);else put.bindString(10,item.id);
                    put.executeInsert();
                }
            }
            for(String gone:old.keySet()){
                db.delete("entries","scope=? AND parent=? AND path=?",new String[]{scope,parent,gone});
                if(gone.endsWith("/"))removeTree(db,scope,gone);
            }
            db.execSQL("INSERT OR REPLACE INTO dirs VALUES(?,?,?,?)",new Object[]{scope,parent,stamp,System.currentTimeMillis()});
            if(!Thread.currentThread().isInterrupted())db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    private void removeTree(SQLiteDatabase db,String scope,String path){
        String[] args={scope,path};
        String where="scope=? AND instr(parent,?)=1";
        db.delete("entries",where,args);db.delete("dirs",where,args);
    }
    void invalidate(String scope,String parent){
        getWritableDatabase().delete("dirs","scope=? AND parent=?",new String[]{scope,parent});
    }
    String summary(String scope,String root){
        try(Cursor rows=getReadableDatabase().rawQuery(
                "SELECT count(DISTINCT d.parent),count(e.path),max(d.checked) FROM dirs d LEFT JOIN entries e "+
                "ON d.scope=e.scope AND d.parent=e.parent AND substr(e.path,-1)<>'/' WHERE d.scope=? AND instr(d.parent,?)=1",
                new String[]{scope,root})){
            if(!rows.moveToFirst()||rows.getInt(0)==0)return "此目录还未建立索引";
            String last=java.text.DateFormat.getDateTimeInstance().format(new Date(rows.getLong(2)));
            return "已记录 "+rows.getInt(0)+" 个目录，"+rows.getInt(1)+" 个视频\n最近写入  "+last;
        }
    }
    void forget(String scope,String root){
        SQLiteDatabase db=getWritableDatabase();
        db.beginTransactionNonExclusive();
        try{removeTree(db,scope,root);db.setTransactionSuccessful();}finally{db.endTransaction();}
    }
    // Preserve the stamp obtained by listing the parent. Opening a folder directly
    // does not tell us its own last-modified timestamp.
    void observe(String scope,String parent,List<Item> entries)throws InterruptedException{
        long stamp=-1;
        try(Cursor rows=getReadableDatabase().rawQuery("SELECT stamp FROM dirs WHERE scope=? AND parent=?",new String[]{scope,parent})){
            if(rows.moveToFirst())stamp=rows.getLong(0);
        }
        store(scope,parent,stamp,entries);
    }
}
