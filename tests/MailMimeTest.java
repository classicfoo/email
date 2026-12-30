package com.classicfoo.email;
import java.util.Base64;
import java.nio.charset.StandardCharsets;
public class MailMimeTest{
    public static void main(String[] args){
        String str=new String(Base64.getUrlDecoder().decode(MailMime.message("me@example.com","A <one@example.com>, two@example.net","","","你好","hello 你好","<id@one.example>","<id@one.example>")),StandardCharsets.UTF_8);
        if(!str.contains("To: one@example.com, two@example.net")||!str.contains("In-Reply-To: <id@one.example>")||!str.contains("=?UTF-8?B?"))throw new AssertionError(str);
        try{MailMime.recipients("a@example.com\r\nBcc: x@example.com");throw new AssertionError("injection");}catch(IllegalArgumentException expected){}
        try{MailMime.encodeSubject("hi\nBcc:x");throw new AssertionError("injection");}catch(IllegalArgumentException expected){}
        System.out.println("MIME and header injection tests passed");
    }
}
