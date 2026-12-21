package cn.liuying.player;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class MountLogin {
    private static byte[] identity(String path,String account){
        return (Folders.server(path)+"\0"+account).getBytes(StandardCharsets.UTF_8);
    }
    static String seal(SecretKey key,String path,String user,String password)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key);
        c.updateAAD(identity(path,user));
        byte[] raw=password.getBytes(StandardCharsets.UTF_8);
        try{
            byte[] iv=c.getIV();
            byte[] encrypted=c.doFinal(raw);
            return Base64.getEncoder().encodeToString(iv)+"."+Base64.getEncoder().encodeToString(encrypted);
        }finally{Arrays.fill(raw,(byte)0);}
    }
    static String open(SecretKey key,String path,String user,String saved)throws Exception{
        int sep=saved.indexOf('.');
        if(sep<1)throw new java.security.GeneralSecurityException();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,Base64.getDecoder().decode(saved.substring(0,sep))));
        c.updateAAD(identity(path,user));
        byte[] raw=c.doFinal(Base64.getDecoder().decode(saved.substring(sep+1)));
        try{return new String(raw,StandardCharsets.UTF_8);}
        finally{Arrays.fill(raw,(byte)0);}
    }
}
