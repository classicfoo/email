package com.classicfoo.email;

import java.util.Arrays;
import java.util.HashSet;

public final class ConversationOrderTest {
    static void expect(String actual,String expected){if(!expected.equals(actual))throw new AssertionError("Expected "+expected+", got "+actual);}
    public static void main(String[] args){
        var ids=Arrays.asList("a","b","c");
        expect(ConversationOrder.nextAfter(ids,"a"),"b");
        expect(ConversationOrder.nextAfter(ids,"b"),"c");
        expect(ConversationOrder.nextAfter(ids,"c"),"");
        expect(ConversationOrder.nextAfter(ids,"missing"),"");
        expect(ConversationOrder.nextAfter(Arrays.asList("a","a","","b"),"a"),"b");
        expect(ConversationOrder.firstUnseen(Arrays.asList("b","c","d","e"),new HashSet<>(ids)),"d");
        expect(ConversationOrder.firstUnseen(ids,new HashSet<>(ids)),"");
        System.out.println("ConversationOrderTest passed");
    }
}
