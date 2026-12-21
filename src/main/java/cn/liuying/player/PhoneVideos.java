package cn.liuying.player;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import android.provider.MediaStore.Video.Media;
import java.io.IOException;
import java.util.function.IntConsumer;

final class PhoneVideos {
    static final String SOURCE="device:videos";
    enum Access { NONE, SELECTED, ALL }

    static String[] permissions(){
        if(Build.VERSION.SDK_INT>=34)return new String[]{Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED};
        if(Build.VERSION.SDK_INT>=33)return new String[]{Manifest.permission.READ_MEDIA_VIDEO};
        return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }
    static Access access(Context context){
        String full=Build.VERSION.SDK_INT>=33?Manifest.permission.READ_MEDIA_VIDEO:Manifest.permission.READ_EXTERNAL_STORAGE;
        if(context.checkSelfPermission(full)==PackageManager.PERMISSION_GRANTED)return Access.ALL;
        if(Build.VERSION.SDK_INT>=34&&context.checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                ==PackageManager.PERMISSION_GRANTED)return Access.SELECTED;
        return Access.NONE;
    }

    // Query only metadata across the phone and mounted shared storage. Keep each row's
    // volume-specific content URI so playback never needs a raw filesystem path.
    static void read(Library lib,CancellationSignal stop,IntConsumer progress)throws IOException,InterruptedException{
        read(lib,stop,progress,null);
    }
    static void read(Library lib,CancellationSignal stop,IntConsumer progress,java.util.Set<String> wanted)throws IOException,InterruptedException{
        Uri collection=Media.getContentUri(MediaStore.VOLUME_EXTERNAL);
        String[] columns={Media._ID,Media.VOLUME_NAME,Media.DISPLAY_NAME,Media.RELATIVE_PATH,Media.SIZE,Media.DATE_MODIFIED,Media.DATE_ADDED,Media.DURATION,Media.WIDTH,Media.HEIGHT};
        String where=Media.IS_PENDING+"=0";
        if(Build.VERSION.SDK_INT>=30)where+=" AND "+Media.IS_TRASHED+"=0";
        try(Cursor cursor=lib.ctx.getContentResolver().query(collection,columns,where,null,null,stop)){
            if(cursor==null)throw new IOException("系统视频库不可用");
            while(cursor.moveToNext()){
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                stop.throwIfCanceled();
                long id=cursor.getLong(0);
                String volume=cursor.getString(1),name=cursor.getString(2),folder=cursor.getString(3);
                Uri base=volume==null||volume.isEmpty()?collection:Media.getContentUri(volume);
                String path=ContentUris.withAppendedId(base,id).toString();
                if(wanted!=null&&!wanted.contains(VideoFiles.identity(path,cursor.getLong(4),cursor.getLong(5)*1000L)))continue;
                if(name==null||name.isEmpty())name="视频 "+id;
                if(folder==null||folder.equals("/"))folder="";
                Library.Item item=lib.item(path,folder,name,cursor.getLong(4),cursor.getLong(5)*1000L,false,null,null);
                item.added=cursor.getLong(6)*1000L;
                item.duration=cursor.getLong(7);
                item.pixels=Math.min(cursor.getInt(8),cursor.getInt(9));
                lib.items.add(item);
                if(lib.items.size()%500==0)progress.accept(lib.items.size());
            }
        }
    }
}
