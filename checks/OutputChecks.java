package cn.liuying.player;

import static android.media.AudioDeviceInfo.*;
import static cn.liuying.player.MediaOutput.*;

public class OutputChecks {
    static int count;
    static void verify(boolean ok,String name){
        if(!ok)throw new AssertionError(name);
        count++;
    }
    public static void main(String[] args){
        int[] headphones={TYPE_WIRED_HEADPHONES,TYPE_WIRED_HEADSET,TYPE_USB_HEADSET,TYPE_USB_DEVICE,
            TYPE_USB_ACCESSORY,TYPE_BLUETOOTH_A2DP,TYPE_BLUETOOTH_SCO,TYPE_BLE_HEADSET,TYPE_HEARING_AID};
        for(int type:headphones){
            verify(of(type)==HEADPHONES,"headphone type "+type);
            Guard state=new Guard();
            verify(!state.update(of(type),0),"attach");
            verify(!state.update(UNKNOWN,1),"route not ready");
            verify(state.update(of(TYPE_BUILTIN_SPEAKER),2),"manual or automatic switch "+type);
            verify(!state.update(SPEAKER,3)&&!state.becomingNoisy(4),"already on speaker");
            verify(!state.update(HEADPHONES,5),"reconnect");
            verify(state.becomingNoisy(6)&&!state.becomingNoisy(8),"early warning");
            verify(!state.update(SPEAKER,1000),"deduplicate");
            for(int next:headphones){
                state.update(of(type),3000);
                verify(!state.update(of(next),3100),"headset handoff "+type+" to "+next);
            }
        }
        Guard state=new Guard();
        verify(!state.update(SPEAKER,0)&&!state.update(SPEAKER,1),"unused device removed");
        verify(!state.update(HEADPHONES,2)&&!state.update(of(TYPE_HDMI),3),"external display");
        verify(!state.update(SPEAKER,4),"display to phone");
        verify(HEADPHONES.including(TYPE_BUILTIN_SPEAKER_SAFE)==SPEAKER,"safe speaker");
        verify(SPEAKER.including(TYPE_USB_HEADSET)==SPEAKER,"dual output");
        verify(new Guard().becomingNoisy(0),"legacy Android hint");
        state.update(HEADPHONES,100);
        state.becomingNoisy(150);
        verify(state.update(SPEAKER,2000),"stale warning doesn't mask later switch");
        System.out.println("Output route assertions passed: "+count);
    }
}
