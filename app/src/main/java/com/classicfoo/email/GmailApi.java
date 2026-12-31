package com.classicfoo.email;
import org.json.*;
import android.text.Html;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

final class GmailApi {
    final TokenRecovery session;
    private final HistoryCache<JSONObject> metadataCache=new HistoryCache<>(240);
    private final HistoryCache<JSONObject> fullCache=new HistoryCache<>(6,120_000);
    private final HistoryCache<String> bodies=new HistoryCache<>(30,120_000);
    private static final String BASE="https://gmail.googleapis.com/gmail/v1/users/me/";
    GmailApi(String token){this.session=new TokenRecovery(token);}
    static final class ApiError extends IOException{final int code;ApiError(int code){super("Gmail request failed ("+code+")");this.code=code;}}
    static String enc(String s){try{return URLEncoder.encode(s,"UTF-8");}catch(java.io.UnsupportedEncodingException impossible){throw new AssertionError(impossible);}}
    JSONObject request(String method,String path,JSONObject data)throws Exception{
        String token=session.current();
        try{return requestOnce(method,path,data,token);}
        catch(ApiError error){
            // Only retry a definitive 401, never an ambiguous network failure or 5xx.
            if(error.code!=401)throw error;
            String refreshed;
            try{refreshed=session.recover(token);}
            catch(InterruptedException interrupted){throw interrupted;}
            catch(Exception renewalFailed){throw error;}
            if(refreshed==null)throw error;
            return requestOnce(method,path,data,refreshed);
        }
    }
    private JSONObject requestOnce(String method,String path,JSONObject data,String token)throws Exception{
        HttpURLConnection h=(HttpURLConnection)new URL(BASE+path).openConnection();
        h.setInstanceFollowRedirects(false);h.setConnectTimeout(15000);h.setReadTimeout(25000);h.setRequestMethod(method);h.setRequestProperty("Authorization","Bearer "+token);h.setRequestProperty("Accept","application/json");
        try{
            if(data!=null){h.setDoOutput(true);h.setRequestProperty("Content-Type","application/json");try(OutputStream os=h.getOutputStream()){os.write(data.toString().getBytes(StandardCharsets.UTF_8));}}
            int status=h.getResponseCode();if(status<200||status>=300)throw new ApiError(status);
            try(InputStream in=h.getInputStream()){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>24_000_000)throw new IOException("Message is too large to open");out.write(b,0,n);}String s=out.toString("UTF-8");return s.isEmpty()?new JSONObject():new JSONObject(s);}
        }finally{h.disconnect();}
    }
    String profile()throws Exception{return request("GET","profile",null).getString("emailAddress");}
    JSONObject thread(String id,boolean full)throws Exception{
        String path="threads/"+enc(id)+(full?"?format=full":"?format=metadata&metadataHeaders=From&metadataHeaders=To&metadataHeaders=Subject&metadataHeaders=Date&fields="+enc("id,historyId,snippet,messages(id,labelIds,internalDate,snippet,payload(headers))"));
        return request("GET",path,null);
    }
    JSONObject cachedFull(String id,String version){return fullCache.get(id,version);}
    static boolean smallThread(JSONObject t){
        long total=0;JSONArray messages=messages(t);
        for(int i=0;i<messages.length();i++){JSONObject m=messages.optJSONObject(i);if(m==null)return false;total+=m.optLong("sizeEstimate",750_001);if(total>550_000)return false;}
        return t.toString().length()<=750_000;
    }
    void cacheFull(JSONObject t){
        // Do not retain huge inline attachments or bodies in a memory-constrained phone.
        if(smallThread(t))fullCache.put(t.optString("id"),t.optString("historyId"),t);
    }
    List<String> prepareBodies(JSONObject t){
        JSONArray messages=messages(t);List<String> result=new ArrayList<>();
        for(int i=0;i<messages.length();i++){
            JSONObject m=messages.optJSONObject(i);if(m==null){result.add("");continue;}
            String id=m.optString("id"),version=m.optString("historyId",t.optString("historyId"));
            String body=bodies.get(id,version);
            if(body==null){body=body(m);if(body.length()<=128_000)bodies.put(id,version,body);}
            result.add(body);
        }
        return result;
    }
    void invalidate(String id){metadataCache.remove(id);fullCache.remove(id);}
    void seedMetadata(List<JSONObject> rows){
        for(JSONObject row:rows)metadataCache.put(row.optString("id"),row.optString("historyId"),row);
    }
    JSONObject metadata(JSONObject summary)throws Exception{
        String id=summary.getString("id"),version=summary.optString("historyId");
        JSONObject hit=metadataCache.get(id,version);if(hit!=null)return hit;
        JSONObject t=thread(id,false);
        if(t.optString("snippet").isEmpty()&&!summary.optString("snippet").isEmpty())t.put("snippet",summary.optString("snippet"));
        metadataCache.put(id,t.optString("historyId"),t);return t;
    }
    static final class Page{final List<JSONObject> threads;final String next;Page(List<JSONObject> t,String n){threads=t;next=n;}}
    Page list(String label,String query,String page,Consumer<List<JSONObject>> progress)throws Exception{
        String path="threads?maxResults=20&fields="+enc("nextPageToken,threads(id,historyId,snippet)")+
            ("TRASH".equals(label)?"&includeSpamTrash=true":"")+(label.isEmpty()?"":"&labelIds="+enc(label))+
            (query.isEmpty()?"":"&q="+enc(query))+(page.isEmpty()?"":"&pageToken="+enc(page));
        JSONObject o=request("GET",path,null);JSONArray a=o.optJSONArray("threads");List<JSONObject> rows=new ArrayList<>();
        if(a!=null){
            ExecutorService pool=Executors.newFixedThreadPool(6);
            try{
                List<Future<JSONObject>> futures=new ArrayList<>();
                for(int i=0;i<a.length();i++){JSONObject summary=a.getJSONObject(i);futures.add(pool.submit(()->metadata(summary)));}
                for(int i=0;i<futures.size();i++){
                    try{rows.add(futures.get(i).get());}
                    catch(ExecutionException e){Throwable t=e.getCause();if(t instanceof ApiError&&((ApiError)t).code==404)continue;if(t instanceof Exception)throw(Exception)t;throw e;}
                    // Keep server order while rendering the first few conversations before the full page.
                    if(progress!=null&&(i==0||((i+1)%5==0)))progress.accept(new ArrayList<>(rows));
                }
            }finally{pool.shutdownNow();}
        }
        return new Page(rows,o.optString("nextPageToken",""));
    }
    JSONObject modify(String id,String add,String remove)throws Exception{
        JSONObject o=new JSONObject();if(!add.isEmpty())o.put("addLabelIds",new JSONArray().put(add));if(!remove.isEmpty())o.put("removeLabelIds",new JSONArray().put(remove));
        JSONObject result=request("POST","threads/"+enc(id)+"/modify?fields="+enc("id,historyId,messages(id,labelIds)"),o);
        invalidate(id);return result;
    }
    // Apply confirmed Gmail labels to a copy, preserving the body and headers.
    // Never claim a new history ID if the response reveals newly added messages.
    static JSONObject withLabels(JSONObject old,JSONObject update)throws Exception{
        JSONObject copy=new JSONObject(old.toString());JSONArray before=messages(copy),after=messages(update);Map<String,JSONArray> labels=new HashMap<>();
        for(int i=0;i<after.length();i++){JSONObject m=after.optJSONObject(i);if(m!=null&&!m.optString("id").isEmpty()){JSONArray ids=m.optJSONArray("labelIds");labels.put(m.optString("id"),ids==null?new JSONArray():ids);}}
        boolean exact=before.length()==after.length();
        for(int i=0;i<before.length();i++){JSONObject m=before.optJSONObject(i);JSONArray ids=m==null?null:labels.get(m.optString("id"));if(ids!=null)m.put("labelIds",ids);else exact=false;}
        if(exact&&!update.optString("historyId").isEmpty())copy.put("historyId",update.optString("historyId"));
        else copy.remove("historyId");
        return copy;
    }
    void trash(String id,boolean restore)throws Exception{request("POST","threads/"+enc(id)+(restore?"/untrash":"/trash"),new JSONObject());invalidate(id);}
    JSONObject send(String raw,String threadId)throws Exception{
        JSONObject o=new JSONObject().put("raw",raw);if(!threadId.isEmpty())o.put("threadId",threadId);JSONObject result=request("POST","messages/send",o);if(!threadId.isEmpty())invalidate(threadId);return result;
    }
    static JSONArray messages(JSONObject thread){JSONArray a=thread.optJSONArray("messages");return a==null?new JSONArray():a;}
    static JSONObject last(JSONObject thread){JSONArray a=messages(thread);JSONObject x=a.optJSONObject(a.length()-1);return x==null?new JSONObject():x;}
    static String head(JSONObject msg,String key){JSONObject p=msg.optJSONObject("payload");JSONArray a=p==null?null:p.optJSONArray("headers");if(a!=null)for(int i=0;i<a.length();i++){JSONObject h=a.optJSONObject(i);if(h!=null&&key.equalsIgnoreCase(h.optString("name")))return h.optString("value");}return "";}
    static boolean label(JSONObject thread,String id){JSONArray a=messages(thread);for(int i=0;i<a.length();i++){JSONObject m=a.optJSONObject(i);JSONArray l=m==null?null:m.optJSONArray("labelIds");if(l!=null)for(int j=0;j<l.length();j++)if(id.equals(l.optString(j)))return true;}return false;}
    static String plain(String s){return Html.fromHtml(s,Html.FROM_HTML_MODE_LEGACY).toString().trim();}
    static String body(JSONObject msg){JSONObject p=msg.optJSONObject("payload");String plain=part(p,"text/plain");return !plain.isEmpty()?plain:plain(part(p,"text/html"));}
    static JSONObject findPart(JSONObject p,String mime){if(p==null)return null;if(mime.equalsIgnoreCase(p.optString("mimeType"))&&p.optString("filename").isEmpty())return p;JSONArray a=p.optJSONArray("parts");if(a!=null)for(int i=0;i<a.length();i++){JSONObject found=findPart(a.optJSONObject(i),mime);if(found!=null)return found;}return null;}
    static String part(JSONObject p,String mime){if(p==null)return "";if(mime.equalsIgnoreCase(p.optString("mimeType"))&&p.optString("filename").isEmpty()){
        JSONObject b=p.optJSONObject("body");String data=b==null?"":b.optString("data");if(!data.isEmpty())try{return new String(android.util.Base64.decode(data,android.util.Base64.URL_SAFE),StandardCharsets.UTF_8);}catch(IllegalArgumentException ignored){}
    }JSONArray a=p.optJSONArray("parts");if(a!=null)for(int i=0;i<a.length();i++){String v=part(a.optJSONObject(i),mime);if(!v.isEmpty())return v;}return "";}
    static void attachments(JSONObject p,List<JSONObject> out){if(p==null)return;JSONObject b=p.optJSONObject("body");if(!p.optString("filename").isEmpty()&&b!=null)out.add(p);JSONArray a=p.optJSONArray("parts");if(a!=null)for(int i=0;i<a.length();i++)attachments(a.optJSONObject(i),out);}
    byte[] attachment(String msg,JSONObject part)throws Exception{JSONObject b=part.getJSONObject("body");String data=b.optString("data");if(data.isEmpty()&&!b.optString("attachmentId").isEmpty())data=request("GET","messages/"+enc(msg)+"/attachments/"+enc(b.getString("attachmentId")),null).getString("data");return android.util.Base64.decode(data,android.util.Base64.URL_SAFE);}
}
