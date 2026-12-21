package cn.liuying.player;

import android.content.Intent;
import android.content.ContentValues;
import android.provider.MediaStore;
import android.provider.MediaStore.Video.Media;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;
import jcifs.CIFSContext;
import cn.liuying.player.Library.Item;

public class ShelfProbe extends GestureProbe {
    static final String HOME="smb://demo/影库/";
    public static class FoldersBrowser extends Browser {
        volatile boolean extra,denied,slow,changed;
        volatile boolean stall,inside;
        volatile int reads,pcAttempts;
        @Override Library smbLibrary(String path,String account){
            return new Library(getApplicationContext(),path,account){
                @Override void readLevel(String parent,String folder,CIFSContext auth,Consumer<Item> out)throws IOException,InterruptedException{
                    reads++;
                    if(parent.equals("smb://pc/")){
                        if(++pcAttempts==1)throw new java.net.SocketException("synthetic disconnect");
                        out.accept(item(parent+"Public/",folder,"Public",0,0,false,null,null));
                        return;
                    }
                    if(stall&&!folder.isEmpty()){
                        inside=true;
                        long limit=SystemClock.elapsedRealtime()+12000;
                        while(stall&&SystemClock.elapsedRealtime()<limit){
                            try{Thread.sleep(20);}catch(InterruptedException ignored){}
                        }
                        inside=false;
                    }
                    if(!folder.isEmpty()&&slow)Thread.sleep(150);
                    if(denied&&parent.endsWith("日记 17/海边的傍晚片段/"))throw new IOException("fixture");
                    if(parent.equals(HOME)){
                        for(int i=1;i<=24;i++){
                            String name="旅行日记 "+i;
                            out.accept(item(parent+name+"/",folder,name,0,changed&&i==17?2:1,true,null,null));
                        }
                    }else if(!parent.endsWith("片段/")){
                        if(extra&&parent.endsWith("日记 8/"))
                            out.accept(item(parent+"日出.mp4",folder,"日出.mp4",1024,1759402800000L,false,null,null));
                        for(String name:new String[]{"第一天","海边的傍晚"}){
                            out.accept(item(parent+name+"片段/",folder,name,0,0,true,null,null));
                        }
                    }else if(parent.contains("日记 5/")){
                        for(String name:new String[]{"城市剪影","沿途的风景","山海之间"}){
                            long time=parent.endsWith("海边的傍晚片段/")?1770552300000L:1761152220000L;
                            out.accept(item(parent+name+".mp4",folder,name+".mp4",125829120,time,false,null,null));
                        }
                    }else if(extra&&parent.endsWith("日记 17/海边的傍晚片段/")){
                        out.accept(item(parent+"夕阳.mp4",folder,"夕阳.mp4",2048,1781158500000L,false,null,null));
                    }
                }
            };
        }
    }
    void capture(String name){
        runOnMainSync(()->{
            View decor=browser.getWindow().getDecorView();
            Bitmap bmp=Bitmap.createBitmap(decor.getWidth(),decor.getHeight(),Bitmap.Config.ARGB_8888);
            bmp.eraseColor(0xff0c131b);decor.draw(new Canvas(bmp));
            try(OutputStream out=browser.openFileOutput(name+".png",0)){bmp.compress(Bitmap.CompressFormat.PNG,95,out);}
            catch(IOException error){report.putString("capture",error.toString());}
            finally{bmp.recycle();}
        });
    }
    void press(int row,int action){
        runOnMainSync(()->{
            View v=browser.list.getChildAt(row);
            long now=SystemClock.uptimeMillis();if(action==0)down=now;
            MotionEvent e=MotionEvent.obtain(down,now,action,100,v.getTop()+v.getHeight()/2f,0);
            browser.list.dispatchTouchEvent(e);e.recycle();
        });
    }
    void rail(String type){
        runOnMainSync(()->{
            FastRail r=browser.rail;
            long now=SystemClock.uptimeMillis();
            for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}){
                MotionEvent event=MotionEvent.obtain(now,now,action,r.getWidth()-3,action==0?10:r.getHeight()-10,0);
                r.dispatchTouchEvent(event);event.recycle();
            }
        });
        await(type+"-rail",()->browser.list.getLastVisiblePosition()==browser.visible.size()-1,1800);
    }
    void tab(Shelf shelf){
        runOnMainSync(()->browser.chooseShelf(shelf));
        await(shelf.title,()->browser.shelf==shelf&&browser.searchTask==null&&!browser.busy&&!browser.resume.loading,5000);
    }
    @Override void runSuite()throws Exception{
        if(!Build.PRODUCT.startsWith("sdk_gphone"))throw new AssertionError("emulator only");
        getTargetContext().getSharedPreferences("settings",0).edit().clear().commit();
        getTargetContext().getSharedPreferences("progress",0).edit().clear().commit();
        browser=(FoldersBrowser)startActivitySync(new Intent(getTargetContext(),FoldersBrowser.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        VideoIndex.get(browser).forget(VideoIndex.scope(HOME,""),HOME);
        runOnMainSync(()->browser.browse(HOME,HOME,"",null));
        await("24-folders",()->!browser.busy&&browser.visible.size()==24&&browser.list.getChildCount()>=5,22000);
        rail("list");runOnMainSync(()->browser.list.setSelection(0));await("rail-top",()->browser.list.getFirstVisiblePosition()==0,1800);
        press(4,0);SystemClock.sleep(180);press(4,1);
        await("open-short-folder",()->!browser.busy&&browser.visible.size()==2&&browser.list.getChildCount()==2,4000);
        await("no-selector",()->((ColorDrawable)browser.list.getSelector()).getColor()==Color.TRANSPARENT&&
            !browser.list.isPressed()&&!browser.list.getChildAt(0).isPressed()&&!browser.list.getChildAt(1).isPressed(),1000);
        capture("short");
        runOnMainSync(()->browser.goUp());
        await("back",()->!browser.busy&&browser.root.equals(HOME)&&browser.list.getChildCount()>=5,4000);
        runOnMainSync(()->browser.list.setSelectionFromTop(8,-15));
        await("scroll",()->browser.list.getFirstVisiblePosition()==8,1500);
        press(2,0);SystemClock.sleep(150);press(2,1);
        await("second-open",()->browser.visible.size()==2&&!browser.busy,4000);
        runOnMainSync(()->browser.goUp());
        await("restore-position",()->browser.root.equals(HOME)&&!browser.busy&&browser.list.getFirstVisiblePosition()==8&&
            browser.list.getChildAt(0).getTop()==-15,4000);
        tab(Shelf.VIDEOS);
        await("recursive",()->browser.visible.size()==6&&browser.list.getChildCount()>=3,2000);
        Item first=browser.visible.get(0),second=browser.visible.get(1),third=browser.visible.get(2);
        runOnMainSync(()->{
            browser.progress.edit().putLong(first.id,545000L).putLong("length:"+first.id,832000L)
                .putLong("recent:"+first.id,1000L).putLong(third.id,63000L).putLong("length:"+third.id,230000L)
                .putLong("recent:"+third.id,2000L).apply();
            browser.markFinished(second);
            ((ViewGroup)browser.list.getChildAt(0)).getChildAt(2).performClick();
        });
        waitForIdleSync();capture("videos");
        runOnMainSync(()->{browser.files.toggle(first);browser.files.toggle(second);});
        waitForIdleSync();capture("multi");
        await("multi-select",()->browser.files.selected.size()==2&&browser.files.rename.isEnabled()&&browser.files.bar.isShown(),2000);
        runOnMainSync(browser::onBackPressed);
        await("exit-multi",()->!browser.files.active()&&browser.tabBar.isShown(),1500);
        tab(Shelf.CONTINUE);await("continue-order",()->browser.visible.size()==2&&browser.visible.get(0)==third,1000);
        tab(Shelf.FAVORITES);await("star",()->browser.visible.equals(Collections.singletonList(first)),1000);
        runOnMainSync(()->browser.star(first));await("unstar",()->browser.visible.isEmpty(),1000);
        tab(Shelf.RECENT);await("recent",()->browser.visible.size()==2&&browser.visible.get(0)==third,1000);
        tab(Shelf.FINISHED);await("completed",()->browser.visible.size()==1&&browser.visible.get(0)==second,1000);
        tab(Shelf.UNPLAYED);await("unplayed",()->browser.visible.size()==3,1000);
        tab(Shelf.CONTINUE);
        runOnMainSync(()->{
            browser.star(first);
            browser.confirmClearContinue().getButton(-2).performClick();
        });
        waitForIdleSync();
        await("clear-cancel",()->browser.visible.size()==2&&browser.order.isEnabled(),1000);
        runOnMainSync(()->browser.confirmClearContinue().getButton(-1).performClick());
        await("clear-resume-only",()->browser.visible.isEmpty()&&!browser.order.isEnabled()&&Shelf.done(browser.marks,second.id)&&
            Shelf.favorite(browser.marks,first.id)&&Shelf.number(browser.marks,"recent:"+third.id)==2000&&
            browser.tools.length(first)==832000&&browser.tools.length(third)==230000,2000);
        tab(Shelf.ADDED);await("first-added",()->browser.visible.size()==6&&first.added>0,1000);
        runOnMainSync(()->{
            third.pixels=1080;
            browser.groups.save("P测试",Arrays.asList(third.id,first.id));
            browser.groups.select("P测试",null);
        });
        await("playlist",()->browser.visible.equals(Arrays.asList(third,first)),1200);
        runOnMainSync(()->{browser.tools.duration=1;browser.tools.resolution=3;browser.tools.size=2;browser.tools.age=2;browser.filter();});
        await("metadata-filter",()->browser.visible.equals(Collections.singletonList(third))&&browser.tools.unknown==1,1200);
        runOnMainSync(()->browser.groups.select("F精选",Arrays.asList(first,second)));
        await("collection",()->browser.groups.ids("F精选").contains(second.id)&&Shelf.favorite(browser.marks,second.id),1000);
        runOnMainSync(()->{
            browser.groups.save("P测试",Arrays.asList(first.id,third.id));
            browser.groups.select("P测试",null);
        });
        await("reordered-playlist",()->browser.visible.equals(Arrays.asList(first,third)),1200);
        if(!FileActions.renamed("1样本.mp4","样本","视频","片",7).equals("片007 1视频.mp4"))throw new AssertionError("rename rule");
        passed.add("batch-rule");
        runOnMainSync(()->{
            browser.progress.edit().putString("notes:"+first.id,"[[45,\"预览\"]]").putLong("watched:"+first.id,1234).apply();
            VideoFiles.migrate(browser.progress,first,"movedId");
            Organizer.migrate(browser.groups.store(),Collections.singletonMap(first.id,"movedId"));
        });
        await("migrate-notes-list",()->browser.groups.ids("P测试").get(0).equals("movedId")
            &&browser.progress.getString("notes:movedId","").contains("预览")
            &&browser.progress.getLong("watched:movedId",0)==1234,1000);
        runOnMainSync(()->{
            browser.progress.edit().putBoolean("star:"+first.id,true).putLong("recent:"+first.id,1000).apply();
            browser.reloadMarks();
        });
        tab(Shelf.BROWSE);await("back-to-folders",()->browser.visible.size()==24,1000);
        testDates();
        testGlobalProgress();
        testUpgrade();
        runOnMainSync(()->{browser.layoutMode(3);browser.list.setSelectionFromTop(6,-15);});
        await("wall-folders",()->browser.list.getChildCount()>=3&&browser.list.getChildAt(0) instanceof Wall,2500);
        rail("wall");
        runOnMainSync(()->browser.enterFolder(browser.visible.get(0)));
        await("wall-open",()->!browser.busy&&browser.visible.size()==2,3500);
        runOnMainSync(browser::goUp);
        await("wall-up",()->!browser.busy&&browser.root.equals(HOME)&&browser.visible.size()==24,4000);
        runOnMainSync(()->browser.layoutMode(5));
        await("names-only",()->browser.namesOnly&&!browser.preview&&browser.columns==1&&browser.list.getChildCount()>0&&
            ((ViewGroup)((ViewGroup)browser.list.getChildAt(0)).getChildAt(1)).getChildAt(1).getVisibility()==View.GONE,2500);
        runOnMainSync(()->browser.layoutMode(0));
        await("names-reset",()->!browser.namesOnly&&browser.list.getChildCount()>0&&
            ((ViewGroup)((ViewGroup)browser.list.getChildAt(0)).getChildAt(1)).getChildAt(1).getVisibility()==View.VISIBLE,2500);
        testBusySwitch();
        testLocalFiles();
        testLargeIndex();
    }
    void testLocalFiles()throws Exception{
        if(!Build.PRODUCT.startsWith("sdk_gphone"))throw new AssertionError();
        android.content.ContentResolver cr=getTargetContext().getContentResolver();
        String folder="Movies/FlowProbe"+SystemClock.uptimeMillis()+"/";
        ContentValues v=new ContentValues();v.put(Media.IS_PENDING,1);
        v.put(Media.DISPLAY_NAME,"Fixture.mp4");v.put(Media.MIME_TYPE,"video/mp4");v.put(Media.RELATIVE_PATH,folder);
        Uri uri=cr.insert(Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),v);
        if(uri==null)throw new AssertionError("create synthetic media");
        boolean removed=false;
        try{
            try(InputStream in=getTargetContext().getAssets().open("start.mp4");OutputStream out=cr.openOutputStream(uri)){
                byte[] buf=new byte[32768];int n;
                while((n=in.read(buf))>0)out.write(buf,0,n);
            }
            v.clear();v.put(Media.IS_PENDING,0);cr.update(uri,v,null,null);
            Item item=fixture(uri);
            VideoInfo info=VideoInfo.read(getTargetContext(),item,null);
            if(info.duration<=30000||info.width==0||info.height==0||info.codec.isEmpty())throw new AssertionError("video details");
            passed.add("duration-resolution-codec");
            VideoFiles.local(cr,item,VideoFiles.Action.RENAME,"Renamed.mp4");
            Item renamed=fixture(uri);
            if(!renamed.name.equals("Renamed.mp4"))throw new AssertionError("rename");
            passed.add("rename");
            try{VideoFiles.local(cr,item,VideoFiles.Action.DELETE,null);throw new AssertionError("stale delete");}
            catch(IOException expected){passed.add("refuse-stale-file");}
            VideoFiles.local(cr,renamed,VideoFiles.Action.MOVE,folder+"Sub/");
            Item moved=fixture(uri);
            if(!moved.folder.equals(folder+"Sub/"))throw new AssertionError("move");
            passed.add("move");
            VideoFiles.local(cr,moved,VideoFiles.Action.DELETE,null);
            removed=true;
            try(android.database.Cursor c=cr.query(uri,new String[]{Media._ID},null,null,null)){
                if(c!=null&&c.moveToFirst())throw new AssertionError("delete");
            }
            passed.add("delete-synthetic");
        }finally{if(!removed)cr.delete(uri,null,null);}
    }
    void testLargeIndex()throws Exception{
        VideoIndex db=VideoIndex.get(browser);
        try(android.database.sqlite.SQLiteDatabase upgrade=android.database.sqlite.SQLiteDatabase.create(null)){
            upgrade.execSQL("CREATE TABLE dirs(scope TEXT)");
            upgrade.execSQL("INSERT INTO dirs VALUES('previous')");
            db.onUpgrade(upgrade,1,2);
            if(android.database.DatabaseUtils.queryNumEntries(upgrade,"dirs")!=1||
                android.database.DatabaseUtils.queryNumEntries(upgrade,"facts")!=0)throw new AssertionError("migration");
            passed.add("keep-previous-index");
        }
        String scope=VideoIndex.scope(HOME,"test-index");
        Library lib=new Library(browser,HOME,"test-index");
        Item dir=lib.item(HOME+"大目录/","","大目录",0,93,true,null,null);
        List<Item> samples=new ArrayList<>();
        for(int i=0;i<9600;i++){
            String name="流影"+i+".mp4";
            samples.add(lib.item(dir.path+name,"大目录/",name,i+1,i,false,null,null));
        }
        db.store(scope,dir.path,dir.time,samples);
        long begin=SystemClock.elapsedRealtime();
        VideoIndex.Page saved=db.load(scope,dir,"大目录/",lib);
        long ms=SystemClock.elapsedRealtime()-begin;
        if(saved==null||saved.items.size()!=9600||db.load(scope+"-other",dir,"大目录/",lib)!=null||
            !db.summary(scope,HOME).contains("9600 个视频"))
            throw new AssertionError("large index scope");
        List<Item> found=new ArrayList<>();
        Shelf.VIDEOS.select(saved.items,new Search("ly9599"),Collections.emptyMap(),found);
        if(found.size()!=1||!found.get(0).id.equals(samples.get(9599).id))throw new AssertionError("indexed search");
        passed.add("index-9600-cold-read-"+ms+"ms");
        Item hit=found.get(0);
        Map<String,Item> progress=new HashMap<>();
        List<String> keys=new ArrayList<>();
        for(int n=0;n<850;n++)keys.add(samples.get(n*10).id);
        keys.add(hit.id);
        db.resume(keys,lib,progress,(owner,path)->owner.equals(scope)&&path.startsWith(HOME));
        if(progress.size()!=keys.size()||!progress.get(hit.id).path.equals(hit.path))throw new AssertionError("resume batches");
        passed.add("resume-batched-9600");
        Library preview=new Library(browser,HOME,"test-index");
        long timed=SystemClock.elapsedRealtime();
        db.previewLevel(scope,dir.path,preview,0);
        if(preview.items.size()!=9600||preview.items.get(0).directory())throw new AssertionError("cached level");
        passed.add("startup-9600-"+(SystemClock.elapsedRealtime()-timed)+"ms");
        Map<String,Item> indexed=new HashMap<>();
        timed=SystemClock.elapsedRealtime();
        db.cachedVideos(Collections.singleton(scope),(owner,path)->owner.equals(scope)&&path.startsWith(dir.path),lib,indexed);
        if(indexed.size()!=9600||!indexed.containsKey(hit.id))throw new AssertionError("offline index");
        passed.add("offline-9600-"+(SystemClock.elapsedRealtime()-timed)+"ms");
        long added=hit.added;
        db.record(hit,42000,1920,1080);
        Item result=db.load(scope,dir,"大目录/",lib).items.stream().filter(x->x.id.equals(hit.id)).findFirst().get();
        if(added<=0||result.added!=added||result.duration!=42000||result.pixels!=1080)throw new AssertionError("persisted-facts");
        passed.add("persisted-facts");
        samples.remove(9599);
        db.store(scope,dir.path,dir.time,samples);
        if(db.load(scope,dir,"大目录/",lib).items.size()!=9599)throw new AssertionError("index deletion");
        db.forget(scope,HOME);
        if(db.load(scope,dir,"大目录/",lib)!=null)throw new AssertionError("forget index");
        passed.add("index-delete-and-forget");
    }
    Item fixture(Uri uri){
        try(android.database.Cursor c=getTargetContext().getContentResolver().query(uri,
            new String[]{Media.DISPLAY_NAME,Media.RELATIVE_PATH,Media.SIZE,Media.DATE_MODIFIED},null,null,null)){
            if(c==null||!c.moveToFirst())throw new AssertionError("fixture lookup");
            return new Library(browser,"test","").item(uri.toString(),c.getString(1),c.getString(0),c.getLong(2),c.getLong(3)*1000,false,null,null);
        }
    }
    void testBusySwitch(){
        FoldersBrowser app=(FoldersBrowser)browser;
        app.slow=true;
        runOnMainSync(()->app.browse(HOME,HOME,"",null));
        await("stop-button",()->app.searchTask!=null&&app.deep.isShown()&&"停止".contentEquals(app.deep.getText()),4000);
        runOnMainSync(()->app.deep.performClick());
        await("stop-dates",()->app.datesStopped&&app.searchTask==null&&!app.canExpand()&&"重算".contentEquals(app.deep.getText()),1500);
        app.slow=false;app.stall=true;
        try{
            runOnMainSync(()->app.deep.performClick());
            await("blocked-directory",()->app.inside&&app.searchTask!=null,3000);
            runOnMainSync(()->app.connectFolder("smb://pc/","smb://pc/","","",null,false,"电脑"));
            await("connect-during-stalled-scan",()->app.inside&&!app.busy&&app.root.equals("smb://pc/")&&
                app.visible.size()==1&&app.visible.get(0).name.equals("Public")&&app.connectionDeadline==null,6500);
            await("automatic-reconnect",()->app.pcAttempts==2,500);
        }finally{app.stall=false;}
        await("release-old-read",()->!app.inside,1500);
        SystemClock.sleep(300);
        await("ignore-stale-directory",()->app.visible.size()==1&&app.visible.get(0).name.equals("Public")&&
            app.searchTask==null&&app.catalog==null&&!app.datesStopped,1500);
    }
    void testUpgrade(){
        try(android.database.sqlite.SQLiteDatabase old=android.database.sqlite.SQLiteDatabase.create(null)){
            old.execSQL("CREATE TABLE entries(path TEXT,bytes INTEGER,mtime INTEGER)");
            for(int n=0;n<905;n++)old.execSQL("INSERT INTO entries VALUES(?,123,456)",new Object[]{HOME+n+".mp4"});
            old.execSQL("INSERT INTO entries VALUES(?,0,0)",new Object[]{HOME+"子目录/"});
            VideoIndex.get(browser).onUpgrade(old,2,3);
            try(android.database.Cursor rows=old.rawQuery("SELECT count(video_id),max(CASE WHEN rowid=905 THEN video_id END) FROM entries",null)){
                if(!rows.moveToFirst()||rows.getInt(0)!=905||!VideoFiles.identity(HOME+"904.mp4",123,456).equals(rows.getString(1)))
                    throw new AssertionError("upgrade");
            }
        }
        passed.add("upgrade-old-progress");
    }
    void testGlobalProgress()throws Exception{
        FoldersBrowser app=(FoldersBrowser)browser;
        tab(Shelf.VIDEOS);
        Item sunset=app.visible.stream().filter(v->v.name.equals("夕阳.mp4")).findFirst().get();
        Item sunrise=app.visible.stream().filter(v->v.name.equals("日出.mp4")).findFirst().get();
        tab(Shelf.BROWSE);
        String pc="smb://desktop/share/";
        Library lib=new Library(app,pc,"");
        Item other=lib.item(pc+"film.mp4","","film.mp4",640,1000,false,null,null);
        Item hidden=lib.item(pc+"private.mp4","","private.mp4",720,1500,false,null,null);
        VideoIndex.get(app).observe(VideoIndex.scope(pc,""),pc,Collections.singletonList(other));
        VideoIndex.get(app).observe(VideoIndex.scope(pc,"other"),pc,Collections.singletonList(hidden));
        String child=VideoFiles.parent(sunset.path);
        runOnMainSync(()->{
            app.shares().save(new SavedShares.Entry(pc,"","","电脑"));
            app.progress.edit().putLong(sunset.id,2000).putLong(sunrise.id,6000).putLong(other.id,4000).putLong(hidden.id,3000)
                .putLong("recent:"+sunset.id,50).putLong("recent:"+sunrise.id,100).putLong("recent:"+other.id,70).apply();
            app.reloadMarks();
            app.browse(child,HOME,"",null);
        });
        await("leaf",()->!app.busy&&app.visible.size()==1,3000);
        int reads=app.reads;
        runOnMainSync(()->{app.search.setText("日出");app.discovery.folder(true);});
        await("scope-current-only",()->app.visible.isEmpty()&&app.reads==reads,1500);
        runOnMainSync(()->app.discovery.indexed(false));
        await("scope-library",()->!app.resume.loading&&app.visible.size()==1&&app.visible.get(0).id.equals(sunrise.id),4000);
        runOnMainSync(()->{app.clearSearch();app.discovery.indexed(true);});
        await("all-sources-no-scan",()->!app.resume.loading&&app.visible.size()==9&&app.reads==reads&&
            app.visible.stream().noneMatch(it->it.id.equals(hidden.id)),4000);
        runOnMainSync(()->{app.search.setText("film");app.submitSearch();app.submitSearch();});
        await("history-and-foreign",()->app.visible.size()==1&&app.otherShare(app.visible.get(0))&&
            app.discovery.history().equals(Arrays.asList("film","日出")),2000);
        runOnMainSync(()->{app.clearSearch();app.goUp();app.search.setText("夕阳");});
        tab(Shelf.CONTINUE);
        await("resume-all-no-scan",()->app.visible.size()==3&&app.visible.get(0).id.equals(sunrise.id)&&
            app.visible.get(1).id.equals(other.id)&&app.otherShare(app.visible.get(1))&&
            app.visible.get(2).id.equals(sunset.id)&&app.reads==reads&&!app.canExpand(),2000);
        runOnMainSync(()->app.search.setText("日出"));
        await("resume-search",()->app.visible.size()==1&&app.visible.get(0).id.equals(sunrise.id)&&app.reads==reads,1000);
        runOnMainSync(()->{app.clearSearch();app.goUp();app.shares().remove(pc);});
        await("resume-back-leaf",()->app.root.equals(child)&&app.visible.size()==1&&app.reads==reads,1000);
        tab(Shelf.CONTINUE);
        await("resume-forgotten-share",()->app.visible.size()==2&&app.reads==reads,1000);
        runOnMainSync(()->app.confirmClearContinue().getButton(-1).performClick());
        await("resume-clear-all",()->app.visible.isEmpty()&&!app.marks.containsKey(sunrise.id)&&
            !app.marks.containsKey(sunset.id)&&app.marks.containsKey(other.id)&&app.marks.containsKey(hidden.id),2000);
        runOnMainSync(()->{app.goUp();app.browse(HOME,HOME,"",null);});
        await("resume-restore",()->!app.busy&&app.visible.size()==24,4000);
    }
    void testDates(){
        FoldersBrowser app=(FoldersBrowser)browser;
        int old=app.reads;
        runOnMainSync(()->app.sortBy(Library.MODIFIED));
        await("reuse-search",()->app.reads==old&&app.searchTask==null&&app.visible.size()==24&&
            app.visible.get(0).name.equals("旅行日记 5")&&app.folderDetail(app.visible.get(0)).startsWith("最新视频"),1500);
        runOnMainSync(()->app.enterFolder(app.visible.get(0)));
        await("date-descent",()->!app.busy&&app.visible.size()==2&&app.visible.get(0).name.equals("海边的傍晚")&&
            !app.canExpand()&&app.searchTask==null,3000);
        runOnMainSync(app::goUp);
        await("date-back",()->!app.busy&&app.reads==old+2&&app.visible.size()==24&&
            app.visible.get(0).name.equals("旅行日记 5")&&!app.canExpand(),3000);
        app.extra=true;app.denied=true;
        runOnMainSync(()->app.browse(HOME,HOME,"",null));
        await("partial-dates",()->!app.busy&&app.failedDirs==1&&app.visible.size()==24&&app.deep.isShown()&&
            app.visible.get(0).name.equals("旅行日记 5")&&app.visible.stream().anyMatch(i->
            i.name.equals("旅行日记 17")&&app.folderDetail(i).equals("未读完整")),6000);
        app.denied=false;
        runOnMainSync(()->app.deep.performClick());
        await("retry-dates",()->app.timesReady&&app.failedDirs==0&&app.visible.size()==24&&
            app.visible.get(0).name.equals("旅行日记 17")&&app.visible.get(1).name.equals("旅行日记 5")&&
            app.visible.get(2).name.equals("旅行日记 8")&&app.folderDetail(app.visible.get(3)).equals("暂无视频"),5000);
        waitForIdleSync();capture("dates");
        runOnMainSync(()->app.search.setText("夕阳"));
        await("search-from-dates",()->app.visible.size()==1&&app.visible.get(0).name.equals("夕阳.mp4"),1500);
        runOnMainSync(app::clearSearch);
        await("clear-search-dates",()->app.visible.size()==24&&app.visible.get(0).name.equals("旅行日记 17"),1500);
        app.slow=true;app.extra=false;
        runOnMainSync(()->{
            app.offsets.put(HOME,8);app.scrollTops.put(HOME,-15);
            app.browse(HOME,HOME,"",null);
        });
        await("only-this-level",()->app.searchTask!=null&&app.catalog.size()>24&&app.visible.size()==24&&
            app.list.getFirstVisiblePosition()==8&&app.list.getChildAt(0).getTop()==-15,5000);
        runOnMainSync(()->app.sortBy(0));
        app.slow=false;
        SystemClock.sleep(400);
        await("cancel-dates",()->app.searchTask==null&&app.catalog==null&&!app.canExpand()&&
            app.visible.size()==24&&app.visible.get(0).name.equals("旅行日记 1"),2000);
        runOnMainSync(()->app.sortBy(Library.MODIFIED));
        await("restart-dates",()->app.timesReady&&app.visible.size()==24&&app.visible.get(0).name.equals("旅行日记 5"),5000);
        int reads=app.reads;
        runOnMainSync(()->{
            app.root="";app.clearFolderTimes();app.browse(HOME,HOME,"",null);
        });
        await("cold-date-reuse",()->!app.busy&&app.timesReady&&!app.canExpand()&&app.reads==reads+1&&
            app.visible.get(0).name.equals("旅行日记 5")&&app.cachedDates(HOME,"other",app.all).isEmpty(),3000);
        app.changed=true;app.extra=true;
        runOnMainSync(()->{app.root="";app.clearFolderTimes();app.browse(HOME,HOME,"",null);});
        await("only-changed-branch",()->!app.busy&&app.timesReady&&app.reads==reads+5&&
            app.visible.get(0).name.equals("旅行日记 17"),5000);
        int warmReads=app.reads;
        tab(Shelf.VIDEOS);
        await("index-after-delta",()->app.visible.size()==7&&app.reads==warmReads,5000);
        tab(Shelf.CONTINUE);
        tab(Shelf.FAVORITES);
        tab(Shelf.RECENT);
        await("cached-shelves-no-smb",()->app.reads==warmReads&&app.visible.size()==2,3000);
        tab(Shelf.VIDEOS);
        // Directory 8 changed its contents without changing its timestamp.
        runOnMainSync(()->app.browse(HOME,HOME,"",null));
        await("full-refresh-unchanged-stamp",()->!app.busy&&app.searchTask==null&&app.visible.size()==8,6000);
        tab(Shelf.BROWSE);
        String pc="smb://pc/share/";
        runOnMainSync(()->{
            app.saveMount(HOME,"router","cipher");
            app.shares().save(new SavedShares.Entry(pc,"pc\\name","encrypted","电脑"));
        });
        await("two-shares",()->app.shares().list().size()==1&&app.shares().get(pc).label.equals("电脑")&&
            app.prefs.getString("mount","").equals(HOME),1000);
        android.app.AlertDialog[] dialog=new android.app.AlertDialog[1];
        runOnMainSync(()->dialog[0]=app.showSourcesDialog());
        await("source-list",()->dialog[0].getListView().getChildCount()>=3&&
            dialog[0].getListView().getItemAtPosition(0).toString().contains("电脑")&&
            dialog[0].getListView().getItemAtPosition(1).toString().contains("启动目录")&&
            dialog[0].getListView().getItemAtPosition(2).toString().contains("添加 SMB"),2000);
        runOnMainSync(()->{
            dialog[0].dismiss();
            app.shares().remove(pc);
            app.prefs.edit().remove("mount").remove("mountUser").remove(Main.SECRET).apply();
        });
        await("remove-share",()->app.shares().list().isEmpty(),1000);
    }
}
