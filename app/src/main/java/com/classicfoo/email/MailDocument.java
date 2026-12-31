package com.classicfoo.email;

import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.*;
import android.graphics.BitmapFactory;
import android.webkit.WebResourceResponse;
import android.util.Base64;

/** One isolated document per conversation. No scripts, cookies, or unmediated network loads. */
final class MailDocument {
    private static final int MAX_IMAGE=6_000_000,MAX_TOTAL=32_000_000,MAX_IMAGES=80;
    final String html;final Map<String,ImageRef> images;final Map<String,AttachmentRef> attachments;
    final AtomicInteger downloaded=new AtomicInteger();volatile boolean closed;
    final ConcurrentHashMap<String,FutureTask<ImageBytes>> imageCache=new ConcurrentHashMap<>();
    static final class ImageBytes{final String mime;final byte[] data;ImageBytes(String m,byte[] d){mime=m;data=d;}}
    static class AttachmentRef {final String msg;final JSONObject part;AttachmentRef(String m,JSONObject p){msg=m;part=p;}}
    static final class ImageRef {final String source;final String message;final JSONObject mime;ImageRef(String s,String m,JSONObject p){source=s;message=m;mime=p;}}
    MailDocument(String html,Map<String,ImageRef> images,Map<String,AttachmentRef> attachments){this.html=html;this.images=Collections.unmodifiableMap(images);this.attachments=Collections.unmodifiableMap(attachments);}
    static String contentId(String s){s=s.trim();if(s.startsWith("<")&&s.endsWith(">"))s=s.substring(1,s.length()-1);return s;}
    static String partHeader(JSONObject p,String name){JSONArray headers=p.optJSONArray("headers");if(headers!=null)for(int i=0;i<headers.length();i++){JSONObject h=headers.optJSONObject(i);if(h!=null&&name.equalsIgnoreCase(h.optString("name")))return h.optString("value");}return "";}
    static JSONObject cid(JSONObject p,String id){if(p==null)return null;
        if(p.optString("mimeType").startsWith("image/")&&contentId(partHeader(p,"Content-ID")).equals(id))return p;
        JSONArray a=p.optJSONArray("parts");if(a!=null)for(int i=0;i<a.length();i++){JSONObject result=cid(a.optJSONObject(i),id);if(result!=null)return result;}return null;
    }
    static MailDocument build(GmailApi api,JSONObject thread,List<String> plain){
        Map<String,ImageRef> images=new LinkedHashMap<>();Map<String,String> imageKeys=new HashMap<>();Map<String,AttachmentRef> files=new LinkedHashMap<>();
        StringBuilder out=new StringBuilder("<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width, initial-scale=1'><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; img-src https://mail-render.invalid; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-src 'none'\"><style>"+HtmlMail.PAGE_CSS+"</style></head><body>");
        String subject=GmailApi.head(GmailApi.last(thread),"Subject");out.append("<h1 class='mail-subject'>").append(HtmlMail.escape(subject.isEmpty()?"(No subject)":subject)).append("</h1>");
        JSONArray messages=GmailApi.messages(thread);
        for(int i=0;i<messages.length();i++){
            JSONObject m=messages.optJSONObject(i);if(m==null)continue;String msg=m.optString("id");JSONObject payload=m.optJSONObject("payload");
            out.append("<div class='mail-header'><b>").append(HtmlMail.escape(GmailApi.head(m,"From"))).append("</b><div class='mail-date'>").append(HtmlMail.escape(GmailApi.head(m,"Date"))).append("</div></div>");
            String rich=GmailApi.part(payload,"text/html");
            if(rich.isEmpty()){
                JSONObject part=GmailApi.findPart(payload,"text/html");if(part!=null&&part.optJSONObject("body")!=null&&part.optJSONObject("body").optInt("size",0)<=2_000_000&&!part.optJSONObject("body").optString("attachmentId").isEmpty())try{rich=new String(api.attachment(msg,part),java.nio.charset.StandardCharsets.UTF_8);}catch(Exception ignored){}
            }
            if(!rich.isEmpty()&&rich.length()<=2_000_000){try{
                out.append(HtmlMail.render(rich,"mail-msg-"+i,source->{
                    String dedup=msg+"\n"+source;String existing=imageKeys.get(dedup);if(existing!=null)return existing;if(images.size()>=MAX_IMAGES)return "";
                    JSONObject part=null;if(source.toLowerCase(Locale.ROOT).startsWith("cid:")){try{part=cid(payload,contentId(URLDecoder.decode(source.substring(4).replace("+","%2B"),"UTF-8")));}catch(Exception ignored){}if(part==null)return "";}
                    String key=HtmlMail.ORIGIN+"image/"+images.size();images.put(key,new ImageRef(source,msg,part));imageKeys.put(dedup,key);return key;
                }));
            }catch(Exception e){out.append("<div class='mail-plain'>").append(HtmlMail.escape(i<plain.size()?plain.get(i):"")).append("</div>");}}
            else out.append("<div class='mail-plain'>").append(HtmlMail.escape(i<plain.size()?plain.get(i):"")).append("</div>");
            List<JSONObject> parts=new ArrayList<>();GmailApi.attachments(payload,parts);for(JSONObject part:parts){String key=HtmlMail.ORIGIN+"attachment/"+files.size();files.put(key,new AttachmentRef(msg,part));out.append("<a class='mail-file' href='").append(key).append("'>Save ").append(HtmlMail.escape(part.optString("filename","Attachment"))).append("</a>");}
            out.append("<hr class='mail-divider'>");
        }
        return new MailDocument(out.append("</body></html>").toString(),images,files);
    }
    static WebResourceResponse blocked(){return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));}
    WebResourceResponse resource(String url,GmailApi api){
        ImageRef ref=images.get(url);if(ref==null||closed)return blocked();
        // Both desktop and mobile markup can reference the same logo. Share the
        // download/decode result and give each WebView request its own stream.
        FutureTask<ImageBytes> created=new FutureTask<>(()->loadImage(ref,api));
        FutureTask<ImageBytes> work=imageCache.putIfAbsent(url,created);if(work==null){work=created;created.run();}
        try{ImageBytes result=work.get();if(closed||result==null)return blocked();return new WebResourceResponse(result.mime,null,new ByteArrayInputStream(result.data));}
        catch(InterruptedException e){Thread.currentThread().interrupt();return blocked();}catch(Exception ignored){return blocked();}
    }
    ImageBytes loadImage(ImageRef ref,GmailApi api)throws Exception{
        if(closed||downloaded.get()>=MAX_TOTAL)return null;byte[] data;
        if(ref.mime!=null){JSONObject body=ref.mime.optJSONObject("body");if(body==null||body.optLong("size",MAX_IMAGE+1)>MAX_IMAGE)return null;data=api.attachment(ref.message,ref.mime);}
        else if(ref.source.toLowerCase(Locale.ROOT).startsWith("data:image/")){int comma=ref.source.indexOf(',');if(comma<0||!ref.source.substring(0,comma).toLowerCase(Locale.ROOT).endsWith(";base64")||ref.source.length()-comma>MAX_IMAGE*2)return null;data=Base64.decode(ref.source.substring(comma+1),Base64.DEFAULT);}
        else data=ImageDownload.fetch(()->remote(ref.source),()->closed);
        if(closed||data.length==0||data.length>MAX_IMAGE||downloaded.addAndGet(data.length)>MAX_TOTAL)return null;
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(data,0,data.length,o);
        String mime=o.outMimeType;
        if(mime==null||!mime.startsWith("image/")||o.outWidth<=0||o.outHeight<=0||(long)o.outWidth*o.outHeight>20_000_000){
            // Some platform decoders do not report bounds for indexed-colour PNGs.
            // A validated PNG header and hard dimension/byte limits still let the
            // isolated browser decoder try the original bytes.
            if(!ImageDownload.validPngDimensions(data))return null;mime="image/png";
        }
        return new ImageBytes(mime,data);
    }
    static boolean publicHost(String host)throws Exception{
        if(host==null||host.isEmpty()||host.equalsIgnoreCase("localhost")||host.endsWith(".local")||host.endsWith(".localhost"))return false;
        for(InetAddress address:InetAddress.getAllByName(host)){
            if(address.isAnyLocalAddress()||address.isLoopbackAddress()||address.isLinkLocalAddress()||address.isSiteLocalAddress()||address.isMulticastAddress())return false;
            byte[] b=address.getAddress();if(b.length==16&&(b[0]&0xfe)==0xfc)return false;
            if(b.length==4&&((b[0]&255)==0||(b[0]&255)==100&&(b[1]&0xc0)==64||(b[0]&255)>=224))return false;
        }return true;
    }
    byte[] remote(String source)throws Exception{
        URL url=new URL(source);for(int redirects=0;redirects<=4;redirects++){
            if(closed||!url.getProtocol().equalsIgnoreCase("https")||url.getUserInfo()!=null||!publicHost(url.getHost()))throw new IOException("Blocked image location");
            javax.net.ssl.HttpsURLConnection c=(javax.net.ssl.HttpsURLConnection)url.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(7000);c.setReadTimeout(10000);c.setUseCaches(false);c.setRequestProperty("Cookie","");c.setRequestProperty("Accept","image/*");c.setRequestProperty("User-Agent","Mail Image Loader");
            try{int status=c.getResponseCode();if(status>=300&&status<400){String next=c.getHeaderField("Location");if(next==null)throw new IOException();url=new URL(url,next);continue;}
                if(status==408||status>=500&&status<=599)throw new ImageDownload.Temporary("Image server temporarily unavailable");
                if(status!=200||c.getContentLengthLong()>MAX_IMAGE)throw new IOException();try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1){if(closed||out.size()+n>MAX_IMAGE)throw new IOException();out.write(buffer,0,n);}return out.toByteArray();}
            }finally{c.disconnect();}
        }throw new IOException("Too many redirects");
    }
}
