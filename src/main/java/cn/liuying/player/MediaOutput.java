package cn.liuying.player;

import static android.media.AudioDeviceInfo.*;

/** An output selected for media. Available but unused devices are deliberately not inputs. */
enum MediaOutput {
    UNKNOWN, OTHER, HEADPHONES, SPEAKER;

    static MediaOutput of(int type){
        switch(type){
            case TYPE_BUILTIN_SPEAKER:
            case TYPE_BUILTIN_SPEAKER_SAFE:return SPEAKER;
            case TYPE_WIRED_HEADSET:
            case TYPE_WIRED_HEADPHONES:
            case TYPE_USB_HEADSET:
            case TYPE_USB_DEVICE:     // Some Type-C DAC adapters use these generic USB profiles.
            case TYPE_USB_ACCESSORY:
            case TYPE_BLUETOOTH_A2DP:
            case TYPE_BLUETOOTH_SCO:
            case TYPE_BLE_HEADSET:
            case TYPE_BLE_SPEAKER:
            case TYPE_HEARING_AID:return HEADPHONES;
            case TYPE_UNKNOWN:return UNKNOWN;
            default:return OTHER;
        }
    }
    MediaOutput including(int type){
        // With duplicated outputs, audio is audible if any selected sink is a phone speaker.
        MediaOutput next=of(type);
        return next.ordinal()>ordinal()?next:this;
    }

    static final class Guard {
        private MediaOutput last=UNKNOWN;
        private long warnedUntil;

        boolean update(MediaOutput current,long now){
            // A null route during hand-off must not erase the last known destination.
            if(current==UNKNOWN||current==last)return false;
            boolean pause=last==HEADPHONES&&current==SPEAKER&&now>=warnedUntil;
            last=current;
            warnedUntil=0;
            return pause;
        }

        boolean becomingNoisy(long now){
            // Android normally sends this *before* the route changes. Do not wait for speaker audio.
            if(last==SPEAKER||last==OTHER||now<warnedUntil)return false;
            // One hand-off can produce both an early warning and a later device callback.
            warnedUntil=now+1500;
            return true;
        }
    }
}
