package com.classicfoo.email;

import java.io.*;
import java.net.*;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;

/** Bounded retry for a transient image GET only. Never retries permission or rate-limit errors. */
final class ImageDownload {
    static final class Temporary extends IOException {Temporary(String message){super(message);}}
    static boolean transientFailure(Exception e){return e instanceof Temporary||e instanceof SocketTimeoutException||e instanceof ConnectException||e instanceof UnknownHostException||e instanceof SocketException||e instanceof EOFException;}
    static <T> T fetch(Callable<T> attempt,BooleanSupplier cancelled)throws Exception{
        if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Image cancelled");
        try{return attempt.call();}catch(Exception e){
            if(!transientFailure(e)||cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw e;
            Thread.sleep(150);
            if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Image cancelled");
            return attempt.call();
        }
    }
    static boolean validPngDimensions(byte[] b){
        if(b.length<33)return false;int[] signature={137,80,78,71,13,10,26,10};for(int i=0;i<8;i++)if((b[i]&255)!=signature[i])return false;
        if(b[8]!=0||b[9]!=0||b[10]!=0||b[11]!=13||b[12]!='I'||b[13]!='H'||b[14]!='D'||b[15]!='R')return false;
        long w=0,h=0;for(int i=16;i<20;i++)w=(w<<8)|(b[i]&255);for(int i=20;i<24;i++)h=(h<<8)|(b[i]&255);
        return w>0&&h>0&&w<=20_000_000&&h<=20_000_000&&w*h<=20_000_000;
    }
}
