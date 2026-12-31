package com.classicfoo.email;

import java.util.List;
import java.util.Set;

/** Navigation follows the displayed list, never a different folder or a newer row. */
final class ConversationOrder {
    private ConversationOrder() {}
    static String nextAfter(List<String> ids, String current) {
        int index=ids.indexOf(current);
        if(index<0)return "";
        for(int i=index+1;i<ids.size();i++){
            String id=ids.get(i);
            if(!id.isEmpty()&&!id.equals(current))return id;
        }
        return "";
    }
    static String firstUnseen(List<String> ids, Set<String> seen) {
        for(String id:ids)if(!id.isEmpty()&&!seen.contains(id))return id;
        return "";
    }
}
