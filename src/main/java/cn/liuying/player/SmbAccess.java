package cn.liuying.player;

import java.io.IOException;
import java.util.Properties;
import jcifs.CIFSContext;
import jcifs.config.PropertyConfiguration;
import jcifs.context.BaseContext;
import jcifs.smb.*;

final class SmbAccess {
    private static CIFSContext context(boolean guestListOnly)throws IOException{
        Properties p=new Properties();
        p.setProperty("jcifs.smb.client.minVersion","SMB202");
        p.setProperty("jcifs.smb.client.maxVersion","SMB311");
        p.setProperty("jcifs.smb.client.connTimeout","6000");
        p.setProperty("jcifs.smb.client.responseTimeout","15000");
        if(guestListOnly)p.setProperty("jcifs.smb.client.ipcSigningEnforced","false");
        return new BaseContext(new PropertyConfiguration(p));
    }
    static CIFSContext connect(String user,String password)throws IOException{
        CIFSContext base=context(false);
        if(user.isEmpty())return base.withGuestCrendentials();
        int slash=user.indexOf('\\');
        String domain=slash>0?user.substring(0,slash):"";
        String login=slash>0?user.substring(slash+1):user;
        return base.withCredentials(new NtlmPasswordAuthenticator(domain,login,password,
            NtlmPasswordAuthenticator.AuthenticationType.USER));
    }
    static boolean transientFailure(Throwable e){
        boolean network=false;
        for(Throwable t=e;t!=null;t=t.getCause()){
            if(t instanceof SmbAuthException||t instanceof java.io.FileNotFoundException)return false;
            if(t instanceof SmbException){
                switch(((SmbException)t).getNtStatus()){
                    case 0xc0000022:case 0xc000006d:case 0xc0000034:case 0xc000003a:case 0xc00000cc:return false;
                    case 0xc000020c:case 0xc000020d:case 0xc00000c9:case 0xc000035c:
                    case 0xc00000b5:case 0xc00000c4:network=true;break;
                }
            }
            if(t instanceof java.net.SocketException||t instanceof java.net.SocketTimeoutException||
               t instanceof java.net.UnknownHostException||t instanceof java.io.EOFException||
               t instanceof jcifs.util.transport.TransportException)network=true;
        }
        return network;
    }
    static CIFSContext fresh(CIFSContext old)throws IOException{
        if(old==null)throw new IOException("未连接 SMB");
        return context(false).withCredentials(old.getCredentials());
    }
    static void release(CIFSContext c){
        if(c!=null)try{c.close();}catch(Exception ignored){}
    }
    static void waitRetry(int attempt)throws IOException{
        try{Thread.sleep(new int[]{600,1500,3200}[Math.min(2,attempt)]);}
        catch(InterruptedException stop){Thread.currentThread().interrupt();throw new java.io.InterruptedIOException();}
    }
    private static boolean missingGuestSignature(Throwable error){
        for(Throwable t=error;t!=null;t=t.getCause())
            if("IPC signing is enforced, but no signing is available".equals(t.getMessage()))return true;
        return false;
    }
    static String[] shares(String path,CIFSContext auth)throws IOException{
        if(!Folders.server(path).equals(path))throw new IOException("需要服务器地址");
        // getType() connects to each share. An inaccessible ADMIN$ would fail
        // the entire list, even though the server already returned the names.
        try(SmbFile host=new SmbFile(path,auth)){
            return host.list();
        }catch(IOException e){
            if(!auth.getCredentials().isGuest()||!missingGuestSignature(e)
                    ||Thread.currentThread().isInterrupted())throw e;
        }
        // A guest has no signing key. Keep this context isolated from all
        // password logins, directory reads and playback.
        CIFSContext guest=context(true).withGuestCrendentials();
        try(SmbFile host=new SmbFile(path,guest)){return host.list();}
        finally{try{guest.close();}catch(IOException ignored){}}
    }
    static String shareName(String raw){
        String name=raw.replaceFirst("/+$","");
        if(name.isEmpty()||name.equals(".")||name.equals("..")||name.endsWith("$")||
            name.contains("/")||name.contains("\\")||name.contains("?")||name.contains("#"))return null;
        return name;
    }
    static String reason(Throwable error,boolean listing,boolean guest){
        String advice=listing?"可直接填写 IP/共享名。":"请检查该文件夹的读取权限。";
        for(Throwable t=error;t!=null;t=t.getCause()){
            if(t instanceof java.net.SocketTimeoutException)return "连接超时，请检查家庭 Wi-Fi 和电脑是否在线。";
            if(t instanceof java.net.UnknownHostException||t instanceof java.net.ConnectException||
               t instanceof java.net.NoRouteToHostException)return "无法连接服务器，请检查地址和家庭 Wi-Fi。";
            if(t instanceof SmbException){
                switch(((SmbException)t).getNtStatus()){
                    case 0xc000006d:case 0xc000006a:case 0xc0000064:
                        return guest?"服务器拒绝了访客登录，请使用有权限的账号。":"登录失败，请核对账号和密码。Windows 请使用账户密码。";
                    case 0xc0000022:return (guest?"访客无权":"当前账号无权")+(listing?"列出共享。":"打开此目录。")+advice;
                    case 0xc00000cc:case 0xc000003a:case 0xc0000034:return "共享名或目录不存在，请检查路径。";
                }
            }
        }
        if(missingGuestSignature(error))return "无法校验共享列表签名。"+advice;
        return (listing?"未能读取共享列表。":"未能打开共享目录。")+advice;
    }
}
