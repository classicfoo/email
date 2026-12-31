package com.classicfoo.email;

import java.util.*;
public final class HtmlMailTest {
    static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
    public static void main(String[] args){
        List<String> images=new ArrayList<>();String html=HtmlMail.render("<html><head><style>body{margin:0}.x{color:red}@media (max-width:600px){.x{width:100%}}</style><script>alert(1)</script></head><body style='background:#fff'><table cellpadding='8'><tr><td class='x'><a href='https://example.com'>Visit</a><img src='cid:abc' width='200' onerror='alert(1)'><img src='https://example.com/a.png'><img src='http://example.com/b.png'><img src='file:///etc/passwd'><a href='javascript:alert(1)'>bad</a><iframe src='https://bad.test'></iframe></td></tr></table></body></html>","mail-msg-0",source->{images.add(source);return HtmlMail.ORIGIN+"image/"+(images.size()-1);});
        check(images.equals(Arrays.asList("cid:abc","https://example.com/a.png","https://example.com/b.png")),"image routing "+images);
        check(html.contains("<table")&&html.contains("cellpadding=\"8\"")&&html.contains("width=\"200\"")&&html.contains("https://example.com"),"formatting lost "+html);
        check(html.contains("#mail-msg-0 .x")&&html.contains("@media")&&html.contains("#mail-msg-0{margin:0}"),"CSS scope "+html);
        check(!html.contains("onerror")&&!html.contains("javascript:")&&!html.contains("iframe")&&!html.contains("file:///"),"unsafe markup "+html);
        check(HtmlMail.external("https://mail-render.invalid/attachment/0").isEmpty(),"internal link spoof");
        check(HtmlMail.external("https://user:pass@example.com/").isEmpty(),"URL credentials");
        check(HtmlMail.imageScheme("data:image/png;base64,AAAA").startsWith("data:image/"),"inline data");
        System.out.println("HtmlMailTest passed");
    }
}
