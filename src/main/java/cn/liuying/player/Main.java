package cn.liuying.player;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import jcifs.CIFSContext;
import cn.liuying.player.Library.Item;

public class Main extends Activity {
    final ExecutorService scan=Executors.newSingleThreadExecutor();
    // A socket read may ignore Future.cancel(true) until the server responds.
    final ExecutorService catalogWorker=Executors.newSingleThreadExecutor();
    final ExecutorService connections=Executors.newFixedThreadPool(2);
    Runnable connectionDeadline;
    final ExecutorService remux=Executors.newSingleThreadExecutor();
    final ThreadPoolExecutor photos=(ThreadPoolExecutor)Executors.newFixedThreadPool(1);
    Future<?> activeScan;
    Remux.Job currentRepair;
    final android.util.LruCache<String,Bitmap> cache=new android.util.LruCache<String,Bitmap>(16*1024*1024){
        protected int sizeOf(String key,Bitmap value){return value.getAllocationByteCount();}
    };
    boolean fastScroll;
    final Map<ImageView,Runnable> photoRequests=new WeakHashMap<>();
    final android.util.LruCache<String,Long> failedPhotos=new android.util.LruCache<>(128);
    int photoWrites;
    final List<Item> visible=new ArrayList<>();
    List<Item> all=Collections.emptyList();
    SharedPreferences prefs;
    TextView status,source,mode,order;
    volatile Playback.Queue<Item> playing;
    int watchRequest=3000;
    EditText search;
    LinearLayout folderBar;
    TextView up,mount,deep,clear,empty,accessButton;
    SharedPreferences progress;
    Shelf shelf=Shelf.BROWSE;
    Map<String,?> marks=Collections.emptyMap();
    FileActions files;
    final TextView[] tabs=new TextView[5];
    final int[] tabIcons={R.drawable.ic_tab_files,R.drawable.ic_tab_resume,R.drawable.ic_tab_favorite,R.drawable.ic_tab_recent,R.drawable.ic_added};
    LinearLayout tabBar;
    TextView filterButton,shuffle;
    ProgressBar loading;
    final Map<String,Integer> scrollTops=new HashMap<>();
    final Discovery discovery=new Discovery(this);
    final ResumeShelf resume=new ResumeShelf(this);
    final Organizer groups=new Organizer(this);
    final LibraryTools tools=new LibraryTools(this);
    int columns;
    FastRail rail;
    int videoCount;
    boolean exploring(){return shelf!=Shelf.BROWSE||!query.empty();}
    void centerLabel(TextView v){
        android.graphics.drawable.Drawable left=v.getCompoundDrawablesRelative()[0];
        int icon=left==null?0:left.getIntrinsicWidth()+v.getCompoundDrawablePadding();
        int padding=Math.max(0,(v.getWidth()-icon-(int)Math.ceil(v.getPaint().measureText(v.getText().toString())))/2-1);
        v.setPaddingRelative(padding,0,padding,0);
    }
    void addTabs(LinearLayout page){
        tabBar=box(false);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,dp(40));
        params.topMargin=dp(10);page.addView(tabBar,params);
        surface(tabBar,0xff131f2a);
        for(int i=0;i<tabs.length;i++){
            Shelf target=Shelf.values()[i];
            TextView v=label(target.title,13,muted);
            v.setSingleLine();v.setGravity(Gravity.CENTER);v.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
            v.setOnClickListener(x->chooseShelf(target));
            if(target==Shelf.FAVORITES)v.setOnLongClickListener(x->{groups.browse(false);return true;});
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(34),i==1?1.18f:1);
            lp.setMargins(dp(2),0,dp(2),0);
            tabBar.addView(v,lp);tabs[i]=v;
        }
        tabBar.addOnLayoutChangeListener((v,l,t,r,b,oldL,oldT,oldR,oldB)->{
            if(r-l!=oldR-oldL)paintTabs();
        });
    }
    void paintTabs(){
        boolean compact=tabBar.getWidth()<dp(382)||getResources().getConfiguration().fontScale>1.12f;
        boolean extra=shelf.ordinal()>=tabs.length;
        for(int i=0;i<tabs.length;i++){
            TextView v=tabs[i];
            boolean active=i==(extra?0:shelf.ordinal());
            int tint=active?mint:muted;
            String name=i==0&&extra?shelf.title:Shelf.values()[i].title;
            v.setText(name);v.setTextColor(tint);v.setSelected(active);
            v.setContentDescription(extra&&i==0?name+"，点击返回浏览":name);
            v.setTypeface(active?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
            if(compact||(extra&&i==0))v.setCompoundDrawables(null,null,null,null);
            else {symbol(v,tabIcons[i],tint);v.setCompoundDrawablePadding(dp(4));}
            centerLabel(v);
            if(active)surface(v,0xff203e40);
            else v.setBackground(pressBackground());
        }
        if(filterButton==null)return;
        symbol(filterButton,R.drawable.ic_filter,extra||tools.active()?mint:muted);
        boolean resume=shelf==Shelf.CONTINUE;
        order.setEnabled(resume||!shelf.fixedOrder()||shelf==Shelf.GROUP);
        order.setText(resume?"一键清空":shelf.byTime()?"最近优先":shelf==Shelf.ADDED?"收录时间":shelf==Shelf.GROUP?"编辑顺序":Library.orders[sort]);
        if(shelf.fixedOrder())order.setCompoundDrawables(null,null,null,null);
        else symbol(order,R.drawable.ic_sort,mint);
        order.setTextColor(resume?0xffffb29e:shelf.fixedOrder()&&shelf!=Shelf.GROUP?muted:mint);
        order.setAlpha(1f);
        centerLabel(order);
    }
    void chooseShelf(Shelf next){
        if(busy){toast("正在读取目录，请稍候");return;}
        if(root.isEmpty()&&!next.cached()&&next!=Shelf.BROWSE){sources();return;}
        if(!next.cached()&&next!=Shelf.BROWSE){
            if(root.startsWith("smb:")&&root.equals(Folders.server(root))){toast("先打开一个共享目录");return;}
            if(PhoneVideos.SOURCE.equals(root)&&videoAccess==PhoneVideos.Access.NONE){manageVideos();return;}
        }
        hideKeyboard();
        boolean was=exploring();
        tools.reset();
        shelf=next==shelf?Shelf.BROWSE:next;
        if(shelf.cached()){
            cancelSearch(false);
            search.removeCallbacks(idleIndex);search.removeCallbacks(verifyIndex);
            resume.load();
            if(shelf==Shelf.CONTINUE&&search.length()>0)clearSearch();
        }else resume.stop();
        paintTabs();applyView(was);
        if(canExpand())startSearch();
    }
    void chooseFilter(){
        String[] labels={"按文件夹浏览","全部视频","未观看","已看完","高级筛选"+(tools.active()?"  ·  已启用":""),"视频统计与信息补全"};
        Shelf[] choices={Shelf.BROWSE,Shelf.VIDEOS,Shelf.UNPLAYED,Shelf.FINISHED};
        new AlertDialog.Builder(this).setTitle(shelf==Shelf.CONTINUE?"筛选继续看":hasChildren?"筛选当前目录和子目录":"筛选视频")
            .setItems(labels,(d,n)->{
                if(n==4)tools.filters();
                else if(n==5)tools.stats();
                else if(shelf!=choices[n])chooseShelf(choices[n]);
                else {tools.reset();paintTabs();filter();}
            }).setNegativeButton("取消",null).show();
    }
    void randomPlay(){
        if(busy||videoCount==0)return;
        List<Item> items=new ArrayList<>(videoCount);
        for(Item a:visible)if(!a.directory())items.add(a);
        if(items.isEmpty())return;
        Collections.shuffle(items);
        playing=new Playback.Queue<>(items,items.get(0),a->true);
        openSelected(null);
    }
    void star(Item a){
        boolean add=!Shelf.favorite(marks,a.id);
        SharedPreferences.Editor edit=progress.edit();
        if(add)edit.putBoolean("star:"+a.id,true);else edit.remove("star:"+a.id);
        edit.apply();reloadMarks();
        if(!add&&shelf==Shelf.FAVORITES)toast("已取消收藏");
    }
    void markFinished(Item a){
        progress.edit().remove(a.id).putBoolean("done:"+a.id,true).apply();
        reloadMarks();
    }
    void resetProgress(Item a){
        new AlertDialog.Builder(this).setTitle("清除这条观看记录？")
            .setMessage(a.name+"\n\n移除播放进度、观看状态和最近记录，保留收藏与原文件。")
            .setNegativeButton("取消",null).setPositiveButton("清除",(d,i)->clearRecord(a)).show();
    }
    void clearRecord(Item a){
        progress.edit().remove(a.id).remove("recent:"+a.id).remove("done:"+a.id).apply();
        reloadMarks();
    }
    AlertDialog confirmClearContinue(){
        if(verifying)cancelSearch(false);
        if(shelf!=Shelf.CONTINUE||busy||resume.loading||resume.partial||visible.isEmpty())return null;
        List<Item> targets=new ArrayList<>(visible);
        int token=version;
        return new AlertDialog.Builder(this).setTitle("清空继续看？")
            .setMessage("清除"+(query.empty()&&!tools.active()?"所有目录的继续看列表":"当前筛选结果")+"中 "+targets.size()+" 个视频的续播进度，下次从头播放。保留收藏、最近播放和已看完标记，原文件不受影响。")
            .setNegativeButton("取消",null)
            .setPositiveButton("清空",(d,i)->{
                if(token!=version||shelf!=Shelf.CONTINUE||!targets.equals(visible))return;
                SharedPreferences.Editor edit=progress.edit();
                for(Item a:targets)if(Shelf.CONTINUE.accepts(a,marks))
                    edit.remove(a.id);
                edit.apply();reloadMarks();
                toast("已清空续播进度");
            }).show();
    }
    void reloadMarks(){
        marks=progress.getAll();
        if((shelf!=Shelf.BROWSE||sort>=Library.SHORTEST)&&!busy)refilterHere();
        else rows.notifyDataSetChanged();
    }
    void refilterHere(){
        int first=list.getFirstVisiblePosition();
        Item anchor=first>=0&&first<visible.size()?visible.get(first):null;
        int top=list.getChildCount()==0?0:list.getChildAt(0).getTop();
        filter();
        if(anchor!=null){
            int at=visible.indexOf(anchor);
            list.setSelectionFromTop(at>=0?at:Math.max(0,Math.min(first,visible.size()-1)),top);
        }
    }
    android.graphics.drawable.StateListDrawable pressBackground(){
        android.graphics.drawable.StateListDrawable states=new android.graphics.drawable.StateListDrawable();
        GradientDrawable pressed=new GradientDrawable();
        pressed.setColor(0xff1b323a);pressed.setCornerRadius(dp(10));
        states.addState(new int[]{android.R.attr.state_pressed},pressed);
        states.addState(new int[]{android.R.attr.state_focused},pressed);
        states.addState(new int[0],new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        return states;
    }
    void releaseRows(){
        // A ListView's selector is drawn at its old rectangle even when the new
        // adapter contents are shorter. Only a live, pressed row paints feedback.
        list.setPressed(false);list.clearChoices();
        for(int i=0;i<list.getChildCount();i++){
            View line=list.getChildAt(i);
            line.setPressed(false);line.jumpDrawablesToCurrentState();
        }
    }
    void enterFolder(Item a){
        if(busy||!a.directory())return;
        offsets.put(root,exploring()?beforeSearch:list.getFirstVisiblePosition());
        scrollTops.put(root,exploring()?beforeTop:list.getChildCount()==0?0:list.getChildAt(0).getTop());
        browse(a.path,base,user,null);
    }
    void resetSource(){
        files.exit();discovery.direct=false;
        resume.stop();releaseRows();tools.reset();shelf=Shelf.BROWSE;paintTabs();discovery.update();
    }
    String resumeKey(Item a){return a.id;}
    void symbol(TextView v,int id,int tint){
        android.graphics.drawable.Drawable icon=getDrawable(id).mutate();icon.setTint(tint);
        v.setCompoundDrawablesRelativeWithIntrinsicBounds(icon,null,null,null);v.setCompoundDrawablePadding(dp(6));
    }
    TextView tool(LinearLayout row,int icon,String desc,Runnable fn){
        TextView v=label("",13,muted);v.setGravity(Gravity.CENTER);
        v.setContentDescription(desc);v.setPadding(dp(11),0,dp(11),0);
        symbol(v,icon,muted);v.setBackground(pressBackground());
        row.addView(v,dp(44),dp(44));v.setOnClickListener(x->fn.run());return v;
    }
    void folders(){
        if(!root.startsWith("smb:")||busy)return;
        if(exploring()){goUp();return;}
        List<String> paths=Folders.ancestors(root,base);
        String[] names=new String[paths.size()];
        for(int i=0;i<names.length;i++){
            String path=paths.get(i);
            names[i]=(i==0?"首页   ":"    ↳   ")+path.substring(path.lastIndexOf('/',path.length()-2)+1,path.length()-1);
        }
        new AlertDialog.Builder(this).setTitle("跳转到目录").setSingleChoiceItems(names,names.length-1,(d,i)->{
            d.dismiss();if(i!=names.length-1)browse(paths.get(i),base,user,null);
        }).show();
    }
    final Object foreground=new Object();
    boolean browsing;
    @Override protected void onResume(){
        super.onResume();
        systemPlayer=false;
        synchronized(foreground){browsing=true;foreground.notifyAll();}
        if(PhoneVideos.SOURCE.equals(root)&&!requestingVideos&&playing==null&&!files.running&&
                (!busy||videoAccess!=PhoneVideos.access(this))){
            loadVideos(false);
        }
        if(rows!=null){
            reloadMarks();
            if(shelf.cached()&&!busy){resume.load();refilterHere();}
        }
    }
    @Override protected void onPause(){
        synchronized(foreground){browsing=false;}
        photos.getQueue().clear();
        super.onPause();
    }
    // A stopped browser can return without a new Activity (including Back on Android 12+).
    // Returning from the player must not invalidate its queue or the list underneath it.
    int stoppedFolder=-1;
    boolean systemPlayer;
    @Override protected void onStop(){
        stoppedFolder=playing==null&&!systemPlayer&&!busy&&!files.active()&&!shelf.cached()&&root.startsWith("smb:")?version:-1;
        super.onStop();
    }
    @Override protected void onRestart(){
        super.onRestart();
        boolean reconnect=stoppedFolder==version&&stoppedFolder>=0;
        stoppedFolder=-1;
        if(!reconnect||busy||playing!=null||files.active()||shelf.cached()||!root.startsWith("smb:"))return;
        if(!exploring()){
            offsets.put(root,list.getFirstVisiblePosition());
            scrollTops.put(root,list.getChildCount()==0?0:list.getChildAt(0).getTop());
        }
        all=new ArrayList<>();hasChildren=false;
        visible.clear();rows.notifyDataSetChanged();
        connectFolder(root,base,user,null,null,false,null,true);
    }
    String base="",sessionSecret="";
    static final String SECRET="mountCredential";
    Search query=new Search("");
    final Runnable delayedSearch=this::startSearch;
    Future<?> searchTask;
    List<Item> catalog;
    boolean hasChildren;
    final Map<String,Long> folderTimes=new HashMap<>();
    Set<String> unreadFolders=Collections.emptySet();
    boolean timesReady,incremental;
    final java.text.SimpleDateFormat folderDate=new java.text.SimpleDateFormat("yyyy/MM/dd HH:mm",Locale.CHINA);
    volatile int searchGeneration;
    int failedDirs,beforeSearch,beforeTop;
    boolean datesStopped,forceIndex,backgroundIndex,verifying;
    int remoteFolders;

    final Map<String,Integer> offsets=new HashMap<>();
    AbsListView list;
    FrameLayout stack;
    Rows rows;
    String root="",user="";
    int sort;
    volatile int version;
    boolean preview,namesOnly,busy;
    final Runnable idleIndex=()->{
        if(!busy&&browsing&&hasChildren&&catalog==null&&searchTask==null&&failedDirs==0&&!datesStopped
                &&root.startsWith("smb:")&&(forceIndex||root.equals(base)))startCatalog(true,false);
    };
    final Runnable verifyIndex=()->{
        if(!busy&&browsing&&!files.active()&&hasChildren&&catalog!=null&&searchTask==null&&failedDirs==0&&root.startsWith("smb:"))
            startCatalog(true,true);
    };
    final int mint=0xff7de6cb,muted=0xffa0b2be;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    LinearLayout box(boolean vertical){
        LinearLayout v=new LinearLayout(this);
        v.setOrientation(vertical?1:0);v.setGravity(Gravity.CENTER_VERTICAL);return v;
    }
    TextView label(String s,int size,int color){
        TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(color);return v;
    }
    void surface(View v,int color){
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(12));v.setBackground(bg);
    }
    TextView action(LinearLayout row,String s,Runnable click){
        TextView v=label(s,14,mint);v.setGravity(Gravity.CENTER);v.setBackground(pressBackground());v.setSingleLine();
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(46),1);p.setMargins(dp(2),dp(4),dp(2),dp(4));
        row.addView(v,p);v.setOnClickListener(x->click.run());return v;
    }
    EditText field(String hint,String value){
        EditText e=new EditText(this);e.setSingleLine();e.setHint(hint);e.setText(value);e.setTextSize(16);return e;
    }
    protected void onCreate(Bundle b){
        super.onCreate(b);
        prefs=getSharedPreferences("settings",0);
        progress=getSharedPreferences("progress",0);marks=progress.getAll();
        sort=prefs.getInt("sort",0);preview=prefs.getBoolean("preview",false);columns=prefs.getInt("columns",1);
        namesOnly=!preview&&prefs.getBoolean("namesOnly",false);
        LinearLayout page=box(true);page.setBackgroundColor(0xff0c131b);
        page.setFocusableInTouchMode(true);page.requestFocus();
        page.setPadding(dp(16),dp(6),dp(16),0);
        if(Build.VERSION.SDK_INT>=30)page.setOnApplyWindowInsetsListener((v,in)->{
            Insets i=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(i.left+dp(14),i.top+dp(4),i.right+dp(14),Math.max(i.bottom,in.getInsets(WindowInsets.Type.ime()).bottom));return in;
        });
        LinearLayout header=box(false);page.addView(header);
        TextView title=label("流影",28,Color.WHITE);title.setTypeface(Typeface.DEFAULT_BOLD);
        ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.mark);
        logo.setScaleX(108f/64);logo.setScaleY(108f/64);
        header.addView(logo,dp(34),dp(34));title.setPadding(dp(8),0,0,0);title.setTextSize(23);
        header.addView(title);
        source=label("选择视频来源",13,muted);source.setGravity(Gravity.CENTER_VERTICAL);source.setSingleLine();source.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        header.addView(new Space(this),new LinearLayout.LayoutParams(0,1,1));
        TextView sets=label("片单",14,mint);sets.setGravity(Gravity.CENTER);
        sets.setBackground(pressBackground());sets.setContentDescription("收藏夹和播放列表");
        sets.setOnClickListener(v->groups.menu(files.active()?new ArrayList<>(files.selected.values()):null));header.addView(sets,dp(48),dp(44));
        tool(header,R.drawable.ic_settings,"播放与存储设置",this::settings);
        tool(header,R.drawable.ic_refresh,"刷新",()->{
            if(shelf.cached()&&!busy){
                marks=progress.getAll();resume.load();refilterHere();return;
            }
            if(PhoneVideos.SOURCE.equals(root)){loadVideos(true);return;}
            String term=search.getText().toString();
            offsets.put(root,exploring()?beforeSearch:list.getFirstVisiblePosition());
            scrollTops.put(root,exploring()?beforeTop:list.getChildCount()==0?0:list.getChildAt(0).getTop());
            if(root.startsWith("smb:"))browse(root,base,user,null);
            else if(root.isEmpty())home();else open(root,user,false);
            if(!term.isEmpty()&&!root.isEmpty()){search.setText(term);search.setSelection(term.length());}
        });
        TextView menu=label("切换来源",14,mint);menu.setGravity(Gravity.CENTER);
        menu.setPadding(dp(12),0,dp(12),0);surface(menu,0xff183331);symbol(menu,R.drawable.ic_source,mint);
        header.addView(menu,-2,dp(40));menu.setOnClickListener(v->sources());
        LinearLayout location=box(false);page.addView(location,-1,dp(49));
        up=tool(location,R.drawable.ic_back,"上一级",this::goUp);
        up.setVisibility(View.GONE);
        location.addView(source,new LinearLayout.LayoutParams(0,-1,1));source.setOnClickListener(v->folders());
        folderBar=box(false);location.addView(folderBar,dp(94),-2);folderBar.setVisibility(View.GONE);
        mount=action(folderBar,"挂载此目录",this::mountHere);
        accessButton=label("视频授权",14,mint);accessButton.setGravity(Gravity.CENTER);
        accessButton.setOnClickListener(v->manageVideos());accessButton.setVisibility(View.GONE);
        location.addView(accessButton,dp(84),dp(46));
        LinearLayout find=box(false);surface(find,0xff192632);page.addView(find,-1,dp(48));
        search=field("搜索名称、拼音或首字母","");
        search.setBackground(null);search.setPadding(dp(12),0,0,0);
        search.setHintTextColor(0xff90a4b6);search.setTextColor(Color.WHITE);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        symbol(search,R.drawable.ic_search,muted);
        find.addView(search,new LinearLayout.LayoutParams(0,-1,1));
        search.setTextSize(15);
        discovery.scope=label("",12,mint);discovery.scope.setGravity(Gravity.CENTER);
        discovery.scope.setBackground(pressBackground());discovery.scope.setOnClickListener(v->discovery.menu());
        find.addView(discovery.scope,dp(78),dp(42));discovery.update();
        clear=tool(find,R.drawable.ic_clear,"清空搜索",this::clearSearch);
        clear.setVisibility(View.GONE);
        deep=label("搜索",14,mint);deep.setGravity(Gravity.CENTER);deep.setVisibility(View.GONE);
        find.addView(deep,dp(58),-1);deep.setOnClickListener(v->{
            if(busy)return;
            if(!exploring()&&(byLatestVideo()||backgroundIndex)&&failedDirs==0&&!datesStopped){
                cancelSearch(false);datesStopped=true;showCount();rows.notifyDataSetChanged();
            }else submitSearch();
        });
        search.setOnEditorActionListener((v,action,event)->{
            boolean enter=event!=null&&(event.getKeyCode()==KeyEvent.KEYCODE_ENTER||event.getKeyCode()==KeyEvent.KEYCODE_NUMPAD_ENTER);
            if(!enter&&action!=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                &&action!=android.view.inputmethod.EditorInfo.IME_ACTION_DONE&&action!=android.view.inputmethod.EditorInfo.IME_NULL)return false;
            if(event==null||event.getAction()==KeyEvent.ACTION_DOWN)submitSearch();
            return true;
        });
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable e){changeQuery();}
        });
        addTabs(page);
        files=new FileActions(this,page);
        LinearLayout bar=box(false);page.addView(bar);
        status=label("",12,muted);status.setMaxLines(2);
        bar.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        shuffle=tool(bar,R.drawable.ic_shuffle,"随机播放当前列表",this::randomPlay);
        shuffle.setVisibility(View.GONE);
        filterButton=tool(bar,R.drawable.ic_filter,"筛选与统计",this::chooseFilter);
        order=action(bar,Library.orders[sort],()->{
            if(shelf==Shelf.CONTINUE){confirmClearContinue();return;}
            if(shelf==Shelf.GROUP){groups.editOrder();return;}
            String[] options=Library.orders.clone();
            if(hasChildren)options[Library.MODIFIED]="最新修改（含子目录视频）";
            new AlertDialog.Builder(this).setTitle("排序方式")
                .setSingleChoiceItems(options,sort,(d,n)->{d.dismiss();sortBy(n);}).show();
        });
        symbol(order,R.drawable.ic_sort,mint);
        order.setLayoutParams(new LinearLayout.LayoutParams(dp(98),dp(46)));
        order.addOnLayoutChangeListener((v,l,t,r,bottom,ol,ot,or,ob)->{if(r-l!=or-ol)centerLabel(order);});
        mode=tool(bar,preview?R.drawable.ic_list_mode:R.drawable.ic_image_mode,"列表与封面墙",()->{
            String[] names={"紧凑列表","预览列表","封面墙  ·  两列","封面墙  ·  三列","封面墙  ·  四列","仅文件名"};
            new AlertDialog.Builder(this).setTitle("显示方式").setSingleChoiceItems(names,namesOnly?5:preview?columns:0,
                (d,i)->{d.dismiss();layoutMode(i);}).show();
        });
        loading=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        loading.setIndeterminate(true);loading.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(mint));
        loading.setVisibility(View.INVISIBLE);page.addView(loading,-1,dp(3));
        paintTabs();
        stack=new FrameLayout(this);
        page.addView(stack,new LinearLayout.LayoutParams(-1,0,1));
        empty=label("选择来源，打开视频文件夹",15,muted);empty.setGravity(Gravity.CENTER);
        stack.addView(empty,-1,-1);
        rail=new FastRail(this);stack.addView(rail,-1,-1);
        createList();
        startLibrary(page);
    }
    void createList(){
        if(list!=null){
            list.setOnScrollListener(null);list.setAdapter(null);stack.removeView(list);
            fastScroll=false;
        }
        if(columns==1){
            ListView lines=new ListView(this);
            lines.setDivider(new android.graphics.drawable.InsetDrawable(
                new android.graphics.drawable.ColorDrawable(0xff202e39),dp(54),0,0,0));lines.setDividerHeight(1);
            list=lines;
        }else{
            GridView grid=new GridView(this){
                // GridView's inherited setSelectionFromTop can lay out INVALID_POSITION in touch mode.
                @Override public void setSelectionFromTop(int pos,int offset){
                    if(getCount()>0)setSelection(Math.max(0,Math.min(getCount()-1,pos)));
                }
            };
            grid.setNumColumns(columns);grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
            grid.setHorizontalSpacing(dp(8));grid.setVerticalSpacing(dp(10));
            list=grid;
        }
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScroll(AbsListView v,int first,int visible,int total){if(rail!=null)rail.track(first,visible,total);}
            public void onScrollStateChanged(AbsListView v,int state){
                boolean moving=state!=SCROLL_STATE_IDLE;
                if(moving)photos.getQueue().clear();
                boolean last=fastScroll;fastScroll=moving||rail.held;
                if(!fastScroll&&last&&preview)rows.notifyDataSetChanged();
            }
        });
        list.setVerticalScrollBarEnabled(false);
        rows=new Rows();list.setAdapter(rows);
        stack.addView(list,0,new FrameLayout.LayoutParams(-1,-1));list.setEmptyView(empty);
        list.setOnItemClickListener((p,v,i,id)->{
            if(busy||i<0||i>=visible.size())return;
            Item a=visible.get(i);
            if(v!=null&&v.getTag()!=a)return;
            if(files.active()){files.toggle(a);return;}
            if(a.directory()){enterFolder(a);return;}
            playing=new Playback.Queue<>(visible,a,item->!item.directory());
            openSelected(null);
        });
        list.setOnItemLongClickListener((p,v,i,id)->{if(!busy&&i>=0&&i<visible.size()&&!visible.get(i).directory())files.toggle(visible.get(i));return true;});
    }
    void startLibrary(LinearLayout page){
        setContentView(page);
        String last=prefs.getString("last","");
        if(!prefs.getString("mount","").isEmpty())home();
        else if(PhoneVideos.SOURCE.equals(last))loadVideos(false);
        else if(last.startsWith("smb:")&&shares().list().isEmpty())login();
        else if(last.startsWith("smb:"))sources();
        else if(!last.isEmpty())open(last,prefs.getString("lastUser",""),true);
        else {status.setText("尚未添加目录");sources();}
    }
    SavedShares shares(){return new SavedShares(prefs);}
    void sources(){showSourcesDialog();}
    AlertDialog showSourcesDialog(){
        List<SavedShares.Entry> saved=shares().list();
        List<String> labels=new ArrayList<>();
        List<Runnable> actions=new ArrayList<>();
        String home=prefs.getString("mount","");
        for(SavedShares.Entry e:saved){
            labels.add(e.title());actions.add(()->openShare(e));
        }
        if(!home.isEmpty()){
            labels.add("启动目录  ·  "+home.substring(6));actions.add(this::home);
        }
        labels.add("＋  添加 SMB 来源");actions.add(()->credentials(null,"",false,""));
        labels.add("本机视频");actions.add(()->loadVideos(true));
        labels.add("离线查看 · 已收录列表");actions.add(()->discovery.indexed(true));
        labels.add("选择本地文件夹");actions.add(this::pickFolder);
        if(!home.isEmpty()){labels.add("管理启动挂载");actions.add(this::manageMount);}
        ArrayAdapter<String> adapter=new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,labels){
            public View getView(int pos,View row,ViewGroup parent){
                TextView line=(TextView)super.getView(pos,row,parent);
                ViewGroup.LayoutParams params=line.getLayoutParams();
                if(params!=null)params.height=ViewGroup.LayoutParams.WRAP_CONTENT;
                line.setMinHeight(dp(52));
                line.setSingleLine(false);line.setMaxLines(3);line.setEllipsize(TextUtils.TruncateAt.END);
                line.setTextSize(15);line.setTextColor(pos<saved.size()?mint:Color.WHITE);
                line.setPadding(dp(22),dp(12),dp(22),dp(12));
                return line;
            }
        };
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(saved.isEmpty()?"视频来源":"视频来源 · 长按管理")
            .setAdapter(adapter,(d,i)->actions.get(i).run()).show();
        dialog.getListView().setOnItemLongClickListener((parent,v,i,id)->{
            if(i>=saved.size())return false;
            dialog.dismiss();manageShare(saved.get(i));return true;
        });
        return dialog;
    }
    void openShare(SavedShares.Entry entry){
        if(!entry.account.isEmpty()&&entry.secret.isEmpty()){
            credentials(entry.path,entry.account,false,entry.label);return;
        }
        connectFolder(entry.path,entry.path,entry.account,entry.account.isEmpty()?"":null,
            entry.account.isEmpty()?null:entry.secret,false,entry.label);
    }
    void manageShare(SavedShares.Entry entry){
        new AlertDialog.Builder(this).setTitle(entry.path.substring(6))
            .setItems(new String[]{"修改备注","更新登录","从列表移除"},(d,i)->{
                if(i==0){
                    EditText name=field("备注",entry.label);
                    new AlertDialog.Builder(this).setTitle("修改备注").setView(name)
                        .setPositiveButton("保存",(x,y)->shares().save(new SavedShares.Entry(entry.path,entry.account,
                            entry.secret,name.getText().toString().trim()))).setNegativeButton("取消",null).show();
                }else if(i==1)credentials(entry.path,entry.account,false,entry.label);
                else new AlertDialog.Builder(this).setTitle("移除此来源？").setMessage("移除本机保存的快捷入口和登录信息，保留共享中的文件。")
                    .setPositiveButton("移除",(x,y)->{
                        shares().remove(entry.path);
                        if(shelf.cached()){resume.load();filter();}
                    }).setNegativeButton("取消",null).show();
            }).show();
    }
    static final int VIDEO_ACCESS=51;
    PhoneVideos.Access videoAccess=PhoneVideos.Access.NONE;
    CancellationSignal deviceQuery;
    boolean requestingVideos,deviceFailed;
    void stopScan(){
        clearDeadline();
        if(activeScan!=null)activeScan.cancel(true);
        if(deviceQuery!=null){deviceQuery.cancel();deviceQuery=null;}
    }
    void pickFolder(){
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),2);
    }
    void requestVideos(){
        if(requestingVideos)return;
        requestingVideos=true;
        requestPermissions(PhoneVideos.permissions(),VIDEO_ACCESS);
    }
    void manageVideos(){
        boolean partial=videoAccess==PhoneVideos.Access.SELECTED;
        AlertDialog.Builder dialog=new AlertDialog.Builder(this)
            .setTitle(partial?"目前只显示已选视频":"允许读取本机视频")
            .setMessage(partial?"可以重新选择视频，或在应用权限设置里允许访问全部视频。":
                "要显示系统媒体库中的视频，请在应用权限设置里允许访问视频。也可以只打开一个文件夹。")
            .setPositiveButton("权限设置",(d,i)->startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:"+getPackageName()))))
            .setNegativeButton("取消",null);
        if(partial)dialog.setNeutralButton("重新选择",(d,i)->requestVideos());
        else dialog.setNeutralButton("选择文件夹",(d,i)->pickFolder());
        dialog.show();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(code,permissions,grants);
        if(code!=VIDEO_ACCESS)return;
        requestingVideos=false;
        if(!PhoneVideos.SOURCE.equals(root)||isFinishing()||isDestroyed())return;
        loadVideos(false);
        if(videoAccess==PhoneVideos.Access.NONE)toast("未授权，仍可选择本地文件夹");
    }
    void loadVideos(boolean ask){
        boolean entering=!PhoneVideos.SOURCE.equals(root);
        PhoneVideos.Access previous=videoAccess;
        videoAccess=PhoneVideos.access(this);
        int token=++version;
        stopScan();cancelSearch(true);clearFolderTimes();
        hasChildren=false;deviceFailed=false;
        int first=list.getFirstVisiblePosition();
        int top=list.getChildCount()==0?0:list.getChildAt(0).getTop();
        Item anchor=!entering&&first<visible.size()&&first>=0?visible.get(first):null;
        String term=search.getText().toString();
        root=PhoneVideos.SOURCE;user="";
        folderBar.setVisibility(View.GONE);up.setVisibility(View.GONE);
        boolean allowed=videoAccess!=PhoneVideos.Access.NONE;
        busy=allowed;
        source.setText(!allowed?"本机视频":videoAccess==PhoneVideos.Access.ALL?"本机视频 · 全部":"本机视频 · 仅已选");
        accessButton.setVisibility(videoAccess==PhoneVideos.Access.ALL?View.GONE:View.VISIBLE);
        accessButton.setText(allowed?"管理授权":"视频授权");
        // Partial access can change without changing the permission flags. Never restore
        // the old list from disk, and hide no-longer-authorized results before drawing.
        if(entering)resetSource();
        if(entering||previous!=videoAccess||videoAccess!=PhoneVideos.Access.ALL){
            all=new ArrayList<>();
            if(shelf.cached())resume.stop();
            if(entering){clearSearch();search.setHint("搜索名称、拼音或首字母");}
            else filter();
        }
        if(!allowed){
            if(shelf.cached()){resume.load();filter();}
            if(ask)requestVideos();
            return;
        }
        loading.setVisibility(View.VISIBLE);status.setText("正在读取本机视频…");
        CancellationSignal signal=new CancellationSignal();
        deviceQuery=signal;
        int sortedBy=sort;
        activeScan=scan.submit(()->{
            try{
                Library lib=new Library(getApplicationContext(),PhoneVideos.SOURCE,"");
                PhoneVideos.read(lib,signal,n->runOnUiThread(()->{
                    if(version==token)status.setText("已读取 "+n+" 个视频");
                }));
                if(version!=token)return;
                enrich(lib.items);
                lib.items.sort(Library.order(sortedBy));
                runOnUiThread(()->{
                    if(version!=token||isDestroyed())return;
                    if(PhoneVideos.access(this)!=videoAccess){loadVideos(false);return;}
                    deviceQuery=null;busy=false;all=lib.items;
                    if(shelf.cached())resume.load();
                    if(sortedBy!=sort)all.sort(Library.order(sort));
                    filter();
                    if(anchor!=null&&term.contentEquals(search.getText())&&sortedBy==sort){
                        for(int i=0;i<visible.size();i++)if(anchor.path.equals(visible.get(i).path)){
                            list.setSelectionFromTop(i,top);break;
                        }
                    }
                    prefs.edit().putString("last",root).putString("lastUser","").apply();
                });
            }catch(Exception error){
                runOnUiThread(()->{
                    if(version!=token||isDestroyed())return;
                    if(PhoneVideos.access(this)!=videoAccess){loadVideos(false);return;}
                    deviceQuery=null;busy=false;deviceFailed=true;all=new ArrayList<>();
                    if(shelf.cached())resume.load();
                    filter();
                });
            }
        });
    }
    void openSelected(Intent continuation){
        Item a=playing.at(0);
        boolean copy=prefs.getBoolean("use4:"+a.key(),false)&&Remux.target(this,a).isFile();
        boolean detect=!copy&&a.lower.endsWith(".mp4")&&!prefs.getBoolean("raw4:"+a.key(),false);
        launch(a,copy,detect,continuation);
    }
    void play(Item a,boolean copy){
        playing=new Playback.Queue<>(visible,a,item->!item.directory());
        launch(a,copy,false,null);
    }
    boolean otherShare(Item a){
        return a.path.startsWith("smb:")&&(!root.startsWith("smb:")||base.isEmpty()||!a.path.startsWith(base));
    }
    boolean inFolder(Item a){
        if(root.startsWith("smb:"))return a.path.startsWith(root);
        if(PhoneVideos.SOURCE.equals(root))return VideoFiles.media(a);
        return !root.isEmpty()&&a.path.startsWith(root+"/");
    }
    void launch(Item a,boolean copy,boolean detect,Intent continuation){
        boolean separate=otherShare(a);
        if(!copy&&!separate&&a.path.startsWith("smb:")&&Source.session==null){playing=null;login();return;}
        String path=copy?Uri.fromFile(Remux.target(this,a)).toString():a.path;
        photos.getQueue().clear();
        Intent intent=new Intent(this,Watch.class).putExtra("path",path)
            .putExtra("modified",a.time).putExtra("sourcePath",a.path).putExtra("name",(copy?"本地副本 · ":"")+a.name).putExtra("key",a.key())
            .putExtra("detectTs",detect).putExtra("copy",copy)
            .putExtra("otherShare",separate).putExtra("fromResume",shelf.cached())
            .putExtra("index",playing.index()).putExtra("count",playing.size());
        Item next=playing.at(1);
        if(next!=null)intent.putExtra("nextName",next.name);
        // Only the current item and small view settings cross the Activity boundary.
        if(continuation!=null){
            intent.putExtras(continuation);
            intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        }
        // A previous picture-in-picture window may return after the new queue starts.
        watchRequest=watchRequest>=30000?3000:watchRequest+1;
        Watch.closeSmallWindow();
        startActivityForResult(intent,watchRequest);
    }
    void system(Item a,boolean copy){
        if(!copy&&a.path.startsWith("smb:")&&Source.session==null){login();return;}
        String path=copy?Uri.fromFile(Remux.target(this,a)).toString():a.path;
        photos.getQueue().clear();
        Watch.closeSmallWindow();
        systemPlayer=true;
        startActivity(new Intent(this,SystemWatch.class).putExtra("path",path).putExtra("key",a.key()));
    }
    String getAppVersion(){
        try{return getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
        catch(Exception ignored){return "";}
    }
    void settings(){new SettingsPanel(this).show();}
    void help(){
        new AlertDialog.Builder(this).setTitle("视频库使用说明")
                .setMessage("「继续看」按最近观看时间汇总所有目录，包含已保存的 SMB 来源和已授权的本机视频。点搜索框右侧可选择当前层、含子目录、当前视频库或所有来源。跨来源只查询已收录的文件。按键盘搜索键可保存关键词，在同一菜单里可以清空历史。\n\n点星标收藏，点右侧菜单管理观看记录和修复副本。随机播放会打乱当前列表的视频顺序。\n\n点「片单」查看收藏夹或播放列表，长按视频可多选加入或批量改名。点漏斗可组合筛选、查看统计或补全视频信息。点最右侧图标切换列表和封面墙。\n\n播放页右上角的「⋯」可调整画面、音轨、内嵌与外挂字幕、书签和定时。出现黑屏时可尝试为本片切换软件解码。")
                .setPositiveButton("知道了",null).show();
    }
    void indexSummary(){
        if(!root.startsWith("smb:")||root.equals(Folders.server(root))){toast("请先打开 SMB 共享目录");return;}
        if(busy){toast("请等待当前目录打开");return;}
        String path=root,scope=VideoIndex.scope(root,user);
        int token=version;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("SMB 视频库索引")
            .setMessage("读取本机索引…").setNegativeButton("关闭",null)
            .setPositiveButton("核对当前目录",(d,n)->{
                if(version==token&&!busy){
                    if(shelf.cached()){clearSearch();chooseShelf(Shelf.BROWSE);}
                    browse(root,base,user,null);
                }
            }).show();
        scan.execute(()->{
            String info;
            try{info=VideoIndex.get(this).summary(scope,path);}
            catch(RuntimeException error){info="暂时无法读取本机索引";}
            String message=path.substring(6)+"\n\n"+info+"\n\n索引保存在本机，供搜索、继续看、收藏、最近和新增复用。核对会重新读取此目录和子目录的文件信息，保留观看记录。";
            runOnUiThread(()->{if(!isDestroyed()&&dialog.isShowing())dialog.setMessage(message);});
        });
    }
    void manage(Item a){
        List<String> actions=new ArrayList<>();
        List<Runnable> jobs=new ArrayList<>();
        if(shelf==Shelf.GROUP){
            actions.add("调整顺序或移出片单");jobs.add(()->groups.arrange(a));
        }
        boolean localActions=!shelf.cached()||inFolder(a);
        if(localActions){
            actions.add("添加到收藏夹或播放列表");jobs.add(()->groups.menu(Collections.singletonList(a)));
        }
        actions.add(Shelf.favorite(marks,a.id)?"取消收藏":"加入收藏");jobs.add(()->star(a));
        if(!Shelf.done(marks,a.id)){
            actions.add("标记为已看完");jobs.add(()->markFinished(a));
        }
        if(marks.containsKey(a.id)||marks.containsKey("recent:"+a.id)||Shelf.done(marks,a.id)){
            actions.add("清除观看记录");jobs.add(()->resetProgress(a));
        }
        if(localActions){
            actions.add("多选视频");jobs.add(()->files.toggle(a));
            actions.add("重命名");jobs.add(()->files.single(a,VideoFiles.Action.RENAME));
            actions.add("移动到文件夹");jobs.add(()->files.single(a,VideoFiles.Action.MOVE));
            actions.add("删除原文件");jobs.add(()->files.single(a,VideoFiles.Action.DELETE));
        }
        actions.add("直接播放原片");jobs.add(()->play(a,false));
        if(!otherShare(a)){
            actions.add("系统播放器 · 从头播放原片");jobs.add(()->system(a,false));
            actions.add("文件信息");jobs.add(()->details(a));
            actions.add("诊断、修复和副本");jobs.add(()->repairOptions(a));
        }
        new AlertDialog.Builder(this).setTitle(a.name).setItems(actions.toArray(new String[0]),(d,i)->jobs.get(i).run()).show();
    }
    void details(Item a){
        String modified=a.time>0?java.text.DateFormat.getDateTimeInstance().format(new Date(a.time)):"未知";
        String path=a.path.startsWith("smb:")?a.path.substring(6):"/"+a.folder+a.name;
        long total=Shelf.number(marks,"length:"+a.id),recent=Shelf.number(marks,"recent:"+a.id);
        String text=path+"\n\n大小    "+android.text.format.Formatter.formatFileSize(this,a.size)
            +"\n修改    "+modified
            +(recent>0?"\n上次播放    "+java.text.DateFormat.getDateTimeInstance().format(new Date(recent)):"")+"\n\n";
        SharedPreferences info=getSharedPreferences("details",0);
        String saved=a.time>0?info.getString(a.id,null):null;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("文件信息")
            .setMessage(text+(saved==null?"正在读取视频轨道…":saved)).setPositiveButton("关闭",null).show();
        if(saved!=null)return;
        CIFSContext auth=Source.session;
        Future<?> task=connections.submit(()->{
            VideoInfo result;
            try{result=VideoInfo.read(this,a,auth);}catch(Exception e){result=new VideoInfo();}
            tools.record(a,result.duration,result.width,result.height);
            String description=result.describe(total);
            if(a.time>0&&!result.codec.isEmpty()&&result.duration>0)info.edit().putString(a.id,description).apply();
            runOnUiThread(()->{if(!isDestroyed()&&dialog.isShowing())dialog.setMessage(text+description);});
        });
        dialog.setOnDismissListener(d->task.cancel(true));
    }
    void enrich(List<Item> items)throws InterruptedException{
        try{VideoIndex.get(this).enrich(items);}catch(android.database.sqlite.SQLiteException ignored){}
    }
    void layoutMode(int n){
        int first=Math.max(0,list.getFirstVisiblePosition());
        namesOnly=n==5;
        preview=n>0&&!namesOnly;columns=preview?n:1;
        prefs.edit().putBoolean("namesOnly",namesOnly).putBoolean("preview",preview).putInt("columns",columns).apply();
        symbol(mode,preview?R.drawable.ic_list_mode:R.drawable.ic_image_mode,muted);
        photos.getQueue().clear();
        createList();
        rows.notifyDataSetChanged();list.setSelection(first);
    }
    void repairOptions(Item a){
        File out=Remux.target(this,a);
        List<String> actions=new ArrayList<>();
        List<Runnable> jobs=new ArrayList<>();
        actions.add("文件诊断 · 临时读取完整原片");jobs.add(()->diagnose(a));
        if(a.lower.endsWith(".mp4")||a.lower.endsWith(".ts")){
            actions.add("FFmpeg 重建索引");jobs.add(()->confirm(a,false));
            actions.add("深度修复 · 重新编码视频");jobs.add(()->confirm(a,true));
        }
        if(out.isFile()){
            boolean use=prefs.getBoolean("use4:"+a.key(),false);
            actions.add(use?"默认播放原片":"默认播放修复副本");jobs.add(()->prefs.edit().putBoolean("use4:"+a.key(),!use).apply());
            actions.add("播放修复副本");jobs.add(()->play(a,true));
            actions.add("系统播放器 · 播放修复副本");jobs.add(()->system(a,true));
            actions.add("移除修复副本");jobs.add(()->toast(out.delete()?"已移除":"无法移除"));
        }
        File old=Remux.legacy(this,a);
        if(old.isFile()){
            actions.add("移除旧版副本");jobs.add(()->toast(old.delete()?"已移除":"无法移除"));
        }
        new AlertDialog.Builder(this).setTitle(a.name).setItems(actions.toArray(new String[0]),(d,i)->jobs.get(i).run()).show();
    }
    void diagnose(Item a){
        if(a.path.startsWith("smb:")&&Source.session==null){login();return;}
        CIFSContext auth=Source.session;
        String size=android.text.format.Formatter.formatFileSize(this,a.size);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("文件诊断").setMessage("读取文件信息…").setNegativeButton("关闭",null).show();
        Future<?> job=remux.submit(()->{
            StringBuilder b=new StringBuilder("源文件  "+size+"\n");
            try{
                File f=File.createTempFile("inspect-",".part",getCacheDir());
                try{
                    if(getCacheDir().getUsableSpace()<a.size+67108864L)throw new IOException("临时空间不足");
                    Remux.download(this,a,auth,f,s->runOnUiThread(()->d.setMessage(s)));
                    Inspect report=Inspect.read(f);
                    b.append(report.summary()).append("\n媒体数据  ").append(report.payload).append(" 字节\n");
                    b.append("系统识别时长  ").append(Remux.duration(f)/1000).append(" 秒\n");
                    b.append(Remux.probe(f));
                }finally{f.delete();}
            }catch(Exception|LinkageError e){b.append("\n诊断未完成 · ").append(e.getClass().getSimpleName());}
            runOnUiThread(()->{if(d.isShowing())d.setMessage(b.toString());});
        });
        d.setOnDismissListener(x->job.cancel(true));
    }
    void confirm(Item a,boolean encode){
        if(a.path.startsWith("smb:")&&Source.session==null){login();return;}
        String size=android.text.format.Formatter.formatFileSize(this,a.size);
        new AlertDialog.Builder(this).setTitle(encode?"深度修复":"FFmpeg 重建索引")
            .setMessage("先在手机上完整读取 "+size+" 原片。"+(encode?"重新编码会耗电、发热，画质可能下降。":"重新封装视频，不重新编码。")+
                "\n\n仅保留第一路视频和音频。请保留足够空间并保持前台。成功后替换本应用之前的修复副本，原片保持不变。")
            .setNegativeButton("取消",null).setPositiveButton("开始",(d,n)->generate(a,encode)).show();
    }
    void generate(Item a,boolean encode){
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(encode?"深度修复":"重建索引").setMessage("打开原片…")
            .setNegativeButton("取消",(d,n)->d.cancel()).create();
        dialog.setCanceledOnTouchOutside(false);dialog.show();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        boolean separate=otherShare(a);
        CIFSContext auth=separate?null:Source.session;
        Remux.Job job=new Remux.Job();currentRepair=job;
        Future<?> task=remux.submit(()->{
            CIFSContext owned=null;
            try{
                if(separate)owned=shares().connectFor(a.path);
                String result=job.generate(this,a,separate?owned:auth,encode,s->runOnUiThread(()->{if(dialog.isShowing())dialog.setMessage(s);}));
                runOnUiThread(()->{
                    if(isDestroyed()||!dialog.isShowing())return;
                    dialog.dismiss();
                    new AlertDialog.Builder(this).setTitle("副本已生成").setMessage(result+"\n请核对时长。长按原片可再次播放副本。")
                        .setPositiveButton("播放并记住",(d,n)->{prefs.edit().putBoolean("use4:"+a.key(),true).apply();play(a,true);})
                        .setNeutralButton("仅播放一次",(d,n)->play(a,true)).setNegativeButton("关闭",null).show();
                });
            }catch(Exception|LinkageError e){
                runOnUiThread(()->{if(!isDestroyed()&&dialog.isShowing()){
                    dialog.dismiss();
                    new AlertDialog.Builder(this).setTitle("未采用新副本").setMessage(e instanceof LinkageError?"当前设备无法加载 FFmpeg 组件":String.valueOf(e.getMessage()))
                        .setPositiveButton("关闭",null).show();
                }});
            }finally{SmbAccess.release(owned);}
        });
        dialog.setOnDismissListener(d->{if(currentRepair==job)currentRepair=null;});
        dialog.setOnCancelListener(d->{task.cancel(true);job.cancel();});
    }
    protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(files.result(code,result,data))return;
        if(code==watchRequest&&playing!=null){
            if(result==Watch.REPLAY&&data!=null){
                launch(playing.at(0),data.getBooleanExtra("copy",false),data.getBooleanExtra("detectTs",false),data);
                return;
            }
            if(result==Watch.CHANGE&&data!=null&&playing.advance(data.getIntExtra("step",0))){
                openSelected(data);return;
            }
            Item item=playing.at(0);playing=null;
            if(browsing)reloadMarks();
            if(result==Watch.REPAIR){
                new AlertDialog.Builder(this).setTitle("分片时间轴无法安全合并")
                    .setMessage("直接播放可能只有声音。可用 FFmpeg 在手机上无损重封装，需要完整读取 "+
                        android.text.format.Formatter.formatFileSize(this,item.size)+"。仅保留第一路视频和音频，成功后替换应用内的修复副本，原片不变。")
                    .setPositiveButton("无损重封装",(d,i)->generate(item,false))
                    .setNeutralButton("尝试直放",(d,i)->play(item,false)).setNegativeButton("取消",null).show();
            }else if(result==RESULT_OK){
                new AlertDialog.Builder(this).setTitle("检测到 TS 数据流")
                    .setMessage("文件名是 MP4，内容符合 TS 分包特征。可在手机缓存中生成可拖动的 MP4 副本。需要完整读取 "+
                        android.text.format.Formatter.formatFileSize(this,item.size)+"，保留第一路视频和音频，不重新编码。")
                    .setPositiveButton("无损重封装",(d,i)->generate(item,false))
                    .setNegativeButton("直接播放",(d,i)->play(item,false))
                    .setNeutralButton("此片总是直放",(d,i)->{prefs.edit().putBoolean("raw4:"+item.key(),true).apply();play(item,false);}).show();
            }
            return;
        }
        if(code==2&&result==RESULT_OK&&data!=null){
            Uri u=data.getData();
            try{getContentResolver().takePersistableUriPermission(u,data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION));}
            catch(SecurityException e){toast("仅本次拥有读取权限");}
            open(u.toString(),"",true);
        }
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    void home(){
        String saved=prefs.getString("mount","");
        if(saved.isEmpty()){login();return;}
        String account=prefs.getString("mountUser","");
        if(Source.session!=null&&root.startsWith("smb:")&&Folders.server(root).equals(Folders.server(saved))&&user.equals(account))
            browse(saved,saved,account,null);
        else if(account.isEmpty())browse(saved,saved,"","");
        else if(!prefs.getString(SECRET,"").isEmpty()){
            if(root.isEmpty())source.setText("正在连接视频库…");
            connectFolder(saved,saved,account,null,prefs.getString(SECRET,""),false);
        }else credentials(saved,account);
    }
    void login(){credentials(null,prefs.getString("user",""));}
    void credentials(String saved,String username){
        credentials(saved,username,saved!=null,null);
    }
    void credentials(String saved,String username,boolean startup,String shortcut){
        LinearLayout fields=box(true);fields.setPadding(dp(22),dp(10),dp(22),0);
        EditText host=field("电脑或路由器 IP / 共享名",saved!=null?saved.substring(6):
            shortcut==null?prefs.getString("host","").split("/")[0]:"");
        host.setEnabled(saved==null);
        EditText name=field("备注（例如书房电脑）",shortcut==null?"":shortcut);
        EditText account=field("用户名（访客留空）",username);
        EditText password=field("密码","");
        password.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setSaveEnabled(false);
        fields.addView(host);if(shortcut!=null)fields.addView(name);
        fields.addView(account);fields.addView(password);
        fields.addView(label(shortcut!=null?"可填 IP、IP/共享名或 Windows 共享路径。访客请留空账号和密码。访客共享列表可能没有签名，仅建议在可信网络使用。":
            saved==null?"输入 IP 或 IP/共享名。":"登录成功后更新启动挂载。",13,muted));
        ScrollView form=new ScrollView(this);form.addView(fields);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(shortcut!=null?(saved==null?"添加 SMB 来源":"更新来源"):"打开视频库")
            .setView(form).setNegativeButton("取消",null).setPositiveButton("连接",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String path;
            try{path=saved!=null?saved:Folders.parse(host.getText().toString());}
            catch(IllegalArgumentException e){host.setError("请输入 IP 或 IP/共享名");return;}
            if(shortcut!=null&&path.equals(prefs.getString("mount",""))){
                host.setError("此目录已在列表中，请从管理启动挂载更新登录");return;
            }
            String u=account.getText().toString().trim();
            if(u.isEmpty()&&password.length()>0){account.setError("使用密码时请填写用户名");return;}
            String pass=password.getText().toString();password.setText("");dialog.dismiss();
            connectFolder(path,saved!=null||shortcut!=null?path:Folders.server(path),u,pass,null,startup,
                shortcut==null?null:name.getText().toString().trim());
        });
    }
    void manageMount(){
        String saved=prefs.getString("mount","");
        if(saved.isEmpty()){login();return;}
        String account=prefs.getString("mountUser","");
        String state=account.isEmpty()?"访客":prefs.getString(SECRET,"").isEmpty()?"需登录":"自动登录";
        new AlertDialog.Builder(this).setTitle("启动挂载 · "+state)
            .setMessage(saved.substring(6)+"\n\n每次启动将直接打开此目录。")
            .setPositiveButton("更换目录",(d,i)->{
                if(root.startsWith("smb:")&&Source.session!=null&&Folders.server(root).equals(Folders.server(saved))&&user.equals(account)){
                    base=Folders.server(root);navigation();toast("用上一级或进入子目录，选好后点「挂载此目录」");
                }else login();
            }).setNeutralButton("更新登录",(d,i)->credentials(saved,account))
            .setNegativeButton("取消挂载",(d,i)->forgetMount()).show();
    }
    void forgetMount(){
        new AlertDialog.Builder(this).setTitle("取消启动挂载？")
            .setMessage("移除已保存的目录和登录信息，断开当前 SMB 会话。硬盘上的文件保持不变。")
            .setPositiveButton("移除",(d,i)->{
                cancelLoad();
                prefs.edit().remove("mount").remove("mountUser").remove(SECRET).remove("last")
                    .remove("lastUser").remove("user").remove("host").apply();
                sessionSecret="";
                CIFSContext old=Source.session;Source.session=null;
                if(old!=null)scan.execute(()->{try{old.close();}catch(Exception ignored){}});
                root=base=user="";resetSource();offsets.clear();scrollTops.clear();all=new ArrayList<>();cancelSearch(true);clearFolderTimes();hasChildren=false;
                search.setText("");filter();folderBar.setVisibility(View.GONE);up.setVisibility(View.GONE);deep.setVisibility(View.GONE);
                accessButton.setVisibility(View.GONE);
                source.setText("选择视频来源");status.setText("未挂载");
            }).setNegativeButton("保留",null).show();
    }
    void saveMount(String path,String account,String secret){
        String old=prefs.getString("mount","");
        if(!old.isEmpty()&&!old.equals(path))shares().save(new SavedShares.Entry(old,
            prefs.getString("mountUser",""),prefs.getString(SECRET,""),""));
        shares().remove(path);
        SharedPreferences.Editor e=prefs.edit().putString("mount",path).putString("mountUser",account);
        if(secret.isEmpty()||account.isEmpty())e.remove(SECRET);else e.putString(SECRET,secret);
        e.apply();
    }
    void mountHere(){
        if(busy||!root.startsWith("smb:")||root.equals(Folders.server(root)))return;
        if(root.equals(prefs.getString("mount",""))&&root.equals(base)){manageMount();return;}
        String path=root;
        new AlertDialog.Builder(this).setTitle("保存当前目录")
            .setMessage(path.substring(6)+"\n\n加入列表后可在「切换来源」直接打开。设为启动后，每次启动将自动连接此目录。")
            .setNeutralButton("加入列表",(d,i)->{
                if(!path.equals(root)||busy)return;
                if(path.equals(prefs.getString("mount",""))){toast("启动目录已在列表中");return;}
                EditText name=field("备注（可选）","");
                new AlertDialog.Builder(this).setTitle("加入来源列表").setView(name)
                    .setPositiveButton("保存",(x,y)->{
                        if(!path.equals(root)||busy)return;
                        shares().save(new SavedShares.Entry(path,user,sessionSecret,name.getText().toString().trim()));
                        toast("已加入来源列表");
                    }).setNegativeButton("取消",null).show();
            }).setPositiveButton("设为启动",(d,i)->{
                if(!path.equals(root)||busy)return;
                if(!user.isEmpty()&&sessionSecret.isEmpty()){credentials(path,user);return;}
                base=path;offsets.clear();scrollTops.clear();saveMount(path,user,sessionSecret);
                navigation();toast("下次启动将直接进入此目录");
            }).setNegativeButton("取消",null).show();
    }
    void navigation(){
        accessButton.setVisibility(View.GONE);
        boolean top=root.equals(Folders.server(root));
        boolean searching=exploring();
        source.setText(shelf==Shelf.INDEX?(discovery.global?"所有来源 · 已收录":"当前视频库 · 已收录"):shelf==Shelf.CONTINUE?"继续看 · 全部目录":(searching?(!query.empty()?"搜索 · ":shelf.title+" · "):top?"共享 · ":root.equals(base)?"视频库 · ":"")+root.substring(6));
        up.setVisibility(searching||!root.equals(base)?View.VISIBLE:View.GONE);
        up.setEnabled(searching||!root.equals(base));
        up.setContentDescription(searching?"返回浏览":"上一级");
        mount.setEnabled(!top&&!searching);
        mount.setText(root.equals(base)&&root.equals(prefs.getString("mount",""))&&!top?"管理挂载":"保存此目录");
        folderBar.setVisibility(searching?View.GONE:View.VISIBLE);
        mount.setAlpha(mount.isEnabled()?1f:0.38f);
        search.setHint(top&&!shelf.cached()?"搜索共享名":"搜索名称、拼音或首字母");
    }
    void hideKeyboard(){
        getSystemService(android.view.inputmethod.InputMethodManager.class)
            .hideSoftInputFromWindow(search.getWindowToken(),0);
        search.clearFocus();
    }
    void clearSearch(){
        search.setText("");
        hideKeyboard();
    }
    void changeQuery(){
        boolean was=exploring();
        query=new Search(search.getText().toString());
        applyView(was);
    }
    boolean byLatestVideo(){return sort==Library.MODIFIED&&hasChildren;}
    void sortBy(int next){
        datesStopped=false;
        sort=next;prefs.edit().putInt("sort",next).apply();
        order.setText(Library.orders[next]);centerLabel(order);
        if(!exploring()&&!byLatestVideo())cancelSearch(false);
        Comparator<Item> by=Library.order(next,folderTimes);
        all.sort(by);
        if(catalog!=null)catalog.sort(by);
        if(shelf==Shelf.INDEX&&!resume.items.isEmpty())resume.items.sort(by);
        filter();
        if(canExpand())startSearch();
    }
    void clearFolderTimes(){
        folderTimes.clear();unreadFolders=Collections.emptySet();timesReady=false;
    }
    SharedPreferences dateStore(String path,String account){
        return getSharedPreferences("dates-"+Playback.key(Folders.server(path)+"\n"+account),MODE_PRIVATE);
    }
    // Only read entries for folders returned by this authenticated listing.
    Map<String,Long> cachedDates(String path,String account,List<Item> entries){
        SharedPreferences store=dateStore(path,account);
        Map<String,Long> result=new HashMap<>();
        for(Item dir:entries)if(dir.descend){
            String key=Playback.key(dir.path);
            if(store.getLong("stamp:"+key,-1)==dir.time&&store.contains(key))
                result.put(dir.path,store.getLong(key,Library.NO_VIDEO));
        }
        return result;
    }
    void rememberDates(List<Item> items,Map<String,Long> dates){
        SharedPreferences store=dateStore(root,user);
        SharedPreferences.Editor edit=store.edit();
        for(Item dir:items)if(dir.descend){
            String key=Playback.key(dir.path);
            long time=dates.get(dir.path);
            if(store.getLong(key,Long.MIN_VALUE)!=time||store.getLong("stamp:"+key,-1)!=dir.time)
                edit.putLong(key,time).putLong("stamp:"+key,dir.time);
        }
        edit.apply();
    }
    // Reuse a completed subtree on descent and on back. A newly observed
    // change in this level also invalidates any cached totals above it.
    void checkFolderTimes(){
        timesReady=true;
        if(root.equals(Folders.server(root)))return;
        long newest=Library.NO_VIDEO;
        for(Item item:all){
            if(!item.directory())newest=Math.max(newest,Math.max(0,item.time));
            else if(item.descend){
                Long time=folderTimes.get(item.path);
                if(time==null){timesReady=false;break;}
                newest=Math.max(newest,time);
            }
        }
        SharedPreferences store=dateStore(root,user);
        String key=Playback.key(root);
        if(!timesReady||store.getLong(key,Long.MIN_VALUE)!=newest){
            SharedPreferences.Editor edit=store.edit();
            for(String path:Folders.ancestors(root,Folders.server(root))){
                folderTimes.remove(path);
                edit.remove(Playback.key(path));
            }
            if(timesReady&&store.contains("stamp:"+key))edit.putLong(key,newest);
            edit.apply();
        }
        if(timesReady)folderTimes.put(root,newest);
    }
    void applyView(boolean was){
        if(exploring()&&incremental)cancelSearch(true);
        if(!was&&exploring()){
            beforeSearch=list.getFirstVisiblePosition();
            beforeTop=list.getChildCount()==0?0:list.getChildAt(0).getTop();
        }
        if(!exploring()&&!backgroundIndex&&(!byLatestVideo()||timesReady))cancelSearch(false);
        if(root.startsWith("smb:"))navigation();
        else{
            if(shelf.cached())source.setText(shelf==Shelf.CONTINUE?"继续看 · 全部目录":discovery.global?"所有来源 · 已收录":"当前视频库 · 已收录");
            else if(root.isEmpty())source.setText("选择视频来源");
            else if(PhoneVideos.SOURCE.equals(root))source.setText(videoAccess==PhoneVideos.Access.ALL?"本机视频 · 全部":videoAccess==PhoneVideos.Access.SELECTED?"本机视频 · 仅已选":"本机视频");
            else source.setText("本地 · "+Uri.parse(root).getLastPathSegment());
            up.setVisibility(shelf.cached()?View.VISIBLE:View.GONE);up.setEnabled(shelf.cached());
        }
        discovery.update();
        search.removeCallbacks(delayedSearch);
        if(canExpand())search.postDelayed(delayedSearch,500);
        filter();
        if(!exploring()&&was)list.setSelectionFromTop(beforeSearch,beforeTop);
    }
    boolean directSearch(){return discovery.direct&&shelf==Shelf.BROWSE&&!query.empty();}
    boolean canExpand(){
        return !shelf.cached()&&!directSearch()&&!busy&&hasChildren&&catalog==null&&failedDirs==0&&root.startsWith("smb:")&&
            (exploring()||(byLatestVideo()&&!timesReady&&!datesStopped));
    }
    void submitSearch(){
        hideKeyboard();
        discovery.remember();
        if(shelf.cached()||directSearch()||!exploring()&&!byLatestVideo())return;
        datesStopped=false;
        if(failedDirs!=0)cancelSearch(true);
        startSearch();
    }
    void cancelSearch(boolean forget){
        search.removeCallbacks(delayedSearch);
        searchGeneration++;
        if(forget){search.removeCallbacks(idleIndex);search.removeCallbacks(verifyIndex);}
        backgroundIndex=false;
        if(searchTask!=null)searchTask.cancel(true);
        if(failedDirs!=0)clearFolderTimes();
        if(forget||(searchTask!=null&&!verifying)||failedDirs!=0){catalog=null;failedDirs=0;}
        verifying=false;
        if(catalog==null)incremental=false;
        searchTask=null;
    }
    Library smbLibrary(String path,String account){
        return new Library(getApplicationContext(),path,account);
    }
    void startSearch(){startCatalog(false,false);}
    void startCatalog(boolean warm,boolean verify){
        search.removeCallbacks(delayedSearch);
        if(shelf.cached()||directSearch()||!warm&&!canExpand())return;
        search.removeCallbacks(idleIndex);
        boolean force=forceIndex;
        verifying=verify;
        backgroundIndex=warm;
        remoteFolders=0;
        int generation=++searchGeneration;
        CIFSContext auth=Source.session;
        String path=root,account=user;
        List<Item> level=new ArrayList<>(all);
        if(!verify)catalog=new ArrayList<>(level);
        if(!warm&&!exploring()&&!force)level.removeIf(dir->dir.descend&&folderTimes.containsKey(dir.path));
        incremental=level.size()!=all.size();
        int sortedBy=sort;
        searchTask=catalogWorker.submit(()->{
            List<Item> result=new ArrayList<>(level);
            Set<String> unread=new HashSet<>();
            int missed;
            IndexWalk walk=new IndexWalk(smbLibrary(path,account),path,account,auth,force,verify);
            try(IndexWalk active=walk){
                missed=Library.searchBelow(level,(dir,emit)->{
                    // Yield to video playback between SMB directory reads.
                    synchronized(foreground){while(!browsing&&generation==searchGeneration)foreground.wait();}
                    if(generation!=searchGeneration||Thread.currentThread().isInterrupted())throw new InterruptedException();
                    try{active.list(dir,emit);}
                    catch(IOException e){
                        unread.addAll(Folders.ancestors(dir.path,path));
                        throw e;
                    }
                },batch->{
                    result.addAll(batch);
                    if(verify)return;
                    int network=active.remoteReads;
                    runOnUiThread(()->{
                        if(generation!=searchGeneration)return;
                        remoteFolders=network;catalog.addAll(batch);
                        if(!exploring()){showCount();return;}
                        if(shelf!=Shelf.BROWSE){refilterHere();return;}
                        int previous=visible.size();
                        for(Item a:batch)if(query.matches(a.title,a.location))visible.add(a);
                        showCount();
                        if(previous!=visible.size())rows.notifyDataSetChanged();
                    });
                });
            }catch(InterruptedException canceled){return;}
            catch(Exception e){missed=-1;}
            if(generation!=searchGeneration||Thread.currentThread().isInterrupted())return;
            Map<String,Long> dates=Library.latestVideos(result);
            result.sort(Library.order(sortedBy,dates));
            int errors=missed;
            runOnUiThread(()->{
                if(generation!=searchGeneration)return;
                int first=list.getFirstVisiblePosition();
                Item anchor=first>0&&first<visible.size()?visible.get(first):null;
                int top=list.getChildCount()==0?0:list.getChildAt(0).getTop();
                searchTask=null;backgroundIndex=false;verifying=false;failedDirs=errors;
                if(verify&&errors<0){showCount();return;}
                catalog=incremental?null:result;
                if(errors==0){
                    forceIndex=false;
                    if(walk.storageError)toast("索引未能保存，本次仍可浏览");
                    if(walk.stale&&!incremental)search.postDelayed(verifyIndex,verify?20000:4000);
                }
                folderTimes.putAll(dates);unreadFolders=unread;
                if(errors==0){
                    datesStopped=false;
                    checkFolderTimes();
                    rememberDates(result,dates);
                }else timesReady=false;
                if(byLatestVideo())all.sort(Library.order(sort,folderTimes));
                if(catalog!=null&&sort!=sortedBy)catalog.sort(Library.order(sort,folderTimes));
                filter();
                if(anchor!=null){
                    int at=visible.indexOf(anchor);
                    if(at<0)for(int i=0;i<visible.size();i++)if(visible.get(i).path.equals(anchor.path)){at=i;break;}
                    list.setSelectionFromTop(Math.max(0,at),top);
                }
            });
        });
        // A delayed background sort must not reset a restored scroll position.
        if(exploring()&&!warm)filter();
        else {showCount();rows.notifyDataSetChanged();}
    }
    void goUp(){
        if(busy){cancelLoad();return;}
        if(!query.empty()){clearSearch();return;}
        if(shelf!=Shelf.BROWSE){chooseShelf(Shelf.BROWSE);return;}
        String next=Folders.parent(root,base);
        if(next!=null)browse(next,base,user,null);
    }
    void cancelLoad(){
        ++version;stopScan();busy=false;changeQuery();
    }
    void clearDeadline(){
        if(connectionDeadline!=null)search.removeCallbacks(connectionDeadline);
        connectionDeadline=null;
    }
    void startDeadline(int token){
        connectionDeadline=()->{
            if(token!=version||!busy||isDestroyed())return;
            cancelLoad();
            new AlertDialog.Builder(this).setTitle("SMB 连接超时")
                .setMessage("等待服务器响应超时。已停止本次连接，可以重新选择来源或直接输入 IP/共享名。"+SettingsPanel.network(this))
                .setPositiveButton("切换来源",(d,i)->sources()).setNegativeButton("关闭",null).show();
        };
        search.postDelayed(connectionDeadline,30000);
    }
    @Override public void onBackPressed(){
        if(files.active()){files.exit();return;}
        if(search.length()>0){clearSearch();return;}
        if(busy){cancelLoad();return;}
        if(shelf!=Shelf.BROWSE){chooseShelf(Shelf.BROWSE);return;}
        if(root.startsWith("smb:")&&!root.equals(base)){goUp();return;}
        super.onBackPressed();
    }
    void browse(String path,String boundary,String account,String password){
        connectFolder(path,boundary,account,password,null,false);
    }
    void connectFolder(String path,String boundary,String account,String password,String savedSecret,boolean persist){
        connectFolder(path,boundary,account,password,savedSecret,persist,null);
    }
    void connectFolder(String path,String boundary,String account,String password,String savedSecret,boolean persist,String shortcut){
        connectFolder(path,boundary,account,password,savedSecret,persist,shortcut,false);
    }
    private void connectFolder(String path,String boundary,String account,String password,String savedSecret,boolean persist,String shortcut,boolean returning){
        int token=++version;
        stopScan();
        busy=true;
        releaseRows();
        boolean refresh=path.equals(root)&&account.equals(user)&&password==null&&savedSecret==null;
        boolean connecting=password!=null||savedSecret!=null;
        if(byLatestVideo()&&!timesReady)datesStopped=true;
        cancelSearch(true);
        if(!refresh)hideKeyboard();
        loading.setVisibility(View.VISIBLE);status.setText(connecting||returning?"正在连接…":"正在读取…");
        if(returning||root.isEmpty())empty.setText("");
        deep.setVisibility(View.GONE);
        if(connecting||returning)startDeadline(token);
        photos.getQueue().clear();
        CIFSContext previous=Source.session;
        activeScan=(connecting?connections:scan).submit(()->{
            CIFSContext created=null;
            try{
                if(version!=token)return;
                String typed=password;
                if(savedSecret!=null){
                    try{typed=MountLogin.open(MountKey.get(false),path,account,savedSecret);}
                    catch(Exception invalid){
                        runOnUiThread(()->{
                            if(version!=token||isDestroyed())return;
                            clearDeadline();busy=false;filter();toast("请重新登录视频库");credentials(path,account,shortcut==null,shortcut);
                        });
                        return;
                    }
                }
                if(typed!=null)created=SmbAccess.connect(account,typed);
                Library lib=smbLibrary(path,account);
                for(int attempt=0;;attempt++){
                    if(version!=token)throw new InterruptedException();
                    try{lib.listLevel(path,created!=null?created:previous);break;}
                    catch(IOException trouble){
                        if(attempt>=3||!SmbAccess.transientFailure(trouble))throw trouble;
                        int retry=attempt+1;
                        runOnUiThread(()->{if(version==token)status.setText("重连中  "+retry+" / 3");});
                        SmbAccess.waitRetry(attempt);
                        if(version!=token)throw new InterruptedException();
                        lib.items.clear();SmbAccess.release(created);
                        created=typed!=null?SmbAccess.connect(account,typed):SmbAccess.fresh(previous);
                    }
                }
                CIFSContext auth=created!=null?created:previous;
                if(version!=token)throw new InterruptedException();
                if(!Folders.server(path).equals(path))try{
                    VideoIndex.get(this).observe(VideoIndex.scope(path,account),path,lib.items);
                }catch(android.database.sqlite.SQLiteException ignored){}
                Map<String,Long> cached=refresh&&!returning?Collections.emptyMap():cachedDates(path,account,lib.items);
                String encrypted=savedSecret;
                if(password!=null&&!account.isEmpty()){
                    try{encrypted=MountLogin.seal(MountKey.get(true),path,account,password);}
                    catch(Exception ex){encrypted="";}
                }
                String secret=encrypted==null?"":encrypted;
                int by=sort;lib.items.sort(Library.order(by));
                runOnUiThread(()->{
                    if(version!=token){
                        if(auth!=previous&&auth!=null&&!connections.isShutdown())
                            connections.execute(()->{try{auth.close();}catch(Exception ignored){}});
                        return;
                    }
                    clearDeadline();datesStopped=false;
                    if(password!=null||savedSecret!=null){
                        offsets.clear();scrollTops.clear();sessionSecret=secret;
                        if(shortcut!=null&&password!=null){
                            shares().save(new SavedShares.Entry(path,account,secret,shortcut));
                            if(!account.isEmpty()&&secret.isEmpty())toast("下次打开此来源需要重新输入密码");
                        }
                        if(persist){
                            saveMount(path,account,secret);
                            if(!account.isEmpty()&&secret.isEmpty())toast("未能加密保存密码，下次启动需重新登录");
                        }
                    }
                    Source.session=auth;
                    if(refresh||password!=null||savedSecret!=null||!account.equals(user)||!root.startsWith("smb:"))
                        clearFolderTimes();
                    for(Item child:lib.items)if(child.descend)folderTimes.remove(child.path);
                    folderTimes.putAll(cached);
                    if(!refresh)resetSource();
                    root=path;base=boundary;user=account;forceIndex=refresh&&!returning;
                    hasChildren=false;
                    for(Item item:lib.items)if(item.descend){hasChildren=true;break;}
                    all=lib.items;checkFolderTimes();
                    if(by!=sort||byLatestVideo())all.sort(Library.order(sort,folderTimes));
                    busy=false;
                    if(!refresh&&search.length()>0)clearSearch();else changeQuery();
                    if(hasChildren&&!exploring()&&!returning&&(refresh||path.equals(boundary)&&auth!=null))
                        search.postDelayed(idleIndex,refresh?850:2000);
                    beforeSearch=offsets.getOrDefault(root,0);beforeTop=scrollTops.getOrDefault(root,0);
                    if(!exploring())list.setSelectionFromTop(beforeSearch,beforeTop);
                    prefs.edit().putString("last",path).putString("host",Folders.server(path).substring(6))
                        .putString("user",account).apply();
                });
            }catch(Exception|LinkageError e){
                if(created!=null)try{created.close();}catch(Exception ignored){}
                String reason=SmbAccess.reason(e,path.equals(Folders.server(path)),account.isEmpty())+
                    (SmbAccess.transientFailure(e)?SettingsPanel.network(this):"");
                runOnUiThread(()->{
                    if(version!=token||isDestroyed())return;
                    clearDeadline();busy=false;changeQuery();
                    if(returning||root.isEmpty()){
                        status.setText("未连接");empty.setText("未连接到共享，点刷新重试");
                    }
                    if(shortcut!=null){
                        new AlertDialog.Builder(this).setTitle("无法连接此来源")
                            .setMessage(reason)
                            .setPositiveButton("重新输入",(d,i)->credentials(savedSecret==null?null:path,account,false,shortcut))
                            .setNegativeButton("切换来源",(d,i)->sources()).show();
                        return;
                    }
                    if(savedSecret!=null||persist||path.equals(prefs.getString("mount",""))){
                        if(root.isEmpty())source.setText("视频库未连接");
                        new AlertDialog.Builder(this).setTitle("未能挂载视频库")
                            .setMessage(reason+"\n已保留启动目录。")
                            .setPositiveButton("重试",(d,i)->home())
                            .setNeutralButton("重新登录",(d,i)->credentials(path,account))
                            .setNegativeButton("切换来源",(d,i)->sources()).show();
                        return;
                    }
                    new AlertDialog.Builder(this).setTitle("无法打开 "+path.substring(6)).setMessage(reason)
                        .setPositiveButton("重新连接",(d,i)->login()).setNegativeButton("关闭",null).show();
                });
            }
        });
    }
    void open(String path,String account,boolean fromCache){
        accessButton.setVisibility(View.GONE);
        cancelSearch(true);clearFolderTimes();hasChildren=false;
        int token=++version;
        stopScan();
        if(!path.equals(root)||!account.equals(user)){
            resetSource();all=new ArrayList<>();visible.clear();rows.notifyDataSetChanged();photos.getQueue().clear();
        }
        folderBar.setVisibility(View.GONE);up.setVisibility(View.GONE);deep.setVisibility(View.GONE);
        root=path;clearSearch();search.setHint("搜索名称、拼音或首字母");
        user=account;busy=true;loading.setVisibility(View.VISIBLE);status.setText("正在读取…");
        source.setText("本地 · "+Uri.parse(path).getLastPathSegment());
        activeScan=scan.submit(()->{
            try{
                Library lib=new Library(getApplicationContext(),path,account);
                boolean cached=fromCache&&lib.load();
                if(!cached){
                    lib.scanLocal(path,count->runOnUiThread(()->{if(version==token)status.setText("扫描 "+count);}));
                    if(version!=token)return;
                    lib.save();
                }
                enrich(lib.items);
                int sortedBy=sort;
                lib.items.sort(Library.order(sortedBy));
                runOnUiThread(()->{
                    if(version!=token)return;
                    busy=false;all=lib.items;
                    if(sortedBy!=sort)all.sort(Library.order(sort));
                    filter();
                    prefs.edit().putString("last",path).putString("lastUser",account).apply();
                });
            }catch(Exception e){
                runOnUiThread(()->{
                    if(version!=token||isDestroyed())return;
                    busy=false;filter();
                    new AlertDialog.Builder(this).setTitle("未能读取目录").setMessage("请核对共享名、读取权限和网络。支持 SMB 2/3。\n\n"+e.getMessage()).setPositiveButton("知道了",null).show();
                });
            }
        });
    }
    void showCount(){
        boolean filtering=!query.empty();
        boolean continuing=shelf.cached();
        boolean pending=continuing?resume.loading:!directSearch()&&(canExpand()||searchTask!=null&&!verifying);
        boolean partial=!continuing&&(exploring()||byLatestVideo())&&failedDirs!=0;
        int n=visible.size();
        if(shelf==Shelf.CONTINUE){
            boolean enabled=!busy&&!pending&&!resume.partial&&n>0;
            order.setEnabled(enabled);order.setAlpha(enabled?1f:0.45f);
        }
        videoCount=0;
        for(Item item:visible)if(!item.directory())videoCount++;
        shuffle.setVisibility(videoCount>1?View.VISIBLE:View.GONE);
        filterButton.setEnabled(!busy);
        loading.setVisibility(busy||pending?View.VISIBLE:View.INVISIBLE);
        clear.setVisibility(search.length()==0?View.GONE:View.VISIBLE);
        boolean dates=!exploring()&&byLatestVideo()&&!timesReady;
        boolean stop=backgroundIndex&&!verifying&&!exploring();
        deep.setVisibility(!continuing&&(filtering||partial||dates||stop)&&!busy?View.VISIBLE:View.GONE);
        deep.setText(partial?"重试":stop?"停止":dates?(datesStopped?"重算":"停止"):"搜索");
        if(shelf==Shelf.INDEX&&!busy){
            status.setText(pending?"读取索引…":resume.partial?"部分来源未读取":n+" 个 · 已收录");
            empty.setText(pending?"正在读取本机索引…":resume.partial?"部分来源未读取，请检查授权":filtering||tools.active()?"已收录列表中没有匹配项":shelf.empty);
            return;
        }
        if(continuing&&!busy){
            status.setText(pending?"读取进度…":resume.partial?"部分记录未读取":(filtering||tools.active()?"匹配 ":"全部目录 · ")+n+" 个视频");
            empty.setText(pending?"正在读取续播进度…":resume.partial?"部分记录读取失败，请刷新":filtering||tools.active()?"没有匹配的续播记录":shelf.empty);
            return;
        }
        if(!busy){
            if(pending)status.setText((exploring()?"找到 "+n+" 项":backgroundIndex?"更新索引…":"统计时间中…")+
                (catalog==null?"":remoteFolders==0?"\n读取本地索引":"\n已读 "+remoteFolders+" 个目录"));
            else if(partial)status.setText(n+" 项 · "+(failedDirs<0?"读取中断":failedDirs+" 个目录未读"));
            else if(dates&&datesStopped)status.setText("已停止统计");
            else if(exploring()&&hasChildren&&!directSearch())status.setText(n+" 项 · 含子目录");
            else if(filtering)status.setText("匹配 "+n+" 项");
            else status.setText(n+(videoCount==n&&n>0?" 个视频":" 项"));
        }
        if(!pending&&!busy){
            if(shelf==Shelf.GROUP)status.setText(groups.title()+" · "+n);
            if(tools.active())status.setText("筛选 · "+n+" 个"+(tools.unknown>0?"\n缺信息 "+tools.unknown:""));
        }
        if(PhoneVideos.SOURCE.equals(root)&&!busy){
            if(videoAccess==PhoneVideos.Access.NONE){
                status.setText("未获视频权限");
                empty.setText("点「视频授权」允许读取本机视频\n也可以在「切换来源」中选择本地文件夹");
                return;
            }
            if(deviceFailed){
                status.setText("视频库读取失败");empty.setText("无法读取系统视频库，请点右上角刷新");return;
            }
            if(!exploring()){
                status.setText(n+" 个视频");
                empty.setText(videoAccess==PhoneVideos.Access.SELECTED?"暂无已选视频，点「管理授权」重新选择":
                    "系统视频库中暂无视频\n也可以在「切换来源」中选择本地文件夹");
                return;
            }
        }
        empty.setText(busy?"正在读取…":root.isEmpty()?"点「切换来源」打开目录":
            pending?"正在查找当前目录和子目录…":
            partial?"部分目录未能读取，点「重试」重新查找":
            tools.active()?"没有匹配的视频，点漏斗调整筛选或补全信息":
            !filtering?shelf.empty:hasChildren?"当前目录和子目录中没有匹配项":"没有匹配项，试试拼音首字母");
    }
    void filter(){
        List<Item> content=shelf.cached()?resume.items:exploring()&&!directSearch()&&catalog!=null?catalog:all;
        if(!exploring()){visible.clear();visible.addAll(all);}
        else shelf.select(content,query,marks,visible);
        if(shelf==Shelf.GROUP)groups.order(visible);
        tools.apply(visible);
        if(!shelf.fixedOrder())Library.sortProgress(visible,sort,marks);
        if(files.active()&&!files.running){
            Set<String> ids=new HashSet<>();
            for(Item a:visible)if(!a.directory())ids.add(a.id);
            if(files.selected.keySet().retainAll(ids))files.update();
        }
        showCount();
        photos.getQueue().clear();rows.notifyDataSetChanged();list.setSelection(0);
    }
    String folderDetail(Item dir){
        if(!dir.descend||sort!=Library.MODIFIED)return "文件夹";
        boolean partial=failedDirs<0||unreadFolders.contains(dir.path);
        Long time=folderTimes.get(dir.path);
        if(time==null)return partial?"未读完整":datesStopped&&!exploring()?"暂未统计":"正在统计最新视频…";
        if(time>0)return (partial?"已读部分  ":"最新视频  ")+folderDate.format(new Date(time));
        if(partial)return "未读完整";
        return time==Library.NO_VIDEO?"暂无视频":"视频时间未知";
    }
    final class Rows extends BaseAdapter {
        public int getCount(){return visible.size();}
        public Item getItem(int i){return visible.get(i);}
        public long getItemId(int i){return i;}
        public int getViewTypeCount(){return 2;}
        public int getItemViewType(int i){return columns>1?1:0;}
        public View getView(int i,View reused,ViewGroup parent){
            if(columns>1){
                Wall card=reused instanceof Wall?(Wall)reused:new Wall(Main.this);
                card.bind(getItem(i));return card;
            }
            if(reused instanceof Wall)reused=null;
            LinearLayout line=(LinearLayout)reused;
            if(line==null){
                line=box(false);line.setPadding(dp(2),dp(10),0,dp(10));
                line.setBackground(pressBackground());
                ImageView image=new ImageView(Main.this);
                surface(image,0xff233444);image.setClipToOutline(true);line.addView(image,dp(42),dp(42));
                LinearLayout words=box(true);words.setPadding(dp(12),0,0,0);
                TextView name=label("",16,0xffeff5fa),details=label("",12,muted);
                name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
                details.setSingleLine();details.setEllipsize(TextUtils.TruncateAt.END);details.setPadding(0,dp(4),0,0);
                words.addView(name);words.addView(details);
                ProgressBar gauge=new ProgressBar(Main.this,null,android.R.attr.progressBarStyleHorizontal);
                gauge.setMax(1000);gauge.setProgressTintList(android.content.res.ColorStateList.valueOf(mint));
                words.addView(gauge,-1,dp(8));
                TextView folder=label("",12,muted);folder.setSingleLine();folder.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                folder.setPadding(0,dp(2),0,0);words.addView(folder);
                line.addView(words,new LinearLayout.LayoutParams(0,-2,1));
                tool(line,R.drawable.ic_star,"收藏",()->{}).setFocusable(false);
                tool(line,R.drawable.ic_more,"视频选项",()->{}).setFocusable(false);
            }
            Item a=getItem(i);
            if(line.getTag()!=a){
                line.setPressed(false);line.jumpDrawablesToCurrentState();line.setTag(a);
            }
            boolean dir=a.directory();
            LinearLayout words=(LinearLayout)line.getChildAt(1);
            TextView name=(TextView)words.getChildAt(0),details=(TextView)words.getChildAt(1),folder=(TextView)words.getChildAt(3);
            name.setText(a.name);name.setTextColor(dir?mint:0xffeff5fa);
            line.setPadding(dp(2),dp(namesOnly?3:10),0,dp(namesOnly?3:10));
            details.setVisibility(namesOnly?View.GONE:View.VISIBLE);
            folder.setVisibility(namesOnly||a.folder.isEmpty()?View.GONE:View.VISIBLE);
            folder.setText(a.folder.isEmpty()?"当前目录":"/"+a.folder);
            TextView favorite=(TextView)line.getChildAt(2),more=(TextView)line.getChildAt(3);
            boolean starred=Shelf.favorite(marks,a.id);
            boolean picking=files.active(),checked=files.selected.containsKey(a.id);
            if(checked)surface(line,0xff193837);else line.setBackground(pressBackground());
            favorite.setText("");
            favorite.setVisibility(dir?View.GONE:View.VISIBLE);
            if(!dir&&picking){
                favorite.setCompoundDrawables(null,null,null,null);
                favorite.setText(checked?"☑":"☐");favorite.setTextSize(21);favorite.setTextColor(checked?mint:muted);
                favorite.setContentDescription(checked?"取消选中":"选中视频");
                favorite.setOnClickListener(v->files.toggle(a));
            }else if(!dir){
                favorite.setTextSize(13);
                symbol(favorite,starred?R.drawable.ic_starred:R.drawable.ic_star,starred?0xffffce77:0xff859ba9);
                favorite.setContentDescription(starred?"取消收藏":"收藏");
                favorite.setOnClickListener(v->{if(!busy)star(a);});
            }
            more.setVisibility(picking?View.GONE:View.VISIBLE);
            symbol(more,dir?R.drawable.ic_next:R.drawable.ic_more,muted);
            more.setContentDescription(dir?"进入目录":"视频选项");
            more.setOnClickListener(v->{if(busy)return;if(dir)enterFolder(a);else manage(a);});
            ProgressBar gauge=(ProgressBar)words.getChildAt(2);
            long pos=dir?0:Shelf.number(marks,a.id),total=dir?0:Shelf.number(marks,"length:"+a.id);
            boolean done=!dir&&Shelf.done(marks,a.id);
            String size=dir?folderDetail(a):android.text.format.Formatter.formatFileSize(Main.this,a.size);
            String detail=size;
            if(done)detail="已看完   ·   "+size;
            else if(pos>0)detail="看到 "+Playback.stamp(pos)+"   ·   "+size;
            else if(!dir&&a.name.lastIndexOf('.')>=0)detail+="   ·   "+a.name.substring(a.name.lastIndexOf('.')+1).toUpperCase(Locale.ROOT);
            if(!dir&&shelf==Shelf.ADDED&&a.added>0)detail=folderDate.format(new Date(a.added))+" · "+detail;
            if(!dir&&tools.length(a)>0&&pos<=0)detail=Playback.stamp(tools.length(a))+"   ·   "+detail;
            details.setText(detail);details.setTextColor(done?0xff78c6b6:muted);
            gauge.setVisibility(!done&&pos>0&&total>0?View.VISIBLE:View.GONE);
            if(pos>0&&total>0)gauge.setProgress((int)Math.min(1000,1000*pos/total));
            ImageView icon=(ImageView)line.getChildAt(0);boolean wide=preview&&!dir;
            int width=getResources().getConfiguration().screenWidthDp>=400?100:82;
            int side=namesOnly?28:42;
            icon.getLayoutParams().width=dp(wide?width:side);icon.getLayoutParams().height=dp(wide?width*9/16:side);
            icon.setScaleType(wide?ImageView.ScaleType.CENTER_CROP:ImageView.ScaleType.CENTER_INSIDE);
            icon.setImageResource(dir?R.drawable.folder:R.drawable.video);
            icon.requestLayout();bindImage(icon,a,wide);
            return line;
        }
        void bindImage(ImageView icon,Item a,boolean wide){
            icon.setTag(a.key());
            Runnable previous=photoRequests.remove(icon);
            if(previous!=null)icon.removeCallbacks(previous);
            if(wide){
                Bitmap b=cache.get(a.key());if(b!=null)icon.setImageBitmap(b);
                if(b==null&&browsing&&!fastScroll){
                    Runnable job=()->{
                        photoRequests.remove(icon);
                        if(playing==null&&browsing&&!fastScroll&&preview&&icon.isAttachedToWindow()&&a.key().equals(icon.getTag()))thumbnail(a,icon);
                    };
                    photoRequests.put(icon,job);icon.postDelayed(job,120);
                }
            }
        }
    }
    void trimPhotos(){
        File[] entries=getCacheDir().listFiles(f->f.isFile()&&f.getName().matches("[0-9a-f-]{36}\\.jpg"));
        if(entries==null)return;
        long total=0;
        for(File f:entries)total+=f.length();
        if(total<=128L*1024*1024)return;
        Arrays.sort(entries,Comparator.comparingLong(File::lastModified));
        for(File f:entries){
            long size=f.length();if(f.delete())total-=size;
            if(total<=112L*1024*1024)break;
        }
    }
    void thumbnail(Item a,ImageView image){
        Long last=failedPhotos.get(a.key());
        if(last!=null&&SystemClock.elapsedRealtime()-last<30000)return;
        CIFSContext auth=busy||shelf==Shelf.INDEX||otherShare(a)?null:Source.session;
        if(photos.isShutdown())return;
        photos.execute(()->{
            if(playing!=null||!a.key().equals(image.getTag())||Thread.currentThread().isInterrupted())return;
            File disk=new File(getCacheDir(),UUID.nameUUIDFromBytes(a.key().getBytes())+".jpg");
            Bitmap result=cache.get(a.key());
            boolean phone=a.path.startsWith("content://media/");
            if(result==null&&phone){
                try{result=getContentResolver().loadThumbnail(Uri.parse(a.path),new android.util.Size(320,180),null);}
                catch(Exception ignored){}
            }
            if(result==null&&!phone&&a.time>0&&disk.exists()){
                result=BitmapFactory.decodeFile(disk.getPath());
                if(result!=null&&System.currentTimeMillis()-disk.lastModified()>3600000)disk.setLastModified(System.currentTimeMillis());
            }
            if(result==null){
                boolean smb=a.path.startsWith("smb:");
                if(smb&&auth==null)return;
                try(Source.Reader reader=smb?new Source.Reader(a.path,auth):null;
                    MediaMetadataRetriever retriever=new MediaMetadataRetriever()){
                    if(smb)retriever.setDataSource(reader);else retriever.setDataSource(Main.this,Uri.parse(a.path));
                    tools.retrieved(a,retriever);
                    result=retriever.getScaledFrameAtTime(1000000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,320,180);
                    if(result==null){failedPhotos.put(a.key(),SystemClock.elapsedRealtime());return;}
                    if(!phone&&a.time>0){
                        android.util.AtomicFile atomic=new android.util.AtomicFile(disk);
                        FileOutputStream out=null;
                        try{
                            out=atomic.startWrite();
                            if(!result.compress(Bitmap.CompressFormat.JPEG,78,out))throw new IOException();
                            atomic.finishWrite(out);
                        }catch(IOException ignored){if(out!=null)atomic.failWrite(out);}
                        if(photoWrites++%32==0)trimPhotos();
                    }
                }catch(Exception e){failedPhotos.put(a.key(),SystemClock.elapsedRealtime());return;}
            }
            Bitmap frame=result;cache.put(a.key(),frame);
            runOnUiThread(()->{
                if(!preview||!a.key().equals(image.getTag()))return;
                image.setImageBitmap(frame);
                if(image.getParent() instanceof FrameLayout&&image.getParent().getParent() instanceof Wall){
                    Wall card=(Wall)image.getParent().getParent();
                    if(card.getTag()==a)card.updateDuration(a);
                }
            });
        });
    }
    protected void onDestroy(){version++;resume.stop();tools.close();stopScan();cancelSearch(true);photos.shutdownNow();scan.shutdownNow();catalogWorker.shutdownNow();connections.shutdownNow();remux.shutdownNow();if(currentRepair!=null)currentRepair.cancel();super.onDestroy();}
}
