package com.classicfoo.email;
import org.json.*;
import android.text.Html;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

final class GmailApi {
    final String token;
    private static final String BASE="https://gmail.googleapis.com/gmail/v1/users/me/";
    GmailApi(String token){this.token=token;}
    static final class ApiError extends IOException{final int code;ApiError(int code){super("Gmail request failed ("+code+")");this.code=code;}}
    static String enc(String s){try{return URLEncoder.encode(s,"UTF-8");}catch(java.io.UnsupportedEncodingException impossible){throw new AssertionError(impossible);}}
    JSONObject request(String method,String path,JSONObject data)throws Exception{
        HttpURLConnection h=(HttpURLConnection)new URL(BASE+path).openConnection();
        h.setInstanceFollowRedirects(false);h.setConnectTimeout(15000);h.setReadTimeout(25000);h.setRequestMethod(method);h.setRequestProperty("Authorization","Bearer "+token);h.setRequestProperty("Accept","application/json");
        try{
            if(data!=null){h.setDoOutput(true);h.setRequestProperty("Content-Type","application/json");try(OutputStream os=h.getOutputStream()){os.write(data.toString().getBytes(StandardCharsets.UTF_8));}}
            int status=h.getResponseCode();if(status<200||status>=300)throw new ApiError(status);
            try(InputStream in=h.getInputStream()){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>24_000_000)throw new IOException("Message is too large to open");out.write(b,0,n);}String s=out.toString("UTF-8");return s.isEmpty()?new JSONObject():new JSONObject(s);}
        }finally{h.disconnect();}
    }
    String profile()throws Exception{return request("GET","profile",null).getString("emailAddress");}
    JSONObject thread(String id,boolean full)throws Exception{return request("GET","threads/"+enc(id)+(full?"?format=full":"?format=metadata&metadataHeaders=From&metadataHeaders=Subject&metadataHeaders=Date"),null);}
    static final class Page{final List<JSONObject> threads;final String next;Page(List<JSONObject> t,String n){threads=t;next=n;}}
    Page list(String label,String query,String page)throws Exception{
        String path="threads?maxResults=20"+("TRASH".equals(label)?"&includeSpamTrash=true":"")+(label.isEmpty()?"":"&labelIds="+enc(label))+(query.isEmpty()?"":"&q="+enc(query))+(page.isEmpty()?"":"&pageToken="+enc(page));
        JSONObject o=request("GET",path,null);JSONArray a=o.optJSONArray("threads");List<JSONObject> rows=new ArrayList<>();
        if(a!=null){ExecutorService pool=Executors.newFixedThreadPool(4);try{List<Future<JSONObject>> futures=new ArrayList<>();for(int i=0;i<a.length();i++){String id=a.getJSONObject(i).getString("id");futures.add(pool.submit(()->thread(id,false)));}for(Future<JSONObject> f:futures)try{rows.add(f.get());}catch(ExecutionException e){Throwable t=e.getCause();if(t instanceof ApiError&&((ApiError)t).code==404)continue;if(t instanceof Exception)throw(Exception)t;throw e;}}finally{pool.shutdownNow();}}
        return new Page(rows,o.optString("nextPageToken",""));
    }
    void modify(String id,String add,String remove)throws Exception{
        JSONObject o=new JSONObject();if(!add.isEmpty())o.put("addLabelIds",new JSONArray().put(add));if(!remove.isEmpty())o.put("removeLabelIds",new JSONArray().put(remove));request("POST","threads/"+enc(id)+"/modify",o);
    }
    void trash(String id,boolean restore)throws Exception{request("POST","threads/"+enc(id)+(restore?"/untrash":"/trash"),new JSONObject());}
    JSONObject send(String raw,String threadId)throws Exception{
        JSONObject o=new JSONObject().put("raw",raw);if(!threadId.isEmpty())o.put("threadId",threadId);return request("POST","messages/send",o);
    }
    static JSONArray messages(JSONObject thread){JSONArray a=thread.optJSONArray("messages");return a==null?new JSONArray():a;}
    static JSONObject last(JSONObject thread){JSONArray a=messages(thread);JSONObject x=a.optJSONObject(a.length()-1);return x==null?new JSONObject():x;}
    static String head(JSONObject msg,String key){JSONObject p=msg.optJSONObject("payload");JSONArray a=p==null?null:p.optJSONArray("headers");if(a!=null)for(int i=0;i<a.length();i++){JSONObject h=a.optJSONObject(i);if(h!=null&&key.equalsIgnoreCase(h.optString("name")))return h.optString("value");}return "";}
    static boolean label(JSONObject thread,String id){JSONArray a=messages(thread);for(int i=0;i<a.length();i++){JSONObject m=a.optJSONObject(i);JSONArray l=m==null?null:m.optJSONArray("labelIds");if(l!=null)for(int j=0;j<l.length();j++)if(id.equals(l.optString(j)))return true;}return false;}
    static String plain(String s){return Html.fromHtml(s,Html.FROM_HTML_MODE_LEGACY).toString().trim();}
    static String body(JSONObject msg){JSONObject p=msg.optJSONObject("payload");String plain=part(p,"text/plain");return !plain.isEmpty()?plain:plain(part(p,"text/html"));}
    static String part(JSONObject p,String mime){if(p==null)return "";if(mime.equalsIgnoreCase(p.optString("mimeType"))&&p.optString("filename").isEmpty()){
        JSONObject b=p.optJSONObject("body");String data=b==null?"":b.optString("data");if(!data.isEmpty())try{return new String(android.util.Base64.decode(data,android.util.Base64.URL_SAFE),StandardCharsets.UTF_8);}catch(IllegalArgumentException ignored){}
    }JSONArray a=p.optJSONArray("parts");if(a!=null)for(int i=0;i<a.length();i++){String v=part(a.optJSONObject(i),mime);if(!v.isEmpty())return v;}return "";}
    static void attachments(JSONObject p,List<JSONObject> out){if(p==null)return;JSONObject b=p.optJSONObject("body");if(!p.optString("filename").isEmpty()&&b!=null)out.add(p);JSONArray a=p.optJSONArray("parts");if(a!=null)for(int i=0;i<a.length();i++)attachments(a.optJSONObject(i),out);}
    byte[] attachment(String msg,JSONObject part)throws Exception{JSONObject b=part.getJSONObject("body");String data=b.optString("data");if(data.isEmpty()&&!b.optString("attachmentId").isEmpty())data=request("GET","messages/"+enc(msg)+"/attachments/"+enc(b.getString("attachmentId")),null).getString("data");return android.util.Base64.decode(data,android.util.Base64.URL_SAFE);}
}
