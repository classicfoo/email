package com.classicfoo.email;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** A small, encrypted, device-only inbox preview. No tokens or message bodies. */
final class InboxSnapshot {
    private static final String ALIAS="mail-inbox-preview-v1";
    private static final int MAX=512_000;
    private static final long TTL=24*60*60*1000L;
    private final AtomicFile file;
    InboxSnapshot(Context ctx){file=new AtomicFile(new File(ctx.getNoBackupFilesDir(),"inbox-preview-v1.enc"));}
    private static javax.crypto.SecretKey key(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (javax.crypto.SecretKey)ks.getKey(ALIAS,null);
        if(!create)return null;
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return g.generateKey();
    }
    synchronized List<JSONObject> load(String email){
        try{
            if(!file.getBaseFile().exists()||file.getBaseFile().length()>MAX+64)return Collections.emptyList();
            byte[] all=file.readFully();if(all.length<29||all[0]!=1)return Collections.emptyList();
            javax.crypto.SecretKey k=key(false);if(k==null)return Collections.emptyList();
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE,k,new GCMParameterSpec(128,Arrays.copyOfRange(all,1,13)));
            JSONObject result=new JSONObject(new String(c.doFinal(all,13,all.length-13),StandardCharsets.UTF_8));
            long age=System.currentTimeMillis()-result.getLong("saved");
            if(!email.equalsIgnoreCase(result.getString("account"))||age<0||age>TTL){file.delete();return Collections.emptyList();}
            JSONArray a=result.getJSONArray("rows");List<JSONObject> rows=new ArrayList<>();
            for(int i=0;i<a.length()&&i<20;i++)rows.add(a.getJSONObject(i));
            return rows;
        }catch(Exception ignored){return Collections.emptyList();}
    }
    synchronized void save(String email,List<JSONObject> rows){
        FileOutputStream out=null;
        try{
            JSONArray a=new JSONArray();
            for(int i=0;i<rows.size()&&i<20;i++)a.put(rows.get(i));
            byte[] data=new JSONObject().put("account",email).put("saved",System.currentTimeMillis()).put("rows",a).toString().getBytes(StandardCharsets.UTF_8);
            if(data.length>MAX)return;
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));
            if(c.getIV().length!=12)return;
            byte[] encrypted=c.doFinal(data);
            out=file.startWrite();out.write(1);out.write(c.getIV());out.write(encrypted);file.finishWrite(out);out=null;
        }catch(Exception ignored){if(out!=null)file.failWrite(out);}
    }
    synchronized void clear(){file.delete();}
}
