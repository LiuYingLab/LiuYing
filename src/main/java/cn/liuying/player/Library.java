package cn.liuying.player;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.icu.text.Transliterator;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import jcifs.CIFSContext;
import jcifs.smb.SmbFile;
import org.json.*;

class Library {
    static final class Item {
        final String path,folder,name,lower,spell,id;
        final Search.Text title,location;
        final long size,time;
        volatile long added,duration;
        volatile int pixels; // shorter edge, also for portrait media
        final boolean descend;
        Item(String path,String folder,String name,long size,long time,Search.Text title,Search.Text location,boolean descend){
            this.path=path;this.folder=folder;this.name=name;this.time=time;this.size=size;
            this.title=title;this.location=location;this.descend=descend;
            lower=title.raw;spell=title.spell;
            id=directory()?"":Playback.key(key());
        }
        boolean directory(){return path.startsWith("smb:")&&path.endsWith("/");}
        String key(){return path+"|"+size+"|"+time;}
    }
    static final Map<String,String> syllables=new java.util.concurrent.ConcurrentHashMap<>();
    static final String[] orders={"拼音 ↑","拼音 ↓","最新修改","最大优先","按目录","时长 ↑","时长 ↓","最近播放","未看优先"};
    static final int MODIFIED=2,SHORTEST=5,LONGEST=6,LAST_PLAYED=7,FRESH=8;
    static void sortProgress(List<Item> items,int order,Map<String,?> marks){
        if(order<SHORTEST||items.size()<2)return;
        // Snapshot values before sorting. Thumbnail extraction can update durations concurrently.
        Map<Item,Long> values=new IdentityHashMap<>(items.size());
        for(Item a:items){
            long value=0;
            if(!a.directory()){
                if(order==LAST_PLAYED)value=-Shelf.number(marks,"recent:"+a.id);
                else if(order==FRESH)value=Shelf.UNPLAYED.accepts(a,marks)?0:Shelf.done(marks,a.id)?2:1;
                else{
                    long ms=a.duration;
                    if(ms<=0)ms=Shelf.number(marks,"length:"+a.id);
                    value=ms<=0?Long.MAX_VALUE:order==SHORTEST?ms:-ms;
                }
            }
            values.put(a,value);
        }
        items.sort(Comparator.comparing((Item a)->!a.directory()).thenComparingLong(values::get).thenComparing(byName(0)));
    }
    static final long NO_VIDEO=-1;

    // A level contains only playable files and folders. Roll up by exact relative
    // directory, keeping the SMB path and the original playback key untouched.
    static Map<String,Long> latestVideos(List<Item> entries){
        Map<String,Long> newest=new HashMap<>(),dates=new HashMap<>();
        List<Item> dirs=new ArrayList<>();
        for(Item item:entries){
            if(item.descend)dirs.add(item);
            else if(!item.directory())newest.merge(item.folder,Math.max(0,item.time),Math::max);
        }
        dirs.sort(Comparator.comparingInt((Item d)->d.folder.length()).reversed());
        for(Item dir:dirs){
            long latest=newest.getOrDefault(dir.folder+dir.name+"/",NO_VIDEO);
            dates.put(dir.path,latest);
            newest.merge(dir.folder,latest,Math::max);
        }
        return dates;
    }
    static Comparator<Item> order(int option){
        return order(option,Collections.emptyMap());
    }
    static Comparator<Item> order(int option,Map<String,Long> dates){
        Comparator<Item> within=option==MODIFIED?
            Comparator.comparingLong((Item a)->a.directory()?dates.getOrDefault(a.path,NO_VIDEO):a.time)
                .reversed().thenComparing(byName(0)):byName(option);
        return Comparator.comparing((Item a)->!a.directory()).thenComparing(within);
    }
    static Comparator<Item> byName(int option){
        Comparator<Item> names=(a,b)->Natural.compare(a.spell,b.spell);
        names=names.thenComparing(a->a.lower).thenComparing(a->a.path);
        if(option==1)return names.reversed();
        if(option==3)return Comparator.comparingLong((Item a)->a.size).reversed().thenComparing(names);
        if(option==4)return Comparator.comparing((Item a)->a.folder,Natural::compare).thenComparing(names);
        return names;
    }
    final Context ctx;
    private static final ThreadLocal<Transliterator> PINYIN=ThreadLocal.withInitial(
        ()->Transliterator.getInstance("Han-Latin; Latin-ASCII; Lower"));
    final List<Item> items=new ArrayList<>();
    final AtomicFile db;
    Library(Context c,String root,String user){
        ctx=c;
        db=new AtomicFile(new File(c.getFilesDir(),UUID.nameUUIDFromBytes((root+"\n"+user).getBytes(StandardCharsets.UTF_8))+".index"));
    }
    final Map<String,Search.Text> folders=new HashMap<>();
    String pinyin(String han){
        return syllables.computeIfAbsent(han,k->PINYIN.get().transliterate(k).toLowerCase(Locale.ROOT));
    }
    Item item(String path,String folder,String name,long size,long time,boolean descend,String spell,String initial){
        Search.Text title=new Search.Text(name,this::pinyin,spell,initial,!path.endsWith("/"));
        Search.Text location=folders.computeIfAbsent(folder,k->new Search.Text(k,this::pinyin,null,null));
        return new Item(path,folder,name,size,time,title,location,descend);
    }
    Item indexed(String path,String name,long size,long time,String spell,String initial){
        String parent=path.substring(0,path.lastIndexOf('/')+1);
        // Keep the server visible without matching every file to the digits of its IP address.
        String directory=parent.substring(Folders.server(path).length());
        Search.Text title=new Search.Text(name,this::pinyin,spell,initial,true);
        Search.Text location=folders.computeIfAbsent(directory,k->new Search.Text(k,this::pinyin,null,null));
        return new Item(path,parent.substring(6),name,size,time,title,location,false);
    }
    static boolean video(String name){
        String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        return Arrays.asList("mp4","m4v","mov","mkv","avi","ts","m2ts","mpeg","mpg","flv","webm","wmv","3gp").contains(ext);
    }
    void listLevel(String path,CIFSContext auth)throws Exception{
        readLevel(path,"",auth,items::add);
        if(Folders.server(path).equals(path)&&items.isEmpty())throw new IOException("未列出共享，可输入 IP/共享名 直接进入");
    }
    void readLevel(String path,String folder,CIFSContext auth,Consumer<Item> emit)throws IOException,InterruptedException{
        if(Folders.server(path).equals(path)){
            for(String raw:SmbAccess.shares(path,auth)){
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                String name=SmbAccess.shareName(raw);
                if(name!=null)emit.accept(item(path+name+"/",folder,name,0,0,false,null,null));
            }
            return;
        }
        try(SmbFile parent=new SmbFile(path,auth)){
            for(SmbFile child:parent.listFiles()){
                try(SmbFile f=child){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                    String name=f.getName().replaceFirst("/+$","");
                    if(name.isEmpty()||name.equals(".")||name.equals("..")||name.contains("/")||name.contains("\\"))continue;
                    if(f.isDirectory()){
                        boolean descend=(f.getAttributes()&0x400)==0;
                        long modified=0;
                        if(descend)try{modified=f.lastModified();}catch(IOException unavailable){}
                        emit.accept(item(path+name+"/",folder,name,0,modified,descend,null,null));
                    }else if(video(name)){
                        emit.accept(item(f.getPath(),folder,name,f.length(),f.lastModified(),false,null,null));
                    }
                }
            }
        }
    }

    interface DirectoryReader {
        void list(Item dir,Consumer<Item> emit)throws IOException,InterruptedException;
    }
    // Start from the already displayed directory. The server's share list is never traversed.
    static int searchBelow(List<Item> level,DirectoryReader reader,Consumer<List<Item>> publish)throws InterruptedException{
        ArrayDeque<Item> todo=new ArrayDeque<>();
        for(Item entry:level)if(entry.descend)todo.add(entry);
        Set<String> seen=new HashSet<>();
        int failures=0;
        class Batch implements Consumer<Item>{
            List<Item> pending=new ArrayList<>();
            long last;
            public void accept(Item entry){
                if(entry.descend)todo.add(entry);
                pending.add(entry);
                if(pending.size()>=128)flush(false);
            }
            void flush(boolean force){
                if(pending.isEmpty())return;
                long now=System.nanoTime();
                if(!force&&last!=0&&now-last<250_000_000L)return;
                publish.accept(pending);pending=new ArrayList<>();last=now;
            }
        }
        Batch batch=new Batch();
        while(!todo.isEmpty()){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            Item dir=todo.remove();
            if(!seen.add(dir.path))continue;
            try{
                reader.list(dir,batch);
            }catch(IOException denied){
                if(denied instanceof InterruptedIOException&&!Thread.currentThread().isInterrupted())return -1;
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                failures++;
            }
            batch.flush(false);
        }
        batch.flush(true);
        return failures;
    }

    void scanLocal(String root,java.util.function.IntConsumer progress)throws Exception {
        ArrayDeque<String[]> todo=new ArrayDeque<>();
        Uri tree=Uri.parse(root);
        todo.add(new String[]{DocumentsContract.getTreeDocumentId(tree),""});
        Set<String> seen=new HashSet<>();
        while(!todo.isEmpty()){
            if(Thread.interrupted())throw new InterruptedException();
            String[] dir=todo.remove();
            if(!seen.add(dir[0]))continue;
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,dir[0]);
            String[] cols={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,Document.COLUMN_SIZE,Document.COLUMN_LAST_MODIFIED};
            try(Cursor rows=ctx.getContentResolver().query(children,cols,null,null,null)){
                if(rows==null)throw new IOException("无法读取文件夹");
                while(rows.moveToNext()){
                    if(Thread.interrupted())throw new InterruptedException();
                    String id=rows.getString(0),name=rows.getString(1);
                    if(Document.MIME_TYPE_DIR.equals(rows.getString(2)))todo.add(new String[]{id,dir[1]+name+"/"});
                    else if(name!=null&&video(name))items.add(item(DocumentsContract.buildDocumentUriUsingTree(tree,id).toString(),dir[1],name,rows.getLong(3),rows.getLong(4),false,null,null));
                }
            }
            progress.accept(items.size());
        }
    }
    void save()throws Exception{
        FileOutputStream stream=db.startWrite();
        try{
            BufferedWriter w=new BufferedWriter(new OutputStreamWriter(stream,StandardCharsets.UTF_8));
            for(Item a:items){
                w.write(new JSONArray().put(a.path).put(a.folder).put(a.name).put(a.size).put(a.time).put(a.spell).put(a.title.initial).toString());w.newLine();
            }
            w.flush();db.finishWrite(stream);
        }catch(Exception e){db.failWrite(stream);throw e;}
    }
    boolean load()throws Exception{
        if(!db.getBaseFile().exists())return false;
        try(BufferedReader r=new BufferedReader(new InputStreamReader(db.openRead(),StandardCharsets.UTF_8))){
            String line;
            while((line=r.readLine())!=null){
                JSONArray a=new JSONArray(line);
                items.add(item(a.getString(0),a.getString(1),a.getString(2),a.getLong(3),a.getLong(4),false,a.optString(5,null),a.optString(6,null)));
            }
        }
        return true;
    }
}
