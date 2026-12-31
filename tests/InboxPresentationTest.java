package com.classicfoo.email;
public final class InboxPresentationTest {
    static void check(boolean value, String description){if(!value)throw new AssertionError(description);}
    public static void main(String[] args){
        check(InboxPresentation.resolve("","INBOX",false,true,"",0,false).title.equals("You're all caught up"),"confirmed empty inbox");
        check(!InboxPresentation.resolve("","INBOX",false,false,"",0,false).title.contains("caught up"),"unverified inbox");
        check(InboxPresentation.resolve("","INBOX",true,true,"",0,false).title.equals("Checking mail…"),"loading takes priority");
        check(InboxPresentation.resolve("","INBOX",false,true,"Offline",0,false).detail.contains("Offline"),"empty error visible");
        check(InboxPresentation.resolve("","INBOX",false,true,"Offline",0,true).banner.equals("Offline"),"cached rows with error");
        check(InboxPresentation.resolve("","INBOX",false,true,"",1,false).title.equals("Saving changes…"),"pending archive never appears confirmed empty");
        check(InboxPresentation.resolve("","INBOX",false,true,"",2,true).banner.equals("Saving 2 changes…"),"pending archive visible above rows");
        check(InboxPresentation.resolve("","INBOX",false,true,"",0,true).banner.isEmpty(),"no debugging counter above rows");
        check(InboxPresentation.resolve("word","",false,true,"",0,false).title.equals("No matching messages"),"empty search");
        check(InboxPresentation.resolve("","TRASH",false,true,"",0,false).title.equals("No messages"),"empty folder");
        System.out.println("InboxPresentationTest passed");
    }
}
