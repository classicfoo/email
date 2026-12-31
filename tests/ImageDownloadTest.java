package com.classicfoo.email;
import java.io.*;
import java.net.*;
import java.util.concurrent.atomic.AtomicInteger;
public final class ImageDownloadTest {
    static void check(boolean yes){if(!yes)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        AtomicInteger count=new AtomicInteger();String result=ImageDownload.fetch(()->{if(count.incrementAndGet()==1)throw new SocketTimeoutException();return "ok";},()->false);check(result.equals("ok")&&count.get()==2);
        count.set(0);try{ImageDownload.fetch(()->{count.incrementAndGet();throw new IOException("403");},()->false);throw new AssertionError();}catch(IOException expected){check(count.get()==1);}
        count.set(0);try{ImageDownload.fetch(()->{count.incrementAndGet();throw new ImageDownload.Temporary("503");},()->false);throw new AssertionError();}catch(IOException expected){check(count.get()==2);}
        count.set(0);try{ImageDownload.fetch(()->{count.incrementAndGet();return "bad";},()->true);throw new AssertionError();}catch(InterruptedIOException expected){check(count.get()==0);}
        byte[] png=new byte[33];byte[] head={(byte)137,80,78,71,13,10,26,10,0,0,0,13,'I','H','D','R',0,0,0,102,0,0,0,102};System.arraycopy(head,0,png,0,head.length);check(ImageDownload.validPngDimensions(png));png[16]=(byte)255;check(!ImageDownload.validPngDimensions(png));check(!ImageDownload.validPngDimensions(new byte[0]));
        System.out.println("ImageDownloadTest passed");
    }
}
