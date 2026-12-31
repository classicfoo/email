package com.classicfoo.email;

import java.net.URI;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.jsoup.safety.*;

/** Normalize untrusted email markup without executing it. All image URLs become local handles. */
final class HtmlMail {
    static final String PAGE_CSS="body{margin:0;background:#fafafa;color:#202020;font:16px Arial,sans-serif;overflow-wrap:break-word} .mail-subject{padding:16px 16px 4px;font-size:23px;font-weight:700;margin:0} .mail-header{padding:14px 16px 10px;font-size:15px} .mail-date{color:#777;font-size:12px;margin-top:4px} .mail-content{padding:0 16px 12px;max-width:100%;box-sizing:border-box;overflow-x:auto} .mail-content img{max-width:100%!important;height:auto} .mail-content table{max-width:100%} .mail-canvas-viewport{width:100%;box-sizing:border-box;padding:0 8px 12px;overflow-x:auto} .mail-designed{overflow-wrap:normal;word-break:normal} .mail-long-token{overflow-wrap:anywhere!important} .mail-plain{white-space:pre-wrap;line-height:1.45;padding:0 16px 16px} .mail-file{display:block;margin:8px 16px;padding:12px;border:1px solid #ddd;border-radius:5px;color:#202020;text-decoration:none} .mail-divider{border:0;border-top:1px solid #e1e1e1;margin:12px 0} a{color:#1756a9}";
    static final String ORIGIN="https://mail-render.invalid/";
    private static final Safelist SAFE=Safelist.relaxed()
        .addTags("article","section","header","footer","main","font","center","s","strike","u","hr","wbr","col","colgroup","caption","thead","tbody","tfoot","pre","address","small","sup","sub","figure","figcaption","mark","ins","del")
        .addAttributes(":all","style","class","id","dir","lang","align","valign","width","height","bgcolor","color","role","title","background")
        .addAttributes("table","cellpadding","cellspacing","border","summary")
        .addAttributes("td","colspan","rowspan","nowrap").addAttributes("th","colspan","rowspan","scope")
        .addAttributes("font","face","size","color").addAttributes("img","alt","width","height")
        .addProtocols("a","href","http","https","mailto").removeProtocols("a","href","ftp");
    static String escape(String s){return Entities.escape(s==null?"":s);}
    static String external(String value){try{
        URI u=new URI(value.trim());String scheme=u.getScheme();
        if(scheme==null)return "";scheme=scheme.toLowerCase(Locale.ROOT);
        if(scheme.equals("mailto"))return u.toString();
        if((scheme.equals("http")||scheme.equals("https"))&&u.getHost()!=null&&u.getUserInfo()==null&&!u.getHost().equalsIgnoreCase("mail-render.invalid"))return u.toString();
    }catch(Exception ignored){}return "";}
    static String imageScheme(String value){
        if(value==null)return "";String s=value.trim();if(s.startsWith("//"))s="https:"+s;
        String lower=s.toLowerCase(Locale.ROOT);
        if(lower.startsWith("cid:")||lower.startsWith("data:image/"))return s;
        String url=external(s);if(url.toLowerCase(Locale.ROOT).startsWith("https://"))return url;
        if(url.toLowerCase(Locale.ROOT).startsWith("http://"))return "https://"+url.substring(7);
        return "";
    }
    private static final Pattern CSS_URL=Pattern.compile("(?i)url\\(\\s*(?:\"([^\"]*)\"|'([^']*)'|([^)]*?))\\s*\\)");
    static String mapCssImages(String css,Function<String,String> image){Matcher m=CSS_URL.matcher(css);StringBuffer out=new StringBuffer();while(m.find()){
        String source=imageScheme(m.group(1)!=null?m.group(1):m.group(2)!=null?m.group(2):m.group(3));String mapped=source.isEmpty()?"":image.apply(source);
        m.appendReplacement(out,Matcher.quoteReplacement(mapped.isEmpty()?"none":"url('"+mapped+"')"));}m.appendTail(out);return out.toString();}
    // A fixed-width newsletter/invoice is a designed canvas. Scaling it preserves
    // its auto-sized columns, unlike forcing every table cell to fit independently.
    private static final Pattern FIXED=Pattern.compile("(?i)(?:^|;)\\s*(?:width|min-width)\\s*:\\s*(\\d+(?:\\.\\d+)?)px\\b");
    private static final Pattern LONG_TOKEN=Pattern.compile("\\S{45,}");
    private static final Pattern CSS_FIXED=Pattern.compile("(?i)(?:^|[;{])\\s*(?:width|min-width)\\s*:\\s*(\\d+(?:\\.\\d+)?)px\\b");
    static double fixedWidth(Element element){
        double max=0;String attr=element.attr("width").trim();
        if(attr.matches("(?i)\\d+(?:\\.\\d+)?(?:px)?"))try{max=Double.parseDouble(attr.replaceAll("(?i)px$",""));}catch(Exception ignored){}
        Matcher m=FIXED.matcher(element.attr("style"));while(m.find())try{max=Math.max(max,Double.parseDouble(m.group(1)));}catch(Exception ignored){}
        return max;
    }
    static int designWidth(Document doc){
        int width=0;
        for(Element el:doc.select("table,td,div,center,section,article")){
            double n=fixedWidth(el);if(n>=480&&n<=1200)width=Math.max(width,(int)Math.ceil(n));
        }
        // Some senders set their wrapper width only via a stylesheet.
        if(width==0)for(Element style:doc.select("style")){
            Matcher m=CSS_FIXED.matcher(style.data());while(m.find())try{double n=Double.parseDouble(m.group(1));if(n>=480&&n<=1200)width=Math.max(width,(int)Math.ceil(n));}catch(Exception ignored){}
        }
        return width;
    }
    static void wrapLongTokens(Element wrapper){
        for(Element el:wrapper.getAllElements())for(TextNode t:el.textNodes())if(LONG_TOKEN.matcher(t.getWholeText()).find()){el.addClass("mail-long-token");break;}
    }
    static void fitFlexibleMarkup(Element wrapper){
        // Flexible messages remain at normal reading size. Do not shrink short price
        // cells to one-character widths; automatic table sizing remains enabled.
        for(Element el:wrapper.select("div,section,article,header,footer,main,center,table,td,th,col,colgroup,p,blockquote,pre,img,figure")){
            String tag=el.normalName(),style=el.attr("style");
            style+=";box-sizing:border-box!important;min-width:0!important;max-width:100%!important";
            if(tag.equals("img"))style+=";height:auto!important";
            if(tag.equals("table"))style+=";table-layout:auto!important";
            el.attr("style",style);
        }
        wrapper.attr("style",wrapper.attr("style")+";width:100%!important;max-width:100%!important;min-width:0!important;box-sizing:border-box!important;overflow-wrap:break-word!important");
        wrapLongTokens(wrapper);
    }
    static void fitDesignedMarkup(Element wrapper){
        // Keep the sender's widths, column proportions and intrinsic cell sizing;
        // only clamp nested fixed containers to their parent (no forced cell widths).
        for(Element el:wrapper.select("table,div,section,article,center,td,th,header,footer")){
            if(el==wrapper)continue;
            String style=el.attr("style")+";box-sizing:border-box!important;min-width:0!important;max-width:100%!important";
            if(el.normalName().equals("table"))style+=";table-layout:auto!important";
            el.attr("style",style);
        }
        wrapLongTokens(wrapper);
    }
    static String scaleCss(String scope,int design){
        StringBuilder css=new StringBuilder("#").append(scope).append("{zoom:1!important;}");
        // CSS zoom affects layout as well as paint. Use conservative 8px viewport
        // buckets for old Android WebViews without modern typed CSS arithmetic.
        // Leave a small design-space allowance for nested table borders and cell
        // padding, which CSS auto-layout can add beyond a declared width.
        for(int bound=design+16;bound>=192;bound-=8){
            double factor=Math.min(1.0,Math.max(0.1,(bound-16-7.0)/(design+32.0)));
            css.append("@media(max-width:").append(bound).append("px){#").append(scope).append("{zoom:").append(String.format(Locale.ROOT,"%.5f",factor)).append("!important;}}");
        }
        return css.toString();
    }
    static String fitCss(String scope){
        return "@media(max-width:680px){#"+scope+"{margin-left:0!important;margin-right:0!important;padding-left:12px!important;padding-right:12px!important}"
            +"#"+scope+" table{table-layout:auto!important;max-width:100%!important;min-width:0!important}"
            +"#"+scope+" pre{white-space:pre-wrap!important;overflow-wrap:anywhere!important}"
            +"#"+scope+" img{max-width:100%!important;height:auto!important}}";
    }
    static String render(String raw,String scope,Function<String,String> image){
        Document doc=Jsoup.parse(raw);doc.outputSettings().prettyPrint(false);int design=designWidth(doc);
        StringBuilder styles=new StringBuilder();
        for(Element style:doc.select("style")){String css=style.data();if(css.length()<=120_000)styles.append(scopeCss(mapCssImages(css,image),"#"+scope,design>0));}
        doc.select("script,style,iframe,frame,object,embed,applet,form,input,button,meta,base,link,video,audio,svg,math,template,noscript").remove();
        for(Element img:doc.select("img")){
            String src=imageScheme(img.attr("src"));
            if(src.isEmpty()){String set=img.attr("srcset").trim();if(!set.isEmpty())src=imageScheme(set.split("\\s+",2)[0]);}
            String mapped=src.isEmpty()?"":image.apply(src);img.removeAttr("srcset");img.removeAttr("loading");
            if(mapped.isEmpty())img.removeAttr("src");else img.attr("src",mapped);
        }
        for(Element e:doc.select("[style]"))e.attr("style",mapCssImages(e.attr("style"),image));
        for(Element e:doc.select("[background]")){String src=imageScheme(e.attr("background"));String mapped=src.isEmpty()?"":image.apply(src);if(mapped.isEmpty())e.removeAttr("background");else e.attr("background",mapped);}
        for(Element a:doc.select("a[href]")){String href=external(a.attr("href"));if(href.isEmpty())a.removeAttr("href");else a.attr("href",href);}
        String bodyStyle=doc.body().attr("style");String bg=doc.body().attr("bgcolor");String background=doc.body().attr("background");if(background.startsWith(ORIGIN+"image/"))bodyStyle+=";background-image:url('"+background+"')";if(!bg.isEmpty()&&bg.matches("#[a-fA-F0-9]{3,8}|[a-zA-Z]{1,24}"))bodyStyle+=";background-color:"+bg;
        Document safe=new Cleaner(SAFE).clean(doc);safe.outputSettings().prettyPrint(false);
        Element wrapper=new Element("div").attr("id",scope).attr("class","mail-content");if(!bodyStyle.isEmpty())wrapper.attr("style",bodyStyle);
        wrapper.html(safe.body().html());
        if(design>0){
            wrapper.addClass("mail-designed");wrapper.attr("style",wrapper.attr("style")+";width:"+design+"px!important;min-width:"+design+"px!important;max-width:"+design+"px!important;margin:0 auto!important;padding:0!important;overflow:visible!important;box-sizing:border-box!important;overflow-wrap:normal!important;word-break:normal!important;-webkit-text-size-adjust:none!important");
            // Keep original table columns and padding; only long unbroken tokens may wrap.
            fitDesignedMarkup(wrapper);Element viewport=new Element("div").addClass("mail-canvas-viewport");viewport.appendChild(wrapper);
            return "<style>"+styles.toString().replace("</","<\\/")+scaleCss(scope,design)+"</style>"+viewport.outerHtml();
        }
        fitFlexibleMarkup(wrapper);
        return "<style>"+styles.toString().replace("</","<\\/")+fitCss(scope)+"</style>"+wrapper.outerHtml();
    }
    static String scopeCss(String raw,String scope){return scopeCss(raw,scope,false);}
    static String scopeCss(String raw,String scope,boolean desktop){
        String css=raw.replaceAll("(?s)/\\*.*?\\*/","");StringBuilder out=new StringBuilder();int at=0;
        while(at<css.length()){
            int start=css.indexOf('{',at);if(start<0)break;String sel=css.substring(at,start).trim();
            int semi=sel.lastIndexOf(';');if(semi>=0)sel=sel.substring(semi+1).trim();
            int end=start+1,depth=1;char quote=0;boolean escaped=false;
            for(;end<css.length()&&depth>0;end++){char c=css.charAt(end);if(escaped){escaped=false;continue;}if(c=='\\'){escaped=true;continue;}
                if(quote!=0){if(c==quote)quote=0;continue;}if(c=='\''||c=='"'){quote=c;continue;}if(c=='{')depth++;else if(c=='}')depth--;}
            if(depth!=0)break;String body=css.substring(start+1,end-1);at=end;
            String lower=sel.toLowerCase(Locale.ROOT);
            if(lower.startsWith("@media ")||lower.startsWith("@supports ")){
                // A scaled desktop canvas should use the sender's desktop styles instead
                // of phone-width rules that stack or collapse its designed columns.
                if(!(desktop&&lower.startsWith("@media")&&(lower.contains("max-width")||lower.contains("min-width")||lower.contains("max-device-width")||lower.contains("min-device-width"))))out.append(sel).append('{').append(scopeCss(body,scope,desktop)).append('}');
            }
            else if(!sel.startsWith("@")&&!sel.isEmpty()){
                StringBuilder selectors=new StringBuilder();
                for(String term:sel.split(",")){
                    term=term.trim();if(term.isEmpty())continue;if(selectors.length()>0)selectors.append(',');
                    if(term.matches("(?i)^(html|body|:root)(?:\\b|(?=[ .#:\\[])).*"))term=term.replaceFirst("(?i)^(html|body|:root)",scope).replaceFirst("(?i)^"+scope+"\\s+body\\b",scope);
                    else term=scope+" "+term;
                    selectors.append(term);
                }
                if(selectors.length()>0)out.append(selectors).append('{').append(body).append('}');
            }
        }
        return out.toString();
    }
}
