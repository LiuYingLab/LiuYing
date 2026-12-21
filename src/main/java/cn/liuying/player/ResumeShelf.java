package cn.liuying.player;

import android.content.UriPermission;
import android.os.CancellationSignal;
import java.util.*;
import java.util.concurrent.Future;
import cn.liuying.player.Library.Item;

// Continue watching and explicit index search share the same authorization checks. Never walk a remote directory or change the browser's current session here.
final class ResumeShelf {
    private final Main app;
    private Future<?> task;
    private CancellationSignal signal;
    private int generation;
    List<Item> items=Collections.emptyList();
    boolean loading,partial;

    ResumeShelf(Main app){this.app=app;}

    void stop(){
        generation++;
        if(signal!=null)signal.cancel();
        if(task!=null)task.cancel(true);
        task=null;signal=null;
        items=Collections.emptyList();loading=partial=false;
    }

    void load(){
        stop();
        int token=generation;
        boolean timeline=app.shelf==Shelf.CONTINUE;
        boolean global=timeline||app.discovery.global;
        int sort=app.sort;
        Set<String> wanted=new HashSet<>();
        if(timeline){
            for(String key:app.marks.keySet())
                if(key.length()==36&&key.indexOf(':')<0&&Shelf.number(app.marks,key)>0&&!Shelf.done(app.marks,key))
                    wanted.add(key);
            if(wanted.isEmpty())return;
        }
        Map<String,Item> found=new LinkedHashMap<>();
        List<Item> current=app.catalog!=null?app.catalog:app.all;
        List<Item> local=timeline?Collections.emptyList():new ArrayList<>(current);
        if(timeline){
            for(Item item:current)if(!item.directory()&&wanted.remove(item.id))found.put(item.id,item);
            items=new ArrayList<>(found.values());
            if(wanted.isEmpty())return;
        }
        String root=app.root;
        String base=root.startsWith("smb:")?app.base:"";
        String scope=base.isEmpty()?"":VideoIndex.scope(root,app.user);
        CancellationSignal stop=new CancellationSignal();
        signal=stop;loading=true;
        task=app.connections.submit(()->{
            boolean incomplete=false;
            try{
                List<SavedShares.Entry> saved=global?app.shares().resumable():Collections.emptyList();
                Map<SavedShares.Entry,String> owners=new HashMap<>();
                Set<String> scopes=new HashSet<>();
                if(!scope.isEmpty())scopes.add(scope);
                for(SavedShares.Entry e:saved){
                    String owner=VideoIndex.scope(e.path,e.account);
                    owners.put(e,owner);scopes.add(owner);
                }
                Library lib=new Library(app.getApplicationContext(),root,"");
                for(Item item:local){
                    if(stop.isCanceled())return;
                    if(item.directory())continue;
                    Item visible=item;
                    if(item.path.startsWith("smb:")){
                        visible=lib.indexed(item.path,item.name,item.size,item.time,item.spell,item.title.initial);
                        visible.added=item.added;visible.duration=item.duration;visible.pixels=item.pixels;
                    }
                    found.put(item.id,visible);
                }
                java.util.function.BiPredicate<String,String> allowed=(owner,path)->{
                    if(!base.isEmpty()&&path.startsWith(base))
                        return owner.equals(scope)&&!VideoFiles.parent(path).equals(root);
                    SavedShares.Entry e=SavedShares.match(saved,path);
                    return e!=null&&owner.equals(owners.get(e));
                };
                try{
                    VideoIndex db=VideoIndex.get(app);
                    if(timeline)db.resume(new ArrayList<>(wanted),lib,found,allowed);
                    else db.cachedVideos(scopes,allowed,lib,found);
                }catch(android.database.sqlite.SQLiteException ex){incomplete=true;}
                if(timeline)wanted.removeAll(found.keySet());
                if(global&&(!timeline||!wanted.isEmpty())&&!PhoneVideos.SOURCE.equals(root)&&PhoneVideos.access(app)!=PhoneVideos.Access.NONE){
                    try{
                        PhoneVideos.read(lib,stop,n->{},timeline?wanted:null);
                        for(Item item:lib.items)if(!timeline||wanted.remove(item.id))found.putIfAbsent(item.id,item);
                    }catch(java.io.IOException|SecurityException ex){incomplete=true;}
                }
                if(global&&(!timeline||!wanted.isEmpty()))for(UriPermission grant:app.getContentResolver().getPersistedUriPermissions()){
                    if(stop.isCanceled())return;
                    String path=grant.getUri().toString();
                    if(!grant.isReadPermission()||path.equals(root))continue;
                    Library folderLibrary=new Library(app.getApplicationContext(),path,"");
                    try{
                        if(folderLibrary.load())for(Item item:folderLibrary.items)if(!timeline||wanted.remove(item.id))found.putIfAbsent(item.id,item);
                    }catch(Exception ex){incomplete=true;}
                    if(timeline&&wanted.isEmpty())break;
                }
                if(timeline&&!found.isEmpty())app.enrich(new ArrayList<>(found.values()));
            }catch(InterruptedException|android.os.OperationCanceledException cancelled){
                if(stop.isCanceled())return;
                incomplete=true;
            }catch(RuntimeException ex){incomplete=true;}
            List<Item> result=new ArrayList<>(found.values());
            if(!timeline)result.sort(Library.order(sort));
            boolean failed=incomplete;
            app.runOnUiThread(()->{
                if(token!=generation||app.isDestroyed()||!app.shelf.cached())return;
                loading=false;partial=failed;signal=null;task=null;
                if(!timeline&&app.sort!=sort)result.sort(Library.order(app.sort));
                items=result;
                if(!app.busy)app.refilterHere();
            });
        });
    }
}
