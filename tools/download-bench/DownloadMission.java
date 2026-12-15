// Host-only adapter for the unmodified upstream NewPipe DownloadRunnable.
package us.shandian.giga.get;
import java.io.*;
import java.net.*;
import org.schabi.newpipe.streams.io.SharpStream;
public class DownloadMission {
    static final int ERROR_HTTP_FORBIDDEN=403, ERROR_NOTHING=0, BLOCK_SIZE=524288, BUFFER_SIZE=65536;
    static class Block { int position,done; }
    static class HttpError extends IOException { int statusCode; HttpError(int c){statusCode=c;} }
    volatile int errCode;
    volatile boolean running=true;
    int maxRetry,current,next;
    long length;
    long[] offsets={0};
    String url,output;
    final DownloadMission storage=this;
    SharpStream getStream() throws IOException {return new SharpStream(output);}
    synchronized Block acquireBlock(){
        if ((long)next*BLOCK_SIZE>=length)return null;
        Block b=new Block(); b.position=next++;return b;
    }
    void notifyError(Exception e){errCode=1;}
    void doRecover(int e){errCode=e;}
    void notifyProgress(long bytes){}
    void notifyFinished(){}
    void releaseBlock(int id,int offset){}
    HttpURLConnection openConnection(boolean head,long start,long end)throws IOException{
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setRequestProperty("Range","bytes="+start+"-"+end);
        c.setRequestProperty("Accept","*/*");
        c.setRequestProperty("Accept-Encoding","*");
        return c;
    }
    void establishConnection(int id,HttpURLConnection c)throws IOException{c.connect();}
    public static void main(String[] args)throws Exception{
        DownloadMission m=new DownloadMission();
        m.url=args[0];m.output=args[1];m.length=Long.parseLong(args[2]);
        Thread[] workers=new Thread[3];
        for(int i=0;i<3;i++){workers[i]=new DownloadRunnable(m,i+1);workers[i].start();}
        for(Thread w:workers)w.join();
        if(m.errCode!=0)throw new IOException("transfer failed");
    }
}
