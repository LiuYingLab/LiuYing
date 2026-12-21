package cn.liuying.player;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.util.*;
import jcifs.CIFSContext;
import jcifs.smb.SmbFile;
import cn.liuying.player.Library.Item;
import cn.liuying.player.VideoFiles.Action;

final class FileActions {
    static final int DEST=91,WRITE=92,DELETE=93;
    final Main app;
    final LinkedHashMap<String,Item> selected=new LinkedHashMap<>();
    final LinearLayout bar;
    final TextView count,rename;
    List<Item> batch;
    Action op;
    String value;
    final Map<String,String> targets=new HashMap<>();
    int token;
    boolean running;
    FileActions(Main app,LinearLayout page){
        this.app=app;
        bar=app.box(false);app.surface(bar,0xff192c36);bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,app.dp(44));
        layout.topMargin=app.dp(8);bar.setVisibility(View.GONE);page.addView(bar,layout);
        app.tool(bar,R.drawable.ic_clear,"取消多选",this::exit);
        count=app.label("",13,app.mint);count.setGravity(Gravity.CENTER);bar.addView(count,app.dp(78),-1);
        count.setOnClickListener(v->{
            int n=0;for(Item a:app.visible)if(!a.directory()&&(!app.shelf.cached()||app.inFolder(a)))n++;
            if(n>0&&n==selected.size()){exit();return;}
            selected.clear();for(Item a:app.visible)if(!a.directory()&&(!app.shelf.cached()||app.inFolder(a)))selected.put(a.id,a);
            update();
        });
        app.action(bar,"片单",()->app.groups.menu(new ArrayList<>(selected.values())));
        rename=app.action(bar,"改名",()->begin(Action.RENAME));
        app.action(bar,"移动",()->begin(Action.MOVE));
        app.action(bar,"删除",()->begin(Action.DELETE)).setTextColor(0xffffa598);
    }
    boolean active(){return !selected.isEmpty();}
    void exit(){
        if(running||!active())return;
        selected.clear();update();
    }
    void toggle(Item item){
        if(item.directory()||running||app.busy)return;
        if(app.shelf.cached()&&!app.inFolder(item)){app.toast("请在视频所在目录操作文件");return;}
        if(app.verifying)app.cancelSearch(false);
        if(selected.remove(item.id)==null)selected.put(item.id,item);
        update();
    }
    void update(){
        bar.setVisibility(active()?View.VISIBLE:View.GONE);
        app.tabBar.setVisibility(active()?View.GONE:View.VISIBLE);
        count.setText(selected.size()+" · 全选");count.setContentDescription("已选 "+selected.size()+"，点击全选或取消");
        rename.setEnabled(active());
        app.rows.notifyDataSetChanged();
    }
    void single(Item item,Action action){
        selected.clear();selected.put(item.id,item);update();begin(action);
    }
    void begin(Action action){
        if(app.busy||running||!active())return;
        batch=new ArrayList<>(selected.values());token=app.version;op=action;value=null;targets.clear();
        Item item=batch.get(0);
        if(action==Action.RENAME){
            if(batch.size()>1){batchRename();return;}
            int dot=item.name.lastIndexOf('.');
            if(dot<=0){app.toast("无法识别扩展名");return;}
            String ext=item.name.substring(dot);
            EditText field=app.field("新文件名",item.name.substring(0,dot));field.selectAll();
            AlertDialog dialog=new AlertDialog.Builder(app).setTitle("重命名 · 保留 "+ext).setView(field)
                .setPositiveButton("改名",null).setNegativeButton("取消",null).show();
            dialog.getButton(-1).setOnClickListener(v->{
                String input=field.getText().toString().trim();
                if(input.endsWith(ext))input=input.substring(0,input.length()-ext.length());
                value=input+ext;
                if(!VideoFiles.validName(input)||!VideoFiles.validName(value)||value.equalsIgnoreCase(item.name)){
                    field.setError("请换一个有效的新名称");return;
                }
                dialog.dismiss();authorize();
            });
        }else if(action==Action.DELETE)confirm("");
        else if(item.path.startsWith("smb:")){
            String share=VideoFiles.share(item.path);
            String boundary=app.base.startsWith(share)?app.base:share;
            pickRemote(boundary,boundary);
        }else if(VideoFiles.media(item)){
            Set<String> options=new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            options.add("Movies/");options.add("DCIM/");options.add("Movies/流影/");
            for(Item a:app.all)if(!a.folder.isEmpty())options.add(a.folder);
            String[] folders=options.toArray(new String[0]);
            new AlertDialog.Builder(app).setTitle("移动到本机目录").setItems(folders,(d,i)->{
                value=folders[i];confirm(value);
            }).setNegativeButton("取消",null).show();
        }else app.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),DEST);
    }
    static String renamed(String file,String find,String replacement,String prefix,int serial){
        int dot=file.lastIndexOf('.');
        if(dot<1)throw new IllegalArgumentException("无法识别扩展名");
        String stem=file.substring(0,dot);
        if(!find.isEmpty())stem=stem.replace(find,replacement);
        String name=prefix+(serial>=0?String.format(Locale.ROOT,"%03d ",serial):"")+stem;
        String full=name+file.substring(dot);
        if(!VideoFiles.validName(name)||!VideoFiles.validName(full))throw new IllegalArgumentException("文件名为空、过长或有非法字符");
        return full;
    }
    void batchRename(){
        LinearLayout pane=app.box(true);pane.setPadding(app.dp(18),0,app.dp(18),0);
        ScrollView scroll=new ScrollView(app);scroll.addView(pane);
        EditText find=app.field("查找文字（可选）",""),replace=app.field("替换为（留空则删除）",""),
            prefix=app.field("统一前缀（可选）",""),start=app.field("起始编号（留空不编号）","");
        start.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        for(EditText input:new EditText[]{find,replace,prefix,start})pane.addView(input);
        pane.addView(app.label("按选择顺序编号，保留文件扩展名。",13,app.muted));
        AlertDialog dialog=new AlertDialog.Builder(app).setTitle("批量改名 · "+batch.size()+" 个视频")
            .setView(scroll).setNegativeButton("取消",null).setPositiveButton("预览",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            if(token!=app.version)return;
            targets.clear();
            List<Item> changed=new ArrayList<>();List<String> labels=new ArrayList<>();
            Set<String> names=new HashSet<>();
            try{
                int serial=start.length()==0?-1:Integer.parseInt(start.getText().toString());
                if(serial>999999)throw new NumberFormatException();
                for(Item item:batch){
                    String next=renamed(item.name,find.getText().toString(),replace.getText().toString(),
                        prefix.getText().toString(),serial);
                    if(serial>=0)serial++;
                    String dir=item.path.startsWith("smb:")?VideoFiles.parent(item.path):item.folder;
                    if(!names.add((dir+"\n"+next).toLowerCase(Locale.ROOT)))throw new IllegalArgumentException("同目录出现同名目标，请调整规则");
                    if(next.equalsIgnoreCase(item.name))continue;
                    changed.add(item);targets.put(item.id,next);labels.add(item.folder+item.name+"\n→ "+next);
                }
            }catch(NumberFormatException bad){start.setError("起始编号需在 0 到 999999 之间");return;}
            catch(IllegalArgumentException bad){app.toast(bad.getMessage());return;}
            if(changed.isEmpty()){app.toast("没有文件名发生变化");return;}
            new AlertDialog.Builder(app).setTitle("确认改名 "+changed.size()+" 个？遇到同名跳过")
                .setAdapter(new ArrayAdapter<String>(app,android.R.layout.simple_list_item_1,labels){
                    public boolean isEnabled(int i){return false;}
                    public boolean areAllItemsEnabled(){return false;}
                },null).setNegativeButton("修改规则",null)
                .setPositiveButton("确认改名",(d,i)->{dialog.dismiss();batch=changed;authorize();}).show();
        });
    }
    void pickRemote(String dir,String base){
        AlertDialog loading=new AlertDialog.Builder(app).setTitle("选择目标文件夹").setMessage("读取中…").setNegativeButton("取消",null).show();
        CIFSContext auth=Source.session;
        app.scan.execute(()->{
            ArrayList<String> names=new ArrayList<>();
            try(SmbFile folder=new SmbFile(dir,auth)){
                for(SmbFile f:folder.listFiles())try(SmbFile child=f){
                    if(child.isDirectory()&&(child.getAttributes()&0x400)==0){
                        String name=child.getName();
                        if(!name.equals("./")&&!name.equals("../")&&VideoFiles.simplePath(name)&&name.endsWith("/"))names.add(name);
                    }
                }
                names.sort(Natural::compare);
            }catch(Exception e){app.runOnUiThread(()->{if(loading.isShowing()){loading.dismiss();app.toast("目标目录不可读");}});return;}
            app.runOnUiThread(()->{
                if(!loading.isShowing()||token!=app.version||app.isDestroyed())return;
                loading.dismiss();
                AlertDialog.Builder dialog=new AlertDialog.Builder(app).setTitle("移动到  "+dir.substring(6))
                    .setItems(names.toArray(new String[0]),(d,i)->pickRemote(dir+names.get(i),base))
                    .setNegativeButton("取消",null).setPositiveButton("选择此处",(d,i)->{value=dir;confirm(dir.substring(6));});
                String parent=Folders.parent(dir,base);
                if(parent!=null)dialog.setNeutralButton("上一级",(d,i)->pickRemote(parent,base));
                dialog.show();
            });
        });
    }
    void confirm(String target){
        boolean remove=op==Action.DELETE;
        StringBuilder msg=new StringBuilder(remove?"将删除原文件，可能无法恢复。":"目标目录  "+target+"\n遇到同名文件会跳过。");
        for(int i=0;i<Math.min(6,batch.size());i++){
            Item item=batch.get(i);
            msg.append("\n\n").append(item.folder).append(item.name);
        }
        if(batch.size()>6)msg.append("\n… 共 ").append(batch.size()).append(" 个");
        AlertDialog d=new AlertDialog.Builder(app).setTitle((remove?"删除":"移动")+" "+batch.size()+" 个视频？")
            .setMessage(msg).setPositiveButton(remove?"删除原文件":"移动",(x,i)->authorize()).setNegativeButton("取消",null).show();
        if(remove)d.getButton(-1).setTextColor(0xffff9696);
    }
    void authorize(){
        if(token!=app.version||running)return;
        if(VideoFiles.media(batch.get(0))&&Build.VERSION.SDK_INT>=30){
            if(batch.size()>2000){app.toast("系统单次最多处理 2000 个视频，请分批选择");return;}
            ArrayList<Uri> uris=new ArrayList<>();for(Item item:batch)uris.add(Uri.parse(item.path));
            running=true;
            AlertDialog checking=new AlertDialog.Builder(app).setMessage("正在确认所选文件…").setCancelable(false).show();
            app.scan.execute(()->{
                try{
                    for(Item item:batch)VideoFiles.check(app.getContentResolver(),item,Uri.parse(item.path),true);
                    PendingIntent request=op==Action.DELETE?MediaStore.createDeleteRequest(app.getContentResolver(),uris):
                        MediaStore.createWriteRequest(app.getContentResolver(),uris);
                    app.runOnUiThread(()->{
                        running=false;if(app.isDestroyed())return;
                        checking.dismiss();
                        if(token!=app.version)return;
                        try{app.startIntentSenderForResult(request.getIntentSender(),op==Action.DELETE?DELETE:WRITE,null,0,0,0);}
                        catch(Exception e){app.toast("系统未允许修改这些视频");}
                    });
                }catch(Exception e){app.runOnUiThread(()->{
                    running=false;if(app.isDestroyed())return;
                    checking.dismiss();app.toast("所选视频有变化或无权修改，请刷新后再试");
                });}
            });
        }else execute();
    }
    boolean result(int code,int result,Intent data){
        if(code!=DEST&&code!=WRITE&&code!=DELETE)return false;
        if(result!=Activity.RESULT_OK||batch==null||token!=app.version)return true;
        if(code==DELETE){
            Map<String,String> changes=new HashMap<>();
            for(Item item:batch)changes.put(item.id,null);
            Organizer.migrate(app.groups.store(),changes);exit();app.loadVideos(false);
        }
        else if(code==WRITE)execute();
        else if(data!=null&&data.getData()!=null){
            Uri tree=data.getData();String id=DocumentsContract.getTreeDocumentId(tree);
            value=DocumentsContract.buildDocumentUriUsingTree(tree,id).toString();confirm(id);
        }
        return true;
    }
    void execute(){
        if(token!=app.version||running)return;
        running=true;
        String root=app.root,user=app.user;
        SharedPreferences sets=app.groups.store();
        CIFSContext auth=Source.session;
        app.cancelSearch(true);app.photos.getQueue().clear();
        AlertDialog wait=new AlertDialog.Builder(app).setTitle("处理视频").setMessage("准备中…").setCancelable(false).show();
        app.scan.execute(()->{
            Map<String,String> changes=new HashMap<>();
            int ok=0;String problem="";Set<String> dirty=new HashSet<>();
            for(Item item:batch){
                if(token!=app.version||Thread.currentThread().isInterrupted())break;
                try{
                    String id;
                    String argument=targets.getOrDefault(item.id,value);
                    if(item.path.startsWith("smb:")){
                        id=VideoFiles.remote(item,root,op,argument,auth);
                        dirty.add(VideoFiles.parent(item.path));
                        if(op==Action.MOVE)dirty.add(value);
                    }else id=VideoFiles.local(app.getContentResolver(),item,op,argument);
                    if(op==Action.DELETE||id!=null)changes.put(item.id,id);
                    VideoFiles.migrate(app.progress,item,id);
                    try{VideoIndex.get(app).relocate(item.id,id);}catch(android.database.sqlite.SQLiteException ignored){}
                    ok++;
                }catch(RecoverableSecurityException ex){
                    if(Build.VERSION.SDK_INT==29&&batch.size()==1){
                        app.runOnUiThread(()->{
                            running=false;wait.dismiss();
                            try{app.startIntentSenderForResult(ex.getUserAction().getActionIntent().getIntentSender(),WRITE,null,0,0,0);}
                            catch(Exception ignored){app.toast("未获得系统授权");}
                        });return;
                    }
                    problem="请单独操作以获取系统授权";
                }catch(Exception ex){
                    problem=ex.getClass()==java.io.IOException.class?ex.getMessage():"权限不足、目标不可用或文件已变化";
                }
                int done=ok;
                app.runOnUiThread(()->{if(wait.isShowing())wait.setMessage("已完成 "+done+" / "+batch.size());});
            }
            Organizer.migrate(sets,changes);
            if(!dirty.isEmpty()){
                String scope=VideoIndex.scope(root,user);
                SharedPreferences.Editor dates=app.dateStore(root,user).edit();
                for(String parent:dirty){
                    try{VideoIndex.get(app).invalidate(scope,parent);}catch(RuntimeException ignored){}
                    for(String path:Folders.ancestors(parent,Folders.server(parent)))dates.remove(Playback.key(path));
                }
                dates.apply();
            }
            String report="已完成 "+ok+" / "+batch.size()+(ok==batch.size()?"":"，其余未处理。"+problem);
            app.runOnUiThread(()->{
                if(app.isDestroyed())return;
                wait.dismiss();running=false;exit();app.toast(report);
                if(token!=app.version)return;
                app.reloadMarks();
                if(root.startsWith("smb:"))app.browse(root,app.base,user,null);
                else if(root.equals(PhoneVideos.SOURCE))app.loadVideos(false);
                else app.open(root,user,false);
            });
        });
    }
}
