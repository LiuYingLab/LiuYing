package cn.liuying.player;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Size;
import android.view.View;

/** Only run on a fresh emulator with two public synthetic MP4 files provided by the test runner. */
public class MediaProbe extends GestureProbe {
    String scenario;
    @Override public void onCreate(Bundle args){
        scenario=args.getString("scenario","all");super.onCreate(args);
    }
    @Override void runSuite()throws Exception{
        if(!Build.PRODUCT.startsWith("sdk_gphone"))throw new AssertionError("emulator only");
        getTargetContext().getSharedPreferences("settings",0).edit().clear().commit();
        getTargetContext().getSharedPreferences("progress",0).edit().clear().commit();
        browser=(Browser)startActivitySync(new Intent(getTargetContext(),Browser.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        runOnMainSync(()->browser.loadVideos(false));
        await("loaded",()->!browser.busy&&!browser.deviceFailed&&PhoneVideos.SOURCE.equals(browser.root),10000);
        if("none".equals(scenario)){
            await("no-access",()->browser.videoAccess==PhoneVideos.Access.NONE&&browser.visible.isEmpty()
                &&browser.accessButton.getVisibility()==View.VISIBLE,1000);
            return;
        }
        if("selected".equals(scenario)){
            await("limited",()->browser.videoAccess==PhoneVideos.Access.SELECTED&&browser.visible.isEmpty()
                &&browser.source.getText().toString().contains("仅已选")&&browser.accessButton.getVisibility()==View.VISIBLE,1000);
            return;
        }
        await("full-access",()->browser.videoAccess==PhoneVideos.Access.ALL&&browser.accessButton.getVisibility()==View.GONE,1000);
        runOnMainSync(()->browser.search.setText("FlowFixture"));
        await("both-folders",()->browser.visible.size()==2,2000);
        runOnMainSync(()->browser.search.setText("DCIM FlowFixture"));
        await("folder-filter",()->browser.visible.size()==1&&browser.visible.get(0).name.equals("FlowFixtureB.mp4"),1000);
        Library.Item entry=browser.visible.get(0);
        if(!entry.path.startsWith("content://media/")||entry.time<=0||entry.size<=0)throw new AssertionError("metadata");
        Bitmap thumb=getTargetContext().getContentResolver().loadThumbnail(Uri.parse(entry.path),new Size(320,180),null);
        if(thumb==null||thumb.getWidth()==0)throw new AssertionError("thumbnail");
        passed.add("thumbnail");
        runOnMainSync(()->browser.loadVideos(false));
        await("refresh",()->!browser.busy&&browser.visible.size()==1&&browser.visible.get(0).key().equals(entry.key()),5000);
        runOnMainSync(()->browser.list.performItemClick(null,0,0));
        ready(0);
        await("video-uri",()->current.path.equals(entry.path)&&current.count==1&&current.video.getTime()>300,4000);
        runOnMainSync(()->current.finish());
        await("return",()->browser.browsing&&!browser.busy&&browser.visible.size()==1&&
            browser.progress.getLong(browser.resumeKey(entry),0)>0,5000);
        runOnMainSync(()->browser.chooseShelf(Shelf.CONTINUE));
        await("continue",()->browser.visible.size()==1&&browser.visible.get(0).id.equals(entry.id),2000);
        runOnMainSync(()->{browser.star(entry);browser.clearRecord(entry);});
        await("cleared",()->browser.visible.isEmpty()&&!browser.progress.contains("recent:"+entry.id),1000);
        runOnMainSync(()->browser.chooseShelf(Shelf.FAVORITES));
        await("star-kept",()->browser.visible.size()==1&&browser.visible.get(0).id.equals(entry.id),1000);
    }
}
