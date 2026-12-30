package com.classicfoo.email;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

final class MailMime {
    private static final Pattern ADDRESS=Pattern.compile("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,63}");
    static String address(String value) {
        if(value==null||value.contains("\r")||value.contains("\n"))throw new IllegalArgumentException("Invalid email address");
        String s=value.trim();int a=s.lastIndexOf('<'),b=s.lastIndexOf('>');
        if(a>=0&&b==s.length()-1&&a<b)s=s.substring(a+1,b).trim();
        if(!ADDRESS.matcher(s).matches())throw new IllegalArgumentException("Enter a valid email address");
        return s;
    }
    static String recipients(String input) {
        if(input==null||input.trim().isEmpty())throw new IllegalArgumentException("Enter a recipient");
        List<String> out=new ArrayList<>();for(String s:input.split(",",-1))out.add(address(s));
        return String.join(", ",out);
    }
    static String safe(String value) {
        if(value==null)return "";if(value.contains("\r")||value.contains("\n"))throw new IllegalArgumentException("Invalid header");return value;
    }
    static String encodeSubject(String value){
        String s=safe(value);if(s.length()>400)throw new IllegalArgumentException("Subject is too long");
        StringBuilder b=new StringBuilder();StringBuilder chunk=new StringBuilder();
        for(int i=0;i<s.length();){int cp=s.codePointAt(i);String x=new String(Character.toChars(cp));i+=Character.charCount(cp);
            if((chunk.toString()+x).getBytes(StandardCharsets.UTF_8).length>42){if(b.length()>0)b.append("\r\n ");b.append("=?UTF-8?B?").append(Base64.getEncoder().encodeToString(chunk.toString().getBytes(StandardCharsets.UTF_8))).append("?=");chunk.setLength(0);}chunk.append(x);}
        if(chunk.length()>0){if(b.length()>0)b.append("\r\n ");b.append("=?UTF-8?B?").append(Base64.getEncoder().encodeToString(chunk.toString().getBytes(StandardCharsets.UTF_8))).append("?=");}return b.toString();
    }
    static String message(String from,String to,String cc,String bcc,String subject,String body,String inReplyTo,String references){
        StringBuilder b=new StringBuilder("From: ").append(address(from)).append("\r\nTo: ").append(recipients(to)).append("\r\n");
        if(cc!=null&&!cc.trim().isEmpty())b.append("Cc: ").append(recipients(cc)).append("\r\n");
        if(bcc!=null&&!bcc.trim().isEmpty())b.append("Bcc: ").append(recipients(bcc)).append("\r\n");
        b.append("Subject: ").append(encodeSubject(subject)).append("\r\n");
        if(inReplyTo!=null&&!inReplyTo.isEmpty())b.append("In-Reply-To: ").append(safe(inReplyTo)).append("\r\n");
        if(references!=null&&!references.isEmpty())b.append("References: ").append(safe(references)).append("\r\n");
        b.append("MIME-Version: 1.0\r\nContent-Type: text/plain; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n");
        b.append(Base64.getMimeEncoder(76,new byte[]{13,10}).encodeToString((body==null?"":body).getBytes(StandardCharsets.UTF_8))).append("\r\n");
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b.toString().getBytes(StandardCharsets.UTF_8));
    }
}
