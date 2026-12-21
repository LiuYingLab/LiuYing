package cn.liuying.player;

import android.database.sqlite.SQLiteException;
import java.util.*;
import java.io.*;
import java.util.function.Consumer;
import jcifs.CIFSContext;
import cn.liuying.player.Library.Item;

/** Worker-confined SMB traversal. A successful level is the unit of persistence. */
final class IndexWalk implements AutoCloseable {
    final Library lib;
    final VideoIndex db;
    final String scope;
    final boolean force,verify;
    final CIFSContext initial;
    CIFSContext auth;
    boolean stale,storageError;
    int remoteReads;
    final Set<String> changed=new HashSet<>();
    IndexWalk(Library lib,String path,String account,CIFSContext auth,boolean force,boolean verify){
        this.lib=lib;this.auth=initial=auth;this.force=force;this.verify=verify;
        scope=VideoIndex.scope(path,account);
        db=VideoIndex.get(lib.ctx);
    }
    void list(Item dir,Consumer<Item> emit)throws IOException,InterruptedException{
        String folder=dir.folder+dir.name+"/";
        boolean known=false;
        if(!force&&!changed.remove(dir.path))try{
            VideoIndex.Page page=db.load(scope,dir,folder,lib);
            if(page!=null){
                long age=System.currentTimeMillis()-page.checked;
                boolean expired=age<0||age>15*60*1000L;
                // Recheck stale directories in small batches, leaving fresh
                // subtrees on disk. An explicit refresh is always exhaustive.
                if(!expired||!verify||remoteReads>=24){
                    stale|=expired;
                    for(Item entry:page.items)emit.accept(entry);
                    return;
                }
                known=true;
            }
        }catch(SQLiteException error){storageError=true;}
        remoteReads++;
        List<Item> entries=new ArrayList<>();
        for(int attempt=0;;attempt++){
            try{lib.readLevel(dir.path,folder,auth,entries::add);break;}
            catch(IOException e){
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                if(!SmbAccess.transientFailure(e)){
                    try{db.invalidate(scope,dir.path);}catch(SQLiteException error){storageError=true;}
                    throw e;
                }
                if(attempt>=2)throw new InterruptedIOException("网络不可用");
                SmbAccess.waitRetry(attempt);
                entries.clear();
                if(auth!=null){
                    if(auth!=initial)SmbAccess.release(auth);
                    auth=SmbAccess.fresh(initial);
                }
            }
        }
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        try{db.store(scope,dir.path,dir.time,entries);}catch(SQLiteException e){storageError=true;}
        for(Item entry:entries){
            if(!known&&entry.descend)changed.add(entry.path);
            emit.accept(entry);
        }
    }
    public void close(){if(auth!=initial)SmbAccess.release(auth);}
}
