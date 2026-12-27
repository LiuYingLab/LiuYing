package cn.liuying.player;

import android.content.*;
import android.media.*;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/** Watch the media destination through background pauses and PiP, without pairing permissions. */
final class AudioDisconnect extends BroadcastReceiver {
    private final Context context;
    private final AudioManager audio;
    private final AudioRouting player;
    private final Runnable pause;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final AudioAttributes media=new AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build();
    private final MediaOutput.Guard guard=new MediaOutput.Guard();
    private final Runnable recheck=this::check;
    private boolean closed,registered;
    private SystemRoutes routes;
    private final AudioRouting.OnRoutingChangedListener routed=source->changed();
    private final AudioDeviceCallback devices=new AudioDeviceCallback(){
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added){changed();}
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed){changed();}
    };

    AudioDisconnect(Context context,AudioRouting player,Runnable pause){
        this.context=context;this.player=player;this.pause=pause;
        audio=context.getSystemService(AudioManager.class);
        IntentFilter filter=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if(Build.VERSION.SDK_INT>=33)context.registerReceiver(this,filter,Context.RECEIVER_NOT_EXPORTED);
        else context.registerReceiver(this,filter);
        if(player!=null)player.addOnRoutingChangedListener(routed,ui);
        if(audio!=null)try{
            audio.registerAudioDeviceCallback(devices,ui);
            registered=true;
        }catch(SecurityException ignored){}
        if(Build.VERSION.SDK_INT>=33)try{
            routes=new SystemRoutes(context,this::changed);
        }catch(RuntimeException unavailable){} // Routing service is optional on some Android builds.
        check();
    }
    private MediaOutput destination(){
        // Android MediaPlayer exposes its own sink. VLC owns its AudioTrack internally.
        if(player!=null)try{
            AudioDeviceInfo current=player.getRoutedDevice();
            if(current!=null)return MediaOutput.of(current.getType());
        }catch(IllegalStateException notReady){}
        if(Build.VERSION.SDK_INT>=33&&audio!=null)try{
            MediaOutput out=MediaOutput.UNKNOWN;
            for(AudioDeviceInfo d:audio.getAudioDevicesForAttributes(media))
                if(d.isSink())out=out.including(d.getType());
            return out;
        }catch(SecurityException ignored){}
        return MediaOutput.UNKNOWN;
    }
    void check(){
        if(!closed)observe(destination());
    }
    void observe(MediaOutput current){
        if(!closed&&guard.update(current,android.os.SystemClock.uptimeMillis()))pause.run();
    }
    private void changed(){
        if(closed)return;
        check();
        // Device inventory callbacks can arrive before the media policy has switched.
        ui.removeCallbacks(recheck);
        ui.postDelayed(recheck,150);
        ui.postDelayed(recheck,850);
    }
    @Override public void onReceive(Context context,Intent intent){
        if(closed||!AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction()))return;
        if(guard.becomingNoisy(android.os.SystemClock.uptimeMillis()))pause.run();
        changed();
    }

    // A manual output switch may leave every Bluetooth and wired device connected.
    @android.annotation.TargetApi(33)
    private static final class SystemRoutes extends MediaRouter2.ControllerCallback {
        private final MediaRouter2 router;
        private final Runnable changed;
        private final MediaRouter2.RouteCallback callback=new MediaRouter2.RouteCallback(){
            @Override public void onRoutesChanged(java.util.List<MediaRoute2Info> routes){changed.run();}
        };
        SystemRoutes(Context context,Runnable changed){
            this.changed=changed;
            router=MediaRouter2.getInstance(context.getApplicationContext());
            RouteDiscoveryPreference passive=new RouteDiscoveryPreference.Builder(
                java.util.Collections.singletonList(MediaRoute2Info.FEATURE_LIVE_AUDIO),false).build();
            router.registerRouteCallback(context.getMainExecutor(),callback,passive);
            router.registerControllerCallback(context.getMainExecutor(),this);
        }
        @Override public void onControllerUpdated(MediaRouter2.RoutingController controller){
            if(controller==router.getSystemController())changed.run();
        }
        void release(){
            router.unregisterControllerCallback(this);
            router.unregisterRouteCallback(callback);
        }
    }
    void close(){
        closed=true;
        ui.removeCallbacks(recheck);
        if(player!=null)player.removeOnRoutingChangedListener(routed);
        if(Build.VERSION.SDK_INT>=33&&routes!=null)routes.release();
        context.unregisterReceiver(this);
        if(registered)audio.unregisterAudioDeviceCallback(devices);
    }
}
